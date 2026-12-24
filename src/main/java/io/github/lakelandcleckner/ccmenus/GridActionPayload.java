package io.github.lakelandcleckner.ccmenus;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client -> server: a click on an item grid. action: 0 take, 1 insert carried, 2 craft request. */
public record GridActionPayload(int containerId, String gridId, int action, int button, boolean shift, ItemStack stack) implements CustomPacketPayload {
    public static final int TAKE = 0, INSERT = 1, CRAFT = 2;
    public static final Type<GridActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CcMenus.MODID, "grid_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, GridActionPayload> CODEC = StreamCodec.of(
        (b, p) -> { b.writeVarInt(p.containerId); b.writeUtf(p.gridId, 64); b.writeVarInt(p.action); b.writeVarInt(p.button); b.writeBoolean(p.shift); ItemStack.OPTIONAL_STREAM_CODEC.encode(b, p.stack); },
        b -> new GridActionPayload(b.readVarInt(), b.readUtf(64), b.readVarInt(), b.readVarInt(), b.readBoolean(), ItemStack.OPTIONAL_STREAM_CODEC.decode(b)));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(GridActionPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.containerMenu instanceof TerminalMenu m && m.containerId == p.containerId)
                m.handleGrid(sp, p.gridId, p.action, p.button, p.shift, p.stack);
        });
    }
}
