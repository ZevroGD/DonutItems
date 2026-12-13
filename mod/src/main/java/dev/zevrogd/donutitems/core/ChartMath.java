package dev.zevrogd.donutitems.core;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parsing and maths for the in-game price chart. No Minecraft types. */
public final class ChartMath {
    public record Point(long at, double price) {}

    /** One hourly candle. Only the Donut API series carries these; mod series are plain points. */
    public record Candle(long at, double o, double h, double l, double c) {}

    /** What one history response holds. {@code candles} is empty unless every point had open/high/low/close. */
    public record Data(List<Point> points, List<Candle> candles) {}

    // The Worker writes each point as {"at":...,"price":...,...}
    private static final Pattern POINT = Pattern.compile(
            "\"at\"\\s*:\\s*(\\d+)\\s*,\\s*\"price\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)");

    private static final String NUM = "(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)";
    // {"at":...,"price":...,"o":...,"h":...,"l":...,"c":...}  (the Worker writes them in this order)
    private static final Pattern CANDLE = Pattern.compile(
            "\"at\"\\s*:\\s*(\\d+)\\s*,\\s*\"price\"\\s*:\\s*" + NUM
                    + "\\s*,\\s*\"o\"\\s*:\\s*" + NUM + "\\s*,\\s*\"h\"\\s*:\\s*" + NUM
                    + "\\s*,\\s*\"l\"\\s*:\\s*" + NUM + "\\s*,\\s*\"c\"\\s*:\\s*" + NUM);

    private ChartMath() {}

    public static Data parseData(String json) {
        List<Point> points = parse(json);
        List<Candle> candles = new java.util.ArrayList<>();
        Matcher m = CANDLE.matcher(json == null ? "" : json);
        while (m.find()) {
            candles.add(new Candle(Long.parseLong(m.group(1)), Double.parseDouble(m.group(3)), Double.parseDouble(m.group(4)),
                    Double.parseDouble(m.group(5)), Double.parseDouble(m.group(6))));
        }
        // Partial candle data would misalign with the points, so it counts as none.
        return new Data(points, candles.size() == points.size() ? candles : List.of());
    }

    /** Merges neighbouring candles until there are at most {@code max}: first open, last close, highest high, lowest low. */
    public static List<Candle> bucket(List<Candle> in, int max) {
        if (max < 1 || in.size() <= max) return in;
        int group = (in.size() + max - 1) / max;
        List<Candle> out = new java.util.ArrayList<>();
        for (int i = 0; i < in.size(); i += group) {
            List<Candle> part = in.subList(i, Math.min(in.size(), i + group));
            double h = -Double.MAX_VALUE;
            double l = Double.MAX_VALUE;
            for (Candle c : part) {
                h = Math.max(h, c.h());
                l = Math.min(l, c.l());
            }
            out.add(new Candle(part.get(0).at(), part.get(0).o(), h, l, part.get(part.size() - 1).c()));
        }
        return out;
    }

    /** The point closest in time to {@code t}. The list must not be empty. */
    public static Point nearest(List<Point> points, long t) {
        Point best = points.get(0);
        for (Point p : points) {
            if (Math.abs(p.at() - t) < Math.abs(best.at() - t)) best = p;
        }
        return best;
    }

    public static List<Point> parse(String json) {
        List<Point> out = new java.util.ArrayList<>();
        Matcher m = POINT.matcher(json == null ? "" : json);
        while (m.find()) out.add(new Point(Long.parseLong(m.group(1)), Double.parseDouble(m.group(2))));
        return out;
    }

    /** One value per pixel column, linearly interpolated over time. Needs at least two points and two columns. */
    public static double[] sampleColumns(List<Point> points, int columns) {
        double[] out = new double[columns];
        long t0 = points.get(0).at();
        long t1 = points.get(points.size() - 1).at();
        int idx = 0;
        for (int c = 0; c < columns; c++) {
            long t = t0 + Math.round((t1 - t0) * (c / (double) (columns - 1)));
            while (idx < points.size() - 2 && points.get(idx + 1).at() < t) idx++;
            Point a = points.get(idx);
            Point b = points.get(idx + 1);
            double span = b.at() - a.at();
            double f = span <= 0 ? 1 : Math.min(1, Math.max(0, (t - a.at()) / span));
            out[c] = a.price() + (b.price() - a.price()) * f;
        }
        return out;
    }

    /** 1250 -> 1.25K, 3_200_000 -> 3.2M, 12.5 -> 12.5 */
    public static String compact(double v) {
        double abs = Math.abs(v);
        if (abs >= 1e9) return trim(v / 1e9) + "B";
        if (abs >= 1e6) return trim(v / 1e6) + "M";
        if (abs >= 1e3) return trim(v / 1e3) + "K";
        return trim(v);
    }

    private static String trim(double v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        s = s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
        return s;
    }
}
