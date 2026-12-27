package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.ItemIds;
import dev.zevrogd.donutitems.core.PrivacyText;
import dev.zevrogd.donutitems.core.TextWrap;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The DonutItems menu: Overview, Chart, Settings, Privacy and About tabs.
 * Opened with /donutitems. Built from vanilla widgets plus plain panels and text (via Painter), so it works on every version.
 * Panels are only filled where no widget sits, because they are drawn after the widgets.
 */
final class MainScreen extends PaintScreen {
    enum Tab {
        OVERVIEW("Overview"), CHART("Chart"), SETTINGS("Settings"), PRIVACY("Privacy"), ABOUT("About");

        final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    private static final int GREEN = 0xFFB7EF72;
    private static final int PANEL = 0xFF10140F;
    private static final int LINE = 0xFF2C372A;
    private static final int TEXT = 0xFFEDF3E8;
    private static final int MUTED = 0xFF879382;
    private static final int WARN = 0xFFE5AD68;
    private static final int LH = 10;
    private static final String GITHUB = "https://github.com/ZevroGD/DonutItems";
    private static final String SITE = "https://zevrogd.github.io/DonutItems/";
    private static final String[][] QUICK = {
        {"Emerald", "minecraft:emerald"}, {"Diamond", "minecraft:diamond"}, {"Netherite", "minecraft:netherite_ingot"},
        {"Ender pearl", "minecraft:ender_pearl"}, {"Obsidian", "minecraft:obsidian"}
    };

    private final Screen parent;
    private Tab tab;
    private String itemText = "";
    private String message = "";
    private boolean confirmReset = false;
    private EditBox itemBox;
    private Button shareButton;
    private Button nameButton;
    private Button liveButton;
    private Button resetButton;
    private int cx;
    private int cw;
    private int bodyTop;
    private int bodyBottom;
    private int tabWidth;

    MainScreen(Screen parent, Tab tab) {
        super(Component.literal("DonutItems"));
        this.parent = parent;
        this.tab = tab;
    }

    MainScreen(Screen parent) {
        this(parent, Tab.OVERVIEW);
    }

    @Override
    protected void init() {
        cw = Math.min(380, this.width - 16);
        cx = (this.width - cw) / 2;
        bodyTop = 62;
        bodyBottom = this.height - 48;

        Tab[] tabs = Tab.values();
        int gap = 2;
        tabWidth = (cw - gap * (tabs.length - 1)) / tabs.length;
        for (int i = 0; i < tabs.length; i++) {
            Tab t = tabs[i];
            Button b = addRenderableWidget(Button.builder(Component.literal(t.label), btn -> switchTab(t))
                    .bounds(cx + i * (tabWidth + gap), 34, tabWidth, 20).build());
            b.active = t != tab;
        }
        addRenderableWidget(Button.builder(Component.literal("Close"), btn -> onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());

        switch (tab) {
            case OVERVIEW -> initOverview();
            case CHART -> initChart();
            case SETTINGS -> initSettings();
            case ABOUT -> initAbout();
            default -> { }
        }
    }

    private void switchTab(Tab t) {
        tab = t;
        message = "";
        confirmReset = false;
        this.clearWidgets();
        this.init();
    }

    // ---------------------------------------------------------------- tabs: widgets

    private void initOverview() {
        Config c = Config.get();
        int y = bodyBottom - 22;
        int n = c.devMode ? 4 : 3;
        int w = (cw - 4 * (n - 1)) / n;
        int x = cx;
        shareButton = addRenderableWidget(Button.builder(shareLabel(), btn -> toggleShare()).bounds(x, y, w, 20).build());
        x += w + 4;
        addRenderableWidget(Button.builder(Component.literal("Chart held item"), btn -> chartHeld()).bounds(x, y, w, 20).build());
        x += w + 4;
        addRenderableWidget(Button.builder(Component.literal("Copy dump"), btn -> message = Actions.dump(this.minecraft)).bounds(x, y, w, 20).build());
        if (c.devMode) {
            x += w + 4;
            addRenderableWidget(Button.builder(Component.literal("Test listing"), btn -> message = Actions.selftest()).bounds(x, y, w, 20).build());
        }
    }

    private void initChart() {
        int y = bodyTop + 10;
        itemBox = new EditBox(this.font, cx, y, cw, 20, Component.literal("Item"));
        itemBox.setMaxLength(80);
        itemBox.setHint(Component.literal("Item name, for example emerald or netherite ingot"));
        itemBox.setValue(itemText);
        itemBox.setResponder(text -> itemText = text);
        addRenderableWidget(itemBox);

        int half = (cw - 4) / 2;
        addRenderableWidget(Button.builder(Component.literal("Chart this item"), btn -> openChart(itemText)).bounds(cx, y + 28, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Chart held item"), btn -> chartHeld()).bounds(cx + half + 4, y + 28, half, 20).build());

        int qw = (cw - 4 * (QUICK.length - 1)) / QUICK.length;
        for (int i = 0; i < QUICK.length; i++) {
            String id = QUICK[i][1];
            addRenderableWidget(Button.builder(Component.literal(QUICK[i][0]), btn -> openChart(id))
                    .bounds(cx + i * (qw + 4), y + 72, qw, 20).build());
        }
    }

    private void initSettings() {
        Config c = Config.get();
        int y = bodyTop + 8;
        shareButton = addRenderableWidget(Button.builder(shareLabel(), btn -> toggleShare()).bounds(cx, y, cw, 20).build());
        int half = (cw - 4) / 2;
        nameButton = addRenderableWidget(Button.builder(nameLabel(), btn -> {
            c.publicName = !c.publicName;
            c.decided = true;
            c.save();
            nameButton.setMessage(nameLabel());
        }).bounds(cx, y + 26, half, 20).build());
        nameButton.active = c.share;
        liveButton = addRenderableWidget(Button.builder(liveLabel(), btn -> {
            c.liveLine = !c.liveLine;
            c.save();
            liveButton.setMessage(liveLabel());
        }).bounds(cx + half + 4, y + 26, half, 20).build());
        resetButton = addRenderableWidget(Button.builder(resetLabel(), btn -> {
            if (!confirmReset) {
                confirmReset = true;
                message = "Click again to confirm. This cannot be undone.";
            } else {
                confirmReset = false;
                message = Actions.resetId();
            }
            resetButton.setMessage(resetLabel());
        }).bounds(cx, y + 52, cw, 20).build());
    }

    private void initAbout() {
        int y = bodyBottom - 22;
        int half = (cw - 4) / 2;
        addRenderableWidget(Button.builder(Component.literal("Copy GitHub link"), btn -> message = Actions.copy(this.minecraft, GITHUB)).bounds(cx, y, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Copy website link"), btn -> message = Actions.copy(this.minecraft, SITE)).bounds(cx + half + 4, y, half, 20).build());
    }

    // ---------------------------------------------------------------- actions

    private void toggleShare() {
        Config c = Config.get();
        c.share = !c.share;
        c.decided = true;
        c.save();
        shareButton.setMessage(shareLabel());
        if (nameButton != null) nameButton.active = c.share;
    }

    private void chartHeld() {
        String id = Actions.heldItemId(this.minecraft);
        if (id == null) {
            message = "Hold an item first, or type its name.";
            return;
        }
        openChart(id);
    }

    private void openChart(String typed) {
        String id = ItemIds.normalize(typed);
        if (id == null) {
            message = "That is not a valid item name.";
            return;
        }
        Compat.openScreen(this.minecraft, new ChartScreen(this, id));
    }

    private static Component shareLabel() {
        return Component.literal("Sharing: " + (Config.get().share ? "ON" : "OFF"));
    }

    private static Component nameLabel() {
        return Component.literal("Leaderboard name: " + (Config.get().publicName ? "ON" : "OFF"));
    }

    private static Component liveLabel() {
        return Component.literal("Live line: " + (Config.get().liveLine ? "ON" : "OFF"));
    }

    private Component resetLabel() {
        return Component.literal(confirmReset ? "Really reset? Click again to confirm" : "Reset my anonymous ID");
    }

    @Override
    public void onClose() {
        Compat.openScreen(this.minecraft, parent);
    }

    // ---------------------------------------------------------------- painting

    @Override
    protected void paint(Painter p) {
        // header
        p.fill(cx, 8, cx + cw, 28, PANEL);
        p.fill(cx, 8, cx + cw, 10, GREEN);
        p.fill(cx, 28, cx + cw, 29, LINE);
        p.text("DonutItems", cx + 8, 15, GREEN);
        String version = "v" + Versions.mod() + "   Minecraft " + Versions.minecraft();
        p.text(version, cx + cw - 8 - p.width(version), 15, MUTED);

        // underline for the active tab, and a frame around the body
        int idx = tab.ordinal();
        p.fill(cx + idx * (tabWidth + 2), 55, cx + idx * (tabWidth + 2) + tabWidth, 57, GREEN);
        p.fill(cx - 1, bodyTop - 1, cx + cw + 1, bodyTop, LINE);
        p.fill(cx - 1, bodyBottom, cx + cw + 1, bodyBottom + 1, LINE);
        p.fill(cx - 1, bodyTop, cx, bodyBottom, LINE);
        p.fill(cx + cw, bodyTop, cx + cw + 1, bodyBottom, LINE);

        switch (tab) {
            case OVERVIEW -> paintOverview(p);
            case CHART -> paintChart(p);
            case SETTINGS -> paintSettings(p);
            case PRIVACY -> paintParagraphs(p, PrivacyText.LINES, bodyTop, bodyBottom);
            case ABOUT -> paintAbout(p);
        }

        if (!message.isEmpty()) {
            List<String> lines = TextWrap.wrap(message, cw, p::width);
            int y = bodyBottom + 6;
            for (String line : lines) {
                if (y > this.height - 30) break;
                p.text(line, cx, y, WARN);
                y += LH;
            }
        }
    }

    private void panel(Painter p, int x0, int y0, int x1, int y1) {
        p.fill(x0, y0, x1, y1, PANEL);
    }

    private int drawWrapped(Painter p, String text, int x, int y, int maxW, int color, int maxY) {
        for (String line : TextWrap.wrap(text, maxW, p::width)) {
            if (y > maxY) return y;
            p.text(line, x, y, color);
            y += LH;
        }
        return y;
    }

    private void paintOverview(Painter p) {
        Config c = Config.get();
        int x = cx + 8;
        int maxW = cw - 16;
        int bottom = bodyBottom - 28;
        panel(p, cx, bodyTop, cx + cw, bottom);
        int y = bodyTop + 8;
        boolean onDonut = DonutServer.isConnected(this.minecraft);
        p.text("DonutSMP: " + (onDonut ? "connected" : "not connected"), x, y, onDonut ? GREEN : MUTED);
        y += LH;
        p.text("Sharing: " + (c.share ? "ON" : "OFF"), x, y, c.share ? GREEN : WARN);
        y += LH;
        p.text("Leaderboard name: " + (c.publicName ? "ON" : "OFF"), x, y, MUTED);
        y += LH;
        if (c.devMode) {
            p.text("TEST MODE: nothing is sent, listings go to dryrun.log", x, y, WARN);
            y += LH;
        }
        y += 4;
        p.text("Last Auction screen", x, y, TEXT);
        y += LH;
        y = drawWrapped(p, AhCapture.report(), x, y, maxW, MUTED, bottom - LH);
        y += 4;
        if (y <= bottom - LH) {
            p.text("Uploader", x, y, TEXT);
            y += LH;
            drawWrapped(p, Uploader.status(), x, y, maxW, MUTED, bottom - LH);
        }
    }

    private void paintChart(Painter p) {
        int x = cx + 8;
        p.text("Quick picks", cx, bodyTop + 10 + 60, MUTED);
        int top = bodyTop + 10 + 100;
        if (top + 3 * LH < bodyBottom) {
            panel(p, cx, top, cx + cw, bodyBottom);
            drawWrapped(p, "Charts show the lowest unit price over time. Inside a chart you can switch between any stack (from the Donut API) and full stack or single item (from players using the mod), and between 24 hours, 7 days and 30 days.",
                    x, top + 6, cw - 16, MUTED, bodyBottom - LH);
        }
    }

    private void paintSettings(Painter p) {
        Config c = Config.get();
        int top = bodyTop + 8 + 52 + 28;
        if (top + 3 * LH > bodyBottom) return;
        panel(p, cx, top, cx + cw, bodyBottom);
        int x = cx + 8;
        int y = top + 6;
        y = drawWrapped(p, "Sharing and the leaderboard name are on by default; turn them off here. The anonymous ID is random and only its hash is stored by the server. Resetting it makes your earlier contributions unlinkable to this install.",
                x, y, cw - 16, MUTED, bodyBottom - LH);
        y += 4;
        y = drawWrapped(p, "Settings file: " + FabricLoader.getInstance().getConfigDir().resolve("donutitems").resolve("config.properties"),
                x, y, cw - 16, MUTED, bodyBottom - LH);
        y += 4;
        if (y <= bodyBottom - LH) {
            p.text("Test mode: " + (c.devMode ? "ON (edit devMode in the file, then restart)" : "OFF"), x, y, c.devMode ? WARN : MUTED);
        }
    }

    private void paintAbout(Painter p) {
        int bottom = bodyBottom - 28;
        panel(p, cx, bodyTop, cx + cw, bottom);
        String[] paragraphs = {
            "DonutItems is an unofficial, community-made mod. It is not affiliated with DonutSMP, Mojang or Microsoft. Check the server's rules about client mods before using it.",
            "It reads the Auction House page you open with /ah and, while sharing is on (the default), sends the listings you see to the DonutItems site so prices stay current.",
            "Commands: /donutitems (this menu), /donutitems chart [item], /donutitems status, /donutitems privacy, /donutitems dump.",
            "Design and testing by ZevroGD. The code was written with the AI assistant Claude.",
            "Site: zevrogd.github.io/DonutItems    Source: github.com/ZevroGD/DonutItems"
        };
        paintParagraphs(p, paragraphs, bodyTop, bottom);
    }

    private void paintParagraphs(Painter p, String[] paragraphs, int top, int bottom) {
        if (tab == Tab.PRIVACY) panel(p, cx, top, cx + cw, bottom);
        int x = cx + 8;
        int y = top + 8;
        for (String paragraph : paragraphs) {
            y = drawWrapped(p, paragraph, x, y, cw - 16, TEXT, bottom - LH);
            y += 5;
            if (y > bottom - LH) break;
        }
    }
}
