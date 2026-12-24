package io.github.lakelandcleckner.ccmenus.client;

import io.github.lakelandcleckner.ccmenus.CcMenus;
import java.util.List;
import java.util.Optional;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.runtime.IClickableIngredient;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** JEI: R/U on grid items, keeps JEI's overlay clear of tabs, and lets a textbox share JEI's search. */
@mezz.jei.api.JeiPlugin
public class JeiPlugin implements IModPlugin {
    private static IJeiRuntime runtime;
    private static IIngredientManager ingredients;

    @Override public ResourceLocation getPluginUid() { return ResourceLocation.fromNamespaceAndPath(CcMenus.MODID, "jei"); }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration reg) {
        ingredients = reg.getJeiHelpers().getIngredientManager();
        reg.addGuiContainerHandler(TerminalScreen.class, new IGuiContainerHandler<TerminalScreen>() {
            @Override public List<Rect2i> getGuiExtraAreas(TerminalScreen s) { return s.extraAreas(); }

            @Override
            public Optional<IClickableIngredient<?>> getClickableIngredientUnderMouse(TerminalScreen s, double mx, double my) {
                ItemStack st = s.gridStackAt(mx, my);
                Rect2i r = s.gridCellRect(mx, my);
                if (st.isEmpty() || r == null || ingredients == null) return Optional.empty();
                return ingredients.createClickableIngredient(VanillaTypes.ITEM_STACK, st, r, false).map(c -> (IClickableIngredient<?>) c);
            }
        });
    }

    @Override
    public void registerRecipeTransferHandlers(mezz.jei.api.registration.IRecipeTransferRegistration reg) {
        var helper = reg.getTransferHelper();
        reg.addRecipeTransferHandler(new mezz.jei.api.recipe.transfer.IRecipeTransferHandler<io.github.lakelandcleckner.ccmenus.TerminalMenu, net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe>>() {
            @Override public Class<? extends io.github.lakelandcleckner.ccmenus.TerminalMenu> getContainerClass() { return io.github.lakelandcleckner.ccmenus.TerminalMenu.class; }
            @Override public Optional<net.minecraft.world.inventory.MenuType<io.github.lakelandcleckner.ccmenus.TerminalMenu>> getMenuType() { return Optional.of(CcMenus.TERMINAL_MENU.get()); }
            @Override public mezz.jei.api.recipe.RecipeType<net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe>> getRecipeType() { return mezz.jei.api.constants.RecipeTypes.CRAFTING; }

            @Override
            public mezz.jei.api.recipe.transfer.IRecipeTransferError transferRecipe(io.github.lakelandcleckner.ccmenus.TerminalMenu menu,
                    net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe> recipe,
                    mezz.jei.api.gui.ingredient.IRecipeSlotsView view, net.minecraft.world.entity.player.Player player, boolean max, boolean doTransfer) {
                String id = null;
                for (var cr : menu.crafts.values()) if (menu.craftShown(cr)) { id = cr.id; break; }
                if (id == null) return helper.createUserErrorWithTooltip(net.minecraft.network.chat.Component.literal("No crafting grid on this page"));
                if (!doTransfer) return null;
                List<List<ItemStack>> slots = new java.util.ArrayList<>();
                for (var sv : view.getSlotViews(mezz.jei.api.recipe.RecipeIngredientRole.INPUT)) {
                    if (slots.size() >= 9) break;
                    slots.add(sv.getItemStacks().limit(64).toList());
                }
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(new io.github.lakelandcleckner.ccmenus.CraftFillPayload(menu.containerId, id, max, slots));
                return null;
            }
        }, mezz.jei.api.constants.RecipeTypes.CRAFTING);
    }

    @Override public void onRuntimeAvailable(IJeiRuntime rt) { runtime = rt; }
    @Override public void onRuntimeUnavailable() { runtime = null; }

    static String filterText() { return runtime == null ? null : runtime.getIngredientFilter().getFilterText(); }
    static void setFilterText(String s) { if (runtime != null) runtime.getIngredientFilter().setFilterText(s); }
}
