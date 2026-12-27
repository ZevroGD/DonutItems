package dev.zevrogd.donutitems;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import com.mojang.logging.LogUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;

public final class DonutItemsClient implements ClientModInitializer {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static boolean noticeShown = false;
    private static KeyMapping openKey;
    private static int watchTicks = 0;

    @Override
    public void onInitializeClient() {
        Config.load();
        Uploader.start();
        LOG.info("[DonutItems] {} loaded on Minecraft {} (sharing={}, devMode={})", Versions.mod(), Versions.minecraft(), Config.get().share, Config.get().devMode);

        ClientTickEvents.END_CLIENT_TICK.register(AhCapture::tick);
        Watchlist.load();
        openKey = Compat.openKey();
        Compat.registerAhOverlay();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (++watchTicks % 6000 == 1200) Watchlist.check(mc); // about every five minutes, the first time a minute in
            while (openKey.consumeClick()) {
                // Only from the game itself: never on top of a chest, chat or another menu.
                if (mc.player != null && Compat.currentScreen(mc) == null) Compat.openScreen(mc, new MainScreen(null));
            }
        });
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            AhCapture.noteBlockUse();
            return InteractionResult.PASS;
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> firstRunNotice(client)));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(Compat.literal("donutitems")
                        .executes(DonutItemsClient::openMenu)
                        .then(Compat.literal("settings").executes(ctx -> openScreen(ctx, true)))
                        .then(Compat.literal("status").executes(DonutItemsClient::status))
                        .then(Compat.literal("privacy").executes(DonutItemsClient::privacy))
                        .then(Compat.literal("dump").executes(DonutItemsClient::dump))
                        .then(Compat.literal("selftest").executes(DonutItemsClient::selftest))
                        .then(Compat.literal("chart")
                                .executes(ctx -> chart(ctx, null))
                                .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("item", StringArgumentType.word())
                                        .executes(ctx -> chart(ctx, StringArgumentType.getString(ctx, "item")))))));
    }

    private static void firstRunNotice(Minecraft mc) {
        Config c = Config.get();
        if (noticeShown || c.noticeSeen || c.decided || c.devMode || !DonutServer.isConnected(mc)) return;
        noticeShown = true;
        c.noticeSeen = true;
        c.save();
        Compat.chat(mc, Component.literal(
                "[DonutItems] Sharing is ON: the Auction House pages you open are sent to the DonutItems site, and your Minecraft name shows on its public leaderboard."));
        Compat.chat(mc, Component.literal(
                "[DonutItems] Turn either off in /donutitems > Settings. /donutitems privacy lists exactly what is sent. This message is shown once."));
    }

    private static int openMenu(CommandContext<FabricClientCommandSource> ctx) {
        return openScreen(ctx, false);
    }

    private static int openScreen(CommandContext<FabricClientCommandSource> ctx, boolean settings) {
        Minecraft mc = ctx.getSource().getClient();
        mc.execute(() -> Compat.openScreen(mc, settings ? new SettingsScreen(null) : new MainScreen(null)));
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
        ctx.getSource().sendFeedback(Component.literal("DonutItems " + Versions.mod() + " on Minecraft " + Versions.minecraft()));
        ctx.getSource().sendFeedback(Component.literal((DonutServer.isConnected(mc) ? "on DonutSMP" : "not on DonutSMP")
                + " | sharing " + (c.share ? "ON" : "OFF") + " | leaderboard name " + (c.publicName ? "ON" : "OFF")));
        if (c.devMode) ctx.getSource().sendFeedback(Component.literal("TEST MODE is on (devMode in config.properties). Listings go to dryrun.log and nothing is sent."));
        ctx.getSource().sendFeedback(Component.literal("Last Auction screen: " + AhCapture.report()));
        ctx.getSource().sendFeedback(Component.literal("Uploader: " + Uploader.status()));
        return 1;
    }

    private static int privacy(CommandContext<FabricClientCommandSource> ctx) {
        for (String line : dev.zevrogd.donutitems.core.PrivacyText.LINES) ctx.getSource().sendFeedback(Component.literal(line));
        return 1;
    }

    private static int dump(CommandContext<FabricClientCommandSource> ctx) {
        ctx.getSource().sendFeedback(Component.literal("DonutItems: " + Actions.dump(ctx.getSource().getClient())));
        return 1;
    }

    private static int selftest(CommandContext<FabricClientCommandSource> ctx) {
        ctx.getSource().sendFeedback(Component.literal("DonutItems: " + Actions.selftest()));
        return 1;
    }
}
