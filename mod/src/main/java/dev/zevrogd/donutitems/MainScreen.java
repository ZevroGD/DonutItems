package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.ChartMath;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The DonutItems home screen: what is going on right now, and the few things you can do. */
final class MainScreen extends PaintScreen {
    private final Screen parent;
    private String message = "";
    private int cx;
    private int cw;
    private int buttonsTop;

    MainScreen(Screen parent) {
        super(Component.literal("DonutItems"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        cw = Math.min(380, this.width - 16);
        cx = (this.width - cw) / 2;
        int half = (cw - 4) / 2;
        buttonsTop = this.height - 76;
        addRenderableWidget(Button.builder(Component.literal("Search items"), b -> Compat.openScreen(this.minecraft, new SearchScreen(this)))
                .bounds(cx, buttonsTop, cw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Chart held item"), b -> chartHeld())
                .bounds(cx, buttonsTop + 24, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Settings"), b -> Compat.openScreen(this.minecraft, new SettingsScreen(this)))
                .bounds(cx + half + 4, buttonsTop + 24, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
        addRenderableWidget(Button.builder(Component.literal("About"), b -> Compat.openScreen(this.minecraft, new AboutScreen(this)))
                .bounds(cx + cw - 50, this.height - 28, 50, 20).build());
        MarketData.ensure(() -> { });
    }

    private void chartHeld() {
        String id = Actions.heldItemId(this.minecraft);
        if (id == null) {
            message = "Hold an item first, or use Search items.";
            return;
        }
        Compat.openScreen(this.minecraft, new ChartScreen(this, id));
    }

    @Override
    public void onClose() {
        Compat.openScreen(this.minecraft, parent);
    }

    @Override
    protected void paint(Painter p) {
        Config c = Config.get();
        Ui.header(p, cx, cw, "DonutItems");
        int bottom = buttonsTop - 6;
        p.fill(cx, 34, cx + cw, bottom, Ui.PANEL);
        int x = cx + 8;
        int maxW = cw - 16;
        int y = 42;

        boolean onDonut = DonutServer.isConnected(this.minecraft);
        p.text("DonutSMP: " + (onDonut ? "connected" : "not connected"), x, y, onDonut ? Ui.GREEN : Ui.MUTED);
        y += Ui.LH + 3;

        String sharing = "Sharing: " + (c.share ? "ON" : "OFF");
        p.text(sharing, x, y, c.share ? Ui.GREEN : Ui.WARN);
        if (c.share) {
            String stats = Ui.count(Uploader.queued()) + " queued   " + Ui.count(Uploader.sent()) + " sent" + (c.devMode ? "   (test mode)" : "");
            p.text(stats, x + p.width(sharing) + 12, y, Ui.MUTED);
        }
        y += Ui.LH + 3;

        String market;
        if (!MarketData.rows().isEmpty()) {
            market = "Market: " + Ui.count(MarketData.totalListings()) + " listings of " + Ui.count(MarketData.rows().size())
                    + " items, updated " + Ui.age(MarketData.snapshotAt());
        } else if (MarketData.loading()) {
            market = "Market: loading...";
        } else {
            market = "Market: " + (MarketData.error() != null ? MarketData.error() : "not loaded yet");
        }
        y = Ui.wrapped(p, market, x, y, maxW, Ui.TEXT, bottom - Ui.LH) + 3;

        java.util.List<String> watched = Watchlist.ids();
        if (!watched.isEmpty() && y <= bottom - 2 * Ui.LH) {
            p.text("Watchlist", x, y, Ui.TEXT);
            y += Ui.LH;
            int shown = 0;
            for (String id : watched) {
                if (shown == 4 || y > bottom - Ui.LH) break;
                MarketData.Row row = null;
                for (MarketData.Row r : MarketData.rows()) {
                    if (r.id().equals(id)) {
                        row = r;
                        break;
                    }
                }
                long alert = Watchlist.alert(id);
                boolean hit = row != null && alert > 0 && !Double.isNaN(row.price()) && row.price() <= alert;
                String price = row == null || Double.isNaN(row.price()) ? "no price" : "$" + ChartMath.compact(row.price());
                String line = Actions.displayName(id) + "  " + price + (alert > 0 ? "  (alert $" + ChartMath.compact(alert) + ")" : "");
                p.text(line, x, y, hit ? Ui.UP : Ui.MUTED);
                y += Ui.LH;
                shown++;
            }
            if (watched.size() > shown) {
                p.text("+" + (watched.size() - shown) + " more", x, y, Ui.MUTED);
                y += Ui.LH;
            }
            y += 3;
        }
        if (y <= bottom - 2 * Ui.LH) {
            p.text("Last Auction House screen", x, y, Ui.TEXT);
            y += Ui.LH;
            y = Ui.wrapped(p, AhCapture.report(), x, y, maxW, Ui.MUTED, bottom - Ui.LH) + 3;
        }
        if (y <= bottom - 2 * Ui.LH) {
            p.text("Uploader", x, y, Ui.TEXT);
            y += Ui.LH;
            Ui.wrapped(p, Uploader.status(), x, y, maxW, Ui.MUTED, bottom - Ui.LH);
        }
        if (!message.isEmpty()) Ui.wrapped(p, message, cx, buttonsTop - 16, cw, Ui.WARN, buttonsTop - 6);
    }
}
