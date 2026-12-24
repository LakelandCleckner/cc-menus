package io.github.lakelandcleckner.ccmenus;

import dan200.computercraft.api.lua.IArguments;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IComputerAccess;
import dan200.computercraft.api.peripheral.IPeripheral;
import io.github.lakelandcleckner.ccmenus.grid.ItemsLua;
import io.github.lakelandcleckner.ccmenus.grid.MergedSource;
import io.github.lakelandcleckner.ccmenus.grid.SKey;
import io.github.lakelandcleckner.ccmenus.grid.Snapshot;
import io.github.lakelandcleckner.ccmenus.grid.Spot;
import io.github.lakelandcleckner.ccmenus.grid.StorageSource;
import io.github.lakelandcleckner.ccmenus.move.Moves;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/** Lua API of the Menu Terminal. All methods run on the server thread. */
public class TerminalPeripheral implements IPeripheral {
    private final TerminalBlockEntity be;

    TerminalPeripheral(TerminalBlockEntity be) { this.be = be; }

    @Override public String getType() { return "menu_terminal"; }
    @Override public Object getTarget() { return be.buffer; }
    @Override public boolean equals(IPeripheral o) { return o instanceof TerminalPeripheral t && t.be == be; }
    @Override public void attach(IComputerAccess c) { be.attach(c); }
    @Override public void detach(IComputerAccess c) { be.detach(c); }

    private static CompoundTag table(Object o) throws LuaException {
        Tag t = LuaNbt.toTag(o, 0);
        if (!(t instanceof CompoundTag c)) throw new LuaException("expected a table");
        return c;
    }

    // ------------------------------------------------------------------ layout

    @LuaFunction(mainThread = true)
    public final void setLayout(IArguments a) throws LuaException {
        CompoundTag l = table(a.getTable(0));
        if (Layout.widgets(l).size() > 1024) throw new LuaException("too many widgets (max 1024)");
        be.setLayout(l);
    }

    /** The layout, or what one player was given (nil if they don't have the menu open). */
    @LuaFunction(mainThread = true)
    public final Object getLayout(Optional<String> player) {
        if (player.isEmpty()) return LuaNbt.toLua(be.layout());
        TerminalMenu m = be.menuOf(player.get());
        return m == null ? null : LuaNbt.toLua(m.layout);
    }

    /**
     * setLayoutFor(player or {players}, layout): a layout only for these players, until they close the menu. setLayout keeps
     * changing what the others see, and what the next right-click opens. Returns how many of them have the menu open.
     */
    @LuaFunction(mainThread = true)
    public final int setLayoutFor(IArguments a) throws LuaException {
        List<String> names = new java.util.ArrayList<>();
        if (a.get(0) instanceof String s) names.add(s);
        else for (Object o : a.getTable(0).values()) if (o instanceof String s) names.add(s);
        CompoundTag l = table(a.getTable(1));
        if (Layout.widgets(l).size() > 1024) throw new LuaException("too many widgets (max 1024)");
        return be.setLayoutFor(names, l);
    }

    /**
     * update(id, props) changes fields of one widget; update{ id1 = props, id2 = props } changes several;
     * update(nil, props) changes top-level fields (title, width, ...). Returns false if an id was not found.
     * Layouts given with setLayoutFor that have the widget change along (top-level fields: only the common layout).
     */
    @LuaFunction(mainThread = true)
    public final boolean update(IArguments a) throws LuaException {
        Map<String, CompoundTag> many = new java.util.LinkedHashMap<>();
        CompoundTag top = null;
        if (a.get(0) instanceof String id) many.put(id, table(a.getTable(1)));
        else if (a.get(0) == null) top = table(a.getTable(1));
        else {
            CompoundTag t = table(a.getTable(0));
            for (String id : t.getAllKeys()) if (!id.equals(LuaNbt.ARR) && t.get(id) instanceof CompoundTag p) many.put(id, p);
        }
        boolean ok = true, common = top != null;
        CompoundTag l = be.layout().copy();
        if (top != null) for (String k : top.getAllKeys()) if (!k.equals(LuaNbt.ARR)) l.put(k, top.get(k).copy());
        for (var e : many.entrySet()) {
            boolean here = merge(l, e.getKey(), e.getValue());
            common |= here;
            ok &= here || be.find(e.getKey()) != null;
        }
        for (TerminalMenu m : new java.util.ArrayList<>(be.menus)) {
            if (!m.own) { for (var e : many.entrySet()) forced(m, l, e.getKey(), e.getValue()); continue; }
            CompoundTag o = m.layout.copy();
            boolean any = false;
            for (var e : many.entrySet()) if (merge(o, e.getKey(), e.getValue())) { any = true; forced(m, o, e.getKey(), e.getValue()); }
            if (any) { be.show(m, o); be.revision++; }
        }
        if (common) be.setLayout(l);
        return ok;
    }

    private static boolean isForced(CompoundTag w, CompoundTag props) {
        String type = Layout.str(w, "type", "");
        return (type.equals("textbox") && props.contains("text")) || (type.equals("tabs") && props.contains("selected"));
    }

    /** Setting "text" on a textbox or "selected" on tabs pushes the value to every open screen (via _rev). */
    private static boolean merge(CompoundTag layout, String id, CompoundTag props) {
        CompoundTag w = Layout.find(layout, id);
        if (w == null) return false;
        for (String k : props.getAllKeys()) if (!k.equals("id") && !k.equals("_rev")) w.put(k, props.get(k).copy());
        if (isForced(w, props)) w.putInt("_rev", Layout.i(w, "_rev", 0) + 1);
        return true;
    }

    private static void forced(TerminalMenu m, CompoundTag layout, String id, CompoundTag props) {
        CompoundTag w = Layout.find(layout, id);
        if (w == null || !isForced(w, props)) return;
        if (Layout.str(w, "type", "").equals("textbox")) m.texts.put(id, Layout.str(w, "text", ""));
        else m.tabSel.put(id, Layout.i(w, "selected", 1));
    }

    /** Remove a field from a widget (e.g. clear(id, "tooltip")). */
    @LuaFunction(mainThread = true)
    public final boolean clear(String id, String key) {
        CompoundTag l = be.layout().copy();
        CompoundTag w = Layout.find(l, id);
        if (w == null || key.equals("id")) return false;
        w.remove(key);
        be.setLayout(l);
        return true;
    }

    /**
     * What an itemgrid / crafting "source" of this name would be: "rs", "me" (AE2), "inventory" or nil.
     * Versions before 1.2.0 don't have this method and can't read an ME Bridge.
     * "a+b" (several names, used as one storage) gives "merged", or what is left if only one of them can be reached.
     */
    @LuaFunction(mainThread = true)
    public final String sourceType(String name) { return io.github.lakelandcleckner.ccmenus.grid.Sources.kind(be.source(name)); }

    @LuaFunction(mainThread = true)
    public final int getRevision() { return be.revision; }

    /**
     * Contents of a "slots" widget as a list of {name, count} (empty slots are holes, n = size).
     * Player sources need a player name (default: the first viewer). Returns nil if it can't be read.
     */
    @LuaFunction(mainThread = true)
    public final Object getSlots(String id, Optional<String> player) {
        CompoundTag w = be.find(id);
        if (w == null) return null;
        List<ItemStack> items = new java.util.ArrayList<>();
        if ("crafting".equals(Layout.str(w, "type", ""))) {
            String name = player.orElse(be.viewers().isEmpty() ? null : be.viewers().get(0));
            TerminalMenu m = name == null ? null : be.menuOf(name);
            TerminalMenu.Craft cr = m == null ? null : m.crafts.get(id);
            if (cr == null) return null;
            for (int i = 0; i < 9; i++) items.add(cr.grid.getItem(i));
            items.add(cr.result.getItem(0));
            Map<Object, Object> out = new HashMap<>();
            for (int i = 0; i < items.size(); i++) if (!items.get(i).isEmpty()) out.put(i + 1, basic(items.get(i)));
            out.put("n", items.size());
            return out;
        }
        if (!"slots".equals(Layout.str(w, "type", ""))) return null;
        String src = Layout.str(w, "source", "player");
        switch (src) {
            case "player", "main", "hotbar", "armor", "offhand" -> {
                String name = player.orElse(be.viewers().isEmpty() ? null : be.viewers().get(0));
                if (name == null || be.getLevel() == null || be.getLevel().getServer() == null) return null;
                ServerPlayer sp = be.getLevel().getServer().getPlayerList().getPlayerByName(name);
                if (sp == null) return null;
                var inv = sp.getInventory();
                int[] idx = switch (src) {
                    case "player" -> java.util.stream.IntStream.concat(java.util.stream.IntStream.range(9, 36), java.util.stream.IntStream.range(0, 9)).toArray();
                    case "main" -> java.util.stream.IntStream.range(9, 36).toArray();
                    case "hotbar" -> java.util.stream.IntStream.range(0, 9).toArray();
                    case "armor" -> new int[]{39, 38, 37, 36};
                    default -> new int[]{40};
                };
                for (int i : idx) items.add(inv.getItem(i));
            }
            default -> {
                IItemHandler h = be.resolveHandler(src);
                if (h == null) return null;
                int cols = Math.max(1, Layout.i(w, "cols", 9)), rows = Math.max(1, Layout.i(w, "rows", 3));
                int count = Math.max(0, Math.min(256, Layout.i(w, "count", cols * rows)));
                int from = Math.max(0, Layout.i(w, "from", 1) - 1);
                for (int k = 0; k < count; k++) items.add(from + k < h.getSlots() ? h.getStackInSlot(from + k) : ItemStack.EMPTY);
            }
        }
        Map<Object, Object> out = new HashMap<>();
        for (int i = 0; i < items.size(); i++) if (!items.get(i).isEmpty()) out.put(i + 1, basic(items.get(i)));
        out.put("n", items.size());
        return out;
    }

    // ------------------------------------------------------------------ item grids

    /**
     * Items for a grid that has no source: a list of {name=, count=, components=, isCraftable=} tables,
     * exactly what rsBridge.getItems() returns. Only changes are sent to open screens.
     */
    @LuaFunction(mainThread = true)
    public final int setItems(String id, Map<?, ?> items) throws LuaException {
        var ra = be.getLevel() == null ? null : be.getLevel().registryAccess();
        io.github.lakelandcleckner.ccmenus.grid.Snapshot snap = new io.github.lakelandcleckner.ccmenus.grid.Snapshot();
        int n = 0;
        for (Object o : items.values()) {
            if (!(o instanceof Map<?, ?> t)) continue;
            io.github.lakelandcleckner.ccmenus.grid.SKey k = io.github.lakelandcleckner.ccmenus.grid.ItemsLua.key(t, ra);
            if (k == null) continue;
            long c = 0;
            Object co = t.containsKey("count") ? t.get("count") : t.get("amount");
            if (co instanceof Number num) c = Math.max(0, num.longValue());
            snap.counts.merge(k, c, Long::sum);
            if (Boolean.TRUE.equals(t.get("isCraftable")) || Boolean.TRUE.equals(t.get("craftable"))) snap.craft.add(k);
            if (++n > 100000) throw new LuaException("too many items (max 100000)");
        }
        be.luaGrids.put(id, snap);
        be.markGridDirty(id);
        return n;
    }

    /** Only there since 1.4.1: setItems keeps all item data. Before, items with a list in their data came out plain. */
    @LuaFunction
    public final boolean keepsItemData() { return true; }

    @LuaFunction(mainThread = true)
    public final void clearItems(String id) { be.luaGrids.remove(id); be.markGridDirty(id); }

    /** A grid's full contents as Lua sees them: { {name=, count=, craftable=, nbtHash=, filter=}, ... }, sorted by count. */
    @LuaFunction(mainThread = true)
    public final Object listGrid(String id) throws LuaException {
        CompoundTag w = gridWidget(id);
        var snap = be.gridSnapshot(w, id);
        var ra = be.getLevel() == null ? null : be.getLevel().registryAccess();
        List<Map.Entry<io.github.lakelandcleckner.ccmenus.grid.SKey, Long>> es = new java.util.ArrayList<>(snap.counts.entrySet());
        for (var k : snap.craft) if (!snap.counts.containsKey(k)) es.add(Map.entry(k, 0L));
        es.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        Map<Integer, Object> out = new HashMap<>();
        int i = 1;
        for (var e : es) {
            Map<String, Object> m = io.github.lakelandcleckner.ccmenus.grid.ItemsLua.describe(e.getKey(), e.getValue(), ra);
            m.remove("components");
            if (snap.craft.contains(e.getKey())) m.put("craftable", true);
            out.put(i++, m);
        }
        return out;
    }

    private CompoundTag gridWidget(String id) throws LuaException {
        CompoundTag w = be.find(id);
        if (w == null || !"itemgrid".equals(Layout.str(w, "type", ""))) throw new LuaException("no itemgrid with id " + id);
        return w;
    }

    private StorageSource gridSource(String id) throws LuaException {
        var src = be.gridSource(gridWidget(id));
        if (src == null) throw new LuaException("grid " + id + " has no reachable source");
        return src;
    }

    private StorageSource src(String name) throws LuaException {
        var s = be.source(name);
        if (s == null) throw new LuaException("no storage named " + name);
        return s;
    }

    private net.minecraft.core.RegistryAccess regs() { return be.getLevel() == null ? null : be.getLevel().registryAccess(); }

    /** The stored item Lua means. A hash is looked up in the storage: components from Lua can come back slightly different. */
    private SKey stored(StorageSource src, Map<?, ?> item) throws LuaException {
        SKey k = ItemsLua.key(item, regs());
        if (k == null) throw new LuaException("unknown item");
        Object h = item.get("nbtHash") != null ? item.get("nbtHash") : item.get("nbt");
        if (h instanceof String hash && !hash.isEmpty()) {
            Snapshot snap = new Snapshot();
            src.snapshot(snap, false);
            for (SKey e : snap.counts.keySet())
                if (e.item() == k.item() && hash.equals(ItemsLua.describe(e, 0, regs()).get("nbtHash"))) return e;
        }
        return k;
    }

    /** What didn't go back where it came from: into the buffer, else onto the terminal. Never thrown away. */
    private void rescue(ItemStack st) {
        for (ItemStack rem = st.copy(); !rem.isEmpty();) {
            ItemStack part = rem.split(rem.getMaxStackSize());
            part = insert(be.buffer, -1, part, false);
            if (!part.isEmpty()) net.minecraft.world.level.block.Block.popResource(be.getLevel(), be.getBlockPos().above(), part);
        }
    }

    // ------------------------------------------------------------------ several storages as one (1.6.0)

    /**
     * Where things are: locate(source, item) lists every disk, cell, storage block and outside inventory that has the item,
     * locate(source) lists them all with how full they are. { {source=, system="rs"/"me", kind="disk"/"block"/"external",
     * x=, y=, z=, dimension=, block=, name=, slot=, disk=, diskName=, count=, used=, capacity=, unit=, types=, maxTypes=, full=, shared=}, ... }
     * plus total = and by = { [bridge name] = count } for an item. Reads the storage when called, so don't poll it.
     */
    @LuaFunction(mainThread = true)
    public final Object locate(String source, Optional<Map<?, ?>> item) throws LuaException {
        StorageSource s = src(source);
        SKey k = item.isPresent() ? stored(s, item.get()) : null;
        List<Spot> l = new java.util.ArrayList<>();
        s.locate(k, l);
        Map<Object, Object> out = new HashMap<>();
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).source == null) l.get(i).source = source;
            out.put(i + 1, l.get(i).toLua());
        }
        if (k != null) {
            Map<String, Object> by = new HashMap<>();
            if (s instanceof MergedSource m) for (var p : m.parts) by.put(p.name(), p.source().stored(k));
            else by.put(source, s.stored(k));
            out.put("by", by);
            out.put("total", s.stored(k));
        }
        return out;
    }

    /** Items a joined source would count twice, because both systems reach the same chest: { {name=, nbtHash=, count=}, ... }. */
    @LuaFunction(mainThread = true)
    public final Object sharedItems(String source) throws LuaException {
        Map<Object, Object> out = new HashMap<>();
        if (src(source) instanceof MergedSource m) {
            int i = 1;
            for (var e : m.doubles().entrySet()) {
                Map<String, Object> t = ItemsLua.describe(e.getKey(), e.getValue(), regs());
                t.remove("components"); t.remove("filter");
                out.put(i++, t);
            }
        }
        return out;
    }

    /** For each item of a list, the name of the storage of a joined source that it belongs in (most of it stored there, else the first). */
    @LuaFunction(mainThread = true)
    public final Object homeOf(String source, Map<?, ?> items) throws LuaException {
        Map<Object, Object> out = new HashMap<>();
        StorageSource s = src(source);
        if (!(s instanceof MergedSource m)) { for (Object i : items.keySet()) out.put(i, source); return out; }
        Snapshot snap = new Snapshot();
        m.snapshot(snap, false);
        Map<net.minecraft.world.item.Item, List<SKey>> by = new HashMap<>();
        for (SKey k : snap.counts.keySet()) by.computeIfAbsent(k.item(), x -> new java.util.ArrayList<>()).add(k);
        for (Map.Entry<?, ?> e : items.entrySet()) {
            String home = m.parts.get(0).name();
            SKey k = e.getValue() instanceof Map<?, ?> t ? ItemsLua.key(Map.of("name", String.valueOf(t.get("name"))), regs()) : null;
            if (k != null) {
                Map<?, ?> t = (Map<?, ?>) e.getValue();
                Object h = t.get("nbtHash") != null ? t.get("nbtHash") : t.get("nbt");
                for (SKey c : by.getOrDefault(k.item(), List.of())) {
                    boolean same = h instanceof String hs && !hs.isEmpty() ? hs.equals(ItemsLua.describe(c, 0, regs()).get("nbtHash")) : c.patch().isEmpty();
                    if (same) { home = m.byAmount(c).get(0).name(); break; }
                }
            }
            out.put(e.getKey(), home);
        }
        return out;
    }

    /** Move a stored item from one storage into another. Returns the amount; what doesn't fit goes back. */
    @LuaFunction(mainThread = true)
    public final long transfer(String from, String to, Map<?, ?> item, long count) throws LuaException {
        StorageSource a = src(from), b = src(to);
        SKey k = stored(a, item);
        long left = Math.min(count, 1000000), moved = 0;
        int max = Math.max(1, k.stack(1).getMaxStackSize());
        try {
            while (left > 0) {
                long got = a.extract(k, Math.min(left, max), null);
                if (got <= 0) break;
                ItemStack st = k.stack(got);
                long in = Math.min(got, Math.max(0, b.insert(st, null)));
                moved += in; left -= in;
                if (in < got) {
                    st.shrink((int) in);
                    st.shrink((int) Math.min(st.getCount(), Math.max(0, a.insert(st, null))));
                    if (!st.isEmpty()) rescue(st);
                    break;
                }
            }
        } finally { be.markGridDirty(null); }
        return moved;
    }

    private static Map<String, Object> result(long moved, long left) {
        Map<String, Object> m = new HashMap<>();
        m.put("moved", moved); m.put("left", left);
        return m;
    }

    /**
     * Put a viewer's inventory (not the hotbar, armor or offhand) into a storage. skip = parts of item ids to leave alone, e.g. { "backpack" }.
     * Returns { moved = items, left = stacks that did not fit }.
     */
    @LuaFunction(mainThread = true)
    public final Object storeInventory(String source, String player, Optional<Map<?, ?>> skip) throws LuaException {
        StorageSource s = src(source);
        TerminalMenu m = be.menuOf(player);
        if (m == null || !(m.player instanceof ServerPlayer sp)) throw new LuaException("player does not have the menu open");
        long moved = 0, left = 0;
        var inv = sp.getInventory();
        slots:
        for (int i = 9; i < 36; i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            String id = BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
            if (skip.isPresent()) for (Object o : skip.get().values()) if (o instanceof String x && id.contains(x)) continue slots;
            int in = (int) Math.min(st.getCount(), Math.max(0, s.insert(st.copy(), sp)));
            if (in > 0) { st.shrink(in); inv.setItem(i, st.isEmpty() ? ItemStack.EMPTY : st); moved += in; }
            if (!st.isEmpty()) left++;
        }
        inv.setChanged();
        be.markGridDirty(null);
        return result(moved, left);
    }

    /** Empty another inventory (by peripheral name) into a storage. Returns { moved = items, left = slots that still have something }. */
    @LuaFunction(mainThread = true)
    public final Object storeFrom(String name, String source) throws LuaException {
        StorageSource s = src(source);
        IItemHandler h = other(name);
        long moved = 0, left = 0;
        for (int i = 0; i < h.getSlots(); i++) {
            for (int n = 0; n < 4096; n++) {
                int had = h.getStackInSlot(i).getCount();
                ItemStack st = h.extractItem(i, 64, false);
                if (st.isEmpty()) break;
                int in = (int) Math.min(st.getCount(), Math.max(0, s.insert(st.copy(), null)));
                moved += in;
                st = st.copy();
                st.shrink(in);
                if (!st.isEmpty()) {
                    st = insert(h, i, st, false);
                    if (!st.isEmpty()) st = insert(h, -1, st, false);
                    if (!st.isEmpty()) rescue(st);
                    break;
                }
                if (h.getStackInSlot(i).getCount() >= had) { moved -= in; break; }   // the chest is part of that storage: it came right back
            }
            if (!h.getStackInSlot(i).isEmpty()) left++;
        }
        be.markGridDirty(null);
        return result(moved, left);
    }

    /** Move items from a grid's source into the buffer: gridExtract(id, {name=, nbtHash=}, count [, toSlot]). Returns the amount. */
    @LuaFunction(mainThread = true)
    public final long gridExtract(String id, Map<?, ?> item, Optional<Integer> count, Optional<Integer> toSlot) throws LuaException {
        return extract(gridSource(id), item, count, toSlot);
    }

    /** The same with a source instead of a grid: extractFrom("rs_bridge_0+me_bridge_0", {name=, nbtHash=}, count [, toSlot]). */
    @LuaFunction(mainThread = true)
    public final long extractFrom(String source, Map<?, ?> item, Optional<Integer> count, Optional<Integer> toSlot) throws LuaException {
        return extract(src(source), item, count, toSlot);
    }

    private long extract(StorageSource src, Map<?, ?> item, Optional<Integer> count, Optional<Integer> toSlot) throws LuaException {
        SKey k = stored(src, item);
        int ts = toSlot.isPresent() ? checkSlot(toSlot.get()) : -1;
        int want = Math.max(0, Math.min(count.orElse(k.stack(1).getMaxStackSize()), 27 * 64));
        // only take what fits in the buffer
        ItemStack probe = k.stack(want);
        ItemStack rem = insert(be.buffer, ts, probe, true);
        int fits = want - rem.getCount();
        if (fits <= 0) return 0;
        long got = src.extract(k, fits, null);
        if (got <= 0) return 0;
        ItemStack back = insert(be.buffer, ts, k.stack(got), false);
        int kept = back.getCount();
        if (kept > 0) {
            back = back.copyWithCount(kept - (int) Math.min(kept, Math.max(0, src.insert(back, null))));
            if (!back.isEmpty()) rescue(back);
        }
        be.markGridDirty(null);
        return got - kept;
    }

    /** Move items from a buffer slot into a grid's source. Returns the amount. */
    @LuaFunction(mainThread = true)
    public final long gridInsert(String id, int slot, Optional<Integer> count) throws LuaException {
        return insertSlot(gridSource(id), slot, count);
    }

    /** The same with a source instead of a grid. */
    @LuaFunction(mainThread = true)
    public final long insertInto(String source, int slot, Optional<Integer> count) throws LuaException { return insertSlot(src(source), slot, count); }

    private long insertSlot(StorageSource src, int slot, Optional<Integer> count) throws LuaException {
        int s = checkSlot(slot);
        ItemStack st = be.buffer.extractItem(s, count.orElse(64), true);
        if (st.isEmpty()) return 0;
        long in = src.insert(st, null);
        if (in > 0) be.buffer.extractItem(s, (int) in, false);
        be.markGridDirty(null);
        return in;
    }

    /** Re-read a grid's source now (or every grid with no id), e.g. right after Lua moved items. */
    @LuaFunction(mainThread = true)
    public final void refresh(Optional<String> id) { be.markGridDirty(id.orElse(null)); }

    /**
     * What a player currently sees in a grid: {scroll=, rows=, total=, n=, items={ {name=, count=, displayName=, craftable=}, ... }}.
     * Default player: the first viewer. nil until their screen has reported it.
     */
    @LuaFunction(mainThread = true)
    public final Object getGridView(String id, Optional<String> player) {
        String name = player.orElse(be.viewers().isEmpty() ? null : be.viewers().get(0));
        if (name == null) return null;
        TerminalMenu m = be.menuOf(name);
        return m == null ? null : m.gridViews.get(id);
    }

    /** Buffer slot -> the item on a player's mouse cursor (they must have the menu open). Returns the amount moved. */
    @LuaFunction(mainThread = true)
    public final int giveCursor(String player, int slot, Optional<Integer> count) throws LuaException {
        int s = checkSlot(slot);
        TerminalMenu m = be.menuOf(player);
        if (m == null) throw new LuaException("player does not have the menu open");
        return m.giveCursor(s, count.orElse(64));
    }

    // ------------------------------------------------------------------ viewers

    @LuaFunction(mainThread = true)
    public final List<String> getViewers() { return be.viewers(); }

    @LuaFunction(mainThread = true)
    public final void close(Optional<String> player) {
        if (player.isPresent()) be.close(player.get()); else be.closeAll();
    }

    /** Opens the menu for a player standing within 8 blocks. */
    @LuaFunction(mainThread = true)
    public final boolean open(String player) {
        if (be.getLevel() == null || be.getLevel().getServer() == null) return false;
        ServerPlayer sp = be.getLevel().getServer().getPlayerList().getPlayerByName(player);
        if (sp == null || sp.level() != be.getLevel()) return false;
        if (sp.distanceToSqr(be.getBlockPos().getCenter()) > 64) return false;
        be.openFor(sp);
        return true;
    }

    /** Selected tab (1-based) of a tabs widget for a player who has the menu open, else nil. */
    @LuaFunction(mainThread = true)
    public final Object getTab(String player, Optional<String> tabsId) {
        TerminalMenu m = be.menuOf(player);
        if (m == null) return null;
        String id = tabsId.orElse(null);
        if (id == null) {
            CompoundTag t = Layout.first(m.layout, "tabs");
            if (t == null) return null;
            id = Layout.str(t, "id", "tabs");
        }
        return m.selectedTab(id);
    }

    @LuaFunction(mainThread = true)
    public final Object getText(String player, String id) {
        TerminalMenu m = be.menuOf(player);
        if (m == null) return null;
        String s = m.texts.get(id);
        if (s != null) return s;
        CompoundTag w = Layout.find(m.layout, id);
        return w == null ? null : Layout.str(w, "text", "");
    }

    // ------------------------------------------------------------------ buffer inventory

    @LuaFunction(mainThread = true)
    public final int size() { return be.buffer.getSlots(); }

    @LuaFunction(mainThread = true)
    public final Map<Integer, Map<String, Object>> list() {
        Map<Integer, Map<String, Object>> out = new HashMap<>();
        for (int i = 0; i < be.buffer.getSlots(); i++) {
            ItemStack s = be.buffer.getStackInSlot(i);
            if (!s.isEmpty()) out.put(i + 1, basic(s));
        }
        return out;
    }

    @LuaFunction(mainThread = true)
    public final Object getItemDetail(int slot) throws LuaException {
        ItemStack s = be.buffer.getStackInSlot(checkSlot(slot));
        if (s.isEmpty()) return null;
        Map<String, Object> m = basic(s);
        m.put("displayName", s.getHoverName().getString());
        m.put("maxCount", s.getMaxStackSize());
        return m;
    }

    private static Map<String, Object> basic(ItemStack s) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
        m.put("count", s.getCount());
        return m;
    }

    private int checkSlot(int slot) throws LuaException {
        if (slot < 1 || slot > be.buffer.getSlots()) throw new LuaException("slot out of range (1-" + be.buffer.getSlots() + ")");
        return slot - 1;
    }

    private IItemHandler other(String name) throws LuaException {
        IItemHandler h = be.resolveHandler(name);
        if (h == null) throw new LuaException("no inventory named " + name);
        return h;
    }

    /** What is in another inventory: { [slot] = {name=, count=} }. Also works on Mekanism machines, which are no CC inventory. */
    @LuaFunction(mainThread = true)
    public final Map<Integer, Map<String, Object>> listItems(String name) throws LuaException {
        IItemHandler h = other(name);
        Map<Integer, Map<String, Object>> out = new HashMap<>();
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack s = h.getStackInSlot(i);
            if (!s.isEmpty()) out.put(i + 1, basic(s));
        }
        return out;
    }

    private Moves.End end(String name) throws LuaException {
        if (name.equals("buffer")) return new Moves.End(name, null, be.buffer);
        IPeripheral p = be.resolvePeripheral(name);
        if (p == null) throw new LuaException("nothing named " + name + " on the cable");
        return new Moves.End(name, p, null);
    }

    /**
     * Move items / fluids / chemicals straight from one block to another by peripheral name: storage bridges, Mekanism machines
     * and multiblocks, chests, tanks. opts = {name=, count= or amount=, hand=true to empty inputs too}. Returns the amount moved.
     */
    @LuaFunction(mainThread = true)
    public final long moveItems(String from, String to, Optional<Map<?, ?>> opts) throws LuaException {
        return Moves.item(end(from), end(to), opts.orElse(Map.of()));
    }

    @LuaFunction(mainThread = true)
    public final long moveFluid(String from, String to, Optional<Map<?, ?>> opts) throws LuaException {
        return Moves.fluid(end(from), end(to), opts.orElse(Map.of()));
    }

    @LuaFunction(mainThread = true)
    public final long moveChemical(String from, String to, Optional<Map<?, ?>> opts) throws LuaException {
        return Moves.chemical(end(from), end(to), opts.orElse(Map.of()));
    }

    /** Every fluid and chemical tank in a block: { {kind=, tank=, name=, amount=, capacity=}, ... }. */
    @LuaFunction(mainThread = true)
    public final java.util.List<Map<String, Object>> listTanks(String name) throws LuaException { return Moves.tanks(end(name)); }

    /** Move items from a buffer slot into another inventory (by peripheral name). Returns the amount moved. */
    @LuaFunction(mainThread = true)
    public final int pushItems(String to, int fromSlot, Optional<Integer> limit, Optional<Integer> toSlot) throws LuaException {
        return move(be.buffer, checkSlot(fromSlot), other(to), toSlot.map(v -> v - 1).orElse(-1), limit.orElse(Integer.MAX_VALUE));
    }

    /** Move items from another inventory into the buffer. Returns the amount moved. */
    @LuaFunction(mainThread = true)
    public final int pullItems(String from, int fromSlot, Optional<Integer> limit, Optional<Integer> toSlot) throws LuaException {
        IItemHandler src = other(from);
        if (fromSlot < 1 || fromSlot > src.getSlots()) throw new LuaException("slot out of range");
        int ts = -1;
        if (toSlot.isPresent()) ts = checkSlot(toSlot.get());
        return move(src, fromSlot - 1, be.buffer, ts, limit.orElse(Integer.MAX_VALUE));
    }

    static int move(IItemHandler src, int slot, IItemHandler dst, int dstSlot, int limit) {
        if (limit <= 0) return 0;
        ItemStack sim = src.extractItem(slot, limit, true);
        if (sim.isEmpty()) return 0;
        ItemStack rem = insert(dst, dstSlot, sim, true);
        int n = sim.getCount() - rem.getCount();
        if (n <= 0) return 0;
        ItemStack real = src.extractItem(slot, n, false);
        ItemStack back = insert(dst, dstSlot, real, false);
        if (!back.isEmpty()) src.insertItem(slot, back, false);
        return real.getCount() - back.getCount();
    }

    private static ItemStack insert(IItemHandler dst, int slot, ItemStack st, boolean sim) {
        if (slot >= 0) return slot < dst.getSlots() ? dst.insertItem(slot, st, sim) : st;
        for (int i = 0; i < dst.getSlots() && !st.isEmpty(); i++) if (!dst.getStackInSlot(i).isEmpty()) st = dst.insertItem(i, st, sim);
        for (int i = 0; i < dst.getSlots() && !st.isEmpty(); i++) if (dst.getStackInSlot(i).isEmpty()) st = dst.insertItem(i, st, sim);
        return st;
    }

    /** Give items from a buffer slot to an online player's inventory (they must be within 8 blocks). */
    @LuaFunction(mainThread = true)
    public final int givePlayer(String player, int slot, Optional<Integer> count) throws LuaException {
        int s = checkSlot(slot);
        if (be.getLevel() == null || be.getLevel().getServer() == null) return 0;
        ServerPlayer sp = be.getLevel().getServer().getPlayerList().getPlayerByName(player);
        if (sp == null || sp.level() != be.getLevel() || sp.distanceToSqr(be.getBlockPos().getCenter()) > 64) throw new LuaException("player not near the terminal");
        ItemStack st = be.buffer.extractItem(s, count.orElse(64), false);
        if (st.isEmpty()) return 0;
        int before = st.getCount();
        sp.getInventory().add(st);
        if (!st.isEmpty()) be.buffer.insertItem(s, st, false);
        return before - st.getCount();
    }
}
