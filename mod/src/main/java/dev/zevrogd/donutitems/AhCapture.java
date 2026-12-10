package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.Listing;
import dev.zevrogd.donutitems.core.LoreParser;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Reads the Auction House screen when the player opens it. Purely passive: it never clicks, pages or
 * sends anything to the server. It only looks at what the server already put on screen.
 */
final class AhCapture {
    private static String lastSignature = "";

    private AhCapture() {}

    static void tick(Minecraft mc) {
        if (!Config.get().share) return;
        Screen screen = Compat.currentScreen(mc);
        if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
            lastSignature = "";
            return;
        }
        if (!DonutServer.isConnected(mc) && !Config.get().devMode) return;
        if (!screen.getTitle().getString().toUpperCase(Locale.ROOT).contains("AUCTION")) return;

        AbstractContainerMenu menu = containerScreen.getMenu();
        int filled = 0;
        for (Slot slot : menu.slots) {
            if (!(slot.container instanceof Inventory) && !slot.getItem().isEmpty()) filled++;
        }
        String signature = menu.containerId + ":" + menu.getStateId() + ":" + filled;
        if (signature.equals(lastSignature)) return;
        lastSignature = signature;

        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory) continue;
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (item.endsWith("shulker_box")) continue; // price covers the contents too, so not comparable per item

            List<String> lines = Compat.tooltip(mc, stack);
            LoreParser.Parsed parsed = LoreParser.parse(lines);
            if (parsed == null) continue; // navigation buttons and anything that is not a listing
            Uploader.add(new Listing(item, lines.get(0), parsed.variant(), stack.getCount(), stack.getMaxStackSize(),
                    parsed.price(), parsed.seller(), parsed.ttlSeconds(), parsed.worth()));
        }
    }
}
