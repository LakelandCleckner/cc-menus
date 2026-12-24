package io.github.lakelandcleckner.ccmenus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * Converts Lua values to NBT and back. A Lua table becomes a CompoundTag; its array part
 * (keys 1..n) is stored as a list of compounds {"v": value} under the key "#".
 */
public final class LuaNbt {
    public static final String ARR = "#";
    private LuaNbt() {}

    public static Tag toTag(Object o, int depth) {
        if (depth > 16) throw new IllegalArgumentException("table nested too deeply");
        if (o instanceof Boolean b) return ByteTag.valueOf(b);
        if (o instanceof Number n) return DoubleTag.valueOf(n.doubleValue());
        if (o instanceof String s) return StringTag.valueOf(s);
        if (o instanceof Map<?, ?> m) {
            CompoundTag c = new CompoundTag();
            Map<Integer, Object> arr = new HashMap<>();
            int max = 0;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                Object k = e.getKey();
                if (k instanceof Number n && n.doubleValue() == Math.floor(n.doubleValue()) && n.doubleValue() >= 1) {
                    int i = n.intValue();
                    arr.put(i, e.getValue());
                    max = Math.max(max, i);
                } else if (k instanceof String s) {
                    Tag t = toTag(e.getValue(), depth + 1);
                    if (t != null) c.put(s, t);
                }
            }
            if (max > 0) {
                ListTag l = new ListTag();
                for (int i = 1; i <= max; i++) {
                    CompoundTag w = new CompoundTag();
                    Object v = arr.get(i);
                    if (v != null) {
                        Tag t = toTag(v, depth + 1);
                        if (t != null) w.put("v", t);
                    }
                    l.add(w);
                }
                c.put(ARR, l);
            }
            return c;
        }
        return null;
    }

    public static Object toLua(Tag t) {
        if (t instanceof ByteTag b) return b.getAsByte() != 0;
        if (t instanceof NumericTag n) return n.getAsDouble();
        if (t instanceof StringTag s) return s.getAsString();
        if (t instanceof CompoundTag c) {
            Map<Object, Object> m = new HashMap<>();
            for (String k : c.getAllKeys()) {
                if (k.equals(ARR)) continue;
                m.put(k, toLua(c.get(k)));
            }
            List<Tag> arr = array(c);
            for (int i = 0; i < arr.size(); i++) if (arr.get(i) != null) m.put((double) (i + 1), toLua(arr.get(i)));
            return m;
        }
        return null;
    }

    /** The array part of a converted table, unwrapped (null for holes). */
    public static List<Tag> array(CompoundTag c) {
        List<Tag> out = new ArrayList<>();
        if (c == null || !c.contains(ARR, Tag.TAG_LIST)) return out;
        ListTag l = c.getList(ARR, Tag.TAG_COMPOUND);
        for (int i = 0; i < l.size(); i++) out.add(l.getCompound(i).get("v"));
        return out;
    }
}
