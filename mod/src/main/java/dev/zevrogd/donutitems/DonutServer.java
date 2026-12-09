package dev.zevrogd.donutitems;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

/**
 * Decides whether the client is connected to the real DonutSMP.
 * Strict on purpose: look-alikes such as donutsmp-og.com or donut-smp.net are different servers.
 * This is only a courtesy check (a modified client can lie); the Worker validates server-side too.
 */
final class DonutServer {
    private static final String HOST = "donutsmp.net";

    private DonutServer() {}

    static boolean isConnected(Minecraft mc) {
        ServerData server = mc.getCurrentServer();
        return server != null && isDonutHost(server.ip);
    }

    static boolean isDonutHost(String address) {
        if (address == null) return false;
        String host = address.trim().toLowerCase(Locale.ROOT);
        int colon = host.lastIndexOf(':');
        if (colon >= 0) host = host.substring(0, colon);
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        return host.equals(HOST) || host.endsWith("." + HOST);
    }
}
