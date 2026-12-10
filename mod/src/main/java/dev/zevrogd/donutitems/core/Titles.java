package dev.zevrogd.donutitems.core;

import java.util.Locale;

/** Decides whether a container title is a page of the main Auction House. */
public final class Titles {
    private Titles() {}

    /**
     * "Auction (Page 1)", "Auction (Page 12)" and test chests named "AUCTION PAGE 1" qualify.
     * Menus such as "Your Auction Listings" do not: they start differently and have no page number.
     */
    public static boolean isAuctionPage(String title) {
        if (title == null) return false;
        String t = title.trim().toLowerCase(Locale.ROOT);
        return t.startsWith("auction") && t.contains("page");
    }
}
