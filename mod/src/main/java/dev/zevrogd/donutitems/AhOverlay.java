package dev.zevrogd.donutitems;

/** The live line at the bottom of the Auction House screen, for example "45 listings queued". Drawn by each version's Compat. */
final class AhOverlay {
    private static final int NUMBER = 0xFFB7EF72;
    private static final int LABEL = 0xFFC9D3C4;
    private static final int MUTED = 0xFF879382;
    private static final int BACK = 0xA0000000;

    private AhOverlay() {}

    static void paint(Painter p, int screenWidth, int screenHeight) {
        Config c = Config.get();
        if (!c.liveLine || !AhCapture.auctionOpen()) return;

        String[] parts; // alternating: text, number, text, number ...  (numbers are drawn in their own color)
        if (!c.share) {
            parts = new String[] {"Sharing is off, nothing is queued"};
        } else {
            int queued = Uploader.queued();
            int sent = Uploader.sent();
            String queuedText = (queued == 1 ? " listing queued" : " listings queued") + (c.devMode ? " (test mode)" : "");
            parts = sent > 0
                    ? new String[] {"", Integer.toString(queued), queuedText + "  |  ", Integer.toString(sent), " sent"}
                    : new String[] {"", Integer.toString(queued), queuedText};
        }

        int width = 0;
        for (String part : parts) width += p.width(part);
        int x = (screenWidth - width) / 2;
        int y = screenHeight - 12;
        p.fill(x - 4, y - 3, x + width + 4, y + 11, BACK);
        for (int i = 0; i < parts.length; i++) {
            boolean isNumber = parts.length > 1 && i % 2 == 1 && (i == 1 || i == 3);
            int color = parts.length == 1 ? MUTED : isNumber ? NUMBER : LABEL;
            p.text(parts[i], x, y, color);
            x += p.width(parts[i]);
        }
    }
}
