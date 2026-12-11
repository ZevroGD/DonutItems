package dev.zevrogd.donutitems.core;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/** Word wrapping for the menu's text panels. The width function is supplied by the game's font. */
public final class TextWrap {
    private TextWrap() {}

    public static List<String> wrap(String text, int maxWidth, ToIntFunction<String> width) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        StringBuilder line = new StringBuilder();
        for (String raw : text.trim().split("\\s+")) {
            String word = raw;
            // A single word wider than the panel is cut into pieces.
            while (word.length() > 1 && width.applyAsInt(word) > maxWidth) {
                int cut = word.length();
                while (cut > 1 && width.applyAsInt(word.substring(0, cut)) > maxWidth) cut--;
                if (line.length() > 0) {
                    out.add(line.toString());
                    line.setLength(0);
                }
                out.add(word.substring(0, cut));
                word = word.substring(cut);
            }
            if (word.isEmpty()) continue;
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && width.applyAsInt(candidate) > maxWidth) {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(candidate);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }
}
