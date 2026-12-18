package hk.skymargin;

import static hk.skymargin.Trends.*;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** A separate, low-priority reader. Never blocks rendering, game ticks or the original scanner. */
final class ResearchService implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger("SkyMargin");
    private static final long MINUTE = 60_000L;
    private static final int CHARTS = 10;
    static final String SALES = "sales", AH = "auctions", BZ = "bazaar";
    static final Request OFF = new Request(false, null, 0, "");
    static final Request SOLD = new Request(true, null, 0, "");
    record Request(boolean sales, Metric metric, int days, String id) {}
    record Error(int code, long retry) {}
    record State(Board bazaar, Board auctions, DayFiles.Prices yesterday, DayFiles.Prices week,
                 DayFiles.Sales sales, Map<String, Series> charts, Map<String, Error> failures, String busy) {
        Board board(boolean ah) { return ah ? auctions : bazaar; }
        DayFiles.Prices prices(int days) { return days == 1 ? yesterday : days == 7 ? week : null; }
        Series chart(String id, boolean ah) { return charts.get(chartKey(id, ah)); }
        boolean stale(boolean ah, long now) {
            Board board = board(ah);
            return board == null || now - board.updated() > (ah ? 25 : 10) * MINUTE || board.updated() > now + MINUTE;
        }
    }

    static String chartKey(String id, boolean ah) { return (ah ? "ah/" : "bz/") + id; }
    static String dayKey(int days) { return "reference/" + days; }
    static LocalDate utc(long now) { return Instant.ofEpochMilli(now).atOffset(ZoneOffset.UTC).toLocalDate(); }

    private final ScheduledExecutorService reader = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().priority(Thread.NORM_PRIORITY - 1).name("SkyMargin price history").factory());
    private final HistoryCache cache;
    private volatile HistoryClient client;
    private volatile State state = new State(null, null, null, null, null, Map.of(), Map.of(), "");
    private volatile Request request = OFF;
    private volatile long changed;
    private boolean started;
    // Worker-confined.
    private Board bazaar, auctions;
    private DayFiles.Prices yesterday, week;
    private DayFiles.Sales sales;
    private final LinkedHashMap<String, Series> charts = new LinkedHashMap<>(16, 0.75f, true);
    private final LinkedHashMap<String, Error> errors = new LinkedHashMap<>();
    private final Map<String, Long> next = new java.util.HashMap<>();
    private long blocked;
    private JsonObject days;
    private volatile List<EventBook.Term> terms = List.of();
    private long daysUntil;

    ResearchService(Path directory) { cache = new HistoryCache(directory); }
    State state() { return state; }
    List<EventBook.Term> terms() { return terms; }

    void request(Request active) {
        if (!active.equals(request)) {
            changed = System.currentTimeMillis();
            request = active;
        }
        if (!started && !active.equals(OFF)) {
            started = true;
            reader.scheduleWithFixedDelay(this::run, 0, 1100, TimeUnit.MILLISECONDS);
        }
    }

    private void publish(String busy) {
        state = new State(bazaar, auctions, yesterday, week, sales, Map.copyOf(charts), Map.copyOf(errors), busy);
    }

    private boolean due(String key, long now) {
        return now >= next.getOrDefault(key, 0L);
    }

    private String choose(Request active, long now) {
        if (now < blocked || active.equals(OFF)) return "";
        if (active.sales) return due(SALES, now) ? SALES : "";
        boolean ah = active.metric == Metric.AH;
        if (due(ah ? AH : BZ, now)) return ah ? AH : BZ;
        String chart = chartKey(active.id, ah);
        if (!active.id.isEmpty() && MarketJson.validId(active.id) && now - changed >= 320 && due(chart, now)) return chart;
        if (!ah && (active.days == 1 || active.days == 7) && due(dayKey(active.days), now)) return dayKey(active.days);
        if (due("calendar", now) && daysUntil <= now) return "calendar";
        return "";
    }

    private void run() {
        long now = System.currentTimeMillis();
        Request active = request;
        String job = choose(active, now);
        if (job.isEmpty()) return;
        publish(job);
        try {
            if (client == null) client = new HistoryClient();
            long wait = switch (job) {
                case SALES -> readSales(now);
                case "calendar" -> {
                    priceDays(now);
                    yield 30 * MINUTE;
                }
                case BZ, AH -> readBoard(job.equals(AH));
                case "reference/1", "reference/7" -> readReference(active.days, now);
                default -> readChart(active.id, active.metric == Metric.AH);
            };
            next.put(job, System.currentTimeMillis() + wait);
            errors.remove(job);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException | LinkageError e) {
            int code = e instanceof Hypixel.Status status ? status.code : -1;
            long wait = code == 404 ? 30 * MINUTE : code == 429 ? 2 * MINUTE : MINUTE;
            if (e instanceof Hypixel.Status status) wait = Math.max(wait, status.waitMillis);
            long retry = System.currentTimeMillis() + wait;
            if (code == 429) blocked = retry;
            next.put(job, retry);
            errors.put(job, new Error(code, retry));
            while (errors.size() > 24) next.remove(errors.pollFirstEntry().getKey());
            LOG.warning("History unavailable for " + job + " (" +
                    (code > 0 ? "HTTP " + code : e.getClass().getSimpleName()) + "). Retrying later.");
        } finally {
            publish("");
        }
    }

    private long readBoard(boolean ah) throws IOException, InterruptedException {
        var board = Trends.readBoard(client.board(ah), ah, System.currentTimeMillis());
        if (ah) {
            if (auctions == null || board.updated() >= auctions.updated()) auctions = board;
        } else if (bazaar == null || board.updated() >= bazaar.updated()) bazaar = board;
        return ah ? 5 * MINUTE : 65_000;
    }

    private long readChart(String id, boolean ah) throws IOException, InterruptedException {
        var series = Trends.readSeries(client.series(id, ah), id, ah, System.currentTimeMillis());
        charts.put(chartKey(id, ah), series);
        if (charts.size() > CHARTS) next.remove(charts.pollFirstEntry().getKey());
        return ah ? 30 * MINUTE : 5 * MINUTE;
    }

    private JsonObject priceDays(long now) throws IOException, InterruptedException {
        if (days == null || daysUntil <= now) {
            days = client.days(false);
            terms = EventBook.history(days);
            daysUntil = now + 10 * MINUTE;
        }
        return days;
    }

    private long readSales(long now) throws IOException, InterruptedException {
        var manifest = client.days(true);
        LocalDate day = LocalDate.parse(MarketJson.string(manifest, "last_day"));
        if (!day.isBefore(utc(now)) || day.isBefore(utc(now).minusDays(5))) throw new IOException("Sales date unavailable");
        DayFiles.File file = DayFiles.lookup(manifest, day, true);
        if (sales == null || !sales.sha().equals(file.sha()) || !sales.taxKnown()) {
            var saved = cache.sales(file);
            if (saved != null && saved.taxKnown()) sales = saved;
            else {
                List<DayFiles.Term> terms;
                try {
                    terms = DayFiles.terms(priceDays(now), day);
                } catch (IOException malformed) {
                    terms = List.of();
                }
                if (saved != null && terms.isEmpty()) sales = saved;
                else {
                    if (!request.sales) return 0;
                    sales = DayFiles.readSales(file, client.archive(file), terms);
                    try {
                        cache.save(sales);
                    } catch (IOException e) {
                        LOG.warning("Could not cache resale pairs");
                    }
                }
            }
        }
        return 30 * MINUTE;
    }

    private long readReference(int days, long now) throws IOException, InterruptedException {
        if (bazaar == null) throw new IOException("No current snapshot");
        LocalDate day = utc(bazaar.updated()).minusDays(days);
        DayFiles.File file = DayFiles.lookup(priceDays(now), day, false);
        DayFiles.Prices prices = days == 1 ? yesterday : week;
        if (prices == null || !file.sha().equals(prices.sha())) {
            prices = cache.prices(file, days);
            if (prices == null) {
                if (request.days != days) return 0;
                prices = DayFiles.readPrices(file, client.archive(file));
                try {
                    cache.save(prices, days);
                } catch (IOException e) {
                    LOG.warning("Could not cache historical price samples");
                }
            }
            if (days == 1) yesterday = prices;
            else week = prices;
        }
        return Math.min(30 * MINUTE, DAY - Math.floorMod(now, DAY) + 1000);
    }

    @Override public void close() {
        request = OFF;
        reader.shutdownNow();
        if (client != null) client.close();
    }
}
