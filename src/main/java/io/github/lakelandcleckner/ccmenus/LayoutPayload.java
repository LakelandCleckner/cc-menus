package io.github.lakelandcleckner.ccmenus;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server -> client: the layout of an open terminal menu changed (same slots). */
public record LayoutPayload(int containerId, CompoundTag layout) implements CustomPacketPayload {
    public static final Type<LayoutPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CcMenus.MODID, "layout"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LayoutPayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, LayoutPayload::containerId,
        ByteBufCodecs.COMPOUND_TAG, LayoutPayload::layout,
        LayoutPayload::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(LayoutPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> io.github.lakelandcleckner.ccmenus.client.ClientHooks.onLayout(p.containerId, p.layout));
    }
}
