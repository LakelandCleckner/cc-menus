package io.github.lakelandcleckner.ccmenus;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/** Read helpers for a layout (a converted Lua table), shared by server and client. */
public final class Layout {
    private Layout() {}

    public static final int[] CC_PALETTE = {
        0xF0F0F0, 0xF2B233, 0xE57FD8, 0x99B2F2, 0xDEDE6C, 0x7FCC19, 0xF2B2CC, 0x4C4C4C,
        0x999999, 0x4C99B2, 0xB266E5, 0x3366CC, 0x7F664C, 0x57A64E, 0xCC4C4C, 0x111111 };

    public static List<CompoundTag> widgets(CompoundTag layout) {
        List<CompoundTag> out = new ArrayList<>();
        for (Tag t : LuaNbt.array(layout)) if (t instanceof CompoundTag c) out.add(c);
        if (layout.contains("widgets", Tag.TAG_COMPOUND))
            for (Tag t : LuaNbt.array(layout.getCompound("widgets"))) if (t instanceof CompoundTag c) out.add(c);
        return out;
    }

    public static CompoundTag find(CompoundTag layout, String id) {
        for (CompoundTag w : widgets(layout)) if (id.equals(str(w, "id", null))) return w;
        return null;
    }

    public static String str(CompoundTag c, String k, String def) {
        Tag t = c.get(k);
        if (t instanceof StringTag s) return s.getAsString();
        if (t instanceof NumericTag n) {
            double d = n.getAsDouble();
            return d == Math.floor(d) && Math.abs(d) < 1e15 ? Long.toString((long) d) : Double.toString(d);
        }
        return def;
    }

    public static double num(CompoundTag c, String k, double def) {
        Tag t = c.get(k);
        if (t instanceof NumericTag n) return n.getAsDouble();
        if (t instanceof StringTag s) { try { return Double.parseDouble(s.getAsString()); } catch (NumberFormatException ignored) {} }
        return def;
    }

    public static int i(CompoundTag c, String k, int def) { return (int) Math.round(num(c, k, def)); }

    public static boolean bool(CompoundTag c, String k, boolean def) {
        Tag t = c.get(k);
        if (t instanceof NumericTag n) return n.getAsDouble() != 0; // ByteTag is numeric too
        return def;
    }

    /** Colours: 0xRRGGBB, 0xAARRGGBB, "#rrggbb", "#aarrggbb", or a CC colours.* constant. */
    public static int color(CompoundTag c, String k, int def) {
        Tag t = c.get(k);
        if (t instanceof NumericTag n) {
            long v = (long) n.getAsDouble();
            if (v > 0 && v <= 0x8000 && Long.bitCount(v) == 1) return 0xFF000000 | CC_PALETTE[Long.numberOfTrailingZeros(v)];
            if (v <= 0xFFFFFF) return 0xFF000000 | (int) v;
            return (int) v;
        }
        if (t instanceof StringTag s) {
            String h = s.getAsString().trim();
            if (h.startsWith("#")) h = h.substring(1);
            try {
                long v = Long.parseLong(h, 16);
                return h.length() <= 6 ? 0xFF000000 | (int) v : (int) v;
            } catch (NumberFormatException ignored) {}
        }
        return def;
    }

    /** Strings in a Lua list field (e.g. tabs = {"A", "B"} or {{text="A"}, ...}). */
    public static List<Tag> list(CompoundTag c, String k) {
        return c.contains(k, Tag.TAG_COMPOUND) ? LuaNbt.array(c.getCompound(k)) : new ArrayList<>();
    }

    public static List<String> lines(CompoundTag c, String k) {
        List<String> out = new ArrayList<>();
        Tag t = c.get(k);
        if (t instanceof StringTag s) { for (String l : s.getAsString().split("\n")) out.add(l); }
        else if (t instanceof CompoundTag cc) for (Tag e : LuaNbt.array(cc)) if (e instanceof StringTag s) out.add(s.getAsString());
        return out;
    }

    /** First widget of a type ("tabs" drives the "page" field of other widgets). */
    public static CompoundTag first(CompoundTag layout, String type) {
        for (CompoundTag w : widgets(layout)) if (type.equals(str(w, "type", ""))) return w;
        return null;
    }
}
