package dev.zevrogd.donutitems;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The current Auction House market (every listed item with its lowest unit price), read from the DonutItems Worker. */
final class MarketData {
    record Row(String id, double price, int listings) {}

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final long FRESH_MS = 3 * 60_000L;

    private static volatile List<Row> rows = List.of();
    private static volatile long snapshotAt = 0;
    private static volatile long loadedAt = 0;
    private static volatile boolean loading = false;
    private static volatile String error = null;
    private static final List<Runnable> WAITING = new ArrayList<>();

    private MarketData() {}

    static List<Row> rows() {
        return rows;
    }

    static long snapshotAt() {
        return snapshotAt;
    }

    static boolean loading() {
        return loading;
    }

    static String error() {
        return error;
    }

    static long totalListings() {
        long n = 0;
        for (Row r : rows) n += r.listings();
        return n;
    }

    /** Loads the market if it is missing or older than three minutes, then runs {@code done} (on a background thread). */
    static void ensure(Runnable done) {
        synchronized (WAITING) {
            if (!rows.isEmpty() && System.currentTimeMillis() - loadedAt < FRESH_MS) {
                done.run();
                return;
            }
            WAITING.add(done);
            if (loading) return;
            loading = true;
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(Config.get().apiBase() + "ah/items"))
                .timeout(Duration.ofSeconds(20))
                .header("accept", "application/json")
                .header("user-agent", "DonutItems-mod")
                .GET().build();
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, failure) -> {
            try {
                if (failure != null) throw new IOException(failure.getMessage());
                if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
                parse(response.body());
                error = null;
            } catch (Throwable t) {
                error = "Could not load the market (" + t.getMessage() + ")";
            }
            List<Runnable> run;
            synchronized (WAITING) {
                loading = false;
                run = new ArrayList<>(WAITING);
                WAITING.clear();
            }
            for (Runnable r : run) {
                try {
                    r.run();
                } catch (Throwable ignored) {
                    // a screen that closed meanwhile must not break the others
                }
            }
        });
    }

    private static void parse(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray items = root.has("items") && root.get("items").isJsonArray() ? root.getAsJsonArray("items") : new JsonArray();
        List<Row> out = new ArrayList<>();
        for (JsonElement e : items) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            if (!o.has("item") || o.get("item").isJsonNull()) continue;
            String id = o.get("item").getAsString();
            if (!id.contains(":")) id = "minecraft:" + id;
            double price = number(o, "lowest_unit_price", Double.NaN);
            int listings = (int) number(o, "listings", 0);
            out.add(new Row(id, price, listings));
        }
        out.sort(Comparator.comparingInt(Row::listings).reversed());
        long at = 0;
        if (root.has("snapshot") && root.get("snapshot").isJsonObject()) {
            at = (long) number(root.getAsJsonObject("snapshot"), "at", 0);
        }
        rows = out;
        snapshotAt = at;
        loadedAt = System.currentTimeMillis();
    }

    private static double number(JsonObject o, String key, double fallback) {
        try {
            JsonElement v = o.get(key);
            return v == null || v.isJsonNull() ? fallback : v.getAsDouble();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }
}
