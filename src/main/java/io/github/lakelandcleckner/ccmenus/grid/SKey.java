package io.github.lakelandcleckner.ccmenus.grid;

import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** An item type with its components (what storage systems count as one entry). */
public record SKey(Item item, DataComponentPatch patch) {
    public static SKey of(ItemStack s) { return new SKey(s.getItem(), s.getComponentsPatch()); }

    public ItemStack stack(long n) {
        return new ItemStack(item.builtInRegistryHolder(), (int) Math.max(1, Math.min(n, Integer.MAX_VALUE)), patch);
    }

    public String id() { return BuiltInRegistries.ITEM.getKey(item).toString(); }
}
