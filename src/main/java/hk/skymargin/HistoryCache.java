package hk.skymargin;

import static hk.skymargin.DayFiles.*;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Three fixed-size slots. A cache miss, outdated revision or bad CRC only costs a re-download. */
final class HistoryCache {
    private static final String FORMAT = "SkyMargin daily 2";
    private final Path directory;
    HistoryCache(Path directory) { this.directory = directory; }

    private static String slot(int days) {
        return switch (days) {
            case 0 -> "sold.gz";
            case 1 -> "day.gz";
            case 7 -> "week.gz";
            default -> throw new IllegalArgumentException();
        };
    }

    private interface Write { void run(DataOutputStream out) throws IOException; }

    private void write(int days, String sha, long date, Write save) throws IOException {
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "daily-", ".tmp");
        try {
            try (var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(
                    Files.newOutputStream(temp), 32768)))) {
                out.writeUTF(FORMAT);
                out.writeUTF(sha);
                out.writeLong(date);
                out.writeInt(days);
                save.run(out);
            }
            Files.move(temp, directory.resolve(slot(days)), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    void save(Sales sales) throws IOException {
        write(0, sales.sha(), sales.day().toEpochDay(), out -> {
            out.writeBoolean(sales.taxKnown());
            out.writeInt(sales.pairs().size());
            for (var p : sales.pairs()) {
                out.writeUTF(p.id());
                out.writeUTF(p.name());
                out.writeInt(p.count());
                out.writeLong(p.paid());
                out.writeLong(p.price());
                out.writeLong(p.bought());
                out.writeLong(p.time());
                out.writeBoolean(p.quad());
            }
        });
    }

    void save(Prices prices, int days) throws IOException {
        write(days, prices.sha(), prices.day().toEpochDay(), out -> {
            out.writeInt(prices.items().size());
            for (var entry : prices.items().entrySet()) {
                out.writeUTF(entry.getKey());
                var item = entry.getValue();
                for (int i = 0; i < BUCKETS; i++) {
                    out.writeInt(item.seconds()[i]);
                    out.writeLong(item.buy()[i]);
                    out.writeLong(item.sell()[i]);
                }
            }
        });
    }

    private DataInputStream open(int days) throws IOException {
        Path path = directory.resolve(slot(days));
        if (Files.size(path) > MAX_BYTES) throw new IOException("Oversize cache");
        var in = Files.newInputStream(path);
        try {
            return new DataInputStream(new BufferedInputStream(new GZIPInputStream(in, 32768)));
        } catch (IOException e) {
            in.close();
            throw e;
        }
    }

    private static boolean valid(DataInputStream in, File file, int days) throws IOException {
        return in.readUTF().equals(FORMAT) && in.readUTF().equals(file.sha()) &&
                in.readLong() == file.day().toEpochDay() && in.readInt() == days;
    }

    Sales sales(File file) {
        try (var in = open(0)) {
            if (!valid(in, file, 0)) return null;
            boolean known = in.readBoolean();
            int n = in.readInt();
            if (n < 0 || n > Math.min(file.rows(), 50_000)) return null;
            List<Resales.Pair> pairs = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                var p = new Resales.Pair(in.readUTF(), in.readUTF(), in.readInt(), in.readLong(), in.readLong(),
                        in.readLong(), in.readLong(), 0, in.readBoolean());
                if (!p.valid() || p.bought() < file.start() * 1000 || p.time() >= (file.start() + 86400) * 1000)
                    return null;
                pairs.add(p);
            }
            return in.read() == -1 ? new Sales(file.day(), file.sha(), List.copyOf(pairs), known) : null;
        } catch (IOException | RuntimeException badCache) {
            return null;
        }
    }

    Prices prices(File file, int days) {
        try (var in = open(days)) {
            if (!valid(in, file, days)) return null;
            int n = in.readInt();
            if (n <= 0 || n > MAX_PRODUCTS || n != file.rows()) return null;
            Map<String, History> items = new HashMap<>();
            for (int k = 0; k < n; k++) {
                String id = in.readUTF();
                var h = new History();
                if (!MarketJson.validId(id) || items.put(id, h) != null) return null;
                for (int i = 0; i < BUCKETS; i++) {
                    int second = in.readInt();
                    long buy = in.readLong(), sell = in.readLong();
                    if (second < 0 || second >= 86400 || (second != 0 && second / 300 != i) ||
                            buy < 0 || sell < 0 || buy > 1_000_000_000_000L || sell > 1_000_000_000_000L) return null;
                    h.seconds()[i] = second;
                    h.buy()[i] = buy;
                    h.sell()[i] = sell;
                }
            }
            return in.read() == -1 ? new Prices(file.day(), file.sha(), Map.copyOf(items)) : null;
        } catch (IOException | RuntimeException badCache) {
            return null;
        }
    }
}
