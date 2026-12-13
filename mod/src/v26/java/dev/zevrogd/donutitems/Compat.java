package dev.zevrogd.donutitems;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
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

    /** The "open menu" key (default J). Shows up under Options > Controls > DonutItems, so it can be rebound. */
    static KeyMapping openKey() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("donutitems", "main"));
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.donutitems.open", keyboardType(), 74, category)); // 74 = GLFW_KEY_J
    }

    /** 26.2 calls the keyboard key type KEYSYM, 26.3 calls it KEYBOARD, so it is found by name. */
    private static InputConstants.Type keyboardType() {
        for (InputConstants.Type type : InputConstants.Type.values()) {
            if (type.name().equals("KEYSYM") || type.name().equals("KEYBOARD")) return type;
        }
        throw new IllegalStateException("No keyboard key type in this Minecraft version");
    }
}
