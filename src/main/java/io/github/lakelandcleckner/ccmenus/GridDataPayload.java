package io.github.lakelandcleckner.ccmenus;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server -> client: changes to an item grid's contents. count < 0 removes the entry. */
public record GridDataPayload(int containerId, String gridId, boolean reset, List<Entry> entries) implements CustomPacketPayload {
    public record Entry(ItemStack stack, long count, boolean craft) {}

    public static final Type<GridDataPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CcMenus.MODID, "grid_data"));
    public static final StreamCodec<RegistryFriendlyByteBuf, GridDataPayload> CODEC = StreamCodec.of(GridDataPayload::write, GridDataPayload::read);

    private static void write(RegistryFriendlyByteBuf b, GridDataPayload p) {
        b.writeVarInt(p.containerId);
        b.writeUtf(p.gridId, 64);
        b.writeBoolean(p.reset);
        b.writeVarInt(p.entries.size());
        for (Entry e : p.entries) {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, e.stack);
            b.writeVarLong(e.count + 1);
            b.writeBoolean(e.craft);
        }
    }

    private static GridDataPayload read(RegistryFriendlyByteBuf b) {
        int id = b.readVarInt();
        String g = b.readUtf(64);
        boolean reset = b.readBoolean();
        int n = b.readVarInt();
        if (n < 0 || n > 4096) throw new IllegalArgumentException("bad grid entry count " + n);
        List<Entry> l = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            ItemStack s = ItemStack.OPTIONAL_STREAM_CODEC.decode(b);
            long c = b.readVarLong() - 1;
            l.add(new Entry(s, c, b.readBoolean()));
        }
        return new GridDataPayload(id, g, reset, l);
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(GridDataPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> io.github.lakelandcleckner.ccmenus.client.ClientHooks.onGridData(p));
    }
}
