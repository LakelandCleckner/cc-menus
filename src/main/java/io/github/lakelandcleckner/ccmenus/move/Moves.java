package io.github.lakelandcleckner.ccmenus.move;

import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.peripheral.IPeripheral;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Moves items, fluids and chemicals between any two blocks a computer can name: RS / ME Bridges (the whole storage),
 * Mekanism machines and multiblocks, and plain inventories and tanks. Needs Advanced Peripherals; Mekanism is optional.
 */
public final class Moves {
    private Moves() {}

    /** One side of a move, already looked up: the peripheral, or just an inventory (the terminal's buffer). */
    public record End(String name, IPeripheral peripheral, IItemHandler items) {}

    private static boolean mek() { return ModList.get().isLoaded("mekanism"); }

    private static void need(String mod) throws LuaException {
        if (!ModList.get().isLoaded(mod)) throw new LuaException("needs the mod " + mod);
    }

    /** The slots of a Mekanism machine that a computer may use, or null if it is anything else or not public. */
    public static IItemHandler machineSlots(BlockEntity be) {
        if (!mek()) return null;
        try {
            MekHandler h = MekHandler.of(be, false);
            return h == null || h.getSlots() == 0 ? null : h;
        } catch (MekHandler.NotPublic e) { return null; }
    }

    private static BlockEntity block(End e) {
        return e.peripheral() != null && e.peripheral().getTarget() instanceof BlockEntity b && b.getLevel() != null && !b.isRemoved() ? b : null;
    }

    private static MekHandler machine(End e, boolean hand) throws LuaException {
        BlockEntity b = mek() ? block(e) : null;
        if (b == null) return null;
        try { return MekHandler.of(b, hand); } catch (MekHandler.NotPublic x) { throw new LuaException(e.name() + " is not public"); }
    }

    static IItemHandler items(End e, boolean hand) throws LuaException {
        if (e.items() != null) return e.items();
        IItemHandler h = Bridges.items(e);
        if (h == null) h = machine(e, hand);
        BlockEntity b = block(e);
        if (h == null && b != null) h = b.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, b.getBlockPos(), null);
        if (h == null) throw new LuaException(e.name() + " holds no items");
        return h;
    }

    static IFluidHandler fluids(End e, boolean hand) throws LuaException {
        IFluidHandler h = Bridges.fluids(e);
        if (h == null) h = machine(e, hand);
        BlockEntity b = block(e);
        if (h == null && b != null) h = b.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, b.getBlockPos(), null);
        if (h == null) throw new LuaException(e.name() + " holds no fluids");
        return h;
    }

    public static long item(End from, End to, Map<?, ?> opts) throws LuaException {
        need("advancedperipherals");
        return Bridges.moveItems(items(from, hand(opts)), items(to, false), opts);
    }

    public static long fluid(End from, End to, Map<?, ?> opts) throws LuaException {
        need("advancedperipherals");
        return Bridges.moveFluids(fluids(from, hand(opts)), fluids(to, false), opts);
    }

    public static long chemical(End from, End to, Map<?, ?> opts) throws LuaException {
        need("advancedperipherals");
        need("mekanism");
        return Chemicals.move(from, to, hand(opts), opts);
    }

    private static boolean hand(Map<?, ?> opts) { return Boolean.TRUE.equals(opts.get("hand")); }

    /** { {kind = "fluid" / "chemical", tank =, name =, amount =, capacity =}, ... }; name is missing on empty tanks. */
    public static List<Map<String, Object>> tanks(End e) throws LuaException {
        List<Map<String, Object>> out = new ArrayList<>();
        MekHandler m = machine(e, false);
        IFluidHandler f = m;
        BlockEntity b = block(e);
        if (f == null && b != null) f = b.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, b.getBlockPos(), null);
        for (int i = 0; f != null && i < f.getTanks(); i++) {
            FluidStack s = f.getFluidInTank(i);
            out.add(tank("fluid", i, s.isEmpty() ? null : BuiltInRegistries.FLUID.getKey(s.getFluid()).toString(), s.getAmount(), f.getTankCapacity(i)));
        }
        if (mek()) Chemicals.tanks(e, m, out);
        return out;
    }

    static Map<String, Object> tank(String kind, int i, String name, long amount, long capacity) {
        Map<String, Object> t = new HashMap<>();
        t.put("kind", kind);
        t.put("tank", i + 1);
        if (name != null) t.put("name", name);
        t.put("amount", amount);
        t.put("capacity", capacity);
        return t;
    }

    /** Touches chemical classes, so it is only loaded with Mekanism. */
    private static final class Chemicals {
        static mekanism.api.chemical.IChemicalHandler find(End e, boolean hand) throws LuaException {
            mekanism.api.chemical.IChemicalHandler h = Bridges.chemicals(e);
            if (h == null) h = machine(e, hand);
            if (h == null) h = plain(e);
            if (h == null) throw new LuaException(e.name() + " holds no chemicals");
            return h;
        }

        private static mekanism.api.chemical.IChemicalHandler plain(End e) {
            BlockEntity b = block(e);
            return b == null ? null : b.getLevel().getCapability(mekanism.common.capabilities.Capabilities.CHEMICAL.block(), b.getBlockPos(), null);
        }

        static long move(End from, End to, boolean hand, Map<?, ?> opts) throws LuaException {
            return Bridges.moveChemicals(find(from, hand), find(to, false), opts);
        }

        static void tanks(End e, MekHandler m, List<Map<String, Object>> out) {
            mekanism.api.chemical.IChemicalHandler h = m != null ? m : plain(e);
            for (int i = 0; h != null && i < h.getChemicalTanks(); i++) {
                mekanism.api.chemical.ChemicalStack s = h.getChemicalInTank(i);
                out.add(tank("chemical", i, s.isEmpty() ? null : s.getTypeRegistryName().toString(), s.getAmount(), h.getChemicalTankCapacity(i)));
            }
        }
    }
}
