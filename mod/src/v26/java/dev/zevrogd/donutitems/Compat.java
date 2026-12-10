package dev.zevrogd.donutitems;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** The few spots where Minecraft versions differ. This is the 26.2+ side. */
final class Compat {
    private Compat() {}

    static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
        return ClientCommands.literal(name);
    }

    static Screen currentScreen(Minecraft mc) {
        return mc.gui.screen();
    }

    static void openScreen(Minecraft mc, Screen screen) {
        mc.setScreenAndShow(screen);
    }

    /** Tooltip as plain text, first line is the item name. Includes enchantments and lore. */
    static List<String> tooltip(Minecraft mc, ItemStack stack) {
        List<Component> lines = stack.getTooltipLines(Item.TooltipContext.EMPTY, mc.player, TooltipFlag.NORMAL);
        List<String> out = new ArrayList<>(lines.size());
        for (Component line : lines) out.add(line.getString());
        return out;
    }

    static void chat(Minecraft mc, Component message) {
        if (mc.player != null) mc.player.sendSystemMessage(message);
    }

    static String playerName(Minecraft mc) {
        return mc.getUser().getName();
    }
}
