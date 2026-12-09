package dev.zevrogd.donutitems;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** The few spots where Minecraft 1.21.x and 26.x differ. This is the 26.x side. */
final class Compat {
    private Compat() {}

    static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
        return ClientCommands.literal(name);
    }

    static Screen currentScreen(Minecraft mc) {
        return null; // TODO: `Minecraft.screen` no longer exists in 26.x; real accessor pending CI inspection
    }
}
