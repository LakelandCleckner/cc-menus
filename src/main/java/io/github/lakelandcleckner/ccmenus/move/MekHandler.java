package io.github.lakelandcleckner.ccmenus.move;

import java.util.ArrayList;
import java.util.List;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.api.chemical.IChemicalTank;
import mekanism.api.fluid.IExtendedFluidTank;
import mekanism.api.inventory.IInventorySlot;
import mekanism.common.inventory.slot.EnergyInventorySlot;
import mekanism.common.lib.multiblock.MultiblockData;
import mekanism.common.tile.base.TileEntityMekanism;
import mekanism.common.tile.prefab.TileEntityMultiblock;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Everything inside a Mekanism machine or multiblock, usable without naming a side (Mekanism's own side-less handlers are
 * read-only). Things go in and out by the rules a pipe has on a side that allows both: an input can't be emptied and an output
 * can't be filled. With hand = true inputs can be emptied too, as a player can in the machine's own screen.
 */
final class MekHandler implements IItemHandler, IFluidHandler, IChemicalHandler {
    final List<IInventorySlot> slots;
    final List<IExtendedFluidTank> fluids;
    final List<IChemicalTank> chemicals;
    private final AutomationType out;

    private MekHandler(List<IInventorySlot> slots, List<IExtendedFluidTank> fluids, List<IChemicalTank> chemicals, boolean hand) {
        this.slots = slots;
        this.fluids = fluids;
        this.chemicals = chemicals;
        this.out = hand ? AutomationType.MANUAL : AutomationType.EXTERNAL;
    }

    /** null if this is not a Mekanism block; throws if its security keeps computers out, as Mekanism's own computer methods do. */
    static MekHandler of(BlockEntity be, boolean hand) throws NotPublic {
        if (!(be instanceof TileEntityMekanism t) || t.isRemoved()) return null;
        try { t.validateSecurityIsPublic(); } catch (Exception e) { throw new NotPublic(); }
        if (t instanceof TileEntityMultiblock<?> m) { // the whole structure, whichever valve or adapter was named
            MultiblockData d = m.getMultiblock();
            return new MekHandler(d.getInventorySlots(null), d.getFluidTanks(null), d.getChemicalTanks(null), hand);
        }
        List<IInventorySlot> slots = new ArrayList<>(t.hasInventory() ? t.getInventorySlots(null) : List.of());
        if (t.supportsUpgrades()) slots.add(t.getComponent().getUpgradeSlot()); // upgrades install themselves from here
        return new MekHandler(slots, t.canHandleFluid() ? t.getFluidTanks(null) : List.of(),
            t.canHandleChemicals() ? t.getChemicalTanks(null) : List.of(), hand);
    }

    static final class NotPublic extends Exception {}

    // ---------------------------------------------------------------- items

    @Override public int getSlots() { return slots.size(); }
    @Override public ItemStack getStackInSlot(int i) { return slots.get(i).getStack(); }
    @Override public int getSlotLimit(int i) { return slots.get(i).getLimit(ItemStack.EMPTY); }
    @Override public boolean isItemValid(int i, ItemStack st) { return slots.get(i).isItemValid(st); }

    @Override public ItemStack insertItem(int i, ItemStack st, boolean simulate) {
        // the power slot also eats redstone, which would swallow what was meant for the machine
        if (slots.get(i) instanceof EnergyInventorySlot) return st;
        return slots.get(i).insertItem(st, Action.get(!simulate), AutomationType.EXTERNAL);
    }

    @Override public ItemStack extractItem(int i, int n, boolean simulate) {
        return slots.get(i).extractItem(n, Action.get(!simulate), out);
    }

    // ---------------------------------------------------------------- fluids

    @Override public int getTanks() { return fluids.size(); }
    @Override public FluidStack getFluidInTank(int i) { return fluids.get(i).getFluid(); }
    @Override public int getTankCapacity(int i) { return fluids.get(i).getCapacity(); }
    @Override public boolean isFluidValid(int i, FluidStack st) { return fluids.get(i).isFluidValid(st); }

    @Override public int fill(FluidStack st, FluidAction action) {
        FluidStack left = st;
        for (IExtendedFluidTank t : fluids) {
            if (left.isEmpty()) break;
            left = t.insert(left, Action.fromFluidAction(action), AutomationType.EXTERNAL);
        }
        return st.getAmount() - left.getAmount();
    }

    @Override public FluidStack drain(FluidStack want, FluidAction action) {
        int got = 0;
        for (IExtendedFluidTank t : fluids) {
            if (got >= want.getAmount()) break;
            if (!t.isEmpty() && FluidStack.isSameFluidSameComponents(t.getFluid(), want))
                got += t.extract(want.getAmount() - got, Action.fromFluidAction(action), out).getAmount();
        }
        return got == 0 ? FluidStack.EMPTY : want.copyWithAmount(got);
    }

    @Override public FluidStack drain(int n, FluidAction action) {
        for (IExtendedFluidTank t : fluids) {
            if (t.isEmpty()) continue;
            FluidStack got = drain(t.getFluid().copyWithAmount(n), action);
            if (!got.isEmpty()) return got;
        }
        return FluidStack.EMPTY;
    }

    // ---------------------------------------------------------------- chemicals

    @Override public int getChemicalTanks() { return chemicals.size(); }
    @Override public ChemicalStack getChemicalInTank(int i) { return chemicals.get(i).getStack(); }
    @Override public void setChemicalInTank(int i, ChemicalStack st) { throw new UnsupportedOperationException(); }
    @Override public long getChemicalTankCapacity(int i) { return chemicals.get(i).getCapacity(); }
    @Override public boolean isValid(int i, ChemicalStack st) { return chemicals.get(i).isValid(st); }
    @Override public ChemicalStack insertChemical(int i, ChemicalStack st, Action action) {
        return chemicals.get(i).insert(st, action, AutomationType.EXTERNAL);
    }
    @Override public ChemicalStack extractChemical(int i, long n, Action action) {
        return chemicals.get(i).extract(n, action, out);
    }
}
