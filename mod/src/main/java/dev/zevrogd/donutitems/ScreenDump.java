package dev.zevrogd.donutitems;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** Milestone 1: write the raw contents of the open container screen to a text file so the real lore format can be seen. */
final class ScreenDump {
    private ScreenDump() {}

    /** Returns the dump text, or null when no container screen is open. */
    static String build(Minecraft mc) {
        Screen screen = Compat.currentScreen(mc);
        if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) return null;
        AbstractContainerMenu menu = containerScreen.getMenu();

        StringBuilder sb = new StringBuilder(8192);
        sb.append("DonutItems dump\n");
        sb.append("server: ").append(mc.getCurrentServer() == null ? "none" : mc.getCurrentServer().ip).append('\n');
        sb.append("screen title: ").append(screen.getTitle().getString()).append('\n');
        sb.append("menu: ").append(menu.getClass().getSimpleName()).append('\n');

        int listed = 0;
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory) continue; // skip the player's own inventory
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            listed++;
            sb.append("\n--- slot ").append(slot.index).append(" ---\n");
            sb.append("item: ").append(BuiltInRegistries.ITEM.getKey(stack.getItem())).append(" x").append(stack.getCount()).append('\n');
            sb.append("name: ").append(stack.getHoverName().getString()).append('\n');
            ItemLore lore = stack.get(DataComponents.LORE);
            if (lore != null) {
                int i = 0;
                for (Component line : lore.lines()) {
                    sb.append("lore[").append(i++).append("]: ").append(line.getString()).append('\n');
                }
            }
            CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
            if (custom != null) sb.append("custom_data: ").append(custom).append('\n');
        }
        sb.append("\nnon-empty container slots: ").append(listed).append('\n');
        return sb.toString();
    }

    static Path write(String text) throws java.io.IOException {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("donutitems");
        Files.createDirectories(dir);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path file = dir.resolve("dump-" + stamp + ".txt");
        Files.writeString(file, text);
        return file;
    }
}
