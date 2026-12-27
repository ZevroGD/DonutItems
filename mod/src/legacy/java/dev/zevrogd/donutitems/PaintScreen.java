package dev.zevrogd.donutitems;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** A screen that draws its own panels and text after the normal widgets. 1.21.x version. */
abstract class PaintScreen extends Screen {
    protected PaintScreen(Component title) {
        super(title);
    }

    /** Where the pointer was when this frame was drawn (a finger tap counts on phones). */
    protected int hoverX;
    protected int hoverY;

    protected abstract void paint(Painter painter);

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        hoverX = mouseX;
        hoverY = mouseY;
        paint(new Painter() {
            @Override
            public void fill(int x1, int y1, int x2, int y2, int argb) {
                graphics.fill(x1, y1, x2, y2, argb);
            }

            @Override
            public void text(String s, int x, int y, int argb) {
                graphics.drawString(font, s, x, y, argb);
            }

            @Override
            public int width(String s) {
                return font.width(s);
            }

            @Override
            public void item(net.minecraft.world.item.ItemStack stack, int x, int y) {
                if (!stack.isEmpty()) graphics.renderItem(stack, x, y);
            }
        });
    }
}
