package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.ChartMath;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * A price chart (single line by default, hourly candles on request), shared by all Minecraft versions
 * (drawing goes through {@link Painter}). Pointing at the chart shows the exact price and time there.
 */
final class ChartScreen extends PaintScreen {
    private static final int LINE = 0xFFB7EF72;
    private static final int GRID = 0xFF2C372A;
    private static final int PANEL = 0xFF10140F;
    private static final int TEXT = 0xFFEDF3E8;
    private static final int MUTED = 0xFF879382;
    private static final int UP = 0xFF6FD66F;
    private static final int DOWN = 0xFFE5706A;
    private static final int CURSOR = 0xFF5B6B57;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH);

    private final Screen parent;
    private final String item;
    private volatile List<ChartMath.Point> points = List.of();
    private volatile List<ChartMath.Candle> candleData = List.of();
    private boolean candles = false;
    private volatile String message = "Loading...";
    private int hours = 168;
    private String series = "api";

    ChartScreen(Screen parent, String item) {
        super(Component.literal("DonutItems chart"));
        this.parent = parent;
        this.item = item;
    }

    @Override
    protected void init() {
        int x = 40;
        int y = 10;
        String[][] seriesButtons = {{"api", "Any stack"}, {"full", "Full stack"}, {"single", "Single"}};
        for (String[] s : seriesButtons) {
            addRenderableWidget(Button.builder(Component.literal(s[1]), b -> { series = s[0]; load(); })
                    .bounds(x, y, 72, 20).build());
            x += 76;
        }
        int[] ranges = {24, 168, 720};
        String[] labels = {"24H", "7D", "30D"};
        x = this.width - 40 - 3 * 46 + 4;
        for (int i = 0; i < ranges.length; i++) {
            int h = ranges[i];
            addRenderableWidget(Button.builder(Component.literal(labels[i]), b -> { hours = h; load(); })
                    .bounds(x, y, 42, 20).build());
            x += 46;
        }
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(this.width / 2 - 80, this.height - 28, 76, 20).build());
        addRenderableWidget(Button.builder(modeLabel(), b -> {
            candles = !candles;
            b.setMessage(modeLabel());
        }).bounds(this.width / 2 + 4, this.height - 28, 76, 20).build());
        load();
    }

    private Component modeLabel() {
        return Component.literal(candles ? "View: Candles" : "View: Line");
    }

    private void load() {
        int h = hours;
        String s = series;
        message = "Loading...";
        points = List.of();
        candleData = List.of();
        PriceClient.history(item, h, s).whenComplete((list, error) -> this.minecraft.execute(() -> {
            if (h != hours || !s.equals(series)) return; // the player already picked something else
            if (error != null) {
                message = "Could not load prices";
            } else {
                points = list.points();
                candleData = list.candles();
                message = list.points().isEmpty()
                        ? ("api".equals(s) ? "No history for this item yet" : "No mod data for this item yet")
                        : "";
            }
        }));
    }

    @Override
    protected void paint(Painter p) {
        int x0 = 40;
        int y0 = 54;
        int x1 = this.width - 40;
        int y1 = this.height - 44;
        if (x1 - x0 < 60 || y1 - y0 < 40) return;

        p.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, GRID);
        p.fill(x0, y0, x1, y1, PANEL);

        String seriesName = switch (series) {
            case "full" -> "full stacks (mod data)";
            case "single" -> "single items (mod data)";
            default -> "any stack (Donut API)";
        };
        String name = item.startsWith("minecraft:") ? item.substring(10) : item;
        p.text(name + "  -  lowest unit price, " + seriesName, x0, y0 - 14, TEXT);

        List<ChartMath.Point> pts = points;
        if (pts.isEmpty()) {
            p.text(message, (x0 + x1) / 2 - p.width(message) / 2, (y0 + y1) / 2 - 4, MUTED);
            return;
        }
        double last = pts.get(pts.size() - 1).price();
        String latest = "latest " + ChartMath.compact(last);
        p.text(latest, x1 - p.width(latest), y0 - 14, LINE);
        if (pts.size() < 2) {
            p.text("Only one data point so far: " + ChartMath.compact(last), x0 + 8, (y0 + y1) / 2 - 4, TEXT);
            return;
        }

        List<ChartMath.Candle> cs = candleData;
        boolean drawCandles = candles && !cs.isEmpty();
        int columns = x1 - x0;
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        if (drawCandles) {
            for (ChartMath.Candle c : cs) {
                min = Math.min(min, c.l());
                max = Math.max(max, c.h());
            }
        } else {
            for (ChartMath.Point pt : pts) {
                min = Math.min(min, pt.price());
                max = Math.max(max, pt.price());
            }
        }
        double pad = Math.max((max - min) * 0.08, max * 0.01);
        min = Math.max(0, min - pad);
        max += pad;
        double range = Math.max(max - min, 1e-9);

        for (int i = 0; i <= 4; i++) {
            int gy = y1 - (int) Math.round((y1 - y0) * (i / 4.0));
            p.fill(x0, gy, x1, gy + 1, GRID);
            String label = ChartMath.compact(min + range * i / 4.0);
            p.text(label, x0 - 4 - p.width(label), gy - 4, MUTED);
        }

        boolean inside = hoverX >= x0 && hoverX < x1 && hoverY >= y0 && hoverY < y1;
        String[] tip = null;
        int cursorX = -1;
        int dotY = -1;

        if (drawCandles) {
            List<ChartMath.Candle> shown = ChartMath.bucket(cs, Math.max(1, columns / 5));
            double slot = columns / (double) shown.size();
            int bodyW = (int) Math.max(1, Math.min(9, Math.floor(slot) - 2));
            int hot = inside ? Math.min(shown.size() - 1, (int) ((hoverX - x0) / slot)) : -1;
            for (int i = 0; i < shown.size(); i++) {
                ChartMath.Candle c = shown.get(i);
                int mid = x0 + (int) (slot * (i + 0.5));
                if (i == hot) {
                    p.fill(x0 + (int) (slot * i), y0, x0 + (int) (slot * (i + 1)), y1, 0xFF182016);
                }
                int color = c.c() > c.o() ? UP : c.c() < c.o() ? DOWN : MUTED;
                int top = priceY(c.h(), min, range, y0, y1);
                int bottom = priceY(c.l(), min, range, y0, y1);
                p.fill(mid, top, mid + 1, bottom + 1, color);
                int a = priceY(c.o(), min, range, y0, y1);
                int b = priceY(c.c(), min, range, y0, y1);
                int bt = Math.min(a, b);
                int bb = Math.max(a, b);
                p.fill(mid - bodyW / 2, bt, mid - bodyW / 2 + bodyW, bb + 1, color);
            }
            if (hot >= 0) {
                ChartMath.Candle c = shown.get(hot);
                tip = new String[] {when(c.at()), "Open " + ChartMath.compact(c.o()) + "   Close " + ChartMath.compact(c.c()),
                        "High " + ChartMath.compact(c.h()) + "   Low " + ChartMath.compact(c.l())};
                cursorX = x0 + (int) (slot * (hot + 0.5));
            }
        } else {
            double[] values = ChartMath.sampleColumns(pts, columns);
            int prevY = -1;
            for (int c = 0; c < columns; c++) {
                int y = priceY(values[c], min, range, y0, y1);
                int from = prevY < 0 ? y : Math.min(prevY, y);
                int to = prevY < 0 ? y : Math.max(prevY, y);
                p.fill(x0 + c, from, x0 + c + 1, to + 2, LINE);
                prevY = y;
            }
            if (inside) {
                long t0 = pts.get(0).at();
                long t1 = pts.get(pts.size() - 1).at();
                long t = t0 + Math.round((t1 - t0) * ((hoverX - x0) / (double) Math.max(1, columns - 1)));
                ChartMath.Point near = ChartMath.nearest(pts, t);
                cursorX = t1 == t0 ? x0 + columns / 2 : x0 + (int) Math.round((near.at() - t0) / (double) (t1 - t0) * (columns - 1));
                dotY = priceY(near.price(), min, range, y0, y1);
                tip = new String[] {when(near.at()), ChartMath.compact(near.price()) + " per item"};
            }
        }

        if (cursorX >= 0) {
            p.fill(cursorX, y0, cursorX + 1, y1, CURSOR);
            if (dotY >= 0) p.fill(cursorX - 2, dotY - 1, cursorX + 3, dotY + 4, TEXT);
        }
        if (tip != null) drawTip(p, tip, cursorX, x0, x1, y0);
        if (candles && cs.isEmpty()) {
            String note = "No candles for this series, showing the line";
            p.text(note, x1 - p.width(note) - 4, y1 - 12, MUTED);
        }
    }

    /** Screen row for a price: high prices near the top. */
    private static int priceY(double price, double min, double range, int y0, int y1) {
        return y1 - 1 - (int) Math.round((price - min) / range * (y1 - y0 - 2));
    }

    private static String when(long at) {
        return WHEN.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()));
    }

    /** A small box with the lines of text, next to the cursor and kept inside the chart. */
    private void drawTip(Painter p, String[] lines, int cursorX, int x0, int x1, int y0) {
        int w = 0;
        for (String l : lines) w = Math.max(w, p.width(l));
        int boxW = w + 8;
        int boxH = lines.length * 10 + 6;
        int bx = cursorX + 8 + boxW > x1 ? cursorX - 8 - boxW : cursorX + 8;
        bx = Math.max(x0 + 2, bx);
        int by = y0 + 4;
        p.fill(bx - 1, by - 1, bx + boxW + 1, by + boxH + 1, GRID);
        p.fill(bx, by, bx + boxW, by + boxH, PANEL);
        for (int i = 0; i < lines.length; i++) p.text(lines[i], bx + 4, by + 4 + i * 10, i == 0 ? MUTED : TEXT);
    }

    @Override
    public void onClose() {
        Compat.openScreen(this.minecraft, parent);
    }
}
