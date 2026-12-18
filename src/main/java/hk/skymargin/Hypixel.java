package hk.skymargin;

import com.google.gson.JsonObject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.zip.GZIPInputStream;

final class Hypixel implements AutoCloseable {
    static final String USER_AGENT = "SkyMargin/1.5.0 (Fabric client; https://github.com/kittso/SkyMargin)";
    enum Feed {
        BAZAAR("skyblock/bazaar"), AUCTIONS("skyblock/auctions"), ENDED("skyblock/auctions_ended"),
        ITEMS("resources/skyblock/items"), ELECTION("resources/skyblock/election"),
        NEWS("skyblock/news"), FIRE_SALES("skyblock/firesales");

        final String path;
        Feed(String path) { this.path = path; }

        URI url(int page) {
            if (page < 0 || page >= Auctions.MAX_PAGES) throw new IllegalArgumentException("Invalid page");
            return URI.create("https://api.hypixel.net/v2/" + path + (this == AUCTIONS ? "?page=" + page : ""));
        }
    }

    @FunctionalInterface
    interface Source {
        JsonObject fetch(Feed feed, int page) throws IOException, InterruptedException;
    }

    static final class Status extends IOException {
        private static final long serialVersionUID = 1L;
        final int code;
        final long waitMillis;
        Status(int code, long waitMillis) {
            super("HTTP " + code);
            this.code = code;
            this.waitMillis = waitMillis;
        }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    JsonObject fetch(Feed feed, int page) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(feed.url(page))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("Accept-Encoding", "gzip")
                .GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.limiting(
                HttpResponse.BodyHandlers.ofByteArray(), 12 * 1024 * 1024));
        int code = response.statusCode();
        if (code != 200) {
            long retry;
            try {
                retry = response.headers().firstValueAsLong("Retry-After").orElse(0);
            } catch (NumberFormatException ignored) {
                retry = 0;
            }
            throw new Status(code, Math.clamp(retry, 0, 86_400) * 1000L);
        }
        boolean gzip = response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip");
        return parse(response.body(), gzip, feed != Feed.NEWS && feed != Feed.FIRE_SALES);
    }

    static JsonObject parse(byte[] bytes, boolean gzip) throws IOException {
        return parse(bytes, gzip, true);
    }

    static JsonObject parse(byte[] bytes, boolean gzip, boolean timestamp) throws IOException {
        int limit = 16 * 1024 * 1024;
        try (InputStream raw = new ByteArrayInputStream(bytes);
             InputStream decoded = gzip ? new GZIPInputStream(raw) : raw) {
            byte[] json = decoded.readNBytes(limit + 1);
            if (json.length > limit) throw new IOException("Oversized Hypixel response");
            return MarketJson.read(new InputStreamReader(new ByteArrayInputStream(json), StandardCharsets.UTF_8), timestamp);
        }
    }

    @Override public void close() { http.shutdownNow(); }
}
