package dev.zevrogd.donutitems;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The four settings, each with a one-line explanation under its button. */
final class SettingsScreen extends PaintScreen {
    private final Screen parent;
    private int cx;
    private int cw;
    private Button shareButton;
    private Button nameButton;
    private Button liveButton;
    private Button resetButton;
    private boolean confirmReset = false;
    private String message = "";

    SettingsScreen(Screen parent) {
        super(Component.literal("DonutItems settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        cw = Math.min(380, this.width - 16);
        cx = (this.width - cw) / 2;
        Config c = Config.get();
        int y = 38;
        shareButton = addRenderableWidget(Button.builder(shareLabel(), b -> {
            c.share = !c.share;
            c.decided = true;
            c.save();
            shareButton.setMessage(shareLabel());
            nameButton.active = c.share;
        }).bounds(cx, y, cw, 20).build());
        nameButton = addRenderableWidget(Button.builder(nameLabel(), b -> {
            c.publicName = !c.publicName;
            c.decided = true;
            c.save();
            nameButton.setMessage(nameLabel());
        }).bounds(cx, y + 36, cw, 20).build());
        nameButton.active = c.share;
        liveButton = addRenderableWidget(Button.builder(liveLabel(), b -> {
            c.liveLine = !c.liveLine;
            c.save();
            liveButton.setMessage(liveLabel());
        }).bounds(cx, y + 72, cw, 20).build());
        resetButton = addRenderableWidget(Button.builder(resetLabel(), b -> {
            if (!confirmReset) {
                confirmReset = true;
                message = "Click again to confirm. This cannot be undone.";
            } else {
                confirmReset = false;
                message = Actions.resetId();
            }
            resetButton.setMessage(resetLabel());
        }).bounds(cx, y + 108, cw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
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

    @Override
    protected void paint(Painter p) {
        Ui.header(p, cx, cw, "Settings");
        String[] hints = {
            "Sends the Auction House pages you open to the DonutItems site. Off means nothing is sent.",
            "Shows your Minecraft name on the public leaderboard. Off means no name is sent.",
            "The \"N listings queued\" line at the bottom of the Auction House screen.",
            "Creates a new random ID. Your earlier contributions can no longer be linked to you."
        };
        for (int i = 0; i < hints.length; i++) {
            Ui.wrapped(p, hints[i], cx + 2, 38 + i * 36 + 23, cw - 4, Ui.MUTED, 38 + i * 36 + 23 + Ui.LH);
        }
        int y = 38 + 4 * 36 + 2;
        if (Config.get().devMode && y < this.height - 40) {
            p.text("TEST MODE is on (devMode in the settings file): nothing is sent.", cx, y, Ui.WARN);
            y += Ui.LH + 2;
        }
        if (y < this.height - 40) {
            Ui.wrapped(p, "What is sent exactly: /donutitems privacy.  Settings file: "
                    + FabricLoader.getInstance().getConfigDir().resolve("donutitems").resolve("config.properties"),
                    cx, y, cw, Ui.MUTED, this.height - 40);
        }
        if (!message.isEmpty()) {
            Ui.wrapped(p, message, cx, this.height - 40, cw, Ui.WARN, this.height - 30);
        }
    }
}
