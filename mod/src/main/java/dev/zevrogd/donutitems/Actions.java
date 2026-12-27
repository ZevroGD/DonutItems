package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.Listing;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Things both the commands and the menu can do. Each returns a short message for the player. */
final class Actions {
    private Actions() {}

    /** Writes the last Auction screen to a file and the clipboard. Close the screen first: commands cannot be typed while it is open. */
    static String dump(Minecraft mc) {
        String text = AhCapture.lastDump();
        if (text == null) {
            return "No Auction screen has been seen yet. Open /ah (or your test chest), close it, then try again.";
        }
        try {
            Path file = ScreenDump.write(text);
            mc.keyboardHandler.setClipboard(text);
            return "Dump of the last Auction screen copied to the clipboard and saved to " + file;
        } catch (IOException e) {
            return "Could not write the dump file: " + e.getMessage();
        }
    }

    /** Test mode only: pushes one fake listing through the uploader. */
    static String selftest() {
        Config c = Config.get();
        if (!c.devMode) {
            return "The self-test only runs in test mode (devMode=true in config.properties), because it would otherwise send a fake listing.";
        }
        if (!c.share) return "Turn sharing ON first.";
        Uploader.add(new Listing("minecraft:emerald", "Emerald (self-test)", "", 64, 64, 3200, "SelfTest", 86400, 15));
        return "Queued one fake listing. Within about 15 seconds config/donutitems/dryrun.log should get a line.";
    }

    /** The item in the player's main hand as an id, or null when the hand is empty. */
    static String heldItemId(Minecraft mc) {
        ItemStack held = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
        return held.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
    }

    /** A stack of the item with this id, or an empty stack when the id is not an item in this game. */
    static ItemStack stackOf(String id) {
        Identifier ident = Identifier.tryParse(id);
        if (ident == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.getValue(ident);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    /** What the player sees as the item's name, or a tidied id when the game does not know it. */
    static String displayName(String id) {
        ItemStack stack = stackOf(id);
        if (!stack.isEmpty()) return stack.getHoverName().getString();
        String raw = id.substring(id.indexOf(':') + 1).replace('_', ' ');
        return raw.isEmpty() ? id : Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
    }

    static String resetId() {
        Config.get().resetToken();
        return "Anonymous ID reset. Your earlier contributions are no longer linked to this install.";
    }

    static String copy(Minecraft mc, String text) {
        mc.keyboardHandler.setClipboard(text);
        return "Copied: " + text;
    }
}
