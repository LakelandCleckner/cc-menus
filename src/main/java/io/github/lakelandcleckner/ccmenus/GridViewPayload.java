package io.github.lakelandcleckner.ccmenus;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client -> server: what a player currently sees in a grid (for wall mirrors and Lua). */
public record GridViewPayload(int containerId, String gridId, int scroll, int rows, int total, List<Cell> cells) implements CustomPacketPayload {
    public record Cell(String id, long count, boolean craft, String label) {}

    public static final Type<GridViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CcMenus.MODID, "grid_view"));
    public static final StreamCodec<RegistryFriendlyByteBuf, GridViewPayload> CODEC = StreamCodec.of(GridViewPayload::write, GridViewPayload::read);

    private static void write(RegistryFriendlyByteBuf b, GridViewPayload p) {
        b.writeVarInt(p.containerId); b.writeUtf(p.gridId, 64);
        b.writeVarInt(p.scroll); b.writeVarInt(p.rows); b.writeVarInt(p.total);
        b.writeVarInt(p.cells.size());
        for (Cell c : p.cells) { b.writeUtf(c.id, 256); b.writeVarLong(c.count); b.writeBoolean(c.craft); b.writeUtf(c.label, 128); }
    }

    private static GridViewPayload read(RegistryFriendlyByteBuf b) {
        int id = b.readVarInt(); String g = b.readUtf(64);
        int s = b.readVarInt(), r = b.readVarInt(), t = b.readVarInt();
        int n = b.readVarInt();
        if (n < 0 || n > 512) throw new IllegalArgumentException("bad view size");
        List<Cell> l = new ArrayList<>(n);
        for (int i = 0; i < n; i++) l.add(new Cell(b.readUtf(256), b.readVarLong(), b.readBoolean(), b.readUtf(128)));
        return new GridViewPayload(id, g, s, r, t, l);
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(GridViewPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.containerMenu instanceof TerminalMenu m && m.containerId == p.containerId)
                m.setGridView(p);
        });
    }
}
