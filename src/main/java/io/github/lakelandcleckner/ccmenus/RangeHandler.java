package io.github.lakelandcleckner.ccmenus;

import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/** Exposes exactly {@code count} slots of another handler starting at {@code from}; missing slots are dead. */
public class RangeHandler implements IItemHandlerModifiable {
    private final IItemHandler base;
    private final int from, count;

    public RangeHandler(IItemHandler base, int from, int count) { this.base = base; this.from = from; this.count = count; }

    private boolean ok(int s) { return base != null && s >= 0 && s < count && from + s < base.getSlots(); }

    @Override public int getSlots() { return count; }
    @Override public ItemStack getStackInSlot(int s) { return ok(s) ? base.getStackInSlot(from + s) : ItemStack.EMPTY; }
    @Override public ItemStack insertItem(int s, ItemStack st, boolean sim) { return ok(s) ? base.insertItem(from + s, st, sim) : st; }
    @Override public ItemStack extractItem(int s, int n, boolean sim) { return ok(s) ? base.extractItem(from + s, n, sim) : ItemStack.EMPTY; }
    @Override public int getSlotLimit(int s) { return ok(s) ? base.getSlotLimit(from + s) : 0; }
    @Override public boolean isItemValid(int s, ItemStack st) { return ok(s) && base.isItemValid(from + s, st); }

    @Override public void setStackInSlot(int s, ItemStack st) {
        if (!ok(s)) return;
        int i = from + s;
        if (base instanceof IItemHandlerModifiable m) { m.setStackInSlot(i, st); return; }
        ItemStack cur = base.getStackInSlot(i);
        if (!cur.isEmpty()) base.extractItem(i, cur.getCount(), false);
        if (!st.isEmpty()) base.insertItem(i, st, false);
    }
}
