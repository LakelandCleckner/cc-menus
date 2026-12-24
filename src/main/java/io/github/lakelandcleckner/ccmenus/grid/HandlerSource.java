package io.github.lakelandcleckner.ccmenus.grid;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Any plain inventory (chest, drawer controller, backpack...) shown as a merged list. */
public final class HandlerSource implements StorageSource {
    private final IItemHandler h;
    public HandlerSource(IItemHandler h) { this.h = h; }

    @Override public void snapshot(Snapshot out, boolean withCraftables) {
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack s = h.getStackInSlot(i);
            if (!s.isEmpty()) out.counts.merge(SKey.of(s), (long) s.getCount(), Long::sum);
        }
    }

    @Override public long extract(SKey key, long n, Player p) {
        long got = 0;
        for (int i = h.getSlots() - 1; i >= 0 && got < n; i--) {
            ItemStack s = h.getStackInSlot(i);
            if (s.isEmpty() || s.getItem() != key.item() || !s.getComponentsPatch().equals(key.patch())) continue;
            got += h.extractItem(i, (int) Math.min(n - got, s.getCount()), false).getCount();
        }
        return got;
    }

    @Override public long insert(ItemStack stack, Player p) {
        ItemStack rem = ItemHandlerHelper.insertItemStacked(h, stack.copy(), false);
        return stack.getCount() - rem.getCount();
    }
}
