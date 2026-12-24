package io.github.lakelandcleckner.ccmenus.client;

import io.github.lakelandcleckner.ccmenus.ActionPayload;
import io.github.lakelandcleckner.ccmenus.Layout;
import io.github.lakelandcleckner.ccmenus.TerminalMenu;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import io.github.lakelandcleckner.ccmenus.GridActionPayload;
import io.github.lakelandcleckner.ccmenus.GridViewPayload;
import io.github.lakelandcleckner.ccmenus.TerminalMenu.CEntry;
import io.github.lakelandcleckner.ccmenus.TerminalMenu.ClientGrid;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.TooltipFlag;

public class TerminalScreen extends AbstractContainerScreen<TerminalMenu> {

    record Theme(int bg, int light, int dark, int border, int slotBg, int slotDark, int slotLight, int text, int tabOff) {}
    static final Theme VANILLA = new Theme(0xFFC6C6C6, 0xFFFFFFFF, 0xFF555555, 0xFF000000, 0xFF8B8B8B, 0xFF373737, 0xFFFFFFFF, 0xFF404040, 0xFFA8A8A8);
    static final Theme DARK = new Theme(0xFF2B2D31, 0xFF45474E, 0xFF18191C, 0xFF0B0B0C, 0xFF17181C, 0xFF0E0F11, 0xFF3C3E44, 0xFFE6E6E6, 0xFF1F2023);

    private record WRef(AbstractWidget widget, CompoundTag tag) {}

    private final List<WRef> refs = new ArrayList<>();
    private final Map<String, EditBox> boxes = new HashMap<>();
    private final Map<String, Integer> layoutRev = new HashMap<>();   // last _rev seen per textbox / tabs widget
    private final Map<String, Integer> dirty = new HashMap<>();       // textbox id -> tick of last edit
    private final Map<String, ItemStack> stackCache = new HashMap<>();
    private int ticks;
    private Theme theme = VANILLA;

    public TerminalScreen(TerminalMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        for (CompoundTag w : Layout.widgets(menu.layout)) {
            String id = Layout.str(w, "id", null);
            if (id == null) continue;
            layoutRev.put(id, Layout.i(w, "_rev", 0));
        }
    }

    private CompoundTag L() { return menu.layout; }

    // ------------------------------------------------------------------ building

    @Override
    protected void init() {
        theme = "dark".equals(Layout.str(L(), "theme", "vanilla")) ? DARK : VANILLA;
        imageWidth = Math.max(16, Layout.i(L(), "width", 176));
        imageHeight = Math.max(16, Layout.i(L(), "height", 166));
        super.init();
        buildWidgets();
    }

    /** Called when the server sends a new layout with the same slots. */
    public void layoutChanged() {
        String focused = null;
        for (Map.Entry<String, EditBox> e : boxes.entrySet()) if (e.getValue().isFocused()) focused = e.getKey();
        Map<String, String> keep = new HashMap<>();
        boxes.forEach((k, v) -> keep.put(k, v.getValue()));
        // tabs: a changed "selected" in the layout wins over the local choice
        for (CompoundTag w : Layout.widgets(L())) {
            String id = Layout.str(w, "id", null);
            if (id == null) continue;
            String type = Layout.str(w, "type", "");
            int rev = Layout.i(w, "_rev", 0);
            Integer old = layoutRev.put(id, rev);
            boolean changed = old == null || old != rev;
            if (!changed) continue;
            if (type.equals("tabs")) {
                menu.tabSel.put(id, Layout.i(w, "selected", 1));
            } else if (type.equals("textbox")) {
                String t = Layout.str(w, "text", "");
                keep.put(id, t); menu.texts.put(id, t); dirty.remove(id);
            }
        }
        clearWidgets();
        refs.clear();
        boxes.clear();
        init();
        boxes.forEach((k, v) -> { if (keep.containsKey(k)) v.setValue(keep.get(k)); });
        if (focused != null && boxes.containsKey(focused)) { setFocused(boxes.get(focused)); boxes.get(focused).setFocused(true); }
    }

    private void buildWidgets() {
        refs.clear();
        boxes.clear();
        for (CompoundTag w : Layout.widgets(L())) {
            String type = Layout.str(w, "type", "");
            String id = Layout.str(w, "id", "");
            int x = leftPos + Layout.i(w, "x", 0), y = topPos + Layout.i(w, "y", 0);
            switch (type) {
                case "button" -> {
                    String text = Layout.str(w, "text", "");
                    int bw = Layout.i(w, "w", Math.max(20, font.width(text) + 10 + (w.contains("item") ? 18 : 0)));
                    int bh = Layout.i(w, "h", 20);
                    Button b = Button.builder(Component.literal(w.contains("item") && !text.isEmpty() ? "    " + text : text), btn -> {
                        send("button", id, 1, hasShiftDown() ? "shift" : "");
                    }).bounds(x, y, bw, bh).build();
                    b.active = Layout.bool(w, "enabled", true);
                    Tooltip tt = tooltip(w);
                    if (tt != null) b.setTooltip(tt);
                    addRenderableWidget(b);
                    refs.add(new WRef(b, w));
                }
                case "textbox" -> {
                    int bw = Layout.i(w, "w", 80), bh = Layout.i(w, "h", 14);
                    boolean bordered = Layout.bool(w, "border", true);
                    EditBox e = new EditBox(font, x + (bordered ? 0 : 2), y + (bordered ? 0 : (bh - 8) / 2), bw, bh, Component.literal(id));
                    e.setBordered(bordered);
                    e.setMaxLength(Math.max(1, Math.min(1024, Layout.i(w, "maxLength", 256))));
                    String hint = Layout.str(w, "placeholder", null);
                    if (hint != null) e.setHint(Component.literal(hint).withStyle(ChatFormatting.DARK_GRAY));
                    if (w.contains("color")) e.setTextColor(Layout.color(w, "color", 0xFFE0E0E0));
                    String cur = menu.texts.getOrDefault(id, Layout.str(w, "text", ""));
                    e.setValue(cur);
                    e.setResponder(s -> { menu.texts.put(id, s); dirty.put(id, ticks); });
                    Tooltip tt = tooltip(w);
                    if (tt != null) e.setTooltip(tt);
                    addRenderableWidget(e);
                    refs.add(new WRef(e, w));
                    boxes.put(id, e);
                }
                default -> {}
            }
        }
        updateVisibility();
    }

    private Tooltip tooltip(CompoundTag w) {
        List<String> lines = Layout.lines(w, "tooltip");
        if (lines.isEmpty()) return null;
        return Tooltip.create(Component.literal(String.join("\n", lines)));
    }

    private void updateVisibility() {
        for (WRef r : refs) {
            boolean shown = menu.widgetShown(r.tag);
            r.widget.visible = shown;
            if (!shown && r.widget.isFocused()) { r.widget.setFocused(false); if (getFocused() == r.widget) setFocused(null); }
        }
    }

    private void send(String kind, String id, int value, String text) {
        PacketDistributor.sendToServer(new ActionPayload(menu.containerId, kind, id, value, text == null ? "" : text));
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        updateVisibility();
        super.render(g, mx, my, pt);
        drawButtonIcons(g);
        if (hoveredSlot == null || !hoveredSlot.hasItem()) {
            if (menu.getCarried().isEmpty() && !gridTooltip(g, mx, my)) widgetTooltip(g, mx, my);
        }
        renderTooltip(g, mx, my);
    }

    private void drawButtonIcons(GuiGraphics g) {
        for (WRef r : refs) {
            if (!(r.widget instanceof Button b) || !b.visible || !r.tag.contains("item")) continue;
            ItemStack st = stack(Layout.str(r.tag, "item", ""), 1);
            boolean textless = Layout.str(r.tag, "text", "").isEmpty();
            int ix = textless ? b.getX() + (b.getWidth() - 16) / 2 : b.getX() + 4;
            g.renderItem(st, ix, b.getY() + (b.getHeight() - 16) / 2);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float pt, int mx, int my) {
        int bg = Layout.color(L(), "bg", theme.bg);
        if (Layout.bool(L(), "panel", true)) drawPanel(g, leftPos, topPos, imageWidth, imageHeight, bg, theme.light, theme.dark, theme.border);

        for (CompoundTag w : Layout.widgets(L())) {
            if (!menu.widgetShown(w)) continue;
            String type = Layout.str(w, "type", "");
            int x = leftPos + Layout.i(w, "x", 0), y = topPos + Layout.i(w, "y", 0);
            int ww = Layout.i(w, "w", 16), hh = Layout.i(w, "h", 16);
            switch (type) {
                case "rect" -> {
                    if (w.contains("border")) g.fill(x - 1, y - 1, x + ww + 1, y + hh + 1, Layout.color(w, "border", 0xFF000000));
                    g.fill(x, y, x + ww, y + hh, Layout.color(w, "color", 0x80000000));
                }
                case "box" -> { // a sunken or raised sub-panel
                    boolean raised = "raised".equals(Layout.str(w, "style", "inset"));
                    int fill = Layout.color(w, "color", raised ? bg : theme.slotBg);
                    if (raised) drawPanel(g, x, y, ww, hh, fill, theme.light, theme.dark, theme.border);
                    else bevel(g, x, y, ww, hh, theme.slotDark, theme.slotLight, fill);
                }
                case "label" -> drawLabel(g, w, x, y);
                case "icon" -> {
                    ItemStack st = stack(Layout.str(w, "item", "minecraft:air"), Layout.i(w, "count", 1));
                    if (Layout.bool(w, "frame", false)) slotFrame(g, x - 1, y - 1);
                    g.renderItem(st, x, y);
                    String countText = Layout.str(w, "countText", null);
                    g.renderItemDecorations(font, st, x, y, countText);
                }
                case "bar" -> {
                    int bw = Layout.i(w, "w", 100), bh = Layout.i(w, "h", 8);
                    double v = Math.max(0, Math.min(1, Layout.num(w, "value", 0)));
                    bevel(g, x, y, bw, bh, theme.slotDark, theme.slotLight, Layout.color(w, "bg", theme.slotBg));
                    int fw = (int) Math.round((bw - 2) * v);
                    boolean vertical = Layout.bool(w, "vertical", false);
                    int col = Layout.color(w, "color", 0xFF4CAF50);
                    if (vertical) { int fh = (int) Math.round((bh - 2) * v); g.fill(x + 1, y + bh - 1 - fh, x + bw - 1, y + bh - 1, col); }
                    else g.fill(x + 1, y + 1, x + 1 + fw, y + bh - 1, col);
                    String t = Layout.str(w, "text", null);
                    if (t != null) g.drawString(font, t, x + (bw - font.width(t)) / 2, y + (bh - 8) / 2, Layout.color(w, "textColor", 0xFFFFFFFF), true);
                }
                case "tabs" -> drawTabs(g, w, x, y, bg, mx, my);
                case "itemgrid" -> drawGrid(g, w, mx, my);
                case "crafting" -> {
                    int col = theme == DARK ? 0xFF8A8D94 : 0xFF8B8B8B;
                    g.fill(x + 60, y + 25, x + 74, y + 29, col);
                    for (int i = 0; i < 7; i++) g.fill(x + 74 + i, y + 21 + i, x + 75 + i, y + 33 - i, col);
                }
                default -> {}
            }
        }
        // slot frames for every visible slot
        for (Slot s : menu.slots) {
            if (!s.isActive()) continue;
            CompoundTag gw = groupWidget(s);
            if (gw != null && !Layout.bool(gw, "frame", true)) continue;
            slotFrame(g, leftPos + s.x - 1, topPos + s.y - 1);
        }
    }

    private CompoundTag groupWidget(Slot s) {
        int i = s.index;
        for (TerminalMenu.Group gr : menu.groups) if (i >= gr.start && i < gr.end) return gr.widget;
        return null;
    }

    private void drawLabel(GuiGraphics g, CompoundTag w, int x, int y) {
        String text = Layout.str(w, "text", "");
        int color = Layout.color(w, "color", theme.text);
        boolean shadow = Layout.bool(w, "shadow", false);
        int wrap = Layout.i(w, "w", 0);
        String align = Layout.str(w, "align", "left");
        float scale = (float) Layout.num(w, "scale", 1);
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        if (scale != 1) g.pose().scale(scale, scale, 1);
        int ly = 0;
        for (String para : text.split("\n", -1)) {
            List<FormattedCharSequence> lines = wrap > 0 ? font.split(FormattedText.of(para), Math.max(8, (int) (wrap / scale))) : List.of(Component.literal(para).getVisualOrderText());
            if (lines.isEmpty()) lines = List.of(FormattedCharSequence.EMPTY);
            for (FormattedCharSequence line : lines) {
                int lx = 0;
                if (wrap > 0 && !align.equals("left")) {
                    int lw = font.width(line), area = (int) (wrap / scale);
                    lx = align.equals("center") ? (area - lw) / 2 : area - lw;
                }
                g.drawString(font, line, lx, ly, color, shadow);
                ly += 10;
            }
        }
        g.pose().popPose();
    }

    // tabs: list of strings or {text=, item=, tooltip=}
    private List<int[]> tabRects(CompoundTag w, int x, int y) {
        List<int[]> out = new ArrayList<>();
        int h = Layout.i(w, "h", 18);
        int fixed = Layout.i(w, "tabWidth", 0);
        boolean vertical = Layout.bool(w, "vertical", false);
        int cx = x, cy = y;
        for (Tag t : Layout.list(w, "tabs")) {
            String text = tabText(t);
            boolean icon = t instanceof CompoundTag c && c.contains("item");
            int tw = fixed > 0 ? fixed : (text.isEmpty() ? 0 : font.width(text)) + (icon ? 18 : 0) + 10;
            out.add(new int[]{cx, cy, tw, h});
            if (vertical) cy += h + 1; else cx += tw + 1;
        }
        return out;
    }

    private static String tabText(Tag t) {
        if (t instanceof StringTag s) return s.getAsString();
        if (t instanceof CompoundTag c) return Layout.str(c, "text", "");
        return "";
    }

    private void drawTabs(GuiGraphics g, CompoundTag w, int x, int y, int bg, int mx, int my) {
        String id = Layout.str(w, "id", "tabs");
        int sel = menu.selectedTab(id);
        List<Tag> tabs = Layout.list(w, "tabs");
        List<int[]> rects = tabRects(w, x, y);
        int selColor = Layout.color(w, "color", bg);
        int offColor = Layout.color(w, "offColor", theme.tabOff);
        for (int i = 0; i < rects.size(); i++) {
            int[] r = rects.get(i);
            boolean on = i + 1 == sel;
            boolean hover = mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
            int fill = on ? selColor : offColor;
            if (!on && hover) fill = mix(offColor, selColor);
            drawPanel(g, r[0], r[1], r[2], r[3], fill, on ? theme.light : theme.dark, theme.dark, theme.border);
            int tx = r[0] + 5;
            Tag t = tabs.get(i);
            if (t instanceof CompoundTag c && c.contains("item")) {
                g.renderItem(stack(Layout.str(c, "item", ""), 1), tx, r[1] + (r[3] - 16) / 2);
                tx += 18;
            }
            String text = tabText(t);
            if (!text.isEmpty()) g.drawString(font, text, tx, r[1] + (r[3] - 8) / 2, on ? theme.text : mixText(), false);
        }
    }

    private int mixText() { return theme == DARK ? 0xFFA0A0A0 : 0xFF505050; }

    private static int mix(int a, int b) {
        int r = (((a >> 16) & 255) + ((b >> 16) & 255)) / 2, gg = (((a >> 8) & 255) + ((b >> 8) & 255)) / 2, bb = ((a & 255) + (b & 255)) / 2;
        return 0xFF000000 | (r << 16) | (gg << 8) | bb;
    }

    static void drawPanel(GuiGraphics g, int x, int y, int w, int h, int bg, int light, int dark, int border) {
        g.fill(x + 1, y, x + w - 1, y + 1, border);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, border);
        g.fill(x, y + 1, x + 1, y + h - 1, border);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, border);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        if (w > 6 && h > 6) {
            g.fill(x + 1, y + 1, x + w - 3, y + 3, light);
            g.fill(x + 1, y + 1, x + 3, y + h - 3, light);
            g.fill(x + 3, y + h - 3, x + w - 1, y + h - 1, dark);
            g.fill(x + w - 3, y + 3, x + w - 1, y + h - 1, dark);
            g.fill(x + 3, y + 3, x + w - 3, y + h - 3, bg);
        }
    }

    static void bevel(GuiGraphics g, int x, int y, int w, int h, int dark, int light, int fill) {
        g.fill(x, y, x + w, y + h, dark);
        g.fill(x + 1, y + 1, x + w, y + h, light);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    private void slotFrame(GuiGraphics g, int x, int y) { bevel(g, x, y, 18, 18, theme.slotDark, theme.slotLight, theme.slotBg); }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        if (Layout.bool(L(), "showTitle", true)) {
            String t = Layout.str(L(), "title", "");
            g.drawString(font, t, Layout.i(L(), "titleX", 8), Layout.i(L(), "titleY", 6), Layout.color(L(), "titleColor", theme.text), false);
        }
    }

    ItemStack stack(String id, int count) {
        ItemStack base = stackCache.computeIfAbsent(id, k -> {
            ResourceLocation rl = ResourceLocation.tryParse(k);
            Item it = rl == null ? Items.BARRIER : BuiltInRegistries.ITEM.getOptional(rl).orElse(Items.BARRIER);
            return new ItemStack(it);
        });
        return base.copyWithCount(Math.max(1, count));
    }

    private void widgetTooltip(GuiGraphics g, int mx, int my) {
        List<CompoundTag> ws = Layout.widgets(L());
        for (int k = ws.size() - 1; k >= 0; k--) {
            CompoundTag w = ws.get(k);
            if (!menu.widgetShown(w)) continue;
            String type = Layout.str(w, "type", "");
            int x = leftPos + Layout.i(w, "x", 0), y = topPos + Layout.i(w, "y", 0);
            if (type.equals("tabs")) {
                List<int[]> rects = tabRects(w, x, y);
                List<Tag> tabs = Layout.list(w, "tabs");
                for (int i = 0; i < rects.size(); i++) {
                    int[] r = rects.get(i);
                    if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3] && tabs.get(i) instanceof CompoundTag c) {
                        List<String> lines = Layout.lines(c, "tooltip");
                        if (!lines.isEmpty()) { textTooltip(g, lines, mx, my); return; }
                    }
                }
                continue;
            }
            if (type.equals("button") || type.equals("textbox") || type.equals("slots") || type.equals("itemgrid") || type.equals("crafting")) continue;
            int ww = type.equals("icon") ? 16 : Layout.i(w, "w", type.equals("label") ? font.width(Layout.str(w, "text", "")) : 16);
            int hh = type.equals("icon") ? 16 : Layout.i(w, "h", type.equals("label") ? 9 : 16);
            if (mx < x || mx >= x + ww || my < y || my >= y + hh) continue;
            List<String> lines = Layout.lines(w, "tooltip");
            if (!lines.isEmpty()) { textTooltip(g, lines, mx, my); return; }
            if (type.equals("icon")) {
                g.renderTooltip(font, stack(Layout.str(w, "item", "minecraft:air"), Layout.i(w, "count", 1)), mx, my);
                return;
            }
        }
    }

    private void textTooltip(GuiGraphics g, List<String> lines, int mx, int my) {
        List<Component> cs = new ArrayList<>();
        for (String l : lines) cs.add(Component.literal(l));
        g.renderComponentTooltip(font, cs, mx, my);
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (gridClicked(mx, my, button)) return true;
        for (CompoundTag w : Layout.widgets(L())) {
            if (!"tabs".equals(Layout.str(w, "type", "")) || !menu.widgetShown(w)) continue;
            int x = leftPos + Layout.i(w, "x", 0), y = topPos + Layout.i(w, "y", 0);
            List<int[]> rects = tabRects(w, x, y);
            for (int i = 0; i < rects.size(); i++) {
                int[] r = rects.get(i);
                if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                    String id = Layout.str(w, "id", "tabs");
                    if (menu.selectedTab(id) != i + 1) {
                        menu.tabSel.put(id, i + 1);
                        send("tab", id, i + 1, "");
                        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                        updateVisibility();
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    /** Clicks on widgets drawn outside the panel (e.g. tabs above it) are not "outside". */
    @Override
    protected boolean hasClickedOutside(double mx, double my, int left, int top, int button) {
        if (!super.hasClickedOutside(mx, my, left, top, button)) return false;
        for (CompoundTag w : Layout.widgets(L())) {
            if (!menu.widgetShown(w)) continue;
            int x = leftPos + Layout.i(w, "x", 0), y = topPos + Layout.i(w, "y", 0);
            if ("tabs".equals(Layout.str(w, "type", ""))) {
                for (int[] r : tabRects(w, x, y)) if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) return false;
            } else if ("itemgrid".equals(Layout.str(w, "type", ""))) {
                GGeo q = geo(w);
                if (mx >= q.x && mx < q.right() && my >= q.y && my < q.y + q.rows * 18) return false;
            } else {
                boolean cr = "crafting".equals(Layout.str(w, "type", ""));
                int ww = cr ? 120 : Layout.i(w, "w", 16), hh = cr ? 54 : Layout.i(w, "h", 16);
                if (mx >= x && mx < x + ww && my >= y && my < y + hh) return false;
            }
        }
        return true;
    }

    private EditBox focusedBox() {
        for (EditBox e : boxes.values()) if (e.isFocused() && e.visible) return e;
        return null;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        EditBox e = focusedBox();
        if (e != null && key != GLFW.GLFW_KEY_ESCAPE) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                String id = idOf(e);
                if (id != null) { dirty.remove(id); send("submit", id, 0, e.getValue()); }
                return true;
            }
            if (key == GLFW.GLFW_KEY_TAB) return super.keyPressed(key, scan, mods);
            e.keyPressed(key, scan, mods);
            return true; // keep E / number keys from closing the menu or swapping items
        }
        return super.keyPressed(key, scan, mods);
    }

    private String idOf(EditBox e) {
        for (Map.Entry<String, EditBox> en : boxes.entrySet()) if (en.getValue() == e) return en.getKey();
        return null;
    }

    @Override
    protected void containerTick() {
        ticks++;
        gridTick();
        if (JeiBridge.present()) jeiSync();
        if (dirty.isEmpty()) return;
        List<String> done = new ArrayList<>();
        for (Map.Entry<String, Integer> en : dirty.entrySet()) {
            if (ticks - en.getValue() >= 4) {
                EditBox e = boxes.get(en.getKey());
                if (e != null) send("text", en.getKey(), 0, e.getValue());
                done.add(en.getKey());
            }
        }
        done.forEach(dirty::remove);
    }

    @Override
    public void removed() {
        // flush pending text so Lua sees the final value
        for (String id : dirty.keySet()) { EditBox e = boxes.get(id); if (e != null) send("text", id, 0, e.getValue()); }
        dirty.clear();
        super.removed();
    }

    // ------------------------------------------------------------------ item grids

    static final class GState {
        List<CEntry> view = new ArrayList<>();
        int scroll, ver = -1;
        String filter = null, sortKey = null;
        boolean drag;
        String sentSig = "";
        int sentTick = -100;
    }

    record GGeo(int x, int y, int cols, int rows, boolean bar) {
        int right() { return x + cols * 18 + (bar ? 16 : 0); }
        int barX() { return x + cols * 18 + 3; }
    }

    private final Map<String, GState> gstates = new HashMap<>();

    private GGeo geo(CompoundTag w) {
        return new GGeo(leftPos + Layout.i(w, "x", 0), topPos + Layout.i(w, "y", 0),
            Math.max(1, Math.min(64, Layout.i(w, "cols", 9))), Math.max(1, Math.min(32, Layout.i(w, "rows", 6))), Layout.bool(w, "scrollbar", true));
    }

    private GState gs(CompoundTag w) { return gstates.computeIfAbsent(Layout.str(w, "id", "?"), k -> new GState()); }

    private ClientGrid cgrid(CompoundTag w) { return menu.clientGrids.get(Layout.str(w, "id", "?")); }

    private String gridFilter(CompoundTag w) {
        String sid = Layout.str(w, "search", null);
        if (sid == null) return Layout.str(w, "filter", "");
        EditBox e = boxes.get(sid);
        String f = e != null ? e.getValue() : menu.texts.getOrDefault(sid, "");
        String extra = Layout.str(w, "filter", "");
        return extra.isEmpty() ? f : extra + " " + f;
    }

    private boolean overGrid(CompoundTag w, double mx, double my) {
        GGeo q = geo(w);
        return mx >= q.x && mx < q.right() && my >= q.y && my < q.y + q.rows * 18;
    }

    /** Rebuild the filtered, sorted view if anything changed. Order is kept while the mouse is over the grid. */
    private void refreshGrid(CompoundTag w, boolean hovering) {
        GState st = gs(w);
        ClientGrid cg = cgrid(w);
        int ver = cg == null ? 0 : cg.version;
        String filter = gridFilter(w).trim().toLowerCase(Locale.ROOT);
        String sortKey = Layout.str(w, "sort", "count") + "|" + Layout.str(w, "desc", "");
        boolean filterChanged = !filter.equals(st.filter), sortChanged = !sortKey.equals(st.sortKey);
        if (!filterChanged && !sortChanged && ver == st.ver) return;
        List<String[]> terms = parseFilter(filter);
        if (!filterChanged && !sortChanged && hovering && cg != null) {
            // keep positions: drop vanished entries, append new matches at the end
            List<CEntry> keep = new ArrayList<>(st.view.size());
            Set<CEntry> seen = new HashSet<>();
            for (CEntry e : st.view) if (!e.gone && cg.map.get(e.key) == e && (e.count > 0 || e.craft)) { keep.add(e); seen.add(e); }
            for (CEntry e : cg.map.values()) if (!seen.contains(e) && matches(e, terms)) keep.add(e);
            st.view = keep;
        } else {
            List<CEntry> out = new ArrayList<>();
            if (cg != null) for (CEntry e : cg.map.values()) if (matches(e, terms)) out.add(e);
            out.sort(comparator(w));
            st.view = out;
            if (filterChanged) st.scroll = 0;
        }
        st.ver = ver; st.filter = filter; st.sortKey = sortKey;
        clampScroll(w, st);
    }

    private int maxScroll(CompoundTag w, GState st) {
        GGeo q = geo(w);
        int rowsTotal = (st.view.size() + q.cols - 1) / q.cols;
        return Math.max(0, rowsTotal - q.rows);
    }

    private void clampScroll(CompoundTag w, GState st) { st.scroll = Math.max(0, Math.min(st.scroll, maxScroll(w, st))); }

    private Comparator<CEntry> comparator(CompoundTag w) {
        String sort = Layout.str(w, "sort", "count");
        Comparator<CEntry> byName = Comparator.comparing(this::nameOf);
        Comparator<CEntry> c = switch (sort) {
            case "name" -> byName;
            case "mod" -> Comparator.comparing((CEntry e) -> e.key.id().substring(0, Math.max(0, e.key.id().indexOf(':')))).thenComparing(byName);
            case "id" -> Comparator.comparing((CEntry e) -> e.key.id()).thenComparing(byName);
            default -> Comparator.comparingLong((CEntry e) -> e.count).thenComparing(byName.reversed());
        };
        boolean desc = w.contains("desc") ? Layout.bool(w, "desc", false) : sort.equals("count");
        return desc ? c.reversed() : c;
    }

    private String nameOf(CEntry e) {
        if (e.name == null) e.name = e.stack.getHoverName().getString().toLowerCase(Locale.ROOT);
        return e.name;
    }

    private String modOf(CEntry e) {
        if (e.mod == null) {
            String ns = e.key.id().substring(0, Math.max(0, e.key.id().indexOf(':')));
            String disp = net.neoforged.fml.ModList.get().getModContainerById(ns).map(mc -> mc.getModInfo().getDisplayName()).orElse(ns);
            e.mod = (ns + " " + disp).toLowerCase(Locale.ROOT);
        }
        return e.mod;
    }

    private String tipOf(CEntry e) {
        if (e.tip == null) {
            StringBuilder sb = new StringBuilder();
            try {
                for (Component c : e.stack.getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(minecraft.level), minecraft.player, TooltipFlag.Default.NORMAL))
                    sb.append(c.getString()).append('\n');
            } catch (RuntimeException ignored) {}
            e.tip = sb.toString().toLowerCase(Locale.ROOT);
        }
        return e.tip;
    }

    /** "a b" = all words, "a|b" = either; @mod, #tooltip, $tag, -word excludes. */
    private static List<String[]> parseFilter(String f) {
        List<String[]> out = new ArrayList<>();
        for (String word : f.split("\\s+")) if (!word.isEmpty()) out.add(word.split("\\|"));
        return out;
    }

    private boolean matches(CEntry e, List<String[]> terms) {
        if (e.count <= 0 && !e.craft) return false;
        for (String[] alts : terms) {
            boolean any = false;
            for (String t : alts) {
                if (t.isEmpty()) { any = true; continue; }
                boolean neg = t.startsWith("-") && t.length() > 1;
                String q = neg ? t.substring(1) : t;
                boolean hit;
                if (q.startsWith("@")) hit = modOf(e).contains(q.substring(1));
                else if (q.startsWith("#")) hit = tipOf(e).contains(q.substring(1));
                else if (q.startsWith("$")) { String tq = q.substring(1); hit = e.stack.getTags().anyMatch(tk -> tk.location().toString().contains(tq)); }
                else hit = nameOf(e).contains(q) || e.key.id().contains(q);
                if (hit != neg) { any = true; break; }
            }
            if (!any) return false;
        }
        return true;
    }

    private int cellAt(CompoundTag w, double mx, double my) {
        GGeo q = geo(w);
        if (mx < q.x || my < q.y || mx >= q.x + q.cols * 18 || my >= q.y + q.rows * 18) return -1;
        int c = (int) ((mx - q.x) / 18), r = (int) ((my - q.y) / 18);
        return (gs(w).scroll + r) * q.cols + c;
    }

    private CEntry entryAt(CompoundTag w, double mx, double my) {
        int i = cellAt(w, mx, my);
        List<CEntry> v = gs(w).view;
        return i >= 0 && i < v.size() ? v.get(i) : null;
    }

    private List<CompoundTag> shownGrids() {
        List<CompoundTag> out = new ArrayList<>();
        for (CompoundTag w : Layout.widgets(L())) if ("itemgrid".equals(Layout.str(w, "type", "")) && menu.widgetShown(w)) out.add(w);
        return out;
    }

    static String shortCount(long n) {
        if (n < 1000) return Long.toString(n);
        String[] u = {"K", "M", "B", "T"};
        double v = n; int i = -1;
        while (v >= 1000 && i < u.length - 1) { v /= 1000; i++; }
        String s = v < 10 ? String.format(Locale.ROOT, "%.1f", Math.floor(v * 10) / 10) : Long.toString((long) v);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s + u[i];
    }

    private void drawGrid(GuiGraphics g, CompoundTag w, int mx, int my) {
        boolean hov = overGrid(w, mx, my);
        refreshGrid(w, hov);
        GState st = gs(w);
        GGeo q = geo(w);
        boolean frame = Layout.bool(w, "frame", true);
        int hoverIdx = hov && hoveredSlot == null ? cellAt(w, mx, my) : -1;
        for (int r = 0; r < q.rows; r++) for (int c = 0; c < q.cols; c++) {
            int fx = q.x + c * 18, fy = q.y + r * 18;
            if (frame) slotFrame(g, fx, fy);
            int idx = (st.scroll + r) * q.cols + c;
            if (idx < st.view.size()) {
                CEntry e = st.view.get(idx);
                g.renderItem(e.stack, fx + 1, fy + 1);
                String ct = e.count <= 0 ? (e.craft ? "Craft" : null) : e.count == 1 ? null : shortCount(e.count);
                if (ct != null) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 200);
                    boolean small = e.count <= 0 || e.count >= 100;
                    if (small) {
                        g.pose().scale(0.5f, 0.5f, 1);
                        g.drawString(font, ct, (fx + 17) * 2 - font.width(ct), (fy + 13) * 2, e.count <= 0 ? 0xFF88DDFF : 0xFFFFFFFF, true);
                    } else g.drawString(font, ct, fx + 18 - font.width(ct), fy + 10, 0xFFFFFFFF, true);
                    g.pose().popPose();
                }
                if (e.craft && e.count > 0) {
                    g.pose().pushPose(); g.pose().translate(0, 0, 200);
                    g.fill(fx + 1, fy + 1, fx + 3, fy + 3, 0xFF55CCFF);
                    g.pose().popPose();
                }
            }
            if (idx == hoverIdx) {
                g.pose().pushPose(); g.pose().translate(0, 0, 210);
                g.fill(fx + 1, fy + 1, fx + 17, fy + 17, 0x80FFFFFF);
                g.pose().popPose();
            }
        }
        if (st.view.isEmpty()) {
            String msg = Layout.str(w, "emptyText", cgrid(w) == null ? "Loading..." : (st.filter != null && !st.filter.isEmpty() ? "No matches" : "No items"));
            g.pose().pushPose(); g.pose().translate(0, 0, 200);
            g.drawCenteredString(font, msg, q.x + q.cols * 9, q.y + q.rows * 9 - 4, 0xFFA0A0A0);
            g.pose().popPose();
        }
        if (q.bar) {
            int bx = q.barX(), h = q.rows * 18;
            bevel(g, bx, q.y, 12, h, theme.slotDark, theme.slotLight, theme.slotBg);
            int max = maxScroll(w, st);
            int th = Math.max(10, Math.min(h - 2, max == 0 ? h - 2 : (h - 2) * q.rows / (q.rows + max)));
            int ty = q.y + 1 + (max == 0 ? 0 : (h - 2 - th) * st.scroll / max);
            boolean on = max > 0;
            drawPanel(g, bx + 1, ty, 10, th, on ? (theme == DARK ? 0xFF5A5D66 : 0xFFC6C6C6) : (theme == DARK ? 0xFF33353A : 0xFF9A9A9A),
                on ? theme.light : theme.dark, theme.dark, theme.border);
        }
    }

    private boolean gridTooltip(GuiGraphics g, int mx, int my) {
        List<CompoundTag> gs = shownGrids();
        for (CompoundTag w : gs) {
            CEntry e = entryAt(w, mx, my);
            if (e == null) continue;
            List<Component> lines = new ArrayList<>(getTooltipFromContainerItem(e.stack));
            if (e.count > 0) lines.add(Component.literal("Stored: " + String.format(Locale.ROOT, "%,d", e.count)).withStyle(ChatFormatting.GRAY));
            if (e.craft) lines.add(Component.literal(e.count > 0 ? "Craftable (middle-click)" : "Craftable (click to request)").withStyle(ChatFormatting.AQUA));
            g.renderTooltip(font, lines, e.stack.getTooltipImage(), e.stack, mx, my);
            return true;
        }
        return false;
    }

    private void sendGrid(CompoundTag w, int action, int button, boolean shift, ItemStack st) {
        PacketDistributor.sendToServer(new GridActionPayload(menu.containerId, Layout.str(w, "id", ""), action, button, shift, st == null ? ItemStack.EMPTY : st.copyWithCount(1)));
    }

    private boolean gridClicked(double mx, double my, int button) {
        for (CompoundTag w : shownGrids()) {
            GGeo q = geo(w);
            GState st = gs(w);
            if (q.bar && mx >= q.barX() && mx < q.barX() + 12 && my >= q.y && my < q.y + q.rows * 18) {
                st.drag = true;
                dragScroll(w, my);
                return true;
            }
            if (cellAt(w, mx, my) < 0) continue;
            CEntry e = entryAt(w, mx, my);
            if (!menu.getCarried().isEmpty()) {
                sendGrid(w, GridActionPayload.INSERT, button == 1 ? 1 : 0, false, null);
            } else if (e != null) {
                if (button == 2 && e.craft || e.count <= 0 && e.craft) sendGrid(w, GridActionPayload.CRAFT, button, hasShiftDown(), e.stack);
                else if (e.count > 0) sendGrid(w, GridActionPayload.TAKE, button, hasShiftDown(), e.stack);
            }
            return true;
        }
        return false;
    }

    private void dragScroll(CompoundTag w, double my) {
        GGeo q = geo(w);
        GState st = gs(w);
        int max = maxScroll(w, st);
        if (max == 0) return;
        double f = (my - q.y - 4) / Math.max(1, q.rows * 18 - 8);
        st.scroll = (int) Math.round(Math.max(0, Math.min(1, f)) * max);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        for (CompoundTag w : shownGrids()) if (gs(w).drag) { dragScroll(w, my); return true; }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        boolean was = false;
        for (GState st : gstates.values()) { was |= st.drag; st.drag = false; }
        return was || super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        for (CompoundTag w : shownGrids()) {
            if (!overGrid(w, mx, my)) continue;
            GState st = gs(w);
            int step = hasShiftDown() ? geo(w).rows : 1;
            st.scroll -= (int) Math.signum(sy) * step;
            clampScroll(w, st);
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    /** Tell the server what this player sees in each grid (for wall mirrors / getGridView), at most 4x a second. */
    private void gridTick() {
        for (CompoundTag w : shownGrids()) {
            refreshGrid(w, overGrid(w, lastMx, lastMy));
            GState st = gs(w);
            GGeo q = geo(w);
            int from = st.scroll * q.cols, to = Math.min(st.view.size(), from + q.cols * q.rows);
            StringBuilder sig = new StringBuilder().append(st.scroll).append('/').append(st.view.size()).append(';');
            for (int i = from; i < to; i++) { CEntry e = st.view.get(i); sig.append(e.key.id()).append('*').append(e.count).append(e.craft ? "c" : "").append(','); }
            String s = sig.toString();
            if (s.equals(st.sentSig) || ticks - st.sentTick < 5) continue;
            st.sentSig = s; st.sentTick = ticks;
            List<GridViewPayload.Cell> cells = new ArrayList<>();
            for (int i = from; i < to; i++) {
                CEntry e = st.view.get(i);
                String label = e.stack.getHoverName().getString();
                if (label.length() > 100) label = label.substring(0, 100);
                cells.add(new GridViewPayload.Cell(e.key.id(), e.count, e.craft, label));
            }
            int totalRows = (st.view.size() + q.cols - 1) / q.cols;
            PacketDistributor.sendToServer(new GridViewPayload(menu.containerId, Layout.str(w, "id", ""), st.scroll, totalRows, st.view.size(), cells));
        }
    }

    private double lastMx, lastMy;

    @Override
    public void mouseMoved(double mx, double my) { lastMx = mx; lastMy = my; super.mouseMoved(mx, my); }

    /** For JEI: the grid item under the mouse. */
    public ItemStack gridStackAt(double mx, double my) {
        for (CompoundTag w : shownGrids()) { CEntry e = entryAt(w, mx, my); if (e != null) return e.stack; }
        return ItemStack.EMPTY;
    }

    public Rect2i gridCellRect(double mx, double my) {
        for (CompoundTag w : shownGrids()) {
            if (cellAt(w, mx, my) < 0) continue;
            GGeo q = geo(w);
            int c = (int) ((mx - q.x) / 18), r = (int) ((my - q.y) / 18);
            return new Rect2i(q.x + c * 18 + 1, q.y + r * 18 + 1, 16, 16);
        }
        return null;
    }

    /** For JEI: areas outside the panel that widgets cover (tabs above it, wide grids). */
    public List<Rect2i> extraAreas() {
        List<Rect2i> out = new ArrayList<>();
        for (CompoundTag w : Layout.widgets(L())) {
            if (!menu.widgetShown(w)) continue;
            int x = leftPos + Layout.i(w, "x", 0), y = topPos + Layout.i(w, "y", 0);
            String type = Layout.str(w, "type", "");
            if (type.equals("tabs")) for (int[] r : tabRects(w, x, y)) out.add(new Rect2i(r[0], r[1], r[2], r[3]));
            else if (type.equals("itemgrid")) { GGeo q = geo(w); out.add(new Rect2i(q.x, q.y, q.right() - q.x, q.rows * 18)); }
        }
        return out;
    }

    // ------------------------------------------------------------------ JEI search sync (textbox jei = true)

    private String jeiLast = null;

    private void jeiSync() {
        for (CompoundTag w : Layout.widgets(L())) {
            if (!"textbox".equals(Layout.str(w, "type", "")) || !Layout.bool(w, "jei", false)) continue;
            String id = Layout.str(w, "id", null);
            EditBox e = id == null ? null : boxes.get(id);
            if (e == null) continue;
            String jei = JeiBridge.getFilter();
            if (jei == null) return;
            if (jeiLast == null) jeiLast = jei;
            if (!e.getValue().equals(jeiLast) && (e.isFocused() || jei.equals(jeiLast))) {
                JeiBridge.setFilter(e.getValue());
                jeiLast = e.getValue();
            } else if (!jei.equals(jeiLast)) {
                e.setValue(jei);
                jeiLast = jei;
            }
            return;
        }
    }
}
