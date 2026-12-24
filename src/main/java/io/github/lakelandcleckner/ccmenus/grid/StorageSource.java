package io.github.lakelandcleckner.ccmenus.grid;

import java.util.List;
import java.util.Map;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** A storage the mod can read and move items in by itself (RS / AE2 network through a bridge, any inventory, or several joined). */
public interface StorageSource {
    void snapshot(Snapshot out, boolean withCraftables);
    /** Removes up to n of the item, returns how many were removed. */
    long extract(SKey key, long n, Player p);
    /** Inserts as much of the stack as fits, returns how many went in (the stack is not changed). */
    long insert(ItemStack stack, Player p);

    /** How many of the item are in here. */
    default long stored(SKey key) {
        Snapshot s = new Snapshot();
        snapshot(s, false);
        return s.counts.getOrDefault(key, 0L);
    }

    /** Drives, disks, storage blocks and outside inventories. key = null: all of them, without counts. Only called when somebody asks. */
    default void locate(SKey key, List<Spot> out) {}

    /** Outside inventories this storage reads (external storages, storage buses), by position: what it sees in there. only = null: just the positions. */
    default void externals(java.util.Set<GlobalPos> only, Map<GlobalPos, Map<SKey, Long>> out) {}
}
