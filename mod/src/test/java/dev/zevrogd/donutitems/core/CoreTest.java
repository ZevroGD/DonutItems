package dev.zevrogd.donutitems.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CoreTest {
    @Test
    void parsesARealListing() {
        // Lines copied from a real DonutSMP dump (Donut's Auctions reference data).
        var p = LoreParser.parse(List.of("Chainmail Boots", "Price: $100", "Seller: .Mythical6142", "Time Left: 23h 56m 23s", "Worth: $15"));
        assertEquals(100, p.price());
        assertEquals(".Mythical6142", p.seller());
        assertEquals(23 * 3600 + 56 * 60 + 23, p.ttlSeconds());
        assertEquals(15, p.worth());
        assertEquals("", p.variant());
    }

    @Test
    void parsesCompactPricesAndFormatCodes() {
        assertEquals(1750, LoreParser.parseMoney("$1.75k"));
        assertEquals(2_500_000, LoreParser.parseMoney(" $2.5M "));
        assertEquals(1250, LoreParser.parseMoney("$1,250"));
        assertEquals(3_000_000_000L, LoreParser.parseMoney("$3B"));
        assertEquals(-1, LoreParser.parseMoney("free"));
        assertEquals(-1, LoreParser.parseMoney(null));
        var p = LoreParser.parse(List.of("Map", "\u00a7fPrice: \u00a7a$5", "\u00a7fSeller: \u00a7aTheromba", "\u00a7fTime Left: \u00a7a2h", "\u00a77Worth: \u00a7a$1"));
        assertEquals(5, p.price());
        assertEquals("Theromba", p.seller());
        assertEquals(7200, p.ttlSeconds());
    }

    @Test
    void durationsAndEdgeCases() {
        assertEquals(86400 + 3600 + 60 + 1, LoreParser.parseDuration("1d 1h 1m 1s"));
        assertEquals(-1, LoreParser.parseDuration("soon"));
        assertEquals("", LoreParser.parse(List.of("Dirt", "Price: $5", "Time Left: 1h")).seller(), "seller is optional now");
        assertNull(LoreParser.parse(List.of("Dirt", "Seller: a", "Time Left: 1h")), "no price");
        assertEquals(-1, LoreParser.parse(List.of("Dirt", "Price: $5", "Seller: a")).ttlSeconds(), "time left is optional now");
        assertNull(LoreParser.parse(List.of("Dirt")));
        assertNull(LoreParser.parse(null));
    }

    @Test
    void enchantsBecomeTheVariant() {
        var p = LoreParser.parse(List.of("Enchanted Book", "Lunge III", "Price: $81.6k", "Seller: x", "Time Left: 3h"));
        assertEquals("Lunge III", p.variant());
        assertEquals(81600, p.price());
    }

    @Test
    void keyMatchesTheServersIdea() {
        var a = new Listing("minecraft:dirt", "Dirt", "", 64, 64, 100, "Bob", 10, -1);
        var b = new Listing("minecraft:dirt", "Dirt", "", 64, 64, 100, "BOB", 99, 5);
        var c = new Listing("minecraft:dirt", "Dirt", "", 64, 64, 101, "Bob", 10, -1);
        assertEquals(a.key(), b.key());
        assertNotEquals(a.key(), c.key());
    }

    @Test
    void jsonBatchIsValidAndEscaped() {
        var l = new Listing("minecraft:dirt", "Di\"rt\n", "", 1, 64, 5, "Bob", 60, -1);
        String json = Json.batch("0.2.0", "26.3", true, "Steve_1", List.of(l));
        assertTrue(json.startsWith("{\"v\":1,\"mod\":\"0.2.0\",\"mc\":\"26.3\",\"public\":true,\"name\":\"Steve_1\""));
        assertTrue(json.contains("\"name\":\"Di\\\"rt\\n\""));
        assertTrue(!json.contains("worth"));
        assertTrue(json.contains("\"max\":64"));
        String anon = Json.batch("0.2.0", "26.3", false, "Steve_1", List.of(l));
        assertTrue(!anon.contains("Steve_1") && !anon.contains("public"));
    }

    @Test
    void chartParsingAndSampling() {
        String body = "{\"points\":[{\"at\":1000,\"price\":10,\"o\":10},{\"at\":3000,\"price\":30.5,\"n\":2}]}";
        var pts = ChartMath.parse(body);
        assertEquals(2, pts.size());
        assertEquals(30.5, pts.get(1).price());
        double[] cols = ChartMath.sampleColumns(pts, 3);
        assertEquals(10, cols[0]);
        assertEquals(20.25, cols[1]);
        assertEquals(30.5, cols[2]);
        assertEquals(0, ChartMath.parse(null).size());
    }

    @Test
    void compactNumbers() {
        assertEquals("1.25K", ChartMath.compact(1250));
        assertEquals("3.2M", ChartMath.compact(3_200_000));
        assertEquals("12.5", ChartMath.compact(12.5));
        assertEquals("50", ChartMath.compact(50));
        assertEquals("2B", ChartMath.compact(2e9));
    }

    @Test
    void parsesTheCurrentPriceOnlyTooltip() {
        // What the real Auction screen shows now: item name and a bare price line.
        var p = LoreParser.parse(List.of("Pale Oak Sign", "$ 7.7K"));
        assertEquals(7700, p.price());
        assertEquals("", p.seller());
        assertEquals(-1, p.ttlSeconds());
        assertEquals(-1, p.worth());
        assertEquals("", p.variant());
        assertEquals(1234, LoreParser.parse(List.of("Dirt", "$1,234")).price());
        assertEquals(1_500_000, LoreParser.parse(List.of("Dirt", "$ 1.5M")).price());
    }

    @Test
    void priceOnlyTooltipKeepsEnchantsAsVariantAndIgnoresNonListings() {
        var p = LoreParser.parse(List.of("Enchanted Book", "Lunge III", "$ 81.6K"));
        assertEquals(81600, p.price());
        assertEquals("Lunge III", p.variant());
        assertNull(LoreParser.parse(List.of("Hopper", "Click to filter")), "a button has no price");
        assertNull(LoreParser.parse(List.of("Balance", "Your balance: $68.5M")), "a $ inside a sentence is not a price line");
        assertNull(LoreParser.parse(List.of("Dirt", "$ free")));
    }

    @Test
    void labelledPriceStillWinsOverABareOne() {
        var p = LoreParser.parse(List.of("Chainmail Boots", "Price: $100", "Worth: $15", "Seller: .Bob", "Time Left: 1h"));
        assertEquals(100, p.price());
        assertEquals(15, p.worth());
        assertEquals(".Bob", p.seller());
    }

    @Test
    void jsonOmitsUnknownSellerAndTime() {
        var l = new Listing("minecraft:dirt", "Dirt", "", 1, 64, 5, "", -1, -1);
        String json = Json.batch("0.2.0", "26.3", false, null, List.of(l));
        assertTrue(!json.contains("seller") && !json.contains("ttl") && !json.contains("worth"), json);
        assertTrue(json.contains("\"price\":5"));
    }

    @Test
    void auctionTitles() {
        assertTrue(Titles.isAuctionPage("Auction (Page 1)"));
        assertTrue(Titles.isAuctionPage("Auction (Page 2)"));
        assertTrue(Titles.isAuctionPage("Auction (Page 37)"));
        assertTrue(Titles.isAuctionPage("AUCTION PAGE 1"));
        assertTrue(Titles.isAuctionPage("  auction (page 3)  "));
        assertTrue(!Titles.isAuctionPage("Your Auction Listings"));
        assertTrue(!Titles.isAuctionPage("Auction"));
        assertTrue(!Titles.isAuctionPage("Chest"));
        assertTrue(!Titles.isAuctionPage(null));
    }

    @Test
    void screensOpenedRightAfterABlockClickAreNotTheAuction() {
        long now = 1_000_000;
        assertTrue(OpenGuard.openedByBlock(now, now - 100), "chest opened 100 ms after a right-click");
        assertTrue(OpenGuard.openedByBlock(now, now - 1199));
        assertTrue(!OpenGuard.openedByBlock(now, now - 1200), "window is over");
        assertTrue(!OpenGuard.openedByBlock(now, now - 30_000), "/ah typed long after any block click");
        assertTrue(!OpenGuard.openedByBlock(now, 0), "no block click has happened yet");
        assertTrue(!OpenGuard.openedByBlock(now, now + 500), "a clock oddity must not block capture");
    }

    @Test
    void sellValueLineIsWorthNotAPrice() {
        // Inventory items show the server's sell value as "~$ 326.7". That is not an auction listing.
        assertNull(LoreParser.parse(List.of("Cobbled Deepslate", "~$ 326.7")));
        var p = LoreParser.parse(List.of("Pale Oak Sign", "$ 7.7K", "~$ 12"));
        assertEquals(7700, p.price());
        assertEquals(12, p.worth());
        assertEquals("", p.variant(), "the sell value must not leak into the variant");
    }

    @Test
    void itemIdsFromWhatPlayersType() {
        assertEquals("minecraft:emerald", ItemIds.normalize("Emerald"));
        assertEquals("minecraft:netherite_ingot", ItemIds.normalize("  netherite ingot "));
        assertEquals("minecraft:diamond", ItemIds.normalize("minecraft:diamond"));
        assertEquals("mymod:cool_thing/x", ItemIds.normalize("mymod:cool_thing/x"));
        assertNull(ItemIds.normalize(""));
        assertNull(ItemIds.normalize("   "));
        assertNull(ItemIds.normalize(null));
        assertNull(ItemIds.normalize("bad item!"));
        assertNull(ItemIds.normalize("x".repeat(90)));
    }

    @Test
    void wrapsTextToAWidth() {
        java.util.function.ToIntFunction<String> w = String::length; // one pixel per character
        assertEquals(List.of("aaa bbb", "ccc"), TextWrap.wrap("aaa bbb ccc", 7, w));
        assertEquals(List.of("abcd", "efgh", "ij"), TextWrap.wrap("abcdefghij", 4, w));
        assertEquals(List.of("hi", "there"), TextWrap.wrap("hi there", 5, w));
        assertEquals(List.of(), TextWrap.wrap("   ", 10, w));
        assertEquals(List.of(), TextWrap.wrap(null, 10, w));
        assertEquals(List.of("one two three"), TextWrap.wrap("one  two\nthree", 20, w));
    }

    @Test
    void candlesParseOnlyWhenEveryPointHasThem() {
        String full = "{\"points\":[{\"at\":1000,\"price\":5,\"o\":4,\"h\":6,\"l\":3,\"c\":5,\"n\":2},{\"at\":2000,\"price\":7,\"o\":5,\"h\":8,\"l\":5,\"c\":7,\"n\":null}]}";
        var d = ChartMath.parseData(full);
        assertEquals(2, d.points().size());
        assertEquals(2, d.candles().size());
        assertEquals(new ChartMath.Candle(1000, 4, 6, 3, 5), d.candles().get(0));
        String plain = "{\"points\":[{\"at\":1000,\"price\":5,\"n\":2},{\"at\":2000,\"price\":7,\"n\":1}]}";
        var p = ChartMath.parseData(plain);
        assertEquals(2, p.points().size());
        assertEquals(0, p.candles().size());
        assertEquals(0, ChartMath.parseData(null).points().size());
    }

    @Test
    void bucketsMergeCandlesAndNearestPicksTheClosestPoint() {
        var cs = List.of(new ChartMath.Candle(1, 10, 12, 9, 11), new ChartMath.Candle(2, 11, 15, 10, 14),
                new ChartMath.Candle(3, 14, 14, 8, 9), new ChartMath.Candle(4, 9, 10, 7, 8), new ChartMath.Candle(5, 8, 9, 6, 7));
        var b = ChartMath.bucket(cs, 2);
        assertEquals(2, b.size());
        assertEquals(new ChartMath.Candle(1, 10, 15, 8, 9), b.get(0));
        assertEquals(new ChartMath.Candle(4, 9, 10, 6, 7), b.get(1));
        assertEquals(5, ChartMath.bucket(cs, 9).size());
        var pts = List.of(new ChartMath.Point(0, 1), new ChartMath.Point(100, 2), new ChartMath.Point(200, 3));
        assertEquals(2, ChartMath.nearest(pts, 120).price());
        assertEquals(3, ChartMath.nearest(pts, 9999).price());
    }

    @Test
    void fuzzySearchSurvivesTyposAndWrongSpaces() {
        var all = List.of(new Fuzzy.Entry("minecraft:diamond_sword", "Diamond Sword"), new Fuzzy.Entry("minecraft:diamond", "Diamond"),
                new Fuzzy.Entry("minecraft:emerald", "Emerald"), new Fuzzy.Entry("minecraft:ender_pearl", "Ender Pearl"),
                new Fuzzy.Entry("minecraft:netherite_ingot", "Netherite Ingot"), new Fuzzy.Entry("minecraft:iron_ingot", "Iron Ingot"));
        assertEquals("minecraft:diamond", Fuzzy.search(all, "dimond", 3).get(0).id());
        assertEquals("minecraft:diamond", Fuzzy.search(all, "diamond", 3).get(0).id());
        assertEquals("minecraft:emerald", Fuzzy.search(all, "emrald", 3).get(0).id());
        assertEquals("minecraft:emerald", Fuzzy.search(all, "emreald", 3).get(0).id());
        assertEquals("minecraft:ender_pearl", Fuzzy.search(all, "enderpearl", 3).get(0).id());
        assertEquals("minecraft:netherite_ingot", Fuzzy.search(all, "netherit ingo", 3).get(0).id());
        assertEquals(2, Fuzzy.search(all, "ingot", 5).size());
        assertEquals(0, Fuzzy.search(all, "zzzzzz", 5).size());
        assertEquals(3, Fuzzy.search(all, "", 3).size());
    }
}
