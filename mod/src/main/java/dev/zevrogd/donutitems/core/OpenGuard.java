package dev.zevrogd.donutitems.core;

/**
 * The real Auction House opens from a command. A chest, barrel or any other block opens when the player
 * right-clicks it, and the screen appears a split second later. A screen that opens right after a block
 * interaction therefore cannot be the Auction House, whatever it is called.
 */
public final class OpenGuard {
    public static final long WINDOW_MS = 1200;

    private OpenGuard() {}

    public static boolean openedByBlock(long now, long lastBlockUse) {
        long gap = now - lastBlockUse;
        return gap >= 0 && gap < WINDOW_MS;
    }
}
