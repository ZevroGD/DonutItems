package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.ChartMath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Items the player watches, each with an optional alert price. Saved in config/donutitems/watchlist.txt as
 * one {@code item=price} line per item (price 0 means no alert). Alerts are checked against the market the mod already
 * loads from the DonutItems site, every five minutes while you are in a world, and shown only in your own chat.
 */
final class Watchlist {
    private static final long COOLDOWN_MS = 30 * 60_000L;

    private static final Map<String, Long> ITEMS = new LinkedHashMap<>();
    private static final Map<String, Long> LAST_ALERT = new HashMap<>();

    private Watchlist() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("donutitems").resolve("watchlist.txt");
    }

    static synchronized void load() {
        ITEMS.clear();
        Path file = file();
        if (!Files.isRegularFile(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                String id = (eq < 0 ? line : line.substring(0, eq)).trim();
                if (id.isEmpty()) continue;
                long alert = 0;
                if (eq >= 0) {
                    try {
                        alert = Math.max(0, Long.parseLong(line.substring(eq + 1).trim()));
                    } catch (NumberFormatException ignored) {
                        // keep the item, drop the broken price
                    }
                }
                ITEMS.put(id, alert);
            }
        } catch (IOException ignored) {
            // an unreadable file just means an empty watchlist
        }
    }

    private static void save() {
        List<String> lines = new ArrayList<>();
        ITEMS.forEach((id, alert) -> lines.add(id + "=" + alert));
        try {
            Files.createDirectories(file().getParent());
            Files.write(file(), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // not being able to save must never break the game
        }
    }

    static synchronized boolean contains(String id) {
        return ITEMS.containsKey(id);
    }

    /** Adds or removes the item. Returns true when it is watched afterwards. */
    static synchronized boolean toggle(String id) {
        boolean now;
        if (ITEMS.containsKey(id)) {
            ITEMS.remove(id);
            LAST_ALERT.remove(id);
            now = false;
        } else {
            ITEMS.put(id, 0L);
            now = true;
        }
        save();
        return now;
    }

    static synchronized long alert(String id) {
        return ITEMS.getOrDefault(id, 0L);
    }

    static synchronized void setAlert(String id, long price) {
        if (!ITEMS.containsKey(id)) return;
        ITEMS.put(id, Math.max(0, price));
        LAST_ALERT.remove(id);
        save();
    }

    static synchronized List<String> ids() {
        return new ArrayList<>(ITEMS.keySet());
    }

    /** Called every few minutes from the client tick. */
    static void check(Minecraft mc) {
        boolean any;
        synchronized (Watchlist.class) {
            any = ITEMS.values().stream().anyMatch(a -> a > 0);
        }
        if (!any || mc.player == null) return;
        MarketData.ensure(() -> mc.execute(() -> notifyDrops(mc)));
    }

    private static void notifyDrops(Minecraft mc) {
        if (mc.player == null) return;
        long now = System.currentTimeMillis();
        Map<String, MarketData.Row> byId = new HashMap<>();
        for (MarketData.Row r : MarketData.rows()) byId.put(r.id(), r);
        Map<String, Long> snapshot;
        synchronized (Watchlist.class) {
            snapshot = new LinkedHashMap<>(ITEMS);
        }
        for (Map.Entry<String, Long> e : snapshot.entrySet()) {
            long alert = e.getValue();
            MarketData.Row row = byId.get(e.getKey());
            if (alert <= 0 || row == null || Double.isNaN(row.price()) || row.price() > alert) continue;
            Long last = LAST_ALERT.get(e.getKey());
            if (last != null && now - last < COOLDOWN_MS) continue;
            LAST_ALERT.put(e.getKey(), now);
            Compat.chat(mc, Component.literal("[DonutItems] " + Actions.displayName(e.getKey()) + " is down to $"
                    + ChartMath.compact(row.price()) + " each (your alert: $" + ChartMath.compact(alert) + ")."));
        }
    }
}
