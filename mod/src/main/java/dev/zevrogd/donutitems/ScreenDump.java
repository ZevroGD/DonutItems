package dev.zevrogd.donutitems;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import net.fabricmc.loader.api.FabricLoader;

/** Writes a dump of the last Auction screen to config/donutitems/. */
final class ScreenDump {
    private ScreenDump() {}

    static Path write(String text) throws IOException {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("donutitems");
        Files.createDirectories(dir);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path file = dir.resolve("dump-" + stamp + ".txt");
        Files.writeString(file, text);
        return file;
    }
}
