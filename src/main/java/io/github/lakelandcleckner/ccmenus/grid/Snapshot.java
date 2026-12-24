package io.github.lakelandcleckner.ccmenus.grid;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** What a grid shows: stored counts plus items that can be autocrafted. */
public final class Snapshot {
    public final Map<SKey, Long> counts = new LinkedHashMap<>();
    public final Set<SKey> craft = new HashSet<>();
    public static final Snapshot EMPTY = new Snapshot();
}
