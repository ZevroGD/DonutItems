package dev.zevrogd.donutitems.core;

import java.util.List;

/** Tiny JSON writer for the upload batch. Avoids pulling in a JSON library for one payload. */
public final class Json {
    private Json() {}

    public static String quote(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"').toString();
    }

    public static String batch(String modVersion, String mcVersion, boolean publicName, String playerName, List<Listing> listings) {
        StringBuilder sb = new StringBuilder(listings.size() * 160 + 120);
        sb.append("{\"v\":1,\"mod\":").append(quote(modVersion)).append(",\"mc\":").append(quote(mcVersion));
        if (publicName && playerName != null && !playerName.isEmpty()) {
            sb.append(",\"public\":true,\"name\":").append(quote(playerName));
        }
        sb.append(",\"listings\":[");
        boolean first = true;
        for (Listing l : listings) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"item\":").append(quote(l.item()))
              .append(",\"name\":").append(quote(l.name()))
              .append(",\"variant\":").append(quote(l.variant()))
              .append(",\"count\":").append(l.count())
              .append(",\"max\":").append(l.maxStack())
              .append(",\"price\":").append(l.price());
            if (!l.seller().isEmpty()) sb.append(",\"seller\":").append(quote(l.seller()));
            if (l.ttlSeconds() >= 0) sb.append(",\"ttl\":").append(l.ttlSeconds());
            if (l.worth() >= 0) sb.append(",\"worth\":").append(l.worth());
            sb.append('}');
        }
        return sb.append("]}").toString();
    }
}
