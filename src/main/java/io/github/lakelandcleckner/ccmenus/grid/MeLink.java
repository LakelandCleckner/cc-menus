package io.github.lakelandcleckner.ccmenus.grid;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.IStorageProvider;
import appeng.api.storage.MEStorage;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.IBasicCellItem;
import appeng.api.storage.cells.StorageCell;
import appeng.me.cells.BasicCellInventory;
import appeng.parts.AEBasePart;
import appeng.api.storage.StorageHelper;
import dan200.computercraft.api.peripheral.IPeripheral;
import de.srendi.advancedperipherals.common.addons.computercraft.peripheral.MEBridgePeripheral;
import de.srendi.advancedperipherals.common.blocks.blockentities.MEBridgeEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.item.ItemStack;

/** AE2 network behind an Advanced Peripherals ME Bridge. Only loaded when both mods are present. */
final class MeLink implements StorageSource {
    /** Creative and infinity cells report counts near Long.MAX; the grids keep a flag in the low bit. */
    private static final long MAX_SHOWN = 1L << 60;

    private final MEBridgeEntity bridge;
    private MeLink(MEBridgeEntity b) { bridge = b; }

    static StorageSource of(IPeripheral p) {
        return p instanceof MEBridgePeripheral b ? new MeLink(b.getBridge()) : null;
    }

    /** null while the bridge has no power, no channel or the network is still starting. */
    private IGrid grid() {
        if (bridge.isRemoved()) return null;
        IGridNode n = bridge.getActionableNode();
        return n != null && n.isOnline() ? n.getGrid() : null;
    }

    private IActionSource by(Player p) {
        return p == null ? IActionSource.ofMachine(bridge) : IActionSource.ofPlayer(p, bridge);
    }

    @Override public void snapshot(Snapshot out, boolean withCraftables) {
        IGrid g = grid();
        if (g == null) return;
        // not getCachedInventory(): that one misses what was moved earlier in the same tick
        for (var e : g.getStorageService().getInventory().getAvailableStacks())
            if (e.getKey() instanceof AEItemKey k && e.getLongValue() > 0)
                out.counts.merge(SKey.of(k.getReadOnlyStack()), Math.min(MAX_SHOWN, e.getLongValue()), Long::sum);
        if (withCraftables)
            for (AEKey k : g.getCraftingService().getCraftables(AEItemKey.filter()))
                if (k instanceof AEItemKey ik) out.craft.add(SKey.of(ik.getReadOnlyStack()));
    }

    // moving items costs the network power, like at an ME terminal
    @Override public long extract(SKey key, long n, Player p) {
        IGrid g = grid();
        AEItemKey k = g == null || n <= 0 ? null : AEItemKey.of(key.stack(1));
        return k == null ? 0 : StorageHelper.poweredExtraction(g.getEnergyService(), g.getStorageService().getInventory(), k, n, by(p), Actionable.MODULATE);
    }

    @Override public long insert(ItemStack stack, Player p) {
        IGrid g = grid();
        AEItemKey k = g == null || stack.isEmpty() ? null : AEItemKey.of(stack);
        return k == null ? 0 : StorageHelper.poweredInsert(g.getEnergyService(), g.getStorageService().getInventory(), k, stack.getCount(), by(p), Actionable.MODULATE);
    }

    @Override public long stored(SKey key) {
        IGrid g = grid();
        AEItemKey k = g == null ? null : AEItemKey.of(key.stack(1));
        return k == null ? 0 : g.getStorageService().getInventory().extract(k, MAX_SHOWN, Actionable.SIMULATE, by(null));
    }

    // ---- where things are

    /** Storage buses, also those of add-ons: what a bus gives the network, with its filters. */
    private static List<MEStorage> mounted(IStorageProvider bus) {
        List<MEStorage> l = new ArrayList<>();
        bus.mountInventories((inv, priority) -> l.add(inv));
        return l;
    }

    private static Map<SKey, Long> content(List<MEStorage> l) {
        KeyCounter kc = new KeyCounter();
        for (MEStorage m : l) m.getAvailableStacks(kc);
        Map<SKey, Long> out = new HashMap<>();
        for (var e : kc) if (e.getKey() instanceof AEItemKey k && e.getLongValue() > 0) out.merge(SKey.of(k.getReadOnlyStack()), Math.min(MAX_SHOWN, e.getLongValue()), Long::sum);
        return out;
    }

    private static BlockPos target(AEBasePart part) {
        BlockEntity be = part.getBlockEntity();
        return be == null || part.getSide() == null ? null : be.getBlockPos().relative(part.getSide());
    }

    @Override public void locate(SKey key, List<Spot> out) {
        IGrid g = grid();
        if (g == null) return;
        AEItemKey ak = key == null ? null : AEItemKey.of(key.stack(1));
        for (IGridNode n : g.getNodes()) {
            if (!n.isOnline()) continue;
            Object o = n.getOwner();
            ServerLevel l = n.getLevel();
            if (o instanceof IChestOrDrive d && o instanceof BlockEntity be) {
                for (int i = 0; i < d.getCellCount(); i++) {
                    StorageCell cell = d.getOriginalCellInventory(i);
                    if (cell == null) continue;
                    Item item = d.getCellItem(i);
                    if (item instanceof IBasicCellItem b && b.getKeyType() != AEKeyType.items()) continue;
                    Spot s = new Spot("disk", GlobalPos.of(l.dimension(), be.getBlockPos())).block(l, be.getBlockPos()).disk(i + 1, item);
                    s.sys = "me";
                    if (ak != null) {
                        KeyCounter kc = new KeyCounter();
                        cell.getAvailableStacks(kc);
                        s.count = Math.min(MAX_SHOWN, kc.get(ak));
                        if (s.count <= 0) continue;
                    }
                    s.full = cell.getStatus() == CellState.FULL;
                    if (cell instanceof BasicCellInventory b) {
                        s.unit = "bytes"; s.used = b.getUsedBytes(); s.capacity = b.getTotalBytes();
                        s.types = b.getStoredItemTypes(); s.maxTypes = b.getTotalItemTypes();
                    }
                    out.add(s);
                }
            } else if (o instanceof AEBasePart part && o instanceof IStorageProvider bus) {
                BlockPos t = target(part);
                if (t == null) continue;
                List<MEStorage> inv = mounted(bus);
                if (inv.isEmpty()) continue;
                Spot s = new Spot("external", Spot.canonical(l, t)).block(l, t);
                s.sys = "me";
                if (key != null) s.count = content(inv).getOrDefault(key, 0L);
                if (key == null || s.count > 0) out.add(s);
            }
        }
    }

    @Override public void externals(Set<GlobalPos> only, Map<GlobalPos, Map<SKey, Long>> out) {
        IGrid g = grid();
        if (g == null) return;
        for (IGridNode n : g.getNodes()) {
            if (!(n.getOwner() instanceof AEBasePart part) || !(part instanceof IStorageProvider bus) || !n.isOnline()) continue;
            BlockPos t = target(part);
            if (t == null) continue;
            GlobalPos p = Spot.canonical(n.getLevel(), t);
            if (only != null && !only.contains(p)) continue;
            Map<SKey, Long> m = out.computeIfAbsent(p, x -> new HashMap<>());
            if (only != null) content(mounted(bus)).forEach((k, c) -> m.merge(k, c, Long::sum));
        }
    }
}
