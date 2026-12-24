package io.github.lakelandcleckner.ccmenus;

import dan200.computercraft.api.peripheral.PeripheralCapability;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** CC Menus: lets a ComputerCraft program open real Minecraft container screens. */
@Mod(CcMenus.MODID)
public class CcMenus {
    public static final String MODID = "cc_menus";

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<BlockEntityType<?>> BES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MODID);

    public static final DeferredBlock<TerminalBlock> TERMINAL = BLOCKS.register("menu_terminal",
        () -> new TerminalBlock(BlockBehaviour.Properties.of().strength(2.0f).sound(SoundType.METAL).requiresCorrectToolForDrops()));
    public static final DeferredItem<BlockItem> TERMINAL_ITEM = ITEMS.register("menu_terminal",
        () -> new BlockItem(TERMINAL.get(), new Item.Properties()));
    @SuppressWarnings("DataFlowIssue")
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TerminalBlockEntity>> TERMINAL_BE = BES.register("menu_terminal",
        () -> BlockEntityType.Builder.of(TerminalBlockEntity::new, TERMINAL.get()).build(null));
    public static final DeferredHolder<MenuType<?>, MenuType<TerminalMenu>> TERMINAL_MENU = MENUS.register("menu_terminal",
        () -> IMenuTypeExtension.create(TerminalMenu::fromNetwork));

    public CcMenus(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BES.register(modBus);
        MENUS.register(modBus);
        modBus.addListener(this::registerCaps);
        modBus.addListener(this::registerPayloads);
        modBus.addListener(this::creativeTab);
        if (FMLEnvironment.dist == Dist.CLIENT) io.github.lakelandcleckner.ccmenus.client.ClientSetup.init(modBus);
    }

    private void registerCaps(RegisterCapabilitiesEvent e) {
        e.registerBlockEntity(PeripheralCapability.get(), TERMINAL_BE.get(), (be, side) -> be.peripheral());
        e.registerBlockEntity(Capabilities.ItemHandler.BLOCK, TERMINAL_BE.get(), (be, side) -> be.buffer);
    }

    private void registerPayloads(RegisterPayloadHandlersEvent e) {
        PayloadRegistrar reg = e.registrar(MODID).versioned("2");
        reg.playToClient(LayoutPayload.TYPE, LayoutPayload.CODEC, LayoutPayload::handle);
        reg.playToServer(ActionPayload.TYPE, ActionPayload.CODEC, ActionPayload::handle);
        reg.playToClient(GridDataPayload.TYPE, GridDataPayload.CODEC, GridDataPayload::handle);
        reg.playToServer(GridActionPayload.TYPE, GridActionPayload.CODEC, GridActionPayload::handle);
        reg.playToServer(GridViewPayload.TYPE, GridViewPayload.CODEC, GridViewPayload::handle);
        reg.playToServer(CraftFillPayload.TYPE, CraftFillPayload.CODEC, CraftFillPayload::handle);
    }

    private void creativeTab(BuildCreativeModeTabContentsEvent e) {
        String tab = e.getTabKey().location().toString();
        if (tab.equals("minecraft:functional_blocks") || tab.equals("minecraft:redstone_blocks")) e.accept(TERMINAL_ITEM.get());
    }
}
