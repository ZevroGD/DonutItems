package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.ChartMath;
import dev.zevrogd.donutitems.core.Fuzzy;
import dev.zevrogd.donutitems.core.LoreParser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;

/**
 * Item search: a search bar at the top, live results below it (typos are fine) and a preview of the selected item
 * (icon, lowest price, 24 hour change and a small line chart) with a button that opens the full chart.
 */
final class SearchScreen extends PaintScreen {
    private static final Map<String, ChartMath.Data> PREVIEWS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> LOADING = new ConcurrentHashMap<>();

    private final Screen parent;
    private String query = "";
    private int cx;
    private int cw;
    private int listW;
    private int rowCount;
    private int top;
    private EditBox box;
    private Button[] rows = new Button[0];
    private Button openChart;
    private Button watchButton;
    private EditBox alertBox;
    private boolean syncing = false;
    private List<Fuzzy.Entry> all = List.of();
    private List<Fuzzy.Entry> results = List.of();
    private final Map<String, MarketData.Row> byId = new HashMap<>();
    private int selected = 0;

    SearchScreen(Screen parent) {
        super(Component.literal("Search items"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        cw = Math.min(400, this.width - 16);
        cx = (this.width - cw) / 2;
        listW = Math.max(110, cw * 2 / 5);
        top = 44;
        rowCount = Math.max(3, Math.min(8, (this.height - top - 38) / 22));

        box = new EditBox(this.font, cx, 8, cw, 20, Component.literal("Search"));
        box.setMaxLength(40);
        box.setHint(Component.literal("Search items, typos are fine"));
        box.setValue(query);
        box.setResponder(text -> {
            query = text;
            selected = 0;
            refresh();
        });
        addRenderableWidget(box);
        setInitialFocus(box);

        rows = new Button[rowCount];
        for (int i = 0; i < rowCount; i++) {
            final int index = i;
            rows[i] = addRenderableWidget(Button.builder(Component.literal(""), b -> {
                selected = index;
                syncWatch();
                loadPreview();
            }).bounds(cx, top + i * 22, listW, 20).build());
        }
        int pw = cw - listW - 6;
        int bx = cx + listW + 6 + 6;
        int by = top + rowCount * 22 - 2 - 26;
        int half = (pw - 12 - 4) / 2;
        watchButton = addRenderableWidget(Button.builder(Component.literal("Watch"), b -> {
            Fuzzy.Entry e = current();
            if (e != null) Watchlist.toggle(e.id());
            syncWatch();
        }).bounds(bx, by, half, 20).build());
        openChart = addRenderableWidget(Button.builder(Component.literal("Open chart"), b -> {
            Fuzzy.Entry e = current();
            if (e != null) Compat.openScreen(this.minecraft, new ChartScreen(this, e.id()));
        }).bounds(bx + half + 4, by, pw - 12 - half - 4, 20).build());
        alertBox = new EditBox(this.font, bx, by - 24, pw - 12, 20, Component.literal("Alert"));
        alertBox.setMaxLength(12);
        alertBox.setHint(Component.literal("Alert below, e.g. 7.7K"));
        alertBox.setResponder(text -> {
            Fuzzy.Entry e = current();
            if (syncing || e == null || !Watchlist.contains(e.id())) return;
            long value = text.isBlank() ? 0 : LoreParser.parseMoney(text);
            if (value >= 0) Watchlist.setAlert(e.id(), value);
        });
        addRenderableWidget(alertBox);

        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());

        buildEntries();
        refresh();
        MarketData.ensure(() -> {
            if (this.minecraft != null) this.minecraft.execute(() -> {
                buildEntries();
                refresh();
            });
        });
    }

    /** Every searchable item: the market when it is loaded, otherwise all items the game knows. */
    private void buildEntries() {
        List<Fuzzy.Entry> list = new ArrayList<>();
        byId.clear();
        for (MarketData.Row r : MarketData.rows()) {
            byId.put(r.id(), r);
            list.add(new Fuzzy.Entry(r.id(), Actions.displayName(r.id())));
        }
        if (list.isEmpty()) {
            for (var key : BuiltInRegistries.ITEM.keySet()) {
                if (BuiltInRegistries.ITEM.getValue(key) == Items.AIR) continue;
                list.add(new Fuzzy.Entry(key.toString(), Actions.displayName(key.toString())));
            }
        }
        all = list;
    }

    private void refresh() {
        if (rows.length == 0) return;
        results = Fuzzy.search(all, query, rowCount);
        if (selected >= results.size()) selected = 0;
        for (int i = 0; i < rows.length; i++) {
            boolean has = i < results.size();
            rows[i].visible = has;
            rows[i].active = has;
            if (has) rows[i].setMessage(Component.literal(results.get(i).name()));
        }
        openChart.active = current() != null;
        syncWatch();
        loadPreview();
    }

    /** Keeps the Watch button and the alert box in step with the selected item. */
    private void syncWatch() {
        Fuzzy.Entry e = current();
        boolean has = e != null;
        boolean watching = has && Watchlist.contains(e.id());
        watchButton.active = has;
        watchButton.setMessage(Component.literal(watching ? "Watching" : "Watch"));
        alertBox.visible = watching;
        alertBox.active = watching;
        syncing = true;
        long alert = watching ? Watchlist.alert(e.id()) : 0;
        alertBox.setValue(alert > 0 ? ChartMath.compact(alert) : "");
        syncing = false;
    }

    private Fuzzy.Entry current() {
        return selected >= 0 && selected < results.size() ? results.get(selected) : null;
    }

    private void loadPreview() {
        Fuzzy.Entry e = current();
        if (e == null || PREVIEWS.containsKey(e.id()) || LOADING.putIfAbsent(e.id(), true) != null) return;
        PriceClient.history(e.id(), 24, "api").whenComplete((data, failure) -> {
            PREVIEWS.put(e.id(), failure == null ? data : new ChartMath.Data(List.of(), List.of()));
            LOADING.remove(e.id());
        });
    }

    @Override
    public void onClose() {
        Compat.openScreen(this.minecraft, parent);
    }

    // ---------------------------------------------------------------- painting

    @Override
    protected void paint(Painter p) {
        boolean empty = query.isBlank();
        String label = MarketData.loading() && MarketData.rows().isEmpty() ? "Loading items..."
                : empty ? "Most listed items" : results.isEmpty() ? "No matches" : results.size() + " best matches";
        p.text(label, cx, top - 12, Ui.MUTED);
        if (MarketData.error() != null && MarketData.rows().isEmpty()) {
            p.text("Market offline, searching every item", cx + cw - 4 - p.width("Market offline, searching every item"), top - 12, Ui.WARN);
        }

        if (selected < results.size() && !results.isEmpty()) {
            p.fill(cx, top + selected * 22, cx + 2, top + selected * 22 + 20, Ui.GREEN);
        }

        int px = cx + listW + 6;
        int pw = cw - listW - 6;
        int py = top;
        int ph = rowCount * 22 - 2;
        p.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, Ui.LINE);
        p.fill(px, py, px + pw, py + ph, Ui.PANEL);

        Fuzzy.Entry e = current();
        if (e == null) {
            Ui.wrapped(p, "Type an item name. You can misspell it, the closest items show up.", px + 8, py + 8, pw - 16, Ui.MUTED, py + ph);
            return;
        }
        p.item(Actions.stackOf(e.id()), px + 8, py + 8);
        p.text(e.name(), px + 30, py + 8, Ui.TEXT);
        p.text(e.id().replace("minecraft:", ""), px + 30, py + 19, Ui.MUTED);

        MarketData.Row row = byId.get(e.id());
        int y = py + 36;
        if (row != null && !Double.isNaN(row.price())) {
            p.text("Lowest " + ChartMath.compact(row.price()) + " each", px + 8, y, Ui.GREEN);
            String count = Ui.count(row.listings()) + " listed";
            p.text(count, px + pw - 8 - p.width(count), y, Ui.MUTED);
        } else if (row != null) {
            p.text(Ui.count(row.listings()) + " listed", px + 8, y, Ui.MUTED);
        } else {
            p.text("Not on the market right now", px + 8, y, Ui.MUTED);
        }
        y += 14;

        ChartMath.Data data = PREVIEWS.get(e.id());
        int gx0 = px + 8;
        int gx1 = px + pw - 8;
        int gy0 = y + 12;
        int gy1 = py + ph - 32 - (Watchlist.contains(e.id()) ? 24 : 0);
        if (data == null) {
            p.text("Loading price history...", gx0, y, Ui.MUTED);
        } else if (data.points().size() < 2 || gy1 - gy0 < 12) {
            p.text(data.points().isEmpty() ? "No price history yet" : "Not enough history yet", gx0, y, Ui.MUTED);
        } else {
            drawSpark(p, data.points(), gx0, gy0, gx1, gy1, y);
        }
    }

    private void drawSpark(Painter p, List<ChartMath.Point> pts, int x0, int y0, int x1, int y1, int labelY) {
        double first = pts.get(0).price();
        double last = pts.get(pts.size() - 1).price();
        if (first > 0) {
            double change = (last - first) / first * 100.0;
            String text = "24h " + (change >= 0 ? "+" : "") + String.format(java.util.Locale.ROOT, "%.1f", change) + "%";
            p.text(text, x0, labelY, change >= 0 ? Ui.UP : Ui.DOWN);
        }
        int columns = x1 - x0;
        double[] values = ChartMath.sampleColumns(pts, columns);
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (ChartMath.Point pt : pts) {
            min = Math.min(min, pt.price());
            max = Math.max(max, pt.price());
        }
        double range = Math.max(max - min, Math.max(max * 0.02, 1e-9));
        p.fill(x0, y1, x1, y1 + 1, Ui.LINE);
        int prev = -1;
        for (int c = 0; c < columns; c++) {
            int y = y1 - 1 - (int) Math.round((values[c] - min) / range * (y1 - y0 - 2));
            int from = prev < 0 ? y : Math.min(prev, y);
            int to = prev < 0 ? y : Math.max(prev, y);
            p.fill(x0 + c, from, x0 + c + 1, to + 2, Ui.GREEN);
            prev = y;
        }
    }
}
