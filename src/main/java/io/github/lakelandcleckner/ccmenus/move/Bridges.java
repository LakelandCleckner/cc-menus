package io.github.lakelandcleckner.ccmenus.move;

import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.ObjectLuaTable;
import de.srendi.advancedperipherals.common.addons.computercraft.peripheral.AbstractStorageSystemPeripheral;
import de.srendi.advancedperipherals.common.util.Pair;
import de.srendi.advancedperipherals.common.util.inventory.ChemicalFilter;
import de.srendi.advancedperipherals.common.util.inventory.ChemicalUtil;
import de.srendi.advancedperipherals.common.util.inventory.FluidFilter;
import de.srendi.advancedperipherals.common.util.inventory.FluidUtil;
import de.srendi.advancedperipherals.common.util.inventory.ItemFilter;
import de.srendi.advancedperipherals.common.util.inventory.ItemUtil;
import java.util.HashMap;
import java.util.Map;
import mekanism.api.chemical.IChemicalHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

/** Advanced Peripherals' storage bridges, filters and movers, so filters mean the same here as in exportItem and friends. */
final class Bridges {
    private Bridges() {}

    private static AbstractStorageSystemPeripheral<?> bridge(Moves.End e) throws LuaException {
        if (!(e.peripheral() instanceof AbstractStorageSystemPeripheral<?> b)) return null;
        boolean on;
        try { on = b.isAvailable() && b.isOnlineImpl(); } catch (RuntimeException x) { on = false; }
        if (!on) throw new LuaException(e.name() + " is not connected to a powered network");
        return b;
    }

    static IItemHandler items(Moves.End e) throws LuaException {
        AbstractStorageSystemPeripheral<?> b = bridge(e);
        return b == null ? null : b.getStorageSystemItemHandler();
    }

    static IFluidHandler fluids(Moves.End e) throws LuaException {
        AbstractStorageSystemPeripheral<?> b = bridge(e);
        return b == null ? null : b.getStorageSystemFluidHandler();
    }

    static IChemicalHandler chemicals(Moves.End e) throws LuaException {
        AbstractStorageSystemPeripheral<?> b = bridge(e);
        if (b == null) return null;
        if (b.checkChemicalOperation() != null) throw new LuaException(e.name() + " can't store chemicals: its Mekanism add-on is missing");
        return (IChemicalHandler) b.getStorageSystemChemicalHandler();
    }

    private static <F> F filter(Pair<F, String> p) throws LuaException {
        if (p.rightPresent()) throw new LuaException(p.right());
        return p.left();
    }

    /** Both "count" and "amount" work for everything. */
    private static ObjectLuaTable table(Map<?, ?> opts, String key) {
        Map<Object, Object> m = new HashMap<>(opts);
        m.remove("hand");
        Object n = m.remove("count");
        if (n == null) n = m.remove("amount"); else m.remove("amount");
        if (n != null) m.put(key, n);
        return new ObjectLuaTable(m);
    }

    static long moveItems(IItemHandler from, IItemHandler to, Map<?, ?> opts) throws LuaException {
        return ItemUtil.moveItem(from, to, filter(ItemFilter.parse(table(opts, "count"))));
    }

    static long moveFluids(IFluidHandler from, IFluidHandler to, Map<?, ?> opts) throws LuaException {
        return FluidUtil.moveFluid(from, to, filter(FluidFilter.parse(table(opts, "amount"))));
    }

    static long moveChemicals(IChemicalHandler from, IChemicalHandler to, Map<?, ?> opts) throws LuaException {
        return ChemicalUtil.moveChemical(from, to, filter(ChemicalFilter.parse(table(opts, "amount"))));
    }
}
