package hk.skymargin;

import static hk.skymargin.Hypixel.Feed.*;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * Single writer, immutable snapshots. A screen never waits for HTTP or NBT parsing.
 * The scheduler performs at most one request per turn, even during a full BIN scan.
 */
final class MarketService implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger("SkyMargin");
    private static final long MINUTE = 60_000L;
    private static final long MARKET_INTERVAL = 65_000L;
    private static final long SCAN_INTERVAL = 5 * MINUTE;
    private static final long RESOURCE_INTERVAL = 12 * 60 * MINUTE;
    static final long BAZAAR_MAX_AGE = 8 * MINUTE;

    enum Demand { OFF, BACKGROUND, BAZAAR, AUCTIONS, SALES, EVENTS, TRACK_EVENTS }
    record Lane(long next, int failures, int status) {}
    record Snapshot(Bazaar.Book bazaar, Auctions.Book auctions, Auctions.Tape tape,
                    Map<String, MarketJson.Item> catalog, boolean derpy, long mayorTime,
                    Map<Hypixel.Feed, Lane> lanes, int scanned, int pages, long blockedUntil, EventBook.Data events) {
        boolean taxKnown(long now) {
            return mayorTime != 0 && now - mayorTime < 30 * MINUTE && now >= mayorTime - MINUTE;
        }
        boolean derpyNow(long now) { return taxKnown(now) && derpy; }
        boolean usable(boolean ah, long now) {
            if (ah) return auctions != null && auctions.oldest() >= now - Auctions.MAX_AGE
                    && auctions.newest() <= now + MINUTE;
            return bazaar != null && bazaar.updated() >= now - BAZAAR_MAX_AGE && bazaar.updated() <= now + MINUTE;
        }
    }

    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("SkyMargin market reader").factory());
    private final LongSupplier clock;
    private final Hypixel.Source source;
    private final EnumMap<Hypixel.Feed, Lane> lanes = new EnumMap<>(Hypixel.Feed.class);
    private volatile Demand demand = Demand.OFF;
    private volatile Snapshot published;
    private volatile Hypixel client;
    private boolean started;

    // Worker-confined mutable state.
    private Bazaar.Book bazaar;
    private Auctions.Book auctions;
    private Auctions.Tape tape = new Auctions.Tape();
    private Map<String, MarketJson.Item> catalog = Map.of();
    private boolean derpy;
    private long mayorTime;
    private EventBook.Data events = new EventBook.Data();
    private long blockedUntil;
    private Auctions.Builder builder;
    private int scanned;
    private int pages;
    private long scanStarted;

    MarketService() {
        this(null, System::currentTimeMillis);
    }

    MarketService(Hypixel.Source testSource, LongSupplier clock) {
        this.clock = clock;
        this.source = testSource != null ? testSource : (feed, page) -> {
            if (client == null) client = new Hypixel();
            return client.fetch(feed, page);
        };
        for (var feed : Hypixel.Feed.values()) lanes.put(feed, new Lane(0, 0, 0));
        publish();
    }

    Snapshot snapshot() { return published; }

    void request(Demand next) {
        demand = next;
        if (!started && next != Demand.OFF) {
            started = true;
            worker.scheduleWithFixedDelay(this::poll, 0, 900, TimeUnit.MILLISECONDS);
        }
    }

    private void publish() {
        published = new Snapshot(bazaar, auctions, tape, catalog, derpy, mayorTime, Map.copyOf(lanes),
                scanned, pages, blockedUntil, events);
    }

    private void poll() {
        try {
            step(demand);
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException failure) {
            LOG.warning("Unexpected scanner error: " + failure.getClass().getSimpleName());
        }
    }

    private Hypixel.Feed due(Demand active, long now) {
        if (active == Demand.OFF || now < blockedUntil) return null;
        boolean wantsBz = active == Demand.BACKGROUND || active == Demand.BAZAAR || active == Demand.TRACK_EVENTS;
        if (wantsBz && lanes.get(BAZAAR).next <= now) return BAZAAR;
        if (lanes.get(ELECTION).next <= now) return ELECTION;
        if (active == Demand.EVENTS || active == Demand.TRACK_EVENTS) {
            if (lanes.get(NEWS).next <= now) return NEWS;
            if (lanes.get(FIRE_SALES).next <= now) return FIRE_SALES;
            if (active == Demand.EVENTS) return null;
        }
        if (active != Demand.BAZAAR && lanes.get(ENDED).next <= now) return ENDED;
        if (active == Demand.AUCTIONS && lanes.get(AUCTIONS).next <= now) return AUCTIONS;
        if (wantsBz && lanes.get(ITEMS).next <= now) return ITEMS;
        return null;
    }

    void step(Demand active) throws InterruptedException {
        long now = clock.getAsLong();
        if (builder != null && now - scanStarted > 4 * MINUTE) {
            discardScan();
            publish();
        }
        Hypixel.Feed feed = due(active, now);
        if (feed == null) return;
        try {
            JsonObject doc = source.fetch(feed, feed == AUCTIONS ? scanned : 0);
            long received = clock.getAsLong();
            long updated = feed == NEWS || feed == FIRE_SALES ? received : MarketJson.number(doc, "lastUpdated");
            if (updated < 1 || updated > received + MINUTE) throw new IOException("Invalid timestamp");
            switch (feed) {
                case BAZAAR -> {
                    if (bazaar == null || updated > bazaar.updated()) bazaar = Bazaar.read(doc);
                }
                case ELECTION -> {
                    boolean quad = MarketJson.derpy(doc);
                    if (updated >= mayorTime) {
                        events = events.election(EventBook.election(doc));
                        derpy = quad;
                        mayorTime = updated;
                    }
                }
                case NEWS -> events = events.news(EventBook.news(doc, received, java.time.ZoneId.systemDefault()), received);
                case FIRE_SALES -> events = events.sales(EventBook.sales(doc, received), received);
                case ITEMS -> catalog = MarketJson.catalog(doc);
                case ENDED -> tape = tape.add(Auctions.ended(doc), received);
                case AUCTIONS -> {
                    Auctions.Page page = Auctions.page(doc, scanned);
                    if (updated < received - Auctions.MAX_AGE) throw new IOException("Expired auction page");
                    if (scanned == 0) {
                        scanStarted = now;
                        builder = new Auctions.Builder();
                    }
                    builder.add(page);
                    pages = builder.pageCount();
                    scanned++;
                    if (scanned == pages) {
                        Auctions.Book complete = builder.finish();
                        if (auctions == null || complete.newest() >= auctions.newest()) auctions = complete;
                        discardScan();
                    }
                }
            }
            long interval = switch (feed) {
                case BAZAAR, ENDED -> MARKET_INTERVAL;
                case ELECTION, FIRE_SALES -> SCAN_INTERVAL;
                case NEWS -> 15 * MINUTE;
                case ITEMS -> RESOURCE_INTERVAL;
                case AUCTIONS -> builder == null ? SCAN_INTERVAL : 0;
            };
            lanes.put(feed, new Lane(received + interval, 0, 0));
        } catch (IOException | RuntimeException failure) {
            int attempts = Math.min(6, lanes.get(feed).failures + 1);
            int code = failure instanceof Hypixel.Status s ? s.code : -1;
            long wait = (code == 429 ? 120_000L : 30_000L) << (attempts - 1);
            wait = Math.min(wait, 15 * MINUTE);
            if (failure instanceof Hypixel.Status s) wait = Math.max(wait, s.waitMillis);
            long resume = clock.getAsLong() + wait;
            if (code == 429) blockedUntil = resume;
            if (feed == AUCTIONS) {
                discardScan();
                resume = Math.max(resume, clock.getAsLong() + MINUTE);
            }
            lanes.put(feed, new Lane(resume, attempts, code));
            LOG.warning("Market read failed for " + feed + " (" +
                    (code > 0 ? "HTTP " + code : failure.getClass().getSimpleName()) + "). Will retry.");
        } finally {
            publish();
        }
    }

    private void discardScan() {
        builder = null;
        scanned = pages = 0;
    }

    @Override public void close() {
        demand = Demand.OFF;
        worker.shutdownNow();
        if (client != null) client.close();
    }
}
