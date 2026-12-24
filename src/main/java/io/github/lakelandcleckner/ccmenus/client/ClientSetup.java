package io.github.lakelandcleckner.ccmenus.client;

import io.github.lakelandcleckner.ccmenus.CcMenus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

public final class ClientSetup {
    private ClientSetup() {}
    public static void init(IEventBus modBus) {
        modBus.addListener((RegisterMenuScreensEvent e) -> e.register(CcMenus.TERMINAL_MENU.get(), TerminalScreen::new));
    }
}
