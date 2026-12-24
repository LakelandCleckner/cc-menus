package io.github.lakelandcleckner.ccmenus.grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

/** Containers a player carries: backpacks etc. in the inventory and in every Curios slot. */
public final class PlayerStores {
    private PlayerStores() {}

    public static List<IItemHandler> of(Player p) {
        List<IItemHandler> out = new ArrayList<>();
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) add(out, inv.getItem(i));
        IItemHandler curios = curios(p);
        if (curios != null) for (int i = 0; i < curios.getSlots(); i++) add(out, curios.getStackInSlot(i));
        return out;
    }

    private static void add(List<IItemHandler> out, ItemStack st) {
        if (st.isEmpty() || st.getMaxStackSize() > 1) return; // containers don't stack; skips plain items fast
        try {
            IItemHandler h = st.getCapability(Capabilities.ItemHandler.ITEM);
            if (h != null && h.getSlots() > 0) out.add(h);
        } catch (RuntimeException ignored) {}
    }

    private static Boolean hasCurios;

    /** Curios' equipped items, through its public API by reflection (no compile dependency). */
    private static IItemHandler curios(Player p) {
        if (hasCurios == null) hasCurios = ModList.get().isLoaded("curios");
        if (!hasCurios) return null;
        try {
            Class<?> api = Class.forName("top.theillusivec4.curios.api.CuriosApi");
            Object opt = api.getMethod("getCuriosInventory", LivingEntity.class).invoke(null, p);
            if (!(opt instanceof Optional<?> o) || o.isEmpty()) return null;
            Object h = o.get().getClass().getMethod("getEquippedCurios").invoke(o.get());
            return h instanceof IItemHandler ih ? ih : null;
        } catch (Throwable t) { return null; }
    }

    /** Take up to n of an item matching alt from carried containers. */
    public static ItemStack take(Player p, ItemStack alt, int n) {
        for (IItemHandler h : of(p)) {
            for (int s = 0; s < h.getSlots(); s++) {
                ItemStack cur = h.getStackInSlot(s);
                if (cur.isEmpty() || !ItemStack.isSameItem(cur, alt)) continue;
                if (!alt.getComponentsPatch().isEmpty() && !ItemStack.isSameItemSameComponents(cur, alt)) continue;
                ItemStack got = h.extractItem(s, Math.min(n, cur.getCount()), false);
                if (!got.isEmpty()) return got;
            }
        }
        return ItemStack.EMPTY;
    }
}
