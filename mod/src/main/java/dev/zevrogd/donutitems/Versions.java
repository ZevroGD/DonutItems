package dev.zevrogd.donutitems;

import net.fabricmc.loader.api.FabricLoader;

/** Version strings, read from the loader. Used in status output and upload batches. */
final class Versions {
    private Versions() {}

    static String mod() {
        return FabricLoader.getInstance().getModContainer("donutitems")
                .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
    }

    static String minecraft() {
        return FabricLoader.getInstance().getModContainer("minecraft")
                .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
    }
}
