package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.TextWrap;

/** Colors and small drawing helpers shared by all DonutItems screens. */
final class Ui {
    static final int GREEN = 0xFFB7EF72;
    static final int PANEL = 0xFF10140F;
    static final int LINE = 0xFF2C372A;
    static final int TEXT = 0xFFEDF3E8;
    static final int MUTED = 0xFF879382;
    static final int WARN = 0xFFE5AD68;
    static final int UP = 0xFF6FD66F;
    static final int DOWN = 0xFFE5706A;
    static final int LH = 10;

    private Ui() {}

    /** The green-topped title bar every screen starts with. */
    static void header(Painter p, int cx, int cw, String title) {
        p.fill(cx, 8, cx + cw, 28, PANEL);
        p.fill(cx, 8, cx + cw, 10, GREEN);
        p.fill(cx, 28, cx + cw, 29, LINE);
        p.text(title, cx + 8, 15, GREEN);
        String version = "v" + Versions.mod();
        p.text(version, cx + cw - 8 - p.width(version), 15, MUTED);
    }

    static int wrapped(Painter p, String text, int x, int y, int maxW, int color, int maxY) {
        for (String line : TextWrap.wrap(text, maxW, p::width)) {
            if (y > maxY) return y;
            p.text(line, x, y, color);
            y += LH;
        }
        return y;
    }

    static String count(long n) {
        return String.format(java.util.Locale.ROOT, "%,d", n);
    }

    static String age(long at) {
        if (at <= 0) return "unknown";
        long minutes = Math.max(0, (System.currentTimeMillis() - at) / 60_000L);
        if (minutes < 1) return "just now";
        if (minutes < 60) return minutes + " min ago";
        return (minutes / 60) + " h ago";
    }
}
