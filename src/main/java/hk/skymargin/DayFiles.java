package hk.skymargin;

import static hk.skymargin.MarketJson.*;
import com.github.luben.zstd.ZstdInputStreamNoFinalizer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Streams checked UTC-day files. No raw sales, player identifiers or orders are written to disk. */
final class DayFiles {
    private DayFiles() {}
    static final int MAX_BYTES = 32 * 1024 * 1024;
    static final int BUCKETS = 288;
    static final int MAX_PRODUCTS = 6000;
    static final int MAX_SALES = 400_000;
    private static final int MAX_SAMPLES = 2000;

    record File(LocalDate day, int bytes, int rows, String sha, boolean sales) {
        long start() { return day.toEpochDay() * 86400; }
        String path() { return "beta/" + (sales ? "sales" : "bazaar") + "/day/" + day + ".jsonl.zst"; }
    }
    record Term(long start, long end, boolean quad) {}
    record Sales(LocalDate day, String sha, List<Resales.Pair> pairs, boolean taxKnown) {}
    record History(int[] seconds, long[] buy, long[] sell) {
        History() { this(new int[BUCKETS], new long[BUCKETS], new long[BUCKETS]); }
    }
    record Prices(LocalDate day, String sha, Map<String, History> items) {
        Trends.Point nearest(String id, long target, Trends.Metric metric) {
            History values = items.get(id);
            long from = day.toEpochDay() * 86400L;
            int at = (int) (target / 1000 - from);
            if (values == null || at < 0 || at >= 86400) return null;
            int bucket = at / 300;
            long best = Long.MAX_VALUE;
            Trends.Point result = null;
            for (int i = Math.max(0, bucket - 1); i <= Math.min(BUCKETS - 1, bucket + 1); i++) {
                int sec = values.seconds[i];
                long value = metric == Trends.Metric.BUY ? values.buy[i] : values.sell[i];
                long difference = Math.abs(sec - at);
                if (difference <= 300 && difference < best && value > 0) {
                    result = new Trends.Point((from + sec) * 1000, value / 10.0, 0);
                    best = difference;
                }
            }
            return result;
        }
    }

    static File lookup(JsonObject doc, LocalDate day, boolean sales) throws IOException {
        for (JsonElement entry : array(doc, "days")) {
            if (!entry.isJsonObject()) continue;
            JsonObject row = entry.getAsJsonObject();
            if (!day.toString().equals(string(row, "day"))) continue;
            long bytes = number(row, "bytes"), count = number(row, sales ? "sales" : "products");
            String sha = string(row, "sha256");
            if (bytes <= 0 || bytes > MAX_BYTES || count < 1 || count > (sales ? MAX_SALES : MAX_PRODUCTS)
                    || !sha.matches("[0-9a-f]{64}")) break;
            return new File(day, (int) bytes, (int) count, sha, sales);
        }
        throw new IOException("Day unavailable");
    }

    static List<Term> terms(JsonObject bzDays, LocalDate day) {
        List<Term> terms = new ArrayList<>();
        for (var e : array(bzDays, "days")) {
            if (!e.isJsonObject() || !day.toString().equals(string(e.getAsJsonObject(), "day"))) continue;
            for (var item : array(e.getAsJsonObject(), "mayors")) {
                if (!item.isJsonObject()) continue;
                JsonObject m = item.getAsJsonObject();
                boolean quad = "Derpy".equalsIgnoreCase(string(m, "name")) ||
                        string(m, "minister_perk").equalsIgnoreCase("QUAD TAX");
                for (var perk : array(m, "perks")) {
                    if (perk.isJsonPrimitive() && perk.getAsString().equalsIgnoreCase("QUAD TAX")) quad = true;
                }
                if (!string(m, "name").isBlank()) terms.add(new Term(number(m, "from"), number(m, "to"), quad));
            }
        }
        return List.copyOf(terms);
    }

    static String checksum(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    @FunctionalInterface
    private interface Line { void read(String data) throws IOException; }

    private static void lines(File info, byte[] data, Line line) throws IOException {
        if (data.length != info.bytes || !checksum(data).equals(info.sha)) throw new IOException("Day checksum mismatch");
        try (var unpack = new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(data));
             var in = new InputStreamReader(unpack, StandardCharsets.UTF_8)) {
            unpack.setLongMax(27); // SkyAH uses a 128 MiB window.
            char[] buf = new char[64 * 1024];
            StringBuilder row = new StringBuilder();
            long total = 0;
            int read, seen = 0;
            while ((read = in.read(buf)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                total += read;
                if (total > 1_100_000_000L) throw new IOException("Oversize daily file");
                int start = 0;
                for (int i = 0; i < read; i++) {
                    if (buf[i] != '\n') continue;
                    row.append(buf, start, i - start);
                    start = i + 1;
                    if (!row.isEmpty()) {
                        if (++seen > info.rows) throw new IOException("Unexpected daily rows");
                        line.read(row.toString());
                        row.setLength(0);
                    }
                }
                row.append(buf, start, read - start);
                if (row.length() > (info.sales ? 128 * 1024 : 2 * 1024 * 1024)) throw new IOException("Oversize row");
            }
            if (!row.isEmpty()) {
                line.read(row.toString());
                seen++;
            }
            if (seen != info.rows) throw new IOException("Incomplete daily file");
        } catch (LinkageError | IllegalCallerException e) {
            throw new IOException("Zstandard unavailable", e);
        }
    }

    static Sales readSales(File file, byte[] data, List<Term> terms) throws IOException {
        if (!file.sales) throw new IOException("Wrong archive");
        Resales.Matcher matcher = new Resales.Matcher();
        long start = file.start();
        boolean[] known = {true};
        long[] previous = {start};
        lines(file, data, line -> {
            JsonObject row = JsonParser.parseString(line).getAsJsonObject();
            long time = number(row, "time");
            if (time < previous[0] || time >= start + 86400) throw new IOException("Unordered sales");
            previous[0] = time;
            boolean matched = false, quad = false;
            for (Term term : terms) if (time >= term.start && time < term.end) {
                quad = term.quad;
                matched = true;
                break;
            }
            if (!matched) known[0] = false;
            matcher.accept(row, quad);
        });
        return new Sales(file.day, file.sha, matcher.finish(), known[0]);
    }

    static Prices readPrices(File file, byte[] data) throws IOException {
        if (file.sales) throw new IOException("Wrong archive");
        Map<String, History> items = new HashMap<>();
        long start = file.start();
        lines(file, data, line -> {
            try (JsonReader r = new JsonReader(new StringReader(line))) {
                String id = "";
                long[] times = null, buy = null, sell = null;
                r.beginObject();
                while (r.hasNext()) {
                    switch (r.nextName()) {
                        case "product_id" -> id = r.nextString();
                        case "t" -> times = values(r, true);
                        case "buy" -> buy = values(r, false);
                        case "sell" -> sell = values(r, false);
                        default -> r.skipValue();
                    }
                }
                r.endObject();
                if (!validId(id) || times == null || buy == null || sell == null ||
                        times.length != buy.length || times.length != sell.length) throw new IOException("Invalid price row");
                History h = new History();
                for (int i = 0; i < times.length; i++) {
                    if (times[i] < start || times[i] >= start + 86400) continue;
                    int sec = (int) (times[i] - start), slot = sec / 300;
                    int center = slot * 300 + 150;
                    if (h.seconds[slot] != 0 && Math.abs(h.seconds[slot] - center) < Math.abs(sec - center)) continue;
                    h.seconds[slot] = sec;
                    h.buy[slot] = buy[i];
                    h.sell[slot] = sell[i];
                }
                if (items.put(id, h) != null) throw new IOException("Duplicate product");
            }
        });
        return new Prices(file.day, file.sha, Map.copyOf(items));
    }

    private static long[] values(JsonReader r, boolean time) throws IOException {
        long[] values = new long[MAX_SAMPLES];
        int i = 0;
        r.beginArray();
        while (r.hasNext()) {
            if (i == MAX_SAMPLES) throw new IOException("Too many samples");
            if (r.peek() == JsonToken.NULL) {
                r.nextNull();
            } else if (time) {
                values[i] = r.nextLong();
            } else {
                double price = r.nextDouble();
                if (price > 0 && price <= 100_000_000_000.0) values[i] = Math.round(price * 10);
            }
            i++;
        }
        r.endArray();
        return java.util.Arrays.copyOf(values, i);
    }
}
