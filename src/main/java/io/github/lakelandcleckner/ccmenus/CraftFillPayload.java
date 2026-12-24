package io.github.lakelandcleckner.ccmenus;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client -> server: JEI's "+" on a crafting recipe. Up to 9 slots, each a list of acceptable items. */
public record CraftFillPayload(int containerId, String craftId, boolean max, List<List<ItemStack>> slots) implements CustomPacketPayload {
    public static final Type<CraftFillPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CcMenus.MODID, "craft_fill"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CraftFillPayload> CODEC = StreamCodec.of(CraftFillPayload::write, CraftFillPayload::read);

    private static void write(RegistryFriendlyByteBuf b, CraftFillPayload p) {
        b.writeVarInt(p.containerId); b.writeUtf(p.craftId, 64); b.writeBoolean(p.max);
        b.writeVarInt(p.slots.size());
        for (List<ItemStack> l : p.slots) {
            int n = Math.min(64, l.size());
            b.writeVarInt(n);
            for (int i = 0; i < n; i++) ItemStack.OPTIONAL_STREAM_CODEC.encode(b, l.get(i).copyWithCount(1));
        }
    }

    private static CraftFillPayload read(RegistryFriendlyByteBuf b) {
        int id = b.readVarInt(); String c = b.readUtf(64); boolean max = b.readBoolean();
        int n = b.readVarInt();
        if (n < 0 || n > 9) throw new IllegalArgumentException("bad craft slots");
        List<List<ItemStack>> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int m = b.readVarInt();
            if (m < 0 || m > 64) throw new IllegalArgumentException("bad alternatives");
            List<ItemStack> l = new ArrayList<>(m);
            for (int j = 0; j < m; j++) l.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(b));
            out.add(l);
        }
        return new CraftFillPayload(id, c, max, out);
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(CraftFillPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.containerMenu instanceof TerminalMenu m && m.containerId == p.containerId)
                m.handleCraftFill(sp, p.craftId, p.max, p.slots);
        });
    }
}
