package dev.zevrogd.donutitems.core;

import java.util.Locale;

/** Turns what a player types ("emerald", "Netherite Ingot", "minecraft:diamond") into an item id, or null if it is not one. */
public final class ItemIds {
    private ItemIds() {}

    public static String normalize(String typed) {
        if (typed == null) return null;
        String id = typed.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "_");
        if (id.isEmpty()) return null;
        if (!id.contains(":")) id = "minecraft:" + id;
        if (id.length() > 80 || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) return null;
        return id;
    }
}
