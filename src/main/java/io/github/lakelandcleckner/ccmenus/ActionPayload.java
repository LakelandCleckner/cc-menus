package io.github.lakelandcleckner.ccmenus;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client -> server: the player used a widget (button, tab, textbox). */
public record ActionPayload(int containerId, String kind, String id, int value, String text) implements CustomPacketPayload {
    public static final Type<ActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CcMenus.MODID, "action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ActionPayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, ActionPayload::containerId,
        ByteBufCodecs.stringUtf8(32), ActionPayload::kind,
        ByteBufCodecs.stringUtf8(64), ActionPayload::id,
        ByteBufCodecs.VAR_INT, ActionPayload::value,
        ByteBufCodecs.stringUtf8(1024), ActionPayload::text,
        ActionPayload::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(ActionPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.containerMenu instanceof TerminalMenu m && m.containerId == p.containerId)
                m.handleAction(sp, p.kind, p.id, p.value, p.text);
        });
    }
}
