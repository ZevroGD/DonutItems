package dev.zevrogd.donutitems;

/** The few drawing operations the menu and chart need. Each Minecraft version backs this with its own graphics class. */
interface Painter {
    void fill(int x1, int y1, int x2, int y2, int argb);

    void text(String s, int x, int y, int argb);

    int width(String s);

    /** A 16x16 item icon. Versions that cannot draw one leave this empty. */
    default void item(net.minecraft.world.item.ItemStack stack, int x, int y) {}
}
