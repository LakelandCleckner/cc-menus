package io.github.lakelandcleckner.ccmenus.client;

import io.github.lakelandcleckner.ccmenus.TerminalMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import io.github.lakelandcleckner.ccmenus.GridDataPayload;

public final class ClientHooks {
    private ClientHooks() {}
    public static void onLayout(int containerId, CompoundTag layout) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.containerMenu instanceof TerminalMenu m && m.containerId == containerId) {
            m.setLayout(layout);
            if (mc.screen instanceof TerminalScreen s && s.getMenu() == m) s.layoutChanged();
        }
    }

    public static void onGridData(GridDataPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.containerMenu instanceof TerminalMenu m && m.containerId == p.containerId()) m.applyGridData(p);
    }
}
