package hk.skymargin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/** HTTPS, fixed hosts, public market data. Never forward a player, search text, server address or token. */
final class HistoryClient implements AutoCloseable {
    private static final String SKYAH = "https://api.skyah.net/v1/";
    private static final String SKYTRACK = "https://skytrack.twango.dev/data/items/";
    private static final int JSON_CAP = 16 * 1024 * 1024;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    static URI chartUrl(String id, boolean ah) {
        if (!MarketJson.validId(id) || !Character.isLetterOrDigit(id.charAt(0)))
            throw new IllegalArgumentException("Invalid chart id");
        String slug = id.toLowerCase(Locale.ROOT).replace('_', '-').replace(':', '.');
        return URI.create(ah ? SKYAH + "history/" + id + "?res=hour" : SKYTRACK + slug + ".json");
    }

    JsonObject board(boolean ah) throws IOException, InterruptedException {
        return json(URI.create(SKYAH + (ah ? "prices.json" : "bazaar.json")));
    }

    JsonObject series(String id, boolean ah) throws IOException, InterruptedException {
        return json(chartUrl(id, ah));
    }

    JsonObject days(boolean sales) throws IOException, InterruptedException {
        return json(URI.create(SKYAH + "beta/" + (sales ? "sales" : "bazaar") + "/days.json"));
    }

    byte[] archive(DayFiles.File file) throws IOException, InterruptedException {
        return get(URI.create(SKYAH + file.path()), true);
    }

    private JsonObject json(URI uri) throws IOException, InterruptedException {
        byte[] data = get(uri, false);
        try (var reader = new InputStreamReader(new ByteArrayInputStream(data), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private byte[] get(URI uri, boolean archive) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(archive ? 100 : 20))
                .header("User-Agent", Hypixel.USER_AGENT)
                .header("Accept", archive ? "*/*" : "application/json")
                .header("Accept-Encoding", archive ? "identity" : "gzip")
                .GET().build();
        int limit = archive ? DayFiles.MAX_BYTES : JSON_CAP;
        var res = http.send(request, HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), limit));
        if (res.statusCode() != 200) {
            long seconds;
            try {
                seconds = res.headers().firstValueAsLong("Retry-After").orElse(0);
            } catch (NumberFormatException invalid) {
                seconds = 0;
            }
            throw new Hypixel.Status(res.statusCode(), Math.clamp(seconds, 0, 86_400) * 1000);
        }
        if (!res.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip")) return res.body();
        try (InputStream decoded = new GZIPInputStream(new ByteArrayInputStream(res.body()))) {
            byte[] content = decoded.readNBytes(limit + 1);
            if (content.length > limit) throw new IOException("Oversize response");
            return content;
        }
    }

    @Override public void close() { http.shutdownNow(); }
}
