package io.github.lakelandcleckner.ccmenus.grid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Several storages shown and used as one. Every part only ever reports what it really moved, so nothing is made or lost
 * when one of them is full, off or gone. New items go to the first part, items that are stored already go where most of them are.
 */
public final class MergedSource implements StorageSource {
    public record Part(String name, StorageSource source) {}

    /** Inventories more than one part reads; looked up every few seconds, not for every update of a grid. */
    public static final class Shared { long at = Long.MIN_VALUE; Set<GlobalPos> pos = Set.of(); }

    public final List<Part> parts;
    private final Shared shared;
    private final long now;

    public MergedSource(List<Part> parts, Shared shared, long now) { this.parts = parts; this.shared = shared; this.now = now; }

    private Set<GlobalPos> sharedPos() {
        if (shared.at != Long.MIN_VALUE && now - shared.at >= 0 && now - shared.at < 100) return shared.pos;
        Set<GlobalPos> seen = new HashSet<>(), twice = new HashSet<>();
        for (Part p : parts) {
            Map<GlobalPos, Map<SKey, Long>> m = new HashMap<>();
            try { p.source.externals(null, m); } catch (RuntimeException ignored) {}
            for (GlobalPos g : m.keySet()) if (!seen.add(g)) twice.add(g);
        }
        shared.at = now;
        shared.pos = twice;
        return twice;
    }

    /** What the parts together count too often, because they reach the same chest. */
    public Map<SKey, Long> doubles() {
        Set<GlobalPos> pos = sharedPos();
        Map<SKey, Long> out = new HashMap<>();
        if (pos.isEmpty()) return out;
        Map<GlobalPos, Map<SKey, Long>> sum = new HashMap<>(), max = new HashMap<>();
        for (Part p : parts) {
            Map<GlobalPos, Map<SKey, Long>> m = new HashMap<>();
            try { p.source.externals(pos, m); } catch (RuntimeException ignored) {}
            m.forEach((g, items) -> items.forEach((k, n) -> {
                sum.computeIfAbsent(g, x -> new HashMap<>()).merge(k, n, Long::sum);
                max.computeIfAbsent(g, x -> new HashMap<>()).merge(k, n, Math::max);
            }));
        }
        sum.forEach((g, items) -> items.forEach((k, n) -> { long d = n - max.get(g).get(k); if (d > 0) out.merge(k, d, Long::sum); }));
        return out;
    }

    @Override public void snapshot(Snapshot out, boolean withCraftables) {
        for (Part p : parts) {
            Snapshot s = new Snapshot();
            try { p.source.snapshot(s, withCraftables); } catch (RuntimeException e) { continue; }   // one that fails doesn't hide the others
            s.counts.forEach((k, n) -> out.counts.merge(k, n, Long::sum));
            out.craft.addAll(s.craft);
        }
        doubles().forEach((k, n) -> out.counts.computeIfPresent(k, (x, c) -> Math.max(1, c - n)));
    }

    private static long stored(Part p, SKey k) {
        try { return p.source.stored(k); } catch (RuntimeException e) { return 0; }
    }

    @Override public long stored(SKey key) {
        long n = 0;
        for (Part p : parts) n += stored(p, key);
        return Math.max(n > 0 ? 1 : 0, n - doubles().getOrDefault(key, 0L));
    }

    /** The parts, the one with the most of this item first; without any, in the order they were given. */
    public List<Part> byAmount(SKey key) {
        Map<Part, Long> n = new LinkedHashMap<>();
        for (Part p : parts) n.put(p, stored(p, key));
        List<Part> l = new ArrayList<>(parts);
        l.sort(Comparator.comparingLong((Part p) -> n.get(p)).reversed());   // stable
        return l;
    }

    // the smaller pile first, so that an item ends up in one system over time
    @Override public long extract(SKey key, long n, Player who) {
        List<Part> l = byAmount(key);
        long got = 0;
        for (int i = l.size() - 1; i >= 0 && got < n; i--)
            try { got += Math.max(0, l.get(i).source.extract(key, n - got, who)); } catch (RuntimeException ignored) {}   // keep what the others gave
        return got;
    }

    @Override public long insert(ItemStack stack, Player who) {
        if (stack.isEmpty()) return 0;
        int n = stack.getCount();
        long in = 0;
        for (Part p : byAmount(SKey.of(stack))) {
            if (in >= n) break;
            try { in += Math.max(0, p.source.insert(stack.copyWithCount((int) (n - in)), who)); } catch (RuntimeException ignored) {}
        }
        return in;
    }

    @Override public void locate(SKey key, List<Spot> out) {
        Set<GlobalPos> pos = sharedPos();
        for (Part p : parts) {
            List<Spot> l = new ArrayList<>();
            try { p.source.locate(key, l); } catch (RuntimeException ignored) {}
            for (Spot s : l) { s.source = p.name; if (s.kind.equals("external") && pos.contains(s.pos)) s.shared = true; }
            out.addAll(l);
        }
    }

    @Override public void externals(Set<GlobalPos> only, Map<GlobalPos, Map<SKey, Long>> out) {
        for (Part p : parts) p.source.externals(only, out);
    }
}
