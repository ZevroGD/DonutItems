package dev.zevrogd.donutitems.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Typo-tolerant item search: "dimond" finds Diamond, "enderpearl" finds Ender Pearl, "ingot" finds every ingot. */
public final class Fuzzy {
    public record Entry(String id, String name) {}

    private record Scored(Entry entry, double score) {}

    private Fuzzy() {}

    public static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** The best matches first. An empty query returns the first {@code limit} entries as they are. */
    public static List<Entry> search(List<Entry> all, String query, int limit) {
        String q = normalize(query);
        if (q.isEmpty()) return new ArrayList<>(all.subList(0, Math.min(limit, all.size())));
        String[] tokens = q.split(" ");
        String joined = q.replace(" ", "");
        List<Scored> scored = new ArrayList<>();
        for (Entry e : all) {
            double s = score(e, q, tokens, joined);
            if (s >= 0) scored.add(new Scored(e, s));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).thenComparingInt(x -> x.entry().name().length()));
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, scored.size()); i++) out.add(scored.get(i).entry());
        return out;
    }

    private static double score(Entry e, String q, String[] tokens, String joined) {
        String name = normalize(e.name());
        String id = normalize(e.id().substring(e.id().indexOf(':') + 1));
        if (name.equals(q) || id.equals(q)) return 0;
        if (name.startsWith(q) || id.startsWith(q)) return 10 + name.length() * 0.01;
        String[] words = (name + " " + id).split(" ");

        boolean allPrefix = true;
        for (String t : tokens) {
            boolean found = false;
            for (String w : words) {
                if (w.startsWith(t)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                allPrefix = false;
                break;
            }
        }
        if (allPrefix) return 20 + name.length() * 0.01;
        int at = name.indexOf(q);
        if (at < 0) at = id.indexOf(q);
        if (at >= 0) return 30 + at + name.length() * 0.01;

        double total = 0;
        boolean ok = true;
        for (String t : tokens) {
            double best = Double.MAX_VALUE;
            for (String w : words) {
                double d = distance(t, w);
                if (w.length() > t.length()) d = Math.min(d, distance(t, w.substring(0, t.length())) + 0.5);
                best = Math.min(best, d);
            }
            if (best > allowed(t.length())) {
                ok = false;
                break;
            }
            total += best;
        }
        if (ok) return 100 + total * 10;

        // The spaces may be wrong ("enderpearl", "net herite")
        String nameJoined = name.replace(" ", "");
        double d = distance(joined, nameJoined);
        if (nameJoined.length() > joined.length()) d = Math.min(d, distance(joined, nameJoined.substring(0, joined.length())) + 0.5);
        if (d <= allowed(joined.length())) return 150 + d * 10;
        return -1;
    }

    private static int allowed(int length) {
        return length <= 2 ? 0 : length <= 4 ? 1 : length <= 7 ? 2 : 3;
    }

    /** Edit distance where swapping two neighbouring letters counts as one mistake. */
    static int distance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) d[i][0] = i;
        for (int j = 0; j <= b.length(); j++) d[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[a.length()][b.length()];
    }
}
