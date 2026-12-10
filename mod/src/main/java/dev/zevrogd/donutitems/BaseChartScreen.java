package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.ChartMath;
import java.util.List;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * A single-line price chart. Everything except the actual drawing calls lives here, so it is shared by all versions.
 * Each Minecraft version provides a small subclass that supplies a {@link Painter} backed by its own graphics class.
 */
abstract class BaseChartScreen extends Screen {
    interface Painter {
        void fill(int x1, int y1, int x2, int y2, int argb);
        void text(String s, int x, int y, int argb);
        int width(String s);
    }

    private static final int LINE = 0xFFB7EF72;
    private static final int GRID = 0xFF2C372A;
    private static final int PANEL = 0xFF10140F;
    private static final int TEXT = 0xFFEDF3E8;
    private static final int MUTED = 0xFF879382;

    private final Screen parent;
    private final String item;
    private volatile List<ChartMath.Point> points = List.of();
    private volatile String message = "Loading...";
    private int hours = 168;
    private String series = "api";

    protected BaseChartScreen(Screen parent, String item) {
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
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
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
                points = list;
                message = list.isEmpty()
                        ? ("api".equals(s) ? "No history for this item yet" : "No mod data for this item yet")
                        : "";
            }
        }));
    }

    protected final void paint(Painter p) {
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

        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (ChartMath.Point pt : pts) {
            min = Math.min(min, pt.price());
            max = Math.max(max, pt.price());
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

        int columns = x1 - x0;
        double[] values = ChartMath.sampleColumns(pts, columns);
        int prevY = -1;
        for (int c = 0; c < columns; c++) {
            int y = y1 - 1 - (int) Math.round((values[c] - min) / range * (y1 - y0 - 2));
            int from = prevY < 0 ? y : Math.min(prevY, y);
            int to = prevY < 0 ? y : Math.max(prevY, y);
            p.fill(x0 + c, from, x0 + c + 1, to + 2, LINE);
            prevY = y;
        }
    }

    @Override
    public void onClose() {
        Compat.openScreen(this.minecraft, parent);
    }
}
