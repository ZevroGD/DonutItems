package dev.zevrogd.donutitems;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/** Draws the shared chart with Minecraft 26.x's graphics class (renamed to GuiGraphicsExtractor). */
final class ChartScreen extends BaseChartScreen {
    ChartScreen(Screen parent, String item) {
        super(parent, item);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        paint(new Painter() {
            @Override
            public void fill(int x1, int y1, int x2, int y2, int argb) {
                graphics.fill(x1, y1, x2, y2, argb);
            }

            @Override
            public void text(String s, int x, int y, int argb) {
                graphics.text(font, s, x, y, argb);
            }

            @Override
            public int width(String s) {
                return font.width(s);
            }
        });
    }
}
