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
 *
 * It also remembers a plain-text description of the last Auction screen it saw, and why it did or did not
 * pick up listings, so problems can be diagnosed with /donutitems status and /donutitems dump
 * (a command cannot be typed while the screen is still open).
 */
final class AhCapture {
    private static String lastSignature = "";
    private static volatile String report = "no container screen has been opened yet";
    private static volatile String lastDump = null;

    private AhCapture() {}

    static String report() {
        return report;
    }

    /** Text dump of the last Auction screen, or null when none has been seen yet. */
    static String lastDump() {
        return lastDump;
    }

    private static void setReport(String text) {
        if (!text.equals(report)) report = text;
    }

    static void tick(Minecraft mc) {
        Config config = Config.get();
        Screen screen = Compat.currentScreen(mc);
        if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
            lastSignature = "";
            return;
        }
        String title = screen.getTitle().getString();
        if (!DonutServer.isConnected(mc) && !config.devMode) {
            setReport("opened '" + title + "', but this is not DonutSMP (and devMode is off)");
            return;
        }
        if (!title.toUpperCase(Locale.ROOT).contains("AUCTION")) {
            setReport("opened '" + title + "': the title does not contain AUCTION, so it was ignored");
            return;
        }

        AbstractContainerMenu menu = containerScreen.getMenu();
        int filled = 0;
        for (Slot slot : menu.slots) {
            if (!(slot.container instanceof Inventory) && !slot.getItem().isEmpty()) filled++;
        }
        String signature = menu.containerId + ":" + menu.getStateId() + ":" + filled;
        if (signature.equals(lastSignature)) return;
        lastSignature = signature;

        StringBuilder dump = new StringBuilder(4096);
        dump.append("DonutItems dump\n");
        dump.append("mod ").append(Versions.mod()).append(" on Minecraft ").append(Versions.minecraft()).append('\n');
        dump.append("server: ").append(mc.getCurrentServer() == null ? "none (singleplayer)" : mc.getCurrentServer().ip).append('\n');
        dump.append("screen title: ").append(title).append('\n');

        int recognised = 0;
        int queued = 0;
        String sample = null;
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory) continue;
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;

            String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            List<String> lines = Compat.tooltip(mc, stack);
            LoreParser.Parsed parsed = LoreParser.parse(lines);

            dump.append("\n--- slot ").append(slot.index).append(" ---\n");
            dump.append("item: ").append(item).append(" x").append(stack.getCount()).append(" (max stack ").append(stack.getMaxStackSize()).append(")\n");
            for (int i = 0; i < lines.size(); i++) dump.append("line[").append(i).append("]: ").append(lines.get(i)).append('\n');
            if (parsed == null) {
                dump.append("=> not recognised as a listing\n");
                if (sample == null) sample = String.join(" / ", lines.subList(0, Math.min(lines.size(), 6)));
                continue;
            }
            recognised++;
            dump.append("=> listing: price ").append(parsed.price()).append(", seller ").append(parsed.seller())
                    .append(", time left ").append(parsed.ttlSeconds()).append("s, worth ").append(parsed.worth()).append('\n');

            if (config.share && !item.endsWith("shulker_box")) {
                Uploader.add(new Listing(item, lines.get(0), parsed.variant(), stack.getCount(), stack.getMaxStackSize(),
                        parsed.price(), parsed.seller(), parsed.ttlSeconds(), parsed.worth()));
                queued++;
            }
        }
        lastDump = dump.toString();

        String result = "read '" + title + "': " + filled + " items, " + recognised + " recognised as listings, " + queued + " queued";
        if (recognised > 0 && !config.share) result += " (sharing is OFF, so nothing was queued)";
        if (recognised == 0 && sample != null) result += ". First item that was NOT recognised: " + sample;
        setReport(result);
    }
}
