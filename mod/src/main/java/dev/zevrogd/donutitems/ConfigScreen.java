package dev.zevrogd.donutitems;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Settings. Built only from vanilla buttons, so it keeps working across Minecraft versions. */
final class ConfigScreen extends Screen {
    private final Screen parent;
    private Button shareButton;
    private Button nameButton;
    private Button statusButton;

    ConfigScreen(Screen parent) {
        super(Component.literal("DonutItems"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int w = 290;
        int x = (this.width - w) / 2;
        int y = this.height / 2 - 62;
        Config config = Config.get();

        addRenderableWidget(Button.builder(Component.literal("DonutItems  -  share Auction House prices"), b -> { })
                .bounds(x, y, w, 20).build()).active = false;

        shareButton = addRenderableWidget(Button.builder(shareLabel(), b -> {
            config.share = !config.share;
            config.decided = true;
            config.save();
            shareButton.setMessage(shareLabel());
            nameButton.active = config.share;
        }).bounds(x, y + 28, w, 20).build());

        nameButton = addRenderableWidget(Button.builder(nameLabel(), b -> {
            config.publicName = !config.publicName;
            config.save();
            nameButton.setMessage(nameLabel());
        }).bounds(x, y + 52, w, 20).build());
        nameButton.active = config.share;

        statusButton = addRenderableWidget(Button.builder(Component.literal(shortStatus()), b -> { })
                .bounds(x, y + 80, w, 20).build());
        statusButton.active = false;

        addRenderableWidget(Button.builder(Component.literal("Done"), b -> {
            config.decided = true;
            config.save();
            onClose();
        }).bounds(x, y + 108, w, 20).build());
    }

    private static Component shareLabel() {
        return Component.literal("Share Auction House data: " + (Config.get().share ? "ON" : "OFF"));
    }

    private static Component nameLabel() {
        return Component.literal("Show my name on the leaderboard: " + (Config.get().publicName ? "ON" : "OFF"));
    }

    private static String shortStatus() {
        String s = Uploader.status();
        return s.length() > 44 ? s.substring(0, 44) : s;
    }

    @Override
    public void onClose() {
        Compat.openScreen(this.minecraft, parent);
    }
}
