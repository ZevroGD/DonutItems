package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.Json;
import dev.zevrogd.donutitems.core.Listing;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * Sends captured listings in small batches, as slowly as the server asks.
 * The server's reply says when the next batch may go out, so the rate can be changed without a new mod version.
 */
final class Uploader {
    private static final int MAX_PENDING = 600;
    private static final int BATCH = 60;
    private static final long RESEND_BLOCK_MS = 15 * 60_000L;
    private static final Pattern NEXT_SEND = Pattern.compile("\"next_send_after\"\\s*:\\s*(\\d+)");
    private static final Pattern RETRY_AFTER = Pattern.compile("\"retry_after\"\\s*:\\s*(\\d+)");
    private static final Pattern NEW_COUNT = Pattern.compile("\"new\"\\s*:\\s*(\\d+)");

    private static final Map<String, Listing> PENDING = new ConcurrentHashMap<>();
    private static final Map<String, Long> RECENTLY_SENT = new ConcurrentHashMap<>();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final ScheduledExecutorService EXEC = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "DonutItems-upload");
        t.setDaemon(true);
        return t;
    });

    private static volatile long nextAllowed = 0;
    private static volatile String status = "nothing sent yet";
    private static volatile int sentTotal = 0;

    private Uploader() {}

    static void start() {
        EXEC.scheduleWithFixedDelay(Uploader::tick, 10, 5, TimeUnit.SECONDS);
    }

    static void add(Listing listing) {
        String key = listing.key();
        Long sent = RECENTLY_SENT.get(key);
        if (sent != null && System.currentTimeMillis() - sent < RESEND_BLOCK_MS) return;
        if (PENDING.size() < MAX_PENDING) PENDING.put(key, listing);
    }

    static String status() {
        return status + " | sent " + sentTotal + " | queued " + PENDING.size();
    }

    private static void tick() {
        try {
            Config config = Config.get();
            if (!config.share) {
                PENDING.clear();
                return;
            }
            long now = System.currentTimeMillis();
            if (PENDING.isEmpty() || now < nextAllowed) return;

            List<String> keys = new ArrayList<>();
            List<Listing> batch = new ArrayList<>();
            for (Map.Entry<String, Listing> e : PENDING.entrySet()) {
                keys.add(e.getKey());
                batch.add(e.getValue());
                if (batch.size() >= BATCH) break;
            }

            String mod = FabricLoader.getInstance().getModContainer("donutitems")
                    .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
            String mc = FabricLoader.getInstance().getModContainer("minecraft")
                    .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
            String name = config.publicName ? Compat.playerName(Minecraft.getInstance()) : null;
            String body = Json.batch(mod, mc, config.publicName, name, batch);

            if (config.devMode) {
                // Test mode: show exactly what would be sent, and send nothing.
                writeDryRun(body);
                markSent(keys, now);
                sentTotal += batch.size();
                nextAllowed = now + 5_000L;
                status = "TEST MODE: wrote " + batch.size() + " listings to dryrun.log, nothing sent";
                return;
            }

            HttpRequest request = HttpRequest.newBuilder(URI.create(config.endpoint))
                    .timeout(Duration.ofSeconds(20))
                    .header("content-type", "application/json")
                    .header("authorization", "Bearer " + config.token)
                    .header("user-agent", "DonutItems/" + mod)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            handle(response.statusCode(), response.body(), keys, batch.size());
        } catch (Throwable t) {
            nextAllowed = System.currentTimeMillis() + 120_000L;
            status = "network problem, retrying later";
        }
    }

    private static void writeDryRun(String body) throws IOException {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("donutitems");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("dryrun.log"), body + System.lineSeparator(),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static void handle(int code, String body, List<String> keys, int count) {
        long now = System.currentTimeMillis();
        String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
        if (code == 200) {
            long next = Math.max(30, readInt(NEXT_SEND, body, 60));
            nextAllowed = now + next * 1000L;
            markSent(keys, now);
            sentTotal += count;
            status = "ok at " + time + " (" + readInt(NEW_COUNT, body, 0) + " new)";
        } else if (code == 429 || code == 503) {
            long wait = Math.min(6 * 3600L, Math.max(30, readInt(RETRY_AFTER, body, 300)));
            nextAllowed = now + wait * 1000L;
            status = "server asked to wait " + wait + "s";
        } else if (code == 400 || code == 413 || code == 422) {
            markSent(keys, now); // this batch will never be accepted, do not retry it forever
            nextAllowed = now + 60_000L;
            status = "batch rejected (" + code + ")";
        } else if (code == 401 || code == 403) {
            nextAllowed = now + 3600_000L;
            status = "not accepted (" + code + ")";
        } else {
            nextAllowed = now + 120_000L;
            status = "server error " + code;
        }
    }

    private static void markSent(List<String> keys, long now) {
        for (String key : keys) {
            PENDING.remove(key);
            RECENTLY_SENT.put(key, now);
        }
        if (RECENTLY_SENT.size() > 4000) RECENTLY_SENT.entrySet().removeIf(e -> now - e.getValue() > RESEND_BLOCK_MS);
    }

    private static int readInt(Pattern pattern, String text, int fallback) {
        Matcher m = pattern.matcher(text == null ? "" : text);
        if (!m.find()) return fallback;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
