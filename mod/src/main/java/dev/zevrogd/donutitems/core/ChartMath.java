package dev.zevrogd.donutitems.core;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parsing and maths for the in-game price chart. No Minecraft types. */
public final class ChartMath {
    public record Point(long at, double price) {}

    // The Worker writes each point as {"at":...,"price":...,...}
    private static final Pattern POINT = Pattern.compile(
            "\"at\"\\s*:\\s*(\\d+)\\s*,\\s*\"price\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)");

    private ChartMath() {}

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
