package io.github.lakelandcleckner.ccmenus.grid;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

/** One place items are kept in: a disk or cell in a drive, a storage block, or an inventory a system reaches from outside. */
public final class Spot {
    public String source, sys;       // peripheral name of the bridge, "rs" / "me"
    public final String kind;        // "disk", "block" or "external"
    public final GlobalPos pos;      // the drive or block; for "external" the inventory itself
    public String block, name;       // block id and name
    public int slot;                 // 1-based, 0 = none
    public String disk, diskName;
    public long count;
    public long used = -1, capacity = -1;   // capacity 0 = no limit, -1 = not known
    public String unit = "items";
    public long types = -1, maxTypes = -1;
    public boolean full, shared;

    public Spot(String kind, GlobalPos pos) { this.kind = kind; this.pos = pos; }

    Spot block(ServerLevel l, BlockPos p) {
        if (l != null && l.isLoaded(p)) {
            BlockState s = l.getBlockState(p);
            block = BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
            name = s.getBlock().getName().getString();
        }
        return this;
    }

    Spot disk(int slot, Item item) {
        this.slot = slot;
        if (item != null) { disk = BuiltInRegistries.ITEM.getKey(item).toString(); diskName = item.getDescription().getString(); }
        return this;
    }

    /** Both halves of a double chest are the same inventory. */
    public static GlobalPos canonical(ServerLevel l, BlockPos p) {
        if (l.isLoaded(p)) {
            BlockState s = l.getBlockState(p);
            if (s.getBlock() instanceof ChestBlock && s.hasProperty(ChestBlock.TYPE) && s.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                Direction d = ChestBlock.getConnectedDirection(s);
                BlockPos o = p.relative(d);
                if (o.compareTo(p) < 0) p = o;
            }
        }
        return GlobalPos.of(l.dimension(), p.immutable());
    }

    public Map<String, Object> toLua() {
        Map<String, Object> m = new HashMap<>();
        m.put("source", source); m.put("system", sys); m.put("kind", kind);
        m.put("x", pos.pos().getX()); m.put("y", pos.pos().getY()); m.put("z", pos.pos().getZ());
        m.put("dimension", pos.dimension().location().toString());
        if (block != null) { m.put("block", block); m.put("name", name); }
        if (slot > 0) m.put("slot", slot);
        if (disk != null) { m.put("disk", disk); m.put("diskName", diskName); }
        m.put("count", count);
        if (used >= 0) { m.put("used", used); m.put("unit", unit); }
        if (capacity >= 0) m.put("capacity", capacity);
        if (types >= 0) { m.put("types", types); m.put("maxTypes", maxTypes); }
        if (full) m.put("full", true);
        if (shared) m.put("shared", true);
        return m;
    }
}
