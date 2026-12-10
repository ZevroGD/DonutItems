package dev.zevrogd.donutitems;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;

public final class DonutItemsClient implements ClientModInitializer {
    private static boolean noticeShown = false;

    @Override
    public void onInitializeClient() {
        Config.load();
        Uploader.start();

        ClientTickEvents.END_CLIENT_TICK.register(AhCapture::tick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> firstRunNotice(client)));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(Compat.literal("donutitems")
                        .executes(DonutItemsClient::openSettings)
                        .then(Compat.literal("status").executes(DonutItemsClient::status))
                        .then(Compat.literal("privacy").executes(DonutItemsClient::privacy))
                        .then(Compat.literal("dump").executes(DonutItemsClient::dump))
                        .then(Compat.literal("chart")
                                .executes(ctx -> chart(ctx, null))
                                .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("item", StringArgumentType.word())
                                        .executes(ctx -> chart(ctx, StringArgumentType.getString(ctx, "item")))))));
    }

    private static void firstRunNotice(Minecraft mc) {
        if (noticeShown || Config.get().decided || !DonutServer.isConnected(mc)) return;
        noticeShown = true;
        Compat.chat(mc, Component.literal(
                "[DonutItems] Nothing is shared until you choose. Type /donutitems to set it up, or /donutitems privacy to see exactly what is sent."));
    }

    private static int openSettings(CommandContext<FabricClientCommandSource> ctx) {
        Minecraft mc = ctx.getSource().getClient();
        mc.execute(() -> Compat.openScreen(mc, new ConfigScreen(null)));
        return 1;
    }

    /** /donutitems chart [item]. With no item, uses the one in your main hand. */
    private static int chart(CommandContext<FabricClientCommandSource> ctx, String typed) {
        Minecraft mc = ctx.getSource().getClient();
        String id = typed;
        if (id == null) {
            ItemStack held = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
            if (held.isEmpty()) {
                ctx.getSource().sendFeedback(Component.literal("DonutItems: hold an item, or type /donutitems chart <item>, for example /donutitems chart emerald"));
                return 0;
            }
            id = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        }
        id = id.toLowerCase(java.util.Locale.ROOT);
        if (!id.contains(":")) id = "minecraft:" + id;
        if (id.length() > 80 || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            ctx.getSource().sendFeedback(Component.literal("DonutItems: that is not a valid item id."));
            return 0;
        }
        String finalId = id;
        mc.execute(() -> Compat.openScreen(mc, new ChartScreen(null, finalId)));
        return 1;
    }

    private static int status(CommandContext<FabricClientCommandSource> ctx) {
        Config c = Config.get();
        Minecraft mc = ctx.getSource().getClient();
        ctx.getSource().sendFeedback(Component.literal("DonutItems: " + (DonutServer.isConnected(mc) ? "on DonutSMP" : "not on DonutSMP")
                + " | sharing " + (c.share ? "ON" : "OFF") + " | leaderboard name " + (c.publicName ? "ON" : "OFF")));
        if (c.devMode) ctx.getSource().sendFeedback(Component.literal("DonutItems: TEST MODE is on (devMode in config.properties). Listings go to dryrun.log and nothing is sent."));
        ctx.getSource().sendFeedback(Component.literal("DonutItems: " + Uploader.status()));
        return 1;
    }

    private static int privacy(CommandContext<FabricClientCommandSource> ctx) {
        String[] lines = {
                "DonutItems sends, only while sharing is ON and only on DonutSMP, for each Auction House listing you open:",
                "item, name, enchants, count, price, seller name, time left, the server's 'worth' value.",
                "It also sends a random per-install id (only its hash is stored), the mod and Minecraft version.",
                "Your name is sent only if 'Show my name on the leaderboard' is ON. Nothing else leaves your game.",
                "/donutitems chart only asks the DonutItems server for prices of the item you name. It sends nothing about you.",
                "The mod never clicks, pages or types anything. It only reads what the server already shows you."
        };
        for (String line : lines) ctx.getSource().sendFeedback(Component.literal(line));
        return 1;
    }

    private static int dump(CommandContext<FabricClientCommandSource> ctx) {
        Minecraft mc = Minecraft.getInstance();
        if (!DonutServer.isConnected(mc)) {
            ctx.getSource().sendFeedback(Component.literal("DonutItems: join donutsmp.net first."));
            return 0;
        }
        String text = ScreenDump.build(mc);
        if (text == null) {
            ctx.getSource().sendFeedback(Component.literal("DonutItems: open /ah first, then run the command again."));
            return 0;
        }
        try {
            java.nio.file.Path file = ScreenDump.write(text);
            mc.keyboardHandler.setClipboard(text);
            ctx.getSource().sendFeedback(Component.literal("DonutItems: dump copied to clipboard and saved to " + file));
            return 1;
        } catch (java.io.IOException e) {
            ctx.getSource().sendFeedback(Component.literal("DonutItems: could not write the dump file: " + e.getMessage()));
            return 0;
        }
    }
}
