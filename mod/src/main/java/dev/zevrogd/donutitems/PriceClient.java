package dev.zevrogd.donutitems;

import dev.zevrogd.donutitems.core.ChartMath;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Reads price history from the DonutItems Worker. Read-only; sends nothing but the item id. */
final class PriceClient {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private PriceClient() {}

    /** series: "api" (any stack, from the Donut API), "single", "full" or "bulk" (from mod users). */
    static CompletableFuture<List<ChartMath.Point>> history(String item, int hours, String series) {
        String url = Config.get().apiBase() + "history?item=" + URLEncoder.encode(item, StandardCharsets.UTF_8)
                + "&type=ah&hours=" + hours + ("api".equals(series) ? "" : "&series=" + series);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("accept", "application/json")
                .header("user-agent", "DonutItems-mod")
                .GET().build();
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            if (response.statusCode() != 200) throw new CompletionException(new IOException("HTTP " + response.statusCode()));
            return ChartMath.parse(response.body());
        });
    }
}
