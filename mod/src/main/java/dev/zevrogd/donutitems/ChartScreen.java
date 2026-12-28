package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.ChartMath;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The price chart: a header with the item and its latest price, series and range buttons, a line chart with a price axis on
 * the right, a dashed latest-price line with its tag, a hover crosshair that shows the exact time and price, an optional
 * 20-point moving average and a strip with low, high and average. Drawing goes through {@link Painter}, shared by all versions.
 */
final class ChartScreen extends PaintScreen {
    private static final int MA_COLOR = 0xFFD58BF0;
    private static final int TAG_BG = 0xFF2A3328;
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private final Screen parent;
    private final String item;
    private volatile List<ChartMath.Point> points = List.of();
    private volatile String message = "Loading...";
    private int hours = 168;
    private String series = "api";
    private boolean movingAverage = false;

    private int cx;
    private int cw;
    private final int[][] seriesRects = new int[3][];
    private final int[][] rangeRects = new int[3][];
    private static final String[] SERIES = {"api", "full", "single"};
    private static final int[] RANGES = {24, 168, 720};

    ChartScreen(Screen parent, String item) {
        super(Component.literal("DonutItems chart"));
        this.parent = parent;
        this.item = item;
    }

    @Override
    protected void init() {
        cw = this.width - 16;
        cx = 8;
        int y = 44;
        int gap = 3;
        int rangeW = 34;
        int maW = 30;
        int rightW = 3 * rangeW + maW + 3 * gap;
        int seriesW = Math.max(40, (cw - rightW - 8 - 2 * gap) / 3);
        boolean shortNames = seriesW < 66;
        String[] seriesLabels = shortNames ? new String[] {"All", "Stack", "Single"} : new String[] {"All listings", "Full stack", "Single"};
        int x = cx;
        for (int i = 0; i < 3; i++) {
            final String key = SERIES[i];
            addRenderableWidget(Button.builder(Component.literal(seriesLabels[i]), b -> { series = key; load(); })
                    .bounds(x, y, seriesW, 20).build());
            seriesRects[i] = new int[] {x, y, seriesW};
            x += seriesW + gap;
        }
        String[] rangeLabels = {"24H", "7D", "30D"};
        x = cx + cw - rightW;
        for (int i = 0; i < 3; i++) {
            final int h = RANGES[i];
            addRenderableWidget(Button.builder(Component.literal(rangeLabels[i]), b -> { hours = h; load(); })
                    .bounds(x, y, rangeW, 20).build());
            rangeRects[i] = new int[] {x, y, rangeW};
            x += rangeW + gap;
        }
        addRenderableWidget(Button.builder(Component.literal("MA"), b -> movingAverage = !movingAverage)
                .bounds(x, y, maW, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(this.width / 2 - 40, this.height - 26, 80, 20).build());
        load();
    }

    private void load() {
        int h = hours;
        String s = series;
        message = "Loading...";
        points = List.of();
        PriceClient.history(item, h, s).whenComplete((list, error) -> this.minecraft.execute(() -> {
            if (h != hours || !s.equals(series)) return; // the player already picked something else
            if (error != null) {
                message = "Could not load prices";
            } else {
                points = list.points();
                message = list.points().isEmpty() ? "No player reports for this item yet" : "";
            }
        }));
    }

    @Override
    public void onClose() {
        Compat.openScreen(this.minecraft, parent);
    }

    // ---------------------------------------------------------------- painting

    @Override
    protected void paint(Painter p) {
        List<ChartMath.Point> pts = points;
        boolean enough = pts.size() >= 2;
        double first = pts.isEmpty() ? 0 : pts.get(0).price();
        double last = pts.isEmpty() ? 0 : pts.get(pts.size() - 1).price();
        boolean up = last >= first;
        int trend = up ? Ui.UP : Ui.DOWN;
        String rangeName = hours == 24 ? "24h" : hours == 168 ? "7d" : "30d";

        // header
        p.fill(cx, 8, cx + cw, 38, Ui.PANEL);
        p.fill(cx, 8, cx + cw, 10, Ui.GREEN);
        p.item(Actions.stackOf(item), cx + 8, 15);
        p.text(Actions.displayName(item), cx + 30, 13, Ui.TEXT);
        p.text(item.replace("minecraft:", ""), cx + 30, 24, Ui.MUTED);
        if (!pts.isEmpty()) {
            String price = ChartMath.compact(last);
            p.text(price, cx + cw - 8 - p.width(price), 13, Ui.GREEN);
            if (enough && first > 0) {
                double change = (last - first) / first * 100.0;
                String text = (change >= 0 ? "+" : "") + String.format(Locale.ROOT, "%.1f", change) + "% " + rangeName;
                p.text(text, cx + cw - 8 - p.width(text), 24, trend);
            }
        }

        // underline the selected series and range button
        for (int i = 0; i < 3; i++) {
            if (seriesRects[i] != null && SERIES[i].equals(series)) p.fill(seriesRects[i][0], 65, seriesRects[i][0] + seriesRects[i][2], 67, Ui.GREEN);
            if (rangeRects[i] != null && RANGES[i] == hours) p.fill(rangeRects[i][0], 65, rangeRects[i][0] + rangeRects[i][2], 67, Ui.GREEN);
        }

        // chart box
        int x0 = cx;
        int y0 = 70;
        int x1 = cx + cw;
        int y1 = this.height - 46;
        if (x1 - x0 < 120 || y1 - y0 < 70) return;
        p.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, Ui.LINE);
        p.fill(x0, y0, x1, y1, Ui.PANEL);

        if (!enough) {
            String text = pts.isEmpty() ? message : "Only one data point so far: " + ChartMath.compact(last);
            p.text(text, (x0 + x1) / 2 - p.width(text) / 2, (y0 + y1) / 2 - 4, Ui.MUTED);
            return;
        }

        int px0 = x0 + 6;
        int px1 = x1 - 44;
        int py0 = y0 + 16;
        int py1 = y1 - 14;
        int columns = px1 - px0;
        if (columns < 40 || py1 - py0 < 20) return;

        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        double sum = 0;
        for (ChartMath.Point pt : pts) {
            min = Math.min(min, pt.price());
            max = Math.max(max, pt.price());
            sum += pt.price();
        }
        double low = min;
        double high = max;
        double pad = Math.max((max - min) * 0.1, max * 0.01);
        min = Math.max(0, min - pad);
        max += pad;
        double range = Math.max(max - min, 1e-9);
        long t0 = pts.get(0).at();
        long t1 = pts.get(pts.size() - 1).at();
        long span = Math.max(1, t1 - t0);

        // grid, price axis on the right, time axis at the bottom
        for (int i = 0; i <= 4; i++) {
            int gy = priceY(min + range * i / 4.0, min, range, py0, py1);
            dashedH(p, px0, px1, gy, Ui.LINE);
            p.text(ChartMath.compact(min + range * i / 4.0), px1 + 5, gy - 4, Ui.MUTED);
        }
        DateTimeFormatter axis = hours <= 24 ? DAY_TIME : DAY;
        for (int i = 0; i <= 3; i++) {
            int gx = px0 + (int) ((columns - 1) * (i / 3.0));
            if (i > 0 && i < 3) dashedV(p, gx, py0, py1, Ui.LINE);
            String label = axis.format(Instant.ofEpochMilli(t0 + (long) (span * (i / 3.0))).atZone(ZoneId.systemDefault()));
            int lx = Math.max(px0, Math.min(px1 - p.width(label), gx - p.width(label) / 2));
            p.text(label, lx, py1 + 4, Ui.MUTED);
        }

        // latest price: dashed line and a tag on the axis
        int lastY = priceY(last, min, range, py0, py1);
        dashedH(p, px0, px1, lastY, trend);

        // the price line
        double[] values = ChartMath.sampleColumns(pts, columns);
        drawLine(p, values, px0, min, range, py0, py1, Ui.GREEN);
        if (movingAverage) {
            List<ChartMath.Point> ma = new ArrayList<>();
            for (int i = 0; i < pts.size(); i++) {
                double total = 0;
                int from = Math.max(0, i - 19);
                for (int j = from; j <= i; j++) total += pts.get(j).price();
                ma.add(new ChartMath.Point(pts.get(i).at(), total / (i - from + 1)));
            }
            drawLine(p, ChartMath.sampleColumns(ma, columns), px0, min, range, py0, py1, MA_COLOR);
        }
        tag(p, ChartMath.compact(last), px1 + 2, lastY, trend, 0xFF0B0E0A);

        // top line: range summary, or the exact point under the pointer
        boolean inside = hoverX >= px0 && hoverX < px1 && hoverY >= py0 - 8 && hoverY <= py1 + 8;
        if (inside) {
            long t = t0 + Math.round(span * ((hoverX - px0) / (double) Math.max(1, columns - 1)));
            ChartMath.Point near = ChartMath.nearest(pts, t);
            int curX = px0 + (int) Math.round((near.at() - t0) / (double) span * (columns - 1));
            int curY = priceY(near.price(), min, range, py0, py1);
            dashedV(p, curX, py0, py1, Ui.MUTED);
            dashedH(p, px0, px1, curY, Ui.MUTED);
            p.fill(curX - 2, curY - 2, curX + 3, curY + 3, Ui.TEXT);
            tag(p, ChartMath.compact(near.price()), px1 + 2, curY, TAG_BG, Ui.TEXT);
            String when = DAY_TIME.format(Instant.ofEpochMilli(near.at()).atZone(ZoneId.systemDefault()));
            int wx = Math.max(px0, Math.min(px1 - p.width(when) - 6, curX - p.width(when) / 2 - 3));
            p.fill(wx, py1 + 2, wx + p.width(when) + 6, py1 + 13, TAG_BG);
            p.text(when, wx + 3, py1 + 4, Ui.TEXT);
            int x = x0 + 6;
            p.text(when, x, y0 + 4, Ui.MUTED);
            p.text(ChartMath.compact(near.price()), x + p.width(when) + 8, y0 + 4, Ui.GREEN);
        } else {
            int x = x0 + 6;
            int y = y0 + 4;
            x = seg(p, rangeName.toUpperCase(Locale.ROOT) + "  ", x, y, Ui.MUTED);
            x = seg(p, "O ", x, y, Ui.MUTED);
            x = seg(p, ChartMath.compact(first) + "  ", x, y, Ui.GREEN);
            x = seg(p, "H ", x, y, Ui.MUTED);
            x = seg(p, ChartMath.compact(high) + "  ", x, y, Ui.GREEN);
            x = seg(p, "L ", x, y, Ui.MUTED);
            x = seg(p, ChartMath.compact(low) + "  ", x, y, Ui.GREEN);
            x = seg(p, "C ", x, y, Ui.MUTED);
            x = seg(p, ChartMath.compact(last), x, y, Ui.GREEN);
            if (movingAverage) seg(p, "   MA20", x, y, MA_COLOR);
        }

        // low, high, average under the chart
        int sx = cx + 2;
        int sy = this.height - 40;
        sx = seg(p, "Lowest ", sx, sy, Ui.MUTED);
        sx = seg(p, ChartMath.compact(low) + "    ", sx, sy, Ui.TEXT);
        sx = seg(p, "Highest ", sx, sy, Ui.MUTED);
        sx = seg(p, ChartMath.compact(high) + "    ", sx, sy, Ui.TEXT);
        sx = seg(p, "Average ", sx, sy, Ui.MUTED);
        sx = seg(p, ChartMath.compact(sum / pts.size()) + "    ", sx, sy, Ui.TEXT);
        seg(p, pts.size() + " points", sx, sy, Ui.MUTED);
    }

    private static int seg(Painter p, String text, int x, int y, int color) {
        p.text(text, x, y, color);
        return x + p.width(text);
    }

    private static int priceY(double price, double min, double range, int y0, int y1) {
        return y1 - 1 - (int) Math.round((price - min) / range * (y1 - y0 - 2));
    }

    private static void drawLine(Painter p, double[] values, int x0, double min, double range, int y0, int y1, int color) {
        int prev = -1;
        for (int c = 0; c < values.length; c++) {
            int y = priceY(values[c], min, range, y0, y1);
            int from = prev < 0 ? y : Math.min(prev, y);
            int to = prev < 0 ? y : Math.max(prev, y);
            p.fill(x0 + c, from, x0 + c + 1, to + 2, color);
            prev = y;
        }
    }

    private static void dashedH(Painter p, int x0, int x1, int y, int color) {
        for (int x = x0; x < x1; x += 5) p.fill(x, y, Math.min(x + 3, x1), y + 1, color);
    }

    private static void dashedV(Painter p, int x, int y0, int y1, int color) {
        for (int y = y0; y < y1; y += 5) p.fill(x, y, x + 1, Math.min(y + 3, y1), color);
    }

    /** A filled price label on the right-hand axis, centered on {@code y}. */
    private static void tag(Painter p, String text, int x, int y, int background, int textColor) {
        p.fill(x, y - 6, x + p.width(text) + 6, y + 6, background);
        p.text(text, x + 3, y - 4, textColor);
    }
}
