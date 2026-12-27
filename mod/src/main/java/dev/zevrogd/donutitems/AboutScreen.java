package dev.zevrogd.donutitems;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** A short About page: what this is, who made it, and the two links. */
final class AboutScreen extends PaintScreen {
    private static final String GITHUB = "https://github.com/ZevroGD/DonutItems";
    private static final String SITE = "https://zevrogd.github.io/DonutItems/";

    private final Screen parent;
    private int cx;
    private int cw;

    AboutScreen(Screen parent) {
        super(Component.literal("About DonutItems"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        cw = Math.min(380, this.width - 16);
        cx = (this.width - cw) / 2;
        int half = (cw - 4) / 2;
        int y = this.height - 52;
        // Minecraft's own link screen asks first, then opens the browser; it also has a Copy Link button for devices that cannot open one.
        addRenderableWidget(Button.builder(Component.literal("GitHub"), b -> ConfirmLinkScreen.confirmLinkNow(this, java.net.URI.create(GITHUB)))
                .bounds(cx, y, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Website"), b -> ConfirmLinkScreen.confirmLinkNow(this, java.net.URI.create(SITE)))
                .bounds(cx + half + 4, y, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
    }

    @Override
    public void onClose() {
        Compat.openScreen(this.minecraft, parent);
    }

    @Override
    protected void paint(Painter p) {
        Ui.header(p, cx, cw, "About");
        int y = 38;
        String[] paragraphs = {
            "Unofficial community mod, not affiliated with DonutSMP, Mojang or Microsoft. Check the server's rules about client mods.",
            "It reads the Auction House page you open and, while sharing is on, sends the listings to the DonutItems site.",
            "Design and testing by ZevroGD. The code was written with the AI assistant Claude.",
            "Commands: /donutitems, chart [item], status, privacy, dump."
        };
        for (String paragraph : paragraphs) {
            y = Ui.wrapped(p, paragraph, cx + 2, y, cw - 4, Ui.TEXT, this.height - 60) + 4;
        }
    }
}
