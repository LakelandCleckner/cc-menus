package io.github.lakelandcleckner.ccmenus.grid;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.impl.node.AbstractStorageContainerNetworkNode;
import com.refinedmods.refinedstorage.api.network.impl.node.externalstorage.ExternalStorageNetworkNode;
import com.refinedmods.refinedstorage.api.network.impl.node.storage.StorageNetworkNode;
import com.refinedmods.refinedstorage.api.network.node.GraphNetworkComponent;
import com.refinedmods.refinedstorage.api.network.autocrafting.AutocraftingNetworkComponent;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.common.api.storage.PlayerActor;
import com.refinedmods.refinedstorage.common.api.storage.SerializableStorage;
import com.refinedmods.refinedstorage.common.api.storage.StorageInfo;
import com.refinedmods.refinedstorage.common.api.support.network.InWorldNetworkNodeContainer;
import com.refinedmods.refinedstorage.common.storage.AbstractDiskContainerBlockEntity;
import com.refinedmods.refinedstorage.common.storage.StorageTypes;
import com.refinedmods.refinedstorage.common.support.AbstractDirectionalBlock;
import com.refinedmods.refinedstorage.common.support.resource.ItemResource;
import dan200.computercraft.api.peripheral.IPeripheral;
import de.srendi.advancedperipherals.common.addons.computercraft.peripheral.RSBridgePeripheral;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Refined Storage 2 network behind an Advanced Peripherals RS Bridge. Only loaded when both mods are present. */
final class RsLink implements StorageSource {
    private final RSBridgePeripheral bridge;
    private RsLink(RSBridgePeripheral b) { bridge = b; }

    static StorageSource of(IPeripheral p) {
        return p instanceof RSBridgePeripheral b ? new RsLink(b) : null;
    }

    private StorageNetworkComponent storage() {
        try {
            Network n = bridge.getNetwork();
            return n == null ? null : n.getComponent(StorageNetworkComponent.class);
        } catch (RuntimeException e) { return null; }
    }

    private static com.refinedmods.refinedstorage.api.storage.Actor actor(Player p) {
        return p == null ? com.refinedmods.refinedstorage.api.storage.Actor.EMPTY : new PlayerActor(p);
    }

    @Override public void snapshot(Snapshot out, boolean withCraftables) {
        StorageNetworkComponent st = storage();
        if (st == null) return;
        for (ResourceAmount ra : st.getAll()) {
            if (ra.resource() instanceof ItemResource ir) out.counts.merge(new SKey(ir.item(), ir.components()), ra.amount(), Long::sum);
        }
        if (withCraftables) {
            try {
                AutocraftingNetworkComponent ac = bridge.getNetwork().getComponent(AutocraftingNetworkComponent.class);
                if (ac != null) for (ResourceKey k : ac.getOutputs()) if (k instanceof ItemResource ir) out.craft.add(new SKey(ir.item(), ir.components()));
            } catch (RuntimeException ignored) {}
        }
    }

    @Override public long extract(SKey key, long n, Player p) {
        StorageNetworkComponent st = storage();
        if (st == null || n <= 0) return 0;
        return st.extract(new ItemResource(key.item(), key.patch()), n, Action.EXECUTE, actor(p));
    }

    @Override public long insert(ItemStack stack, Player p) {
        StorageNetworkComponent st = storage();
        if (st == null || stack.isEmpty()) return 0;
        return st.insert(ItemResource.ofItemStack(stack), stack.getCount(), Action.EXECUTE, actor(p));
    }

    @Override public long stored(SKey key) {
        StorageNetworkComponent st = storage();
        return st == null ? 0 : st.get(new ItemResource(key.item(), key.patch()));
    }

    // ---- where things are

    private Set<InWorldNetworkNodeContainer> blocks() {
        try {
            Network n = bridge.getNetwork();
            GraphNetworkComponent g = n == null ? null : n.getComponent(GraphNetworkComponent.class);
            return g == null ? Set.of() : g.getContainers(InWorldNetworkNodeContainer.class);
        } catch (RuntimeException e) { return Set.of(); }
    }

    private ServerLevel level(GlobalPos p) {
        return bridge.getLevel() instanceof ServerLevel l ? l.getServer().getLevel(p.dimension()) : null;
    }

    private static long count(Storage st, SKey key) {
        long n = 0;
        for (ResourceAmount ra : st.getAll())
            if (ra.resource() instanceof ItemResource ir && ir.item() == key.item() && ir.components().equals(key.patch())) n += ra.amount();
        return n;
    }

    /** The block an external storage looks at, or null. */
    private static BlockPos target(ServerLevel l, GlobalPos p) {
        if (l == null || !l.isLoaded(p.pos())) return null;
        Direction d = AbstractDirectionalBlock.tryExtractDirection(l.getBlockState(p.pos()));
        return d == null ? null : p.pos().relative(d);
    }

    @Override public void locate(SKey key, List<Spot> out) {
        for (InWorldNetworkNodeContainer c : blocks()) {
            GlobalPos p = c.getPosition();
            ServerLevel l = level(p);
            if (l == null || !l.isLoaded(p.pos())) continue;
            if (c.getNode() instanceof ExternalStorageNetworkNode ex) {
                BlockPos t = target(l, p);
                if (t == null || !ex.isActive()) continue;
                Spot s = new Spot("external", Spot.canonical(l, t)).block(l, t);
                s.sys = "rs";
                if (key != null) s.count = count(ex.getStorage(), key);
                if (key == null || s.count > 0) out.add(s);
            } else if (c.getNode() instanceof StorageNetworkNode node && node.isActive()
                       && l.getBlockEntity(p.pos()) instanceof Object be) {
                AbstractDiskContainerBlockEntity<?> drive = be instanceof AbstractDiskContainerBlockEntity<?> d ? d : null;
                AbstractStorageContainerNetworkNode.Provider pr = drive != null ? (AbstractStorageContainerNetworkNode.Provider) drive.getDiskInventory()
                    : be instanceof AbstractStorageContainerNetworkNode.Provider x ? x : null;
                if (pr == null) continue;
                for (int i = 0; i < node.getSize(); i++) {
                    Storage st = pr.resolve(i).orElse(null);
                    if (st == null || st instanceof SerializableStorage ss && ss.getType() != StorageTypes.ITEM) continue;
                    Spot s = new Spot(drive != null ? "disk" : "block", p).block(l, p.pos());
                    s.sys = "rs";
                    if (drive != null) s.disk(i + 1, drive.getDiskInventory().getItem(i).getItem());
                    if (key != null) { s.count = count(st, key); if (s.count <= 0) continue; }
                    StorageInfo info = StorageInfo.of(st);
                    s.used = info.stored(); s.capacity = info.capacity();
                    s.full = s.capacity > 0 && s.used >= s.capacity;
                    out.add(s);
                }
            }
        }
    }

    @Override public void externals(Set<GlobalPos> only, Map<GlobalPos, Map<SKey, Long>> out) {
        for (InWorldNetworkNodeContainer c : blocks()) {
            if (!(c.getNode() instanceof ExternalStorageNetworkNode ex) || !ex.isActive()) continue;
            GlobalPos p = c.getPosition();
            ServerLevel l = level(p);
            BlockPos t = target(l, p);
            if (t == null) continue;
            GlobalPos g = Spot.canonical(l, t);
            if (only != null && !only.contains(g)) continue;
            Map<SKey, Long> m = out.computeIfAbsent(g, x -> new HashMap<>());
            if (only != null)
                for (ResourceAmount ra : ex.getStorage().getAll()) if (ra.resource() instanceof ItemResource ir) m.merge(new SKey(ir.item(), ir.components()), ra.amount(), Long::sum);
        }
    }
}
