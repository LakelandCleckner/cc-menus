package io.github.lakelandcleckner.ccmenus.client;

import net.neoforged.fml.ModList;

/** Calls into JEI only when it is installed (JeiPlugin holds the runtime). */
public final class JeiBridge {
    private JeiBridge() {}
    private static Boolean present;

    public static boolean present() {
        if (present == null) present = ModList.get().isLoaded("jei");
        return present;
    }

    public static String getFilter() {
        try { return JeiPlugin.filterText(); } catch (Throwable t) { present = false; return null; }
    }

    public static void setFilter(String s) {
        try { JeiPlugin.setFilterText(s); } catch (Throwable t) { present = false; }
    }
}
