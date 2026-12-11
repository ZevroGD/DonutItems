package dev.zevrogd.donutitems.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads an Auction House tooltip (as plain text lines, first line = item name).
 * Two formats have been seen on DonutSMP. A newer, minimal one shows only the price:
 * <pre>
 * Pale Oak Sign
 * $ 7.7K
 * </pre>
 * An older one (February data) also had labels, a seller and a time left:
 * <pre>
 * Chainmail Boots
 * Price: $100
 * Seller: .Mythical6142
 * Time Left: 23h 56m 23s
 * Worth: $15
 * </pre>
 * Prices may be compact ($1.75k, $2.5M), so large prices are approximate.
 */
public final class LoreParser {
    public record Parsed(long price, String seller, long ttlSeconds, long worth, String variant) {}

    private static final Pattern MONEY = Pattern.compile("^(\\d+(?:\\.\\d+)?)([kmbt]?)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DURATION = Pattern.compile("(\\d+)\\s*([dhms])", Pattern.CASE_INSENSITIVE);
    /** A line that is just a price, like "$ 7.7K" or "$1,234". */
    private static final Pattern BARE_PRICE = Pattern.compile("^\\$\\s*\\d.*");
    /** The server's sell value shown on inventory items, like "~$ 326.7". Not an auction price. */
    private static final Pattern SELL_VALUE = Pattern.compile("^~\\s*\\$\\s*\\d.*");
    private static final Pattern FORMAT_CODES = Pattern.compile("\u00a7.");

    private LoreParser() {}

    /** Returns null unless a price is present. Seller ("") and time left (-1) are optional. */
    public static Parsed parse(List<String> lines) {
        if (lines == null || lines.size() < 2) return null;
        long price = -1;
        long worth = -1;
        long ttl = -1;
        String seller = null;
        List<String> rest = new ArrayList<>();

        for (int i = 1; i < lines.size(); i++) {
            String line = clean(lines.get(i));
            if (line.isEmpty()) continue;
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.startsWith("price:")) {
                price = parseMoney(line.substring(6));
            } else if (lower.startsWith("seller:")) {
                seller = line.substring(7).trim();
            } else if (lower.startsWith("time left:")) {
                ttl = parseDuration(line.substring(10));
            } else if (lower.startsWith("worth:")) {
                worth = parseMoney(line.substring(6));
            } else if (SELL_VALUE.matcher(line).matches()) {
                worth = parseMoney(line.substring(1));
            } else if (price <= 0 && BARE_PRICE.matcher(line).matches() && parseMoney(line) > 0) {
                price = parseMoney(line);
            } else {
                rest.add(line);
            }
        }
        if (price <= 0) return null;
        if (seller == null) seller = "";

        String variant = String.join(" | ", rest);
        if (variant.length() > 200) variant = variant.substring(0, 200);
        return new Parsed(price, seller, ttl, worth, variant);
    }

    /** "$1,250" -> 1250, "$1.75k" -> 1750, "$2.5M" -> 2500000. Returns -1 when it is not a price. */
    public static long parseMoney(String text) {
        if (text == null) return -1;
        String t = clean(text).replace("$", "").replace(",", "").replace(" ", "");
        Matcher m = MONEY.matcher(t);
        if (!m.matches()) return -1;
        double value = Double.parseDouble(m.group(1));
        double mult = switch (m.group(2).toLowerCase(Locale.ROOT)) {
            case "k" -> 1e3;
            case "m" -> 1e6;
            case "b" -> 1e9;
            case "t" -> 1e12;
            default -> 1;
        };
        double result = Math.round(value * mult);
        return result > 9.0e12 ? -1 : (long) result;
    }

    /** "23h 56m 23s" -> seconds. Returns -1 when nothing could be read. */
    public static long parseDuration(String text) {
        if (text == null) return -1;
        Matcher m = DURATION.matcher(text);
        long total = 0;
        boolean any = false;
        while (m.find()) {
            any = true;
            long n = Long.parseLong(m.group(1));
            total += switch (m.group(2).toLowerCase(Locale.ROOT)) {
                case "d" -> n * 86400;
                case "h" -> n * 3600;
                case "m" -> n * 60;
                default -> n;
            };
        }
        return any ? total : -1;
    }

    static String clean(String s) {
        return FORMAT_CODES.matcher(s == null ? "" : s).replaceAll("").replace('\u00a0', ' ').trim();
    }
}
