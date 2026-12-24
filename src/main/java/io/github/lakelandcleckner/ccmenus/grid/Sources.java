package io.github.lakelandcleckner.ccmenus.grid;

import dan200.computercraft.api.peripheral.IPeripheral;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandler;

/** Picks the right storage for a peripheral, without touching RS/AE2/AP classes when they are missing. */
public final class Sources {
    private Sources() {}
    private static Boolean rs, me;

    private static boolean loaded(String mod) {
        return ModList.get().isLoaded(mod) && ModList.get().isLoaded("advancedperipherals");
    }

    public static StorageSource of(IPeripheral p, IItemHandler handler) {
        if (p != null) {
            if (rs == null) rs = loaded("refinedstorage");
            if (rs) {
                try { StorageSource s = RsLink.of(p); if (s != null) return s; } catch (LinkageError ignored) { rs = false; }
            }
            if (me == null) me = loaded("ae2");
            if (me) {
                try { StorageSource s = MeLink.of(p); if (s != null) return s; } catch (LinkageError ignored) { me = false; }
            }
        }
        return handler != null ? new HandlerSource(handler) : null;
    }

    /** What a source is, for Lua: "rs", "me", "inventory" or "merged" (several joined with +). */
    public static String kind(StorageSource s) {
        if (s == null) return null;
        if (s instanceof HandlerSource) return "inventory";
        if (s instanceof MergedSource) return "merged";
        return Boolean.TRUE.equals(rs) && s instanceof RsLink ? "rs" : "me";
    }
}
