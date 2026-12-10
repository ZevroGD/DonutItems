package dev.zevrogd.donutitems.core;

import java.util.Locale;

/** One Auction House listing as read from the screen. No Minecraft types, so it is easy to test. */
public record Listing(String item, String name, String variant, int count, int maxStack, long price, String seller, long ttlSeconds, long worth) {
    /** Identity used to avoid sending the same listing twice. Matches what the server treats as the same listing. */
    public String key() {
        return item + "|" + variant + "|" + seller.toLowerCase(Locale.ROOT) + "|" + price + "|" + count;
    }
}
