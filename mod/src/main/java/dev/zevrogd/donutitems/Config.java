package dev.zevrogd.donutitems;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** User settings for sharing listings and showing a public leaderboard name. */
final class Config {
    static final String DEFAULT_ENDPOINT = "https://donutitems-api.zevro.workers.dev/v1/ingest";
    private static final String OLD_ENDPOINT_HOST = "donutitems-api.parejekabs.workers.dev";
    private static final Config INSTANCE = new Config();

    /** Send Auction House listings to the DonutItems site. On until the player chooses otherwise (opt-out). */
    volatile boolean share = true;
    /** The player has been through the settings screen at least once. */
    volatile boolean decided = false;
    /** Show the player's name on the public leaderboard. On until the player chooses otherwise (opt-out). */
    volatile boolean publicName = true;
    /** Show the live "N listings queued" line at the bottom of the Auction House screen. */
    volatile boolean liveLine = true;
    /** The first-join notice about the two settings above has been shown once. */
    volatile boolean noticeSeen = false;
    /** Random per-install id. Only its hash is stored by the server. */
    /**
     * Developer testing, set by hand in config.properties and read at startup only.
     * Treats any chest titled AUCTION as the Auction House and writes what would be sent to dryrun.log.
     * In this mode NOTHING is ever sent over the network.
     */
    volatile boolean devMode = false;
    /** With devMode on, still apply the checks that reject hand-made chests, to test them. */
    volatile boolean devGuards = false;
    volatile String token = "";
    volatile String endpoint = DEFAULT_ENDPOINT;

    private Config() {}

    /** Base URL of the read endpoints, derived from the ingest endpoint (".../v1/"). */
    String apiBase() {
        String e = endpoint;
        return e.endsWith("/ingest") ? e.substring(0, e.length() - "ingest".length()) : "https://donutitems-api.zevro.workers.dev/v1/";
    }

    static Config get() {
        return INSTANCE;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("donutitems").resolve("config.properties");
    }

    static void load() {
        Config c = INSTANCE;
        Properties p = new Properties();
        Path file = file();
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                p.load(in);
            } catch (IOException ignored) {
                // fall back to defaults
            }
        }
        c.decided = Boolean.parseBoolean(p.getProperty("decided", "false"));
        // Until the player changes a toggle in the menu, both are ON. Older files saved "false" before this was the default.
        c.share = !c.decided || Boolean.parseBoolean(p.getProperty("share", "true"));
        c.devMode = Boolean.parseBoolean(p.getProperty("devMode", "false"));
        c.devGuards = Boolean.parseBoolean(p.getProperty("devGuards", "false"));
        c.publicName = !c.decided || Boolean.parseBoolean(p.getProperty("publicName", "true"));
        c.noticeSeen = Boolean.parseBoolean(p.getProperty("noticeSeen", "false"));
        c.liveLine = Boolean.parseBoolean(p.getProperty("liveLine", "true"));
        String endpoint = p.getProperty("endpoint", DEFAULT_ENDPOINT).trim()
            .replace(OLD_ENDPOINT_HOST, "donutitems-api.zevro.workers.dev");
        c.endpoint = endpoint.startsWith("https://") ? endpoint : DEFAULT_ENDPOINT;
        String token = p.getProperty("token", "");
        c.token = token.matches("[0-9a-f]{64}") ? token : newToken();
        c.save();
    }

    /** A new random id. The old one (and any leaderboard progress under it) is left behind. */
    void resetToken() {
        token = newToken();
        save();
    }

    synchronized void save() {
        Properties p = new Properties();
        p.setProperty("share", Boolean.toString(share));
        p.setProperty("decided", Boolean.toString(decided));
        p.setProperty("publicName", Boolean.toString(publicName));
        p.setProperty("noticeSeen", Boolean.toString(noticeSeen));
        p.setProperty("liveLine", Boolean.toString(liveLine));
        p.setProperty("devMode", Boolean.toString(devMode));
        p.setProperty("devGuards", Boolean.toString(devGuards));
        p.setProperty("token", token);
        p.setProperty("endpoint", endpoint);
        try {
            Path file = file();
            Files.createDirectories(file.getParent());
            try (OutputStream out = Files.newOutputStream(file)) {
                p.store(out, "DonutItems settings. Delete the token line to get a new anonymous id.");
            }
        } catch (IOException ignored) {
            // settings simply will not persist
        }
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder(64);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
