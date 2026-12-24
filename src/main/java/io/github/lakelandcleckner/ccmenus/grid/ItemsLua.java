package io.github.lakelandcleckner.ccmenus.grid;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;

/** Lua item tables (as the RS Bridge returns them) <-> SKey. */
public final class ItemsLua {
    private ItemsLua() {}
    private static Boolean ap;
    private static final Map<String, DataComponentPatch> HASH_CACHE = new HashMap<>();

    private static boolean ap() {
        if (ap == null) ap = ModList.get().isLoaded("advancedperipherals");
        return ap;
    }

    /** null if the table has no valid item name. */
    public static SKey key(Map<?, ?> t, RegistryAccess ra) {
        if (!(t.get("name") instanceof String name)) return null;
        ResourceLocation rl = ResourceLocation.tryParse(name);
        if (rl == null) return null;
        Item item = BuiltInRegistries.ITEM.getOptional(rl).orElse(Items.AIR);
        if (item == Items.AIR) return null;
        DataComponentPatch patch = DataComponentPatch.EMPTY;
        if (t.get("components") instanceof Map<?, ?> comps && !comps.isEmpty() && ap() && ra != null) {
            Object h = t.get("nbt");
            String hash = h instanceof String s ? name + "|" + s : null;
            DataComponentPatch cached = hash == null ? null : HASH_CACHE.get(hash);
            if (cached != null) patch = cached;
            else {
                try {
                    patch = parse(name, comps, ra);
                    if (hash != null) { if (HASH_CACHE.size() > 4096) HASH_CACHE.clear(); HASH_CACHE.put(hash, patch); }
                } catch (Throwable ignored) {}
            }
        }
        return new SKey(item, patch);
    }

    private static final java.util.Set<String> TOLD = new java.util.HashSet<>();

    /**
     * Lua tables reach Java as maps, also when they are lists, and Advanced Peripherals reads only real lists as lists.
     * Without this, one list anywhere (the name of affixed gear, socketed gems, lore) made the whole item plain.
     */
    private static DataComponentPatch parse(String name, Map<?, ?> comps, RegistryAccess ra) {
        try { return ApLink.patch((Map<?, ?>) lists(comps, false), ra); } catch (Exception ignored) {}
        // {} can be an empty list or an empty map, and one unreadable component must not cost the others
        DataComponentPatch.Builder b = DataComponentPatch.builder();
        for (Map.Entry<?, ?> c : comps.entrySet()) {
            Exception why = null;
            for (int i = 0; i < 2; i++) {
                try { add(b, ApLink.patch(Map.of(c.getKey(), lists(c.getValue(), i == 1)), ra)); why = null; break; } catch (Exception e) { why = e; }
            }
            if (why != null && TOLD.size() < 100 && TOLD.add(String.valueOf(c.getKey())))
                org.slf4j.LoggerFactory.getLogger("CC Menus").warn("Can't read item data {} of {} from Lua, left out: {}", c.getKey(), name, why.getMessage());
        }
        return b.build();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void add(DataComponentPatch.Builder b, DataComponentPatch p) {
        for (var e : p.entrySet()) {
            net.minecraft.core.component.DataComponentType t = e.getKey();
            if (e.getValue().isPresent()) b.set(t, e.getValue().get()); else b.remove(t);
        }
    }

    /** Tables with exactly the keys 1..n become lists. An empty one becomes a list only if asked. */
    static Object lists(Object o, boolean emptyIsList) {
        if (!(o instanceof Map<?, ?> m)) return o;
        if (m.isEmpty()) return emptyIsList ? java.util.List.of() : m;
        Object[] l = new Object[m.size()];
        for (Map.Entry<?, ?> e : m.entrySet()) {
            if (!(e.getKey() instanceof Number k) || k.doubleValue() != k.intValue() || k.intValue() < 1 || k.intValue() > l.length) { l = null; break; }
            l[k.intValue() - 1] = lists(e.getValue(), emptyIsList);
        }
        if (l != null) return java.util.Arrays.asList(l);
        Map<Object, Object> out = new HashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) out.put(e.getKey(), lists(e.getValue(), emptyIsList));
        return out;
    }

    /** Describe an item for Lua events: name, count, nbtHash, components and a ready RS Bridge filter. */
    public static Map<String, Object> describe(SKey k, long count, RegistryAccess ra) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", k.id());
        m.put("count", count);
        Map<String, Object> filter = new HashMap<>();
        filter.put("name", k.id());
        if (!k.patch().isEmpty() && ap() && ra != null) {
            try {
                String h = ApLink.hash(k.patch());
                if (h != null) { m.put("nbt", h); m.put("nbtHash", h); filter.put("nbtHash", h); }
                m.put("components", ApLink.toLua(k.patch(), ra));
            } catch (Throwable ignored) {}
        }
        m.put("filter", filter);
        return m;
    }
}
