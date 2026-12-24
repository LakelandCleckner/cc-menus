package io.github.lakelandcleckner.ccmenus;

import dan200.computercraft.api.peripheral.AttachedComputerSet;
import dan200.computercraft.api.peripheral.IComputerAccess;
import dan200.computercraft.api.peripheral.IPeripheral;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.network.PacketDistributor;
import io.github.lakelandcleckner.ccmenus.grid.MergedSource;
import io.github.lakelandcleckner.ccmenus.grid.SKey;
import io.github.lakelandcleckner.ccmenus.grid.Snapshot;
import io.github.lakelandcleckner.ccmenus.grid.Sources;
import io.github.lakelandcleckner.ccmenus.grid.StorageSource;
import java.util.HashMap;
import java.util.Map;

public class TerminalBlockEntity extends BlockEntity {
    public static final int BUFFER_SIZE = 27;

    public final ItemStackHandler buffer = new ItemStackHandler(BUFFER_SIZE) {
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    private CompoundTag layout = defaultLayout();
    final AttachedComputerSet computers = new AttachedComputerSet();
    private TerminalPeripheral peripheral;
    final List<TerminalMenu> menus = new ArrayList<>();
    private final Set<UUID> reopening = new HashSet<>();

    public TerminalBlockEntity(BlockPos pos, BlockState state) { super(CcMenus.TERMINAL_BE.get(), pos, state); }

    public IPeripheral peripheral() {
        if (peripheral == null) peripheral = new TerminalPeripheral(this);
        return peripheral;
    }

    public static CompoundTag defaultLayout() {
        CompoundTag l = new CompoundTag();
        l.putString("title", "Menu Terminal");
        l.putDouble("width", 176);
        l.putDouble("height", 166);
        net.minecraft.nbt.ListTag arr = new net.minecraft.nbt.ListTag();
        CompoundTag lab = new CompoundTag();
        lab.putString("type", "label");
        lab.putString("text", "No program has set a layout yet.\nUse setLayout{...} from a computer.");
        lab.putDouble("x", 8); lab.putDouble("y", 20); lab.putDouble("w", 160);
        CompoundTag inv = new CompoundTag();
        inv.putString("type", "slots"); inv.putString("source", "player");
        inv.putDouble("x", 7); inv.putDouble("y", 83);
        for (CompoundTag w : new CompoundTag[]{lab, inv}) { CompoundTag wrap = new CompoundTag(); wrap.put("v", w); arr.add(wrap); }
        l.put(LuaNbt.ARR, arr);
        return l;
    }

    public CompoundTag layout() { return layout; }

    /** Goes up by one on every layout change (for display mirrors that poll cheaply). */
    int revision;

    // ---------------------------------------------------------------- computers & events

    void attach(IComputerAccess c) { computers.add(c); }
    void detach(IComputerAccess c) { computers.remove(c); }

    /** Queue an event on every attached computer: (event, peripheralName, args...). */
    public void queue(String event, Object... args) {
        computers.forEach(c -> {
            Object[] a = new Object[args.length + 1];
            a[0] = c.getAttachmentName();
            System.arraycopy(args, 0, a, 1, args.length);
            c.queueEvent(event, a);
        });
    }

    /** A peripheral reachable by name from an attached computer. */
    public IPeripheral resolvePeripheral(String name) {
        if (name == null) return null;
        AtomicReference<IPeripheral> out = new AtomicReference<>();
        computers.forEach(c -> { if (out.get() == null) out.set(c.getAvailablePeripheral(name)); });
        return out.get();
    }

    /** An inventory reachable by peripheral name from an attached computer (or "buffer"). */
    public IItemHandler resolveHandler(String name) {
        if (name == null) return null;
        if (name.equals("buffer")) return buffer;
        AtomicReference<IItemHandler> out = new AtomicReference<>();
        computers.forEach(c -> {
            if (out.get() != null) return;
            IPeripheral p = c.getAvailablePeripheral(name);
            if (p != null) out.set(extractHandler(p.getTarget()));
        });
        return out.get();
    }

    private IItemHandler extractHandler(Object t) {
        if (t instanceof IItemHandler h) return h;
        if (t instanceof Container c) return new InvWrapper(c);
        if (t instanceof BlockEntity b && b.getLevel() != null) {
            IItemHandler mek = io.github.lakelandcleckner.ccmenus.move.Moves.machineSlots(b);
            if (mek != null) return mek;
            return b.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, b.getBlockPos(), null);
        }
        return null;
    }

    // ---------------------------------------------------------------- menus

    public Component title() { return Component.literal(Layout.str(layout, "title", "Menu Terminal")); }

    public void openFor(ServerPlayer sp) { openFor(sp, null); }

    private void openFor(ServerPlayer sp, TerminalMenu prev) { openFor(sp, prev, layout); }

    private void openFor(ServerPlayer sp, TerminalMenu prev, final CompoundTag l) {
        sp.openMenu(new SimpleMenuProvider((id, inv, p) -> {
            TerminalMenu m = new TerminalMenu(id, inv, worldPosition, l, this);
            if (prev != null) { m.tabSel.putAll(prev.tabSel); m.texts.putAll(prev.texts); m.own = prev.own; }
            menus.add(m);
            if (!reopening.remove(sp.getUUID())) queue("menu_open", sp.getGameProfile().getName());
            return m;
        }, title()), buf -> {
            buf.writeBlockPos(worldPosition);
            buf.writeNbt(l);
            buf.writeNbt(prev != null ? prev.writeState() : TerminalMenu.writeState(new java.util.HashMap<>(), new java.util.HashMap<>()));
        });
    }

    void menuClosed(ServerPlayer sp, TerminalMenu m) {
        menus.remove(m);
        if (!m.reopening) queue("menu_close", sp.getGameProfile().getName());
    }

    public void closeAll() {
        for (TerminalMenu m : new ArrayList<>(menus)) if (m.player instanceof ServerPlayer sp && sp.containerMenu == m) sp.closeContainer();
    }

    public void close(String playerName) {
        for (TerminalMenu m : new ArrayList<>(menus))
            if (m.player instanceof ServerPlayer sp && sp.containerMenu == m && sp.getGameProfile().getName().equalsIgnoreCase(playerName)) sp.closeContainer();
    }

    public List<String> viewers() {
        List<String> out = new ArrayList<>();
        for (TerminalMenu m : menus) out.add(m.player.getGameProfile().getName());
        return out;
    }

    public TerminalMenu menuOf(String playerName) {
        for (TerminalMenu m : menus) if (m.player.getGameProfile().getName().equalsIgnoreCase(playerName)) return m;
        return null;
    }

    /** The layout everyone gets, except players who were given their own with setLayoutFor (until they close the menu). */
    public void setLayout(CompoundTag l) {
        layout = l;
        revision++;
        setChanged();
        for (TerminalMenu m : new ArrayList<>(menus)) if (!m.own) show(m, l);
    }

    /** A layout for some of the players who have the menu open. Returns how many of them do. */
    public int setLayoutFor(java.util.Collection<String> names, CompoundTag l) {
        int n = 0;
        for (TerminalMenu m : new ArrayList<>(menus)) {
            if (names.stream().noneMatch(s -> s.equalsIgnoreCase(m.player.getGameProfile().getName()))) continue;
            m.own = true;
            show(m, l);
            n++;
        }
        if (n > 0) revision++;
        return n;
    }

    /** Puts a layout on one open screen. Other slots than before: the menu is reopened, the mouse stays where it is. */
    void show(TerminalMenu m, CompoundTag l) {
        if (!(m.player instanceof ServerPlayer sp) || sp.containerMenu != m) return;
        if (!TerminalMenu.signature(m.layout).equals(TerminalMenu.signature(l))) {
            m.reopening = true;
            reopening.add(sp.getUUID());
            sp.doCloseContainer(); // no close packet: the client swaps screens without recentring the mouse
            openFor(sp, m, l);
        } else {
            m.setLayout(l);
            PacketDistributor.sendToPlayer(sp, new LayoutPayload(m.containerId, l));
        }
    }

    /** A widget by id: in the common layout, else in what a player was given. */
    public CompoundTag find(String id) {
        CompoundTag w = Layout.find(layout, id);
        if (w != null) return w;
        for (TerminalMenu m : menus) if (m.own && (w = Layout.find(m.layout, id)) != null) return w;
        return null;
    }

    // ---------------------------------------------------------------- item grids

    /** Items Lua gave a grid with setItems (grids without a source). */
    final Map<String, Snapshot> luaGrids = new HashMap<>();
    private final java.util.Set<String> dirtyGrids = new java.util.HashSet<>();
    private boolean allDirty;
    private int tickCount;

    public void markGridDirty(String id) { if (id == null) allDirty = true; else dirtyGrids.add(id); }

    /** The storage a grid reads from and moves items in, or null if Lua feeds it (setItems). */
    public StorageSource gridSource(CompoundTag w) { return source(Layout.str(w, "source", null)); }

    private final Map<String, MergedSource.Shared> joined = new HashMap<>();

    /** The storage behind a peripheral name (or "buffer"), or null. Names joined with + are used as one; those not reachable are left out. */
    public StorageSource source(String src) {
        if (src == null || src.isEmpty()) return null;
        if (src.indexOf('+') >= 0) {
            List<MergedSource.Part> parts = new ArrayList<>();
            java.util.Set<String> seen = new HashSet<>();
            for (String n : src.split("\\+")) {
                StorageSource s = n.isEmpty() || !seen.add(n) ? null : source(n);
                if (s != null) parts.add(new MergedSource.Part(n, s));
            }
            if (parts.size() < 2) return parts.isEmpty() ? null : parts.get(0).source();
            // the order doesn't matter for what they share
            StringBuilder key = new StringBuilder();
            parts.stream().map(MergedSource.Part::name).sorted().forEach(n -> key.append(n).append('+'));
            if (joined.size() > 32) joined.clear();
            return new MergedSource(parts, joined.computeIfAbsent(key.toString(), k -> new MergedSource.Shared()), level == null ? 0 : level.getGameTime());
        }
        if (src.equals("buffer")) return Sources.of(null, buffer);
        IPeripheral p = resolvePeripheral(src);
        if (p == null) return null;
        return Sources.of(p, extractHandler(p.getTarget()));
    }

    public boolean gridHasSource(CompoundTag w) {
        String src = Layout.str(w, "source", null);
        return src != null && !src.isEmpty();
    }

    public Snapshot gridSnapshot(CompoundTag w, String id) {
        if (!gridHasSource(w)) return luaGrids.getOrDefault(id, Snapshot.EMPTY);
        StorageSource s = gridSource(w);
        if (s == null) return Snapshot.EMPTY;
        Snapshot snap = new Snapshot();
        try { s.snapshot(snap, Layout.bool(w, "craftable", false)); } catch (RuntimeException e) { return Snapshot.EMPTY; }
        return snap;
    }

    public static void serverTick(net.minecraft.world.level.Level level, BlockPos pos, BlockState state, TerminalBlockEntity be) { be.serverTick(); }

    private void serverTick() {
        if (menus.isEmpty()) { dirtyGrids.clear(); allDirty = false; return; }
        tickCount++;
        boolean all = allDirty;
        allDirty = false;
        java.util.Set<String> dirty = new java.util.HashSet<>(dirtyGrids);
        dirtyGrids.clear();
        // who looks at which layout (one entry unless setLayoutFor is used)
        Map<CompoundTag, List<TerminalMenu>> by = new java.util.IdentityHashMap<>();
        for (TerminalMenu m : menus) by.computeIfAbsent(m.layout, k -> new ArrayList<>()).add(m);
        for (Map.Entry<CompoundTag, List<TerminalMenu>> e : by.entrySet())
            for (CompoundTag w : Layout.widgets(e.getKey())) {
                if (!"itemgrid".equals(Layout.str(w, "type", ""))) continue;
                String id = Layout.str(w, "id", null);
                if (id == null) continue;
                int every = Math.max(1, Math.min(200, Layout.i(w, "interval", 10)));
                boolean due = dirty.contains(id) | all || tickCount % every == 0;
                // storage is only read for grids someone looks at; a hidden one catches up the moment it is shown
                List<TerminalMenu> to = new ArrayList<>();
                for (TerminalMenu m : e.getValue()) if (m.wantsGrid(w, id, due)) to.add(m);
                if (to.isEmpty()) continue;
                Snapshot snap = gridSnapshot(w, id);
                for (TerminalMenu m : to)
                    if (m.player instanceof ServerPlayer sp && sp.containerMenu == m) m.syncGrid(sp, id, snap);
            }
    }

    // ---------------------------------------------------------------- save

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider reg) {
        super.saveAdditional(tag, reg);
        tag.put("Buffer", buffer.serializeNBT(reg));
        tag.put("Layout", layout);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider reg) {
        super.loadAdditional(tag, reg);
        if (tag.contains("Buffer", Tag.TAG_COMPOUND)) buffer.deserializeNBT(reg, tag.getCompound("Buffer"));
        if (tag.contains("Layout", Tag.TAG_COMPOUND)) layout = tag.getCompound("Layout");
    }

    @Override public void setRemoved() {
        super.setRemoved();
    }
}
