package io.github.lakelandcleckner.ccmenus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;
import io.github.lakelandcleckner.ccmenus.grid.ItemsLua;
import io.github.lakelandcleckner.ccmenus.grid.SKey;
import io.github.lakelandcleckner.ccmenus.grid.Snapshot;
import io.github.lakelandcleckner.ccmenus.grid.StorageSource;

public class TerminalMenu extends AbstractContainerMenu {
    public static final int SLOT = 18;

    /** One "slots" widget: a contiguous range of menu slots. */
    public static final class Group {
        public final int widgetIndex;   // index among slot widgets
        public final String source;
        public final boolean player;
        public int start, end;          // [start, end)
        public CompoundTag widget;
        public boolean crafting;
        Group(int wi, String source, boolean player, CompoundTag w) { widgetIndex = wi; this.source = source; this.player = player; widget = w; }
    }

    public final BlockPos pos;
    public final TerminalBlockEntity be;        // server only
    public final Player player;
    public CompoundTag layout;
    public final List<Group> groups = new ArrayList<>();
    public final Map<String, Integer> tabSel = new HashMap<>();
    public final Map<String, String> texts = new HashMap<>();
    public boolean reopening;
    /** Server: this player has a layout of their own (setLayoutFor). */
    public boolean own;

    // item grids, server side: what this player's client has been sent (count << 1 | craftable), and what they see
    private final Map<String, Map<SKey, Long>> sent = new HashMap<>();
    public final Map<String, Map<Object, Object>> gridViews = new HashMap<>();

    // item grids, client side
    public static final class CEntry {
        public final SKey key; public final ItemStack stack; public long count; public boolean craft; public boolean gone;
        public String name, mod, tip; // lowercase caches for search
        CEntry(SKey k, ItemStack s) { key = k; stack = s; }
    }
    public static final class ClientGrid {
        public final Map<SKey, CEntry> map = new java.util.LinkedHashMap<>();
        public int version;
    }
    public final Map<String, ClientGrid> clientGrids = new HashMap<>();

    /** A 3x3 crafting grid widget: per player, like a crafting table. */
    public final class Craft {
        public final String id;
        public final net.minecraft.world.inventory.TransientCraftingContainer grid;
        public final net.minecraft.world.inventory.ResultContainer result = new net.minecraft.world.inventory.ResultContainer();
        final int gi;
        Craft(String id, int gi) { this.id = id; this.gi = gi; grid = new net.minecraft.world.inventory.TransientCraftingContainer(TerminalMenu.this, 3, 3); }
    }
    public final Map<String, Craft> crafts = new java.util.LinkedHashMap<>();

    public static TerminalMenu fromNetwork(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        CompoundTag layout = (CompoundTag) buf.readNbt();
        CompoundTag state = (CompoundTag) buf.readNbt();
        TerminalMenu m = new TerminalMenu(id, inv, pos, layout == null ? new CompoundTag() : layout, null);
        if (state != null) m.readState(state);
        return m;
    }

    public TerminalMenu(int id, Inventory inv, BlockPos pos, CompoundTag layout, TerminalBlockEntity be) {
        super(CcMenus.TERMINAL_MENU.get(), id);
        this.pos = pos;
        this.be = be;
        this.player = inv.player;
        this.layout = layout;
        buildSlots(inv);
    }

    public CompoundTag writeState() { return writeState(tabSel, texts); }

    public static CompoundTag writeState(Map<String, Integer> tabSel, Map<String, String> texts) {
        CompoundTag st = new CompoundTag(), t = new CompoundTag(), x = new CompoundTag();
        tabSel.forEach(t::putInt);
        texts.forEach(x::putString);
        st.put("tabs", t); st.put("texts", x);
        return st;
    }

    public void readState(CompoundTag st) {
        CompoundTag t = st.getCompound("tabs"), x = st.getCompound("texts");
        for (String k : t.getAllKeys()) tabSel.put(k, t.getInt(k));
        for (String k : x.getAllKeys()) texts.put(k, x.getString(k));
    }

    // ---------------------------------------------------------------- slots

    public static List<CompoundTag> slotWidgets(CompoundTag layout) {
        List<CompoundTag> out = new ArrayList<>();
        for (CompoundTag w : Layout.widgets(layout)) {
            String t = Layout.str(w, "type", "");
            if (t.equals("slots") || t.equals("crafting")) out.add(w);
        }
        return out;
    }

    /** Anything that changes the set or position of slots; if it changes, the menu is reopened. */
    public static String signature(CompoundTag layout) {
        StringBuilder sb = new StringBuilder();
        for (CompoundTag w : slotWidgets(layout)) {
            sb.append(Layout.str(w, "type", "")).append(':').append(Layout.str(w, "id", "")).append('|')
              .append(Layout.str(w, "source", "player")).append('|').append(Layout.i(w, "x", 0)).append('|').append(Layout.i(w, "y", 0))
              .append('|').append(Layout.i(w, "cols", -1)).append('|').append(Layout.i(w, "rows", -1))
              .append('|').append(Layout.i(w, "from", 1)).append('|').append(Layout.i(w, "count", -1)).append(';');
        }
        return sb.toString();
    }

    private void buildSlots(Inventory inv) {
        List<CompoundTag> ws = slotWidgets(layout);
        for (int wi = 0; wi < ws.size(); wi++) {
            CompoundTag w = ws.get(wi);
            int x = Layout.i(w, "x", 0) + 1, y = Layout.i(w, "y", 0) + 1;
            if ("crafting".equals(Layout.str(w, "type", ""))) {
                Group g = new Group(wi, "crafting", false, w);
                g.crafting = true;
                g.start = slots.size();
                int gi = groups.size();
                Craft cr = new Craft(Layout.str(w, "id", "craft" + wi), gi);
                crafts.put(cr.id, cr);
                for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) addSlot(new CSlot(gi, cr.grid, r * 3 + c, x + c * SLOT, y + r * SLOT));
                addSlot(new RSlot(gi, cr, x + 94, y + SLOT));
                g.end = slots.size();
                groups.add(g);
                continue;
            }
            String src = Layout.str(w, "source", "player");
            boolean isPlayer = src.equals("player") || src.equals("main") || src.equals("hotbar") || src.equals("armor") || src.equals("offhand");
            Group g = new Group(wi, src, isPlayer, w);
            g.start = slots.size();
            final int gi = groups.size();
            switch (src) {
                case "player" -> {
                    for (int r = 0; r < 3; r++) for (int c = 0; c < 9; c++) addSlot(new PSlot(gi, inv, 9 + r * 9 + c, x + c * SLOT, y + r * SLOT, null));
                    for (int c = 0; c < 9; c++) addSlot(new PSlot(gi, inv, c, x + c * SLOT, y + 3 * SLOT + 4, null));
                }
                case "main" -> {
                    for (int r = 0; r < 3; r++) for (int c = 0; c < 9; c++) addSlot(new PSlot(gi, inv, 9 + r * 9 + c, x + c * SLOT, y + r * SLOT, null));
                }
                case "hotbar" -> { for (int c = 0; c < 9; c++) addSlot(new PSlot(gi, inv, c, x + c * SLOT, y, null)); }
                case "armor" -> {
                    boolean horiz = Layout.i(w, "cols", 1) > 1;
                    EquipmentSlot[] eq = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };
                    for (int k = 0; k < 4; k++) addSlot(new PSlot(gi, inv, 39 - k, x + (horiz ? k * SLOT : 0), y + (horiz ? 0 : k * SLOT), eq[k]));
                }
                case "offhand" -> addSlot(new PSlot(gi, inv, 40, x, y, EquipmentSlot.OFFHAND));
                default -> {
                    int cols = Math.max(1, Layout.i(w, "cols", 9));
                    int rows = Math.max(1, Layout.i(w, "rows", 3));
                    int count = Layout.i(w, "count", cols * rows);
                    count = Math.max(0, Math.min(count, 256));
                    int from = Math.max(0, Layout.i(w, "from", 1) - 1);
                    IItemHandler base;
                    if (be == null) base = new ItemStackHandler(count);
                    else base = src.equals("buffer") ? be.buffer : be.resolveHandler(src);
                    RangeHandler h = be == null ? new RangeHandler(base, 0, count) : new RangeHandler(base, from, count);
                    for (int k = 0; k < count; k++) addSlot(new HSlot(gi, h, k, x + (k % cols) * SLOT, y + (k / cols) * SLOT));
                }
            }
            g.end = slots.size();
            groups.add(g);
        }
    }

    /** Point the groups at the widgets of a new layout with the same signature. */
    public void setLayout(CompoundTag l) {
        this.layout = l;
        List<CompoundTag> ws = slotWidgets(l);
        for (Group g : groups) if (g.widgetIndex < ws.size()) g.widget = ws.get(g.widgetIndex);
    }

    // ---------------------------------------------------------------- visibility

    public int selectedTab(String tabsId) {
        Integer v = tabSel.get(tabsId);
        if (v != null) return v;
        CompoundTag t = Layout.find(layout, tabsId);
        return t == null ? 1 : Layout.i(t, "selected", 1);
    }

    /** Hidden by visible=false or by "page" not matching the first tabs widget. */
    public boolean widgetShown(CompoundTag w) {
        if (!Layout.bool(w, "visible", true)) return false;
        if (w.contains("page")) {
            CompoundTag tabs = Layout.first(layout, "tabs");
            if (tabs != null) {
                String tid = Layout.str(tabs, "id", "tabs");
                if (Layout.i(w, "page", 1) != selectedTab(tid)) return false;
            }
        }
        return true;
    }

    public boolean groupActive(int gi) {
        return gi >= 0 && gi < groups.size() && widgetShown(groups.get(gi).widget);
    }

    private boolean groupShiftTarget(Group g) {
        return !g.crafting && groupActive(groups.indexOf(g)) && Layout.bool(g.widget, "shiftTarget", true) && !Layout.bool(g.widget, "readonly", false);
    }

    public class PSlot extends Slot {
        final int gi; final EquipmentSlot eq;
        PSlot(int gi, Container c, int idx, int x, int y, EquipmentSlot eq) { super(c, idx, x, y); this.gi = gi; this.eq = eq; }
        @Override public boolean isActive() { return groupActive(gi); }
        @Override public boolean mayPlace(ItemStack s) {
            if (!groupActive(gi) || Layout.bool(groups.get(gi).widget, "readonly", false)) return false;
            if (eq != null && eq != EquipmentSlot.OFFHAND) return s.canEquip(eq, player);
            return true;
        }
        @Override public boolean mayPickup(Player p) { return groupActive(gi) && !Layout.bool(groups.get(gi).widget, "readonly", false) && super.mayPickup(p); }
        @Override public int getMaxStackSize() { return eq != null && eq != EquipmentSlot.OFFHAND ? 1 : super.getMaxStackSize(); }
    }

    public class HSlot extends SlotItemHandler {
        final int gi;
        HSlot(int gi, IItemHandler h, int idx, int x, int y) { super(h, idx, x, y); this.gi = gi; }
        @Override public boolean isActive() { return groupActive(gi); }
        @Override public boolean mayPlace(ItemStack s) { return groupActive(gi) && !Layout.bool(groups.get(gi).widget, "readonly", false) && super.mayPlace(s); }
        @Override public boolean mayPickup(Player p) { return groupActive(gi) && !Layout.bool(groups.get(gi).widget, "readonly", false) && super.mayPickup(p); }
    }

    public class CSlot extends Slot {
        final int gi;
        CSlot(int gi, Container c, int idx, int x, int y) { super(c, idx, x, y); this.gi = gi; }
        @Override public boolean isActive() { return groupActive(gi); }
        @Override public boolean mayPlace(ItemStack s) { return groupActive(gi); }
        @Override public boolean mayPickup(Player p) { return groupActive(gi); }
    }

    public class RSlot extends net.minecraft.world.inventory.ResultSlot {
        final int gi; final Craft cr;
        RSlot(int gi, Craft cr, int x, int y) { super(player, cr.grid, cr.result, 0, x, y); this.gi = gi; this.cr = cr; }
        @Override public boolean isActive() { return groupActive(gi); }
        @Override public boolean mayPickup(Player p) { return groupActive(gi) && super.mayPickup(p); }
        @Override public void onTake(Player p, ItemStack st) {
            ItemStack[] before = new ItemStack[9];
            for (int i = 0; i < 9; i++) before[i] = cr.grid.getItem(i).copy();
            super.onTake(p, st);
            if (be != null && p instanceof ServerPlayer sp) refill(sp, cr, before);
        }
    }

    // ---------------------------------------------------------------- crafting

    @Override
    public void slotsChanged(Container c) {
        super.slotsChanged(c);
        if (be == null || !(player instanceof ServerPlayer sp)) return;
        for (Craft cr : crafts.values()) if (cr.grid == c) updateResult(sp, cr);
    }

    public boolean craftShown(Craft cr) { return groupActive(cr.gi); }

    private void updateResult(ServerPlayer sp, Craft cr) {
        var lvl = sp.serverLevel();
        var in = cr.grid.asCraftInput();
        ItemStack out = ItemStack.EMPTY;
        var h = lvl.getServer().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, in, lvl);
        if (h.isPresent() && cr.result.setRecipeUsed(lvl, sp, h.get())) {
            ItemStack r = h.get().value().assemble(in, lvl.registryAccess());
            if (r.isItemEnabled(lvl.enabledFeatures())) out = r;
        }
        cr.result.setItem(0, out);
    }

    /** Storage a crafting grid pulls from: its own "source", else the first item grid that has one. */
    private StorageSource craftSource(Craft cr) {
        if (be == null) return null;
        CompoundTag w = groups.get(cr.gi).widget;
        if (be.gridHasSource(w)) return be.gridSource(w);
        if (w.contains("source")) return null;
        for (CompoundTag g : Layout.widgets(layout))
            if ("itemgrid".equals(Layout.str(g, "type", "")) && be.gridHasSource(g)) return be.gridSource(g);
        return null;
    }

    /** After a craft, top emptied input slots back up from storage (like an RS crafting grid). */
    private void refill(ServerPlayer sp, Craft cr, ItemStack[] before) {
        if (!Layout.bool(groups.get(cr.gi).widget, "refill", true)) return;
        StorageSource src = craftSource(cr);
        if (src == null) return;
        boolean any = false;
        for (int i = 0; i < 9; i++) {
            if (before[i].isEmpty() || !cr.grid.getItem(i).isEmpty()) continue;
            SKey k = SKey.of(before[i]);
            if (src.extract(k, 1, sp) > 0) { cr.grid.setItem(i, k.stack(1)); any = true; }
        }
        if (any) be.markGridDirty(null);
    }

    private static boolean fits(Inventory inv, ItemStack st) {
        int room = 0;
        for (int i = 0; i < 36 && room < st.getCount(); i++) {
            ItemStack cur = inv.getItem(i);
            if (cur.isEmpty()) room += st.getMaxStackSize();
            else if (ItemStack.isSameItemSameComponents(cur, st)) room += Math.max(0, cur.getMaxStackSize() - cur.getCount());
        }
        return room >= st.getCount();
    }

    /** Shift-click on a result: craft as many as fit (up to a stack's worth of crafts). */
    private ItemStack craftAll(Player p, RSlot rs) {
        if (be == null) return ItemStack.EMPTY;
        Inventory inv = p.getInventory();
        for (int n = 0; n < 64; n++) {
            ItemStack out = rs.getItem();
            if (out.isEmpty() || !fits(inv, out)) break;
            ItemStack copy = out.copy();
            ItemStack taken = rs.remove(copy.getCount());
            rs.onTake(p, taken.copy());
            inv.add(taken);
            if (!taken.isEmpty()) p.drop(taken, false);
            if (!ItemStack.isSameItemSameComponents(rs.getItem(), copy)) break;
        }
        broadcastChanges();
        return ItemStack.EMPTY;
    }

    /** JEI "+": clear the grid, then fill it from the inventory first, then from storage. */
    public void handleCraftFill(ServerPlayer sp, String id, boolean max, List<List<ItemStack>> slotsIn) {
        Craft cr = crafts.get(id);
        if (cr == null || !groupActive(cr.gi) || slotsIn.size() > 9) return;
        StorageSource src = craftSource(cr);
        Inventory inv = sp.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack st = cr.grid.removeItemNoUpdate(i);
            if (st.isEmpty()) continue;
            if (src != null) st.shrink((int) Math.min(st.getCount(), src.insert(st, sp)));
            if (!st.isEmpty()) { inv.add(st); if (!st.isEmpty()) sp.drop(st, false); }
        }
        Snapshot snap = null;
        for (int i = 0; i < slotsIn.size(); i++) {
            List<ItemStack> alts = slotsIn.get(i);
            if (alts.isEmpty()) continue;
            ItemStack got = ItemStack.EMPTY;
            for (ItemStack alt : alts) {
                if (alt.isEmpty()) continue;
                int want = max ? alt.getMaxStackSize() : 1;
                for (int s = 0; s < 36; s++) {
                    ItemStack cur = inv.getItem(s);
                    if (cur.isEmpty() || !ItemStack.isSameItem(cur, alt)) continue;
                    if (!alt.getComponentsPatch().isEmpty() && !ItemStack.isSameItemSameComponents(cur, alt)) continue;
                    got = cur.split(Math.min(want, cur.getCount()));
                    break;
                }
                if (!got.isEmpty()) break;
            }
            if (got.isEmpty() && Layout.bool(groups.get(cr.gi).widget, "useBackpacks", true)) {
                for (ItemStack alt : alts) {
                    if (alt.isEmpty()) continue;
                    got = io.github.lakelandcleckner.ccmenus.grid.PlayerStores.take(sp, alt, max ? alt.getMaxStackSize() : 1);
                    if (!got.isEmpty()) break;
                }
            }
            if (got.isEmpty() && src != null) {
                if (snap == null) { snap = new Snapshot(); src.snapshot(snap, false); }
                outer:
                for (ItemStack alt : alts) {
                    if (alt.isEmpty()) continue;
                    SKey exact = SKey.of(alt);
                    SKey pick = snap.counts.getOrDefault(exact, 0L) > 0 ? exact : null;
                    if (pick == null && alt.getComponentsPatch().isEmpty())
                        for (Map.Entry<SKey, Long> e : snap.counts.entrySet())
                            if (e.getKey().item() == alt.getItem() && e.getValue() > 0) { pick = e.getKey(); break; }
                    if (pick == null) continue;
                    int want = max ? pick.stack(1).getMaxStackSize() : 1;
                    long n = src.extract(pick, Math.min(want, snap.counts.get(pick)), sp);
                    if (n > 0) { got = pick.stack(n); snap.counts.put(pick, snap.counts.get(pick) - n); break outer; }
                }
            }
            if (!got.isEmpty()) cr.grid.setItem(i, got);
        }
        be.markGridDirty(null);
        updateResult(sp, cr);
        broadcastChanges();
    }

    // ---------------------------------------------------------------- shift-click

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem() || !slot.mayPickup(p)) return ItemStack.EMPTY;
        if (slot instanceof RSlot rs) return craftAll(p, rs);
        Group from = null;
        for (Group g : groups) if (index >= g.start && index < g.end) from = g;
        if (from == null) return ItemStack.EMPTY;

        if (from.player && shiftGrid() != null) {
            if (be == null || !(p instanceof ServerPlayer sp)) return ItemStack.EMPTY; // the server decides
            CompoundTag gw = shiftGrid();
            {
                ItemStack st = slot.getItem();
                int moved = insertIntoGrid(sp, gw, st, st.getCount());
                if (moved > 0) {
                    slot.remove(moved);
                    slot.setChanged();
                    return ItemStack.EMPTY;
                }
            }
        }
        List<Group> targets = new ArrayList<>();
        if (from.player) {
            for (Group g : groups) if (!g.player && groupShiftTarget(g)) targets.add(g);
            if (targets.isEmpty()) {
                // vanilla behaviour: main <-> hotbar inside the "player" group
                boolean inHotbar = slot.getContainerSlot() < 9;
                for (Group g : groups) if (g.player && groupShiftTarget(g)) {
                    for (int s = g.start; s < g.end; s++) {
                        int cs = slots.get(s).getContainerSlot();
                        if (slots.get(s).container == p.getInventory() && (inHotbar ? (cs >= 9 && cs < 36) : cs < 9)) {
                            // collect contiguous run
                            int e = s;
                            while (e < g.end && slots.get(e).container == p.getInventory()
                                && (inHotbar ? (slots.get(e).getContainerSlot() >= 9 && slots.get(e).getContainerSlot() < 36) : slots.get(e).getContainerSlot() < 9)) e++;
                            return finishMove(p, slot, new int[][]{{s, e}});
                        }
                    }
                }
                return ItemStack.EMPTY;
            }
        } else {
            for (Group g : groups) if (g.player && !g.source.equals("armor") && !g.source.equals("offhand") && groupShiftTarget(g)) targets.add(g);
            if (targets.isEmpty()) {
                // no visible player slots: put it straight into the player's inventory
                ItemStack st = slot.getItem().copy();
                int before = st.getCount();
                p.getInventory().add(st);
                if (st.getCount() == before) return ItemStack.EMPTY;
                slot.remove(before - st.getCount());
                slot.setChanged();
                return ItemStack.EMPTY;
            }
        }
        int[][] ranges = new int[targets.size()][];
        for (int i = 0; i < targets.size(); i++) ranges[i] = new int[]{targets.get(i).start, targets.get(i).end};
        return finishMove(p, slot, ranges);
    }

    /** Like vanilla, but inserts into handler slots through the handler (safe for wrapped inventories). */
    @Override
    protected boolean moveItemStackTo(ItemStack stack, int start, int end, boolean reverse) {
        boolean moved = false;
        for (int pass = 0; pass < 2 && !stack.isEmpty(); pass++) {
            for (int k = 0; k < end - start && !stack.isEmpty(); k++) {
                int i = reverse ? end - 1 - k : start + k;
                Slot s = slots.get(i);
                if (!s.isActive() || !s.mayPlace(stack)) continue;
                ItemStack cur = s.getItem();
                if (pass == 0 ? (cur.isEmpty() || !ItemStack.isSameItemSameComponents(cur, stack)) : !cur.isEmpty()) continue;
                if (s instanceof HSlot hs) {
                    ItemStack rem = hs.getItemHandler().insertItem(hs.getContainerSlot(), stack.copy(), false);
                    int n = stack.getCount() - rem.getCount();
                    if (n > 0) { stack.shrink(n); s.setChanged(); moved = true; }
                } else {
                    int max = Math.min(s.getMaxStackSize(stack), stack.getMaxStackSize());
                    int room = max - cur.getCount();
                    if (room <= 0) continue;
                    int n = Math.min(room, stack.getCount());
                    if (cur.isEmpty()) s.setByPlayer(stack.split(n));
                    else { cur.grow(n); stack.shrink(n); s.setChanged(); }
                    moved = true;
                }
            }
        }
        return moved;
    }

    private ItemStack finishMove(Player p, Slot slot, int[][] ranges) {
        ItemStack stack = slot.getItem().copy();
        ItemStack orig = stack.copy();
        boolean moved = false;
        for (int[] r : ranges) {
            if (moveItemStackTo(stack, r[0], r[1], false)) moved = true;
            if (stack.isEmpty()) break;
        }
        if (!moved) return ItemStack.EMPTY;
        int taken = orig.getCount() - stack.getCount();
        if (taken <= 0) return ItemStack.EMPTY;
        slot.remove(taken);
        slot.setChanged();
        slot.onTake(p, orig.copyWithCount(taken));
        return ItemStack.EMPTY; // returning EMPTY stops vanilla from looping the shift-click
    }

    // ---------------------------------------------------------------- item grids

    private final java.util.Set<String> behind = new java.util.HashSet<>(); // hidden grids that missed an update

    /** Whether this player's copy of a grid should be sent now. The first copy goes out even if the grid is hidden. */
    boolean wantsGrid(CompoundTag w, String id, boolean due) {
        if (!sent.containsKey(id)) return true;
        if (!widgetShown(w)) { if (due) behind.add(id); return false; }
        return behind.remove(id) | due;
    }

    long sentCount(String id, SKey k) {
        Map<SKey, Long> m = sent.get(id);
        Long v = m == null ? null : m.get(k);
        return v == null ? 0 : v >> 1;
    }

    /** Send this player the difference between what they have and the snapshot. */
    void syncGrid(ServerPlayer sp, String id, Snapshot snap) {
        Map<SKey, Long> prev = sent.get(id);
        boolean reset = prev == null;
        if (prev == null) prev = Map.of();
        Map<SKey, Long> next = new HashMap<>(Math.max(16, snap.counts.size() * 2));
        List<GridDataPayload.Entry> out = new ArrayList<>();
        for (Map.Entry<SKey, Long> e : snap.counts.entrySet()) {
            long c = Math.max(0, e.getValue());
            boolean cr = snap.craft.contains(e.getKey());
            if (c == 0 && !cr) continue;
            long v = (c << 1) | (cr ? 1 : 0);
            next.put(e.getKey(), v);
            Long old = prev.get(e.getKey());
            if (old == null || old != v) out.add(new GridDataPayload.Entry(e.getKey().stack(1), c, cr));
        }
        for (SKey k : snap.craft) {
            if (next.containsKey(k)) continue;
            next.put(k, 1L);
            Long old = prev.get(k);
            if (old == null || old != 1L) out.add(new GridDataPayload.Entry(k.stack(1), 0, true));
        }
        for (SKey k : prev.keySet()) if (!next.containsKey(k)) out.add(new GridDataPayload.Entry(k.stack(1), -1, false));
        sent.put(id, next);
        if (out.isEmpty() && !reset) return;
        int chunk = 96;
        for (int i = 0; i < Math.max(1, out.size()); i += chunk) {
            List<GridDataPayload.Entry> part = new ArrayList<>(out.subList(Math.min(i, out.size()), Math.min(out.size(), i + chunk)));
            PacketDistributor.sendToPlayer(sp, new GridDataPayload(containerId, id, reset && i == 0, part));
        }
    }

    /** Client side: apply a grid update. */
    public void applyGridData(GridDataPayload p) {
        ClientGrid g = clientGrids.computeIfAbsent(p.gridId(), k -> new ClientGrid());
        if (p.reset()) { for (CEntry e : g.map.values()) e.gone = true; g.map.clear(); }
        for (GridDataPayload.Entry e : p.entries()) {
            if (e.stack().isEmpty()) continue;
            SKey k = SKey.of(e.stack());
            if (e.count() < 0) { CEntry old = g.map.remove(k); if (old != null) old.gone = true; continue; }
            CEntry ce = g.map.get(k);
            if (ce == null) { ce = new CEntry(k, e.stack().copyWithCount(1)); g.map.put(k, ce); }
            ce.count = e.count(); ce.craft = e.craft();
        }
        g.version++;
    }

    public void setGridView(GridViewPayload p) {
        CompoundTag w = Layout.find(layout, p.gridId());
        if (w == null || !"itemgrid".equals(Layout.str(w, "type", ""))) return;
        Map<Object, Object> v = new HashMap<>();
        v.put("scroll", p.scroll() + 1);
        v.put("rows", p.rows());
        v.put("total", p.total());
        Map<Object, Object> items = new HashMap<>();
        for (int i = 0; i < p.cells().size(); i++) {
            GridViewPayload.Cell c = p.cells().get(i);
            Map<Object, Object> it = new HashMap<>();
            it.put("name", c.id()); it.put("count", c.count()); it.put("displayName", c.label());
            if (c.craft()) it.put("craftable", true);
            items.put(i + 1, it);
        }
        v.put("items", items);
        v.put("n", p.cells().size());
        gridViews.put(p.gridId(), v);
    }

    /** The first visible, writable item grid that takes shift-clicked items. */
    private CompoundTag shiftGrid() {
        for (CompoundTag w : Layout.widgets(layout))
            if ("itemgrid".equals(Layout.str(w, "type", "")) && widgetShown(w) && !Layout.bool(w, "readonly", false) && Layout.bool(w, "shiftTarget", true)) return w;
        return null;
    }

    private net.minecraft.core.RegistryAccess regs() { return player.level().registryAccess(); }

    /** Put (part of) a stack into a grid's storage, or into the buffer for Lua. Returns how many were taken from the stack. */
    private int insertIntoGrid(ServerPlayer sp, CompoundTag w, ItemStack st, int n) {
        String id = Layout.str(w, "id", "");
        if (n <= 0 || st.isEmpty()) return 0;
        if (be.gridHasSource(w)) {
            StorageSource src = be.gridSource(w);
            if (src == null) return 0;
            long in = src.insert(st.copyWithCount(n), sp);
            be.markGridDirty(null);
            return (int) Math.max(0, Math.min(n, in));
        }
        // Lua grid: drop it in the buffer and tell Lua
        ItemStack part = st.copyWithCount(n);
        int firstSlot = -1;
        for (int pass = 0; pass < 2 && !part.isEmpty(); pass++)
            for (int i = 0; i < be.buffer.getSlots() && !part.isEmpty(); i++) {
                ItemStack cur = be.buffer.getStackInSlot(i);
                if (pass == 0 ? cur.isEmpty() || !ItemStack.isSameItemSameComponents(cur, part) : !cur.isEmpty()) continue;
                int before = part.getCount();
                part = be.buffer.insertItem(i, part, false);
                if (part.getCount() < before && firstSlot < 0) firstSlot = i;
            }
        int moved = n - part.getCount();
        if (moved > 0) be.queue("menu_insert", id, sp.getGameProfile().getName(), firstSlot + 1, moved, ItemsLua.describe(SKey.of(st), moved, regs()));
        return moved;
    }

    /** A click on a grid, already checked to come from this player's open menu. */
    public void handleGrid(ServerPlayer sp, String id, int action, int button, boolean shift, ItemStack stack) {
        if (be == null || id.length() > 64) return;
        CompoundTag w = Layout.find(layout, id);
        if (w == null || !"itemgrid".equals(Layout.str(w, "type", "")) || !widgetShown(w)) return;
        String who = sp.getGameProfile().getName();
        if (action == GridActionPayload.CRAFT) {
            if (stack.isEmpty()) return;
            SKey k = SKey.of(stack);
            be.queue("menu_craft", id, who, ItemsLua.describe(k, sentCount(id, k), regs()), button + 1, shift);
            return;
        }
        // pick = true (every click) or "middle": Lua is asked about the item instead of taking it
        if (action == GridActionPayload.TAKE && !stack.isEmpty() && (Layout.bool(w, "pick", false) || button == 2 && "middle".equals(Layout.str(w, "pick", "")))) {
            SKey k = SKey.of(stack);
            be.queue("menu_pick", id, who, ItemsLua.describe(k, sentCount(id, k), regs()), button == 1 ? "right" : button == 2 ? "middle" : "left", shift);
            return;
        }
        if (Layout.bool(w, "readonly", false)) return;
        if (action == GridActionPayload.INSERT) {
            ItemStack carried = getCarried();
            if (carried.isEmpty()) return;
            int n = button == 1 ? 1 : carried.getCount();
            int moved = insertIntoGrid(sp, w, carried, n);
            if (moved > 0) { carried.shrink(moved); setCarried(carried.isEmpty() ? ItemStack.EMPTY : carried); }
            return;
        }
        if (action != GridActionPayload.TAKE || stack.isEmpty()) return;
        SKey k = SKey.of(stack);
        if (!be.gridHasSource(w)) {
            String b = button == 1 ? "right" : button == 2 ? "middle" : "left";
            be.queue("menu_click", id, who, ItemsLua.describe(k, sentCount(id, k), regs()), b, shift);
            return;
        }
        if (!shift && !getCarried().isEmpty()) return;
        StorageSource src = be.gridSource(w);
        if (src == null) return;
        int max = Math.max(1, k.stack(1).getMaxStackSize());
        long stored = sentCount(id, k);
        long want = button == 1 ? Math.max(1, (Math.min(max, stored) + 1) / 2) : max;
        long got = src.extract(k, want, sp);
        be.markGridDirty(null);
        if (got <= 0) return;
        ItemStack st = k.stack(got);
        if (shift) {
            sp.getInventory().add(st);
            if (!st.isEmpty()) {
                long back = src.insert(st, sp);
                st.shrink((int) Math.min(st.getCount(), back));
                if (!st.isEmpty()) sp.drop(st, false);
            }
        } else setCarried(st);
    }

    /** Buffer slot -> this player's cursor (Lua: giveCursor). */
    public int giveCursor(int slot, int count) {
        ItemStack cur = getCarried();
        ItemStack in = be.buffer.getStackInSlot(slot);
        if (in.isEmpty()) return 0;
        if (!cur.isEmpty() && !ItemStack.isSameItemSameComponents(cur, in)) return 0;
        int room = cur.isEmpty() ? in.getMaxStackSize() : cur.getMaxStackSize() - cur.getCount();
        int n = Math.min(Math.min(count, room), in.getCount());
        if (n <= 0) return 0;
        ItemStack got = be.buffer.extractItem(slot, n, false);
        if (cur.isEmpty()) setCarried(got); else { cur.grow(got.getCount()); setCarried(cur); }
        broadcastChanges();
        return got.getCount();
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public boolean stillValid(Player p) {
        if (be != null) return !be.isRemoved() && p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
        return p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }

    @Override
    public void removed(Player p) {
        super.removed(p);
        if (be != null) for (Craft cr : crafts.values()) clearContainer(p, cr.grid);
        if (be != null && p instanceof ServerPlayer sp) be.menuClosed(sp, this);
    }

    /** A client action, already checked to belong to this player and menu. */
    public void handleAction(ServerPlayer sp, String kind, String id, int value, String text) {
        if (be == null || id.length() > 64 || text.length() > 1024) return;
        CompoundTag w = Layout.find(layout, id);
        if (w == null) return;
        switch (kind) {
            case "button" -> be.queue("menu_button", id, sp.getGameProfile().getName(), value, text.equals("shift"));
            case "tab" -> {
                int n = LuaNbt_size(w);
                if (value < 1 || value > n) return;
                tabSel.put(id, value);
                be.queue("menu_tab", id, sp.getGameProfile().getName(), value);
            }
            case "text" -> { texts.put(id, text); be.queue("menu_text", id, sp.getGameProfile().getName(), text); }
            case "submit" -> { texts.put(id, text); be.queue("menu_submit", id, sp.getGameProfile().getName(), text); }
            default -> {}
        }
    }

    private static int LuaNbt_size(CompoundTag tabs) { return Layout.list(tabs, "tabs").size(); }
}
