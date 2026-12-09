package dev.zevrogd.donutitems;

import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class DonutItemsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("donutitems")
                        .executes(DonutItemsClient::status)
                        .then(ClientCommandManager.literal("dump").executes(DonutItemsClient::dump))));
    }

    private static int status(CommandContext<FabricClientCommandSource> ctx) {
        boolean onDonut = DonutServer.isConnected(Minecraft.getInstance());
        ctx.getSource().sendFeedback(Component.literal(
                "DonutItems: " + (onDonut ? "connected to DonutSMP" : "not on DonutSMP, nothing will be collected")));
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
