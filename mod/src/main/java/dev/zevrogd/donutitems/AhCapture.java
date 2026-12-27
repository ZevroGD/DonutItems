package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.Listing;
import dev.zevrogd.donutitems.core.LoreParser;
import dev.zevrogd.donutitems.core.OpenGuard;
import dev.zevrogd.donutitems.core.Titles;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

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
    private static volatile long lastBlockUse = 0;
    private static Screen lastScreen = null;
    private static boolean openedByBlock = false;
    private static volatile boolean auctionOpen = false;

    private AhCapture() {}

    /** True while the screen on top is an Auction House page that passed all the checks. */
    static boolean auctionOpen() {
        return auctionOpen;
    }

    static String report() {
        return report;
    }

    /** Text dump of the last Auction screen, or null when none has been seen yet. */
    static String lastDump() {
        return lastDump;
    }

    /** Called whenever the player right-clicks a block. */
    static void noteBlockUse() {
        lastBlockUse = System.currentTimeMillis();
    }

    private static void setReport(String text) {
        if (!text.equals(report)) report = text;
    }

    static void tick(Minecraft mc) {
        Config config = Config.get();
        Screen screen = Compat.currentScreen(mc);
        auctionOpen = false;
        if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
            lastSignature = "";
            lastScreen = null;
            return;
        }
        if (screen != lastScreen) {
            lastScreen = screen;
            openedByBlock = OpenGuard.openedByBlock(System.currentTimeMillis(), lastBlockUse);
        }
        String title = screen.getTitle().getString();
        if (!DonutServer.isConnected(mc) && !config.devMode) {
            setReport("opened '" + title + "', but this is not DonutSMP (and devMode is off)");
            return;
        }
        if (!Titles.isAuctionPage(title)) {
            setReport("opened '" + title + "': not an Auction page (the title must start with Auction and contain Page), ignored");
            return;
        }

        // A chest someone renamed to "Auction (Page 1)" opens from a right-click. The real one opens from /ah.
        // Test mode skips these two checks so a hand-made test chest works.
        boolean enforceGuards = !config.devMode || config.devGuards;
        if (openedByBlock && enforceGuards) {
            setReport("'" + title + "' was opened by right-clicking a block, so it is not the real Auction House, ignored");
            return;
        }

        AbstractContainerMenu menu = containerScreen.getMenu();
        int filled = 0;
        int containerSlots = 0;
        int identity = 0;
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory) continue;
            containerSlots++;
            ItemStack held = slot.getItem();
            if (held.isEmpty()) continue;
            filled++;
            // A new page (or any re-sent content) arrives as new item objects, even when the counts look the same.
            identity = identity * 31 + System.identityHashCode(held);
        }
        if (containerSlots != 54 && enforceGuards) {
            setReport("'" + title + "' has " + containerSlots + " slots, the real Auction House has 54, ignored");
            return;
        }
        // The real Auction House is 6 rows: five rows of listings and a bottom row of buttons. Skip the buttons.
        int listingSlots = containerSlots == 54 ? 45 : containerSlots;
        auctionOpen = true;
        String signature = title + "|" + menu.containerId + ":" + menu.getStateId() + ":" + filled + ":" + identity;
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
            boolean isListingSlot = slot.index < listingSlots;

            String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            List<String> lines = Compat.tooltip(mc, stack);
            LoreParser.Parsed parsed = LoreParser.parse(lines);

            dump.append("\n--- slot ").append(slot.index).append(" ---\n");
            dump.append("item: ").append(item).append(" x").append(stack.getCount()).append(" (max stack ").append(stack.getMaxStackSize()).append(")\n");
            for (int i = 0; i < lines.size(); i++) dump.append("line[").append(i).append("]: ").append(lines.get(i)).append('\n');
            CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
            if (custom != null) dump.append("custom_data: ").append(custom).append('\n');
            StringBuilder types = new StringBuilder();
            for (DataComponentType<?> type : stack.getComponents().keySet()) types.append(type).append(' ');
            dump.append("components: ").append(types.toString().trim()).append('\n');
            if (!isListingSlot) {
                dump.append("=> bottom button row, ignored\n");
                continue;
            }
            if (parsed == null) {
                dump.append("=> not recognised as a listing\n");
                if (sample == null) sample = String.join(" / ", lines.subList(0, Math.min(lines.size(), 6)));
                continue;
            }
            recognised++;
            dump.append("=> listing: price ").append(parsed.price())
                    .append(parsed.seller().isEmpty() ? ", seller not shown" : ", seller " + parsed.seller())
                    .append(parsed.ttlSeconds() < 0 ? ", time left not shown" : ", time left " + parsed.ttlSeconds() + "s")
                    .append(parsed.worth() < 0 ? "" : ", worth " + parsed.worth()).append('\n');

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
