package hk.skymargin;

import static hk.skymargin.Fixtures.*;
import static hk.skymargin.MarketService.Demand.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;

final class MarketTests {
    private static final long NOW = 1_797_239_106_427L;
    private static int checks;

    static void run() throws Exception {
        preferences();
        dataSafety();
        orderBook();
        constraints();
        listings();
        saleSamples();
        pagination();
        scheduling();
        failureRecovery();
        ranking();
        System.out.println("PASS " + checks + " checks across 10 market test groups.");
    }

    private static void check(boolean result, String message) {
        checks++;
        if (!result) throw new AssertionError(message);
    }

    private static void equal(double result, double expected, String message) {
        check(Math.abs(result - expected) < .00001, message + " (expected " + expected + ", got " + result + ")");
    }

    @FunctionalInterface interface MayFail { void run() throws Exception; }
    private static void rejects(MayFail run, String message) throws Exception {
        try {
            run.run();
        } catch (IOException | IllegalArgumentException expected) {
            checks++;
            return;
        }
        throw new AssertionError(message);
    }

    private static void preferences() throws Exception {
        equal(Settings.parseBudget(" 2.5M "), 2_500_000, "Decimal magnitude");
        equal(Settings.parseBudget("50b"), 50_000_000_000L, "Maximum budget");
        for (String text : Arrays.asList("40", "100k", "1m", "10b", "0.000001m")) {
            long amount = Settings.parseBudget(text);
            equal(Settings.parseBudget(Settings.budgetText(amount)), amount, "Round-trip " + text);
        }
        for (String invalid : List.of("", "10kk", "0", "-100", "4.5", "0.00001k", "100B", "3e4", "NaN", "9,000", "0x8", "1..5"))
            equal(Settings.parseBudget(invalid), -1, "Reject " + invalid);
        var parent = Files.createTempDirectory("skymargin-test-");
        var file = parent.resolve("skymargin.json");
        try {
            Settings s = Settings.read(file);
            for (String language : List.of("en_us", "en_gb", "de_de")) {
                s.firstRunLanguage(file, language);
                check(s.english, "English on first launch for " + language);
            }
            for (String language : List.of("zh_hk", "zh_tw", "zh_cn", "lzh")) {
                s.firstRunLanguage(file, language);
                check(!s.english, "Traditional Chinese on first launch for " + language);
            }
            check(Files.notExists(file), "Choosing a default does not write preferences");
            equal(s.tax(false), 1250, "Default rate");
            s.flipper = 1;
            equal(s.tax(true), 4500, "Flipper I during Derpy");
            s.taxMode = Settings.TaxMode.NORMAL;
            equal(s.tax(true), 1125, "Explicit normal tax override");
            s.flipper = 2;
            s.taxMode = Settings.TaxMode.QUAD;
            equal(s.tax(false), 4000, "Explicit Derpy override");
            s.budget = 238005;
            s.stars.add("BZ:GOLD");
            check(s.write(file), "Save preferences");
            Settings saved = Settings.read(file);
            saved.firstRunLanguage(file, "en_us");
            check(!saved.english, "Preserve a saved Chinese preference");
            saved.english = true;
            check(saved.write(file), "Save English preference");
            saved = Settings.read(file);
            saved.firstRunLanguage(file, "zh_hk");
            check(saved.english, "Preserve a saved English preference");
            check(saved.budget == 238005 && saved.stars.contains("BZ:GOLD") && saved.flipper == 2, "Read preferences");
            saved.copy().stars.clear();
            check(saved.stars.size() == 1, "Cancel edit preserves favorites");
            Files.writeString(file, "{\"budget\":-1,\"flipper\":300,\"share\":0,\"sort\":\"bad\",\"stars\":null}");
            var sane = Settings.read(file);
            check(sane.budget > 0 && sane.share > 0 && sane.tax(false) == 1250 && sane.sort != null && sane.stars.isEmpty(),
                    "Invalid settings sanitized");
            Files.writeString(file, "{");
            equal(Settings.read(file).budget, 10_000_000, "Malformed settings fallback");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(parent);
        }
    }

    private static void dataSafety() throws Exception {
        for (Hypixel.Feed feed : Hypixel.Feed.values()) {
            var url = feed.url(0);
            check("https".equals(url.getScheme()) && "api.hypixel.net".equals(url.getHost()) &&
                    url.getUserInfo() == null && (url.getQuery() == null || url.getQuery().equals("page=0")),
                    "Only fixed public routes are used");
        }
        rejects(() -> Hypixel.Feed.AUCTIONS.url(-1), "Negative page");
        rejects(() -> Hypixel.Feed.AUCTIONS.url(Auctions.MAX_PAGES), "Excessive pages");
        rejects(() -> Hypixel.parse("{\"success\":false}".getBytes(StandardCharsets.UTF_8), false), "Failure response");
        rejects(() -> Hypixel.parse("{\"success\":true}".getBytes(StandardCharsets.UTF_8), false), "Missing time");
        rejects(() -> Hypixel.parse(new byte[12], true), "Malformed gzip");
        byte[] raw = election(NOW, "Derpy").toString().getBytes(StandardCharsets.UTF_8);
        var buffer = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(buffer)) { gzip.write(raw); }
        check(MarketJson.derpy(Hypixel.parse(buffer.toByteArray(), true)), "Compressed mayor response");
        check(MarketJson.derpy(Hypixel.parse(raw, false)), "Uncompressed mayor response");
        check(!MarketJson.derpy(election(NOW, "Marina")), "Regular mayor");
        check(MarketJson.fallbackName("ESSENCE_DRAGON").equals("Dragon Essence"), "Essence label");
        check(MarketJson.fallbackName("SHARD_WIKI_TIKI").equals("Wiki Tiki Shard"), "Shard label");
        check(MarketJson.fallbackName("ENCHANTMENT_ULTIMATE_WISE_5").equals("Ultimate Wise V"), "Enchant rank");
        check(MarketJson.clean("§aGold\n  ").equals("Gold"), "Format and controls stripped");
    }

    private static Bazaar.Book book(JsonObject product) throws IOException {
        JsonObject source = doc(NOW), products = new JsonObject();
        source.add("products", products);
        products.add("GOLD", product);
        return Bazaar.read(source);
    }

    private static Idea order(JsonObject product, Settings prefs) throws IOException {
        List<Idea> ideas = Bazaar.ideas(book(product), Map.of(), prefs, false);
        return ideas.isEmpty() ? null : ideas.getFirst();
    }

    private static void orderBook() throws Exception {
        var data = product(100, 110, 1_008_000, 1_008_000);
        Settings prefs = new Settings();
        Idea row = order(data, prefs);
        equal(row.buy(), 100.1, "Highest bid + 0.1, not quick status");
        equal(row.sell(), 109.9, "Lowest ask - 0.1, not quick status");
        equal(row.count(), 35, "Two sequential fills plus handling");
        equal(row.cost(), 3503.5, "Buy capital");
        equal(row.fees(), 48.1, "Round sale tax up to a tenth");
        equal(row.profit(), 294.9, "Batch net after sale tax");
        var details = (Idea.Order) row.details();
        equal(details.minutes(), 14.75, "Estimated cycle length");
        equal(row.hourly(), 294.9 * 60.0 / 14.75, "Coin rate is net/time");
        equal(details.breakEven(), 101.4, "Break-even rounds up");
        equal(details.quickExit(), -49.6, "Instant exit includes depth and tax");
        equal(details.priceDropNet(), 218.8, "Stress-test a 2% decline after tick rounding and tax");
        check(row.matches("gOLd") && !row.matches("ore"), "Search names");
        prefs.budget = 1001;
        equal(order(data, prefs).count(), 10, "Precise budget division without floating-point truncation");
        prefs.budget = 100;
        check(order(data, prefs) == null, "Can't afford one unit");
        prefs.budget = 10_000_000;
        prefs.share = 1;
        equal(order(data, prefs).count(), 7, "More conservative market share");
        prefs.share = 5;
        prefs.minutes = 5;
        equal(order(data, prefs).count(), 10, "Short time window");
        var marginal = product(100, 103, 200_000, 200_000);
        prefs.minutes = 30;
        check(order(marginal, prefs) != null, "Marginal trade is profitable normally");
        check(Bazaar.ideas(book(marginal), Map.of(), prefs, true).isEmpty(), "Derpy eliminates a thin spread");
    }

    private static void constraints() throws Exception {
        var prefs = new Settings();
        long many = 1_000_000_000L;
        check(order(product(105, 102, many, many), prefs) == null, "Crossed book");
        check(order(product(100, 101, many, many), prefs) == null, "Fees wipe out edge");
        check(order(product(100, 150, many, many), prefs) == null, "Suspicious spread");
        check(order(product(105, 110, 0, many), prefs) == null, "Missing sell turnover");
        check(order(product(105, 110, many, 0), prefs) == null, "Missing buy turnover");
        check(order(product(105, 110, many, 5), prefs) == null, "Slow side limits both fills");
        var thin = product(100, 110, many, many);
        thin.add("sell_summary", new JsonArray());
        check(order(thin, prefs) == null, "Missing summary must not use average prices");
        var bids = thin.getAsJsonArray("sell_summary");
        bids.add(quote(100, 15, 1));
        bids.add(quote(94, 20, 3));
        check(order(thin, prefs) == null, "Isolated high bid lacks support");
        bids.add(quote(99.5, 7, 1));
        bids.add(quote(9999, 0, 5));
        bids.add(quote(108.123, 100, 3));
        equal(order(thin, prefs).count(), 22, "Near-book depth cap and invalid level handling");
        var fast = product(100, 110, many, many);
        fast.getAsJsonArray("sell_summary").add(quote(100, 72_000, 4));
        fast.getAsJsonArray("buy_summary").add(quote(110, 72_000, 4));
        prefs.minutes = 60;
        prefs.share = 10;
        equal(order(fast, prefs).count(), 71_680, "Stackable cap");
        equal(Bazaar.ideas(book(fast), Map.of("GOLD", new MarketJson.Item("Gold", true)), prefs, false)
                .getFirst().count(), 256, "Unstackable cap");
        var costly = product(125_000_000, 150_000_000, many, many);
        prefs.budget = Settings.MAX_BUDGET;
        equal(order(costly, prefs).count(), 6, "Sell offer cannot exceed 1B");
        check(order(product(500_000_000, 500_000_010, many, many), prefs) == null, "Price limit");
    }

    private static Auctions.Book auctions(JsonObject doc) throws Exception {
        var builder = new Auctions.Builder();
        builder.add(Auctions.page(doc, 0));
        return builder.finish();
    }

    private static void listings() throws Exception {
        var key = ItemIdentity.decode(nbt("SAME", "Same display", 1, 2, 1));
        check(key != null && key.name().equals("Same display") && key.count() == 1, "NBT decode and format cleanup");
        check(key.equals(ItemIdentity.decode(nbt("SAME", "Same display", 1, 2, 2))), "Per-item UUID and creation time ignored");
        check(!key.equals(ItemIdentity.decode(nbt("SAME", "Same display", 1, 3, 1))), "Upgrade levels must match");
        check(!key.equals(ItemIdentity.decode(nbt("SAME", "Same display", 2, 2, 1))), "Lot sizes must match");
        check(!key.equals(ItemIdentity.decode(nbt("OTHER", "Same display", 1, 2, 1))), "IDs must match");
        check(ItemIdentity.decode(nbt("PET", "Wolf", 1, 0, 5)) == null, "Skip pets");
        check(ItemIdentity.decode("!!!") == null && ItemIdentity.decode("A".repeat(150_000)) == null, "Invalid NBT safely skipped");
        equal(Auctions.listingFee(9_999_999), 100000, "Under 10M fee");
        equal(Auctions.listingFee(10_000_000), 200000, "10M fee");
        equal(Auctions.listingFee(100_000_000), 2_000_000, "100M fee");
        equal(Auctions.listingFee(100_000_001), 2_500_001, "Above 100M fee");
        equal(Auctions.claimTax(999_999, true), 0, "No collection tax below 1M");
        equal(Auctions.claimTax(1_000_075, false), 75, "Collection tax cap");
        equal(Auctions.claimTax(1_500_000, false), 15000, "Normal collection tax");
        equal(Auctions.claimTax(1_500_000, true), 60000, "Quad applies to collection");
        var prefs = new Settings();
        var book = auctions(page(NOW, 0, 1, 1));
        var tape = new Auctions.Tape();
        var idea = Auctions.ideas(book, tape, prefs, false, NOW).getFirst();
        equal(idea.buy(), 2_000_000, "Cheapest active BIN");
        equal(idea.sell(), 2_277_000, "Undercut the next whole-lot listing by 1%");
        equal(idea.fees(), 46_740, "Listing, duration reserve and claim fees");
        equal(idea.profit(), 230260, "Net auction profit");
        equal(idea.required(), 2_023_970, "Reserve listing fee before buying");
        equal(idea.hourly(), 0, "No invented hourly auction yield");
        prefs.budget = 2_023_969;
        check(Auctions.ideas(book, tape, prefs, false, NOW).isEmpty(), "BIN budget includes fees");
        prefs.budget++;
        check(!Auctions.ideas(book, tape, prefs, false, NOW).isEmpty(), "Exact BIN budget");
        prefs.budget = 10_000_000;
        prefs.soldOnly = true;
        check(Auctions.ideas(book, tape, prefs, false, NOW).isEmpty(), "Sales-only filter");
        prefs.soldOnly = false;
        for (String keyToChange : List.of("bin", "claimed", "end", "item_bytes", "highest_bid_amount")) {
            var doc = page(NOW, 0, 1, 1);
            var first = doc.getAsJsonArray("auctions").get(0).getAsJsonObject();
            switch (keyToChange) {
                case "claimed" -> first.addProperty("claimed", true);
                case "bin" -> first.addProperty("bin", false);
                case "end" -> first.addProperty("end", NOW + 3000);
                case "highest_bid_amount" -> first.addProperty("highest_bid_amount", 1);
                default -> first.addProperty("item_bytes", "bad");
            }
            check(Auctions.ideas(auctions(doc), tape, prefs, false, NOW).isEmpty(), "Reject ineligible lot: " + keyToChange);
        }
        var sameSeller = page(NOW, 0, 1, 1);
        for (var row : sameSeller.getAsJsonArray("auctions")) row.getAsJsonObject().addProperty("auctioneer", uuid(44));
        check(Auctions.ideas(auctions(sameSeller), tape, prefs, false, NOW).isEmpty(), "Require independent sellers");
        var outlier = page(NOW, 0, 1, 1);
        outlier.getAsJsonArray("auctions").get(0).getAsJsonObject().addProperty("starting_bid", 1);
        check(Auctions.ideas(auctions(outlier), tape, prefs, false, NOW).isEmpty(), "No implausible outlier with no sales");
        check(Auctions.ideas(book, tape, prefs, false, NOW + Auctions.MAX_AGE + 1).isEmpty(), "Oldest page expires");
    }

    private static void saleSamples() throws Exception {
        var prefs = new Settings();
        var book = auctions(page(NOW, 0, 1, 1));
        var batch = Auctions.ended(ended(NOW));
        var tape = new Auctions.Tape().add(batch, NOW).add(batch, NOW);
        equal(tape.batches().size(), 1, "Repeated CDN minute counts once");
        tape = tape.add(new Auctions.Batch(NOW + 500, batch.sales()), NOW + 500);
        var idea = Auctions.ideas(book, tape, prefs, false, NOW + 500).getFirst();
        equal(((Idea.Lot) idea.details()).sales(), 1, "Overlapping samples deduplicated by auction");
        equal(idea.sell(), 2_242_350, "Observed sale caps relist");
        var ended = ended(NOW);
        ended.getAsJsonArray("auctions").get(0).getAsJsonObject().addProperty("auction_id", uuid(1));
        var closed = tape.add(Auctions.ended(ended), NOW);
        check(Auctions.ideas(book, closed, prefs, false, NOW).isEmpty(), "Newly sold lot not recommended from cache");
        var expired = new Auctions.Tape().add(Auctions.ended(ended(NOW - Auctions.SALES_WINDOW - 1)), NOW);
        check(expired.batches().isEmpty(), "Old samples pruned");
        var lowSale = ended(NOW);
        lowSale.getAsJsonArray("auctions").get(0).getAsJsonObject().addProperty("auction_id", uuid(101));
        lowSale.getAsJsonArray("auctions").get(0).getAsJsonObject().addProperty("price", 2_000_000);
        check(Auctions.ideas(book, tape.add(Auctions.ended(lowSale), NOW), prefs, false, NOW)
                .isEmpty(), "Low sale eliminates theoretical spread");
    }

    private static void pagination() throws Exception {
        rejects(() -> Auctions.page(page(NOW, 1, 2, 1), 0), "Wrong page");
        rejects(() -> Auctions.page(page(NOW, 0, 400, 1), 0), "Oversized scan");
        rejects(() -> Auctions.page(page(NOW, 0, 2, 0), 0), "Empty active page");
        var growing = new Auctions.Builder();
        growing.add(Auctions.page(page(NOW, 0, 2, 1), 0));
        growing.add(Auctions.page(page(NOW, 1, 3, 1), 1));
        rejects(growing::finish, "Do not omit newly reported page");
        growing.add(Auctions.page(page(NOW, 2, 3, 1), 2));
        equal(growing.finish().pages(), 3, "Include added page in completed scan");
        var builder = new Auctions.Builder();
        builder.add(Auctions.page(page(NOW, 0, 2, 1), 0));
        rejects(builder::finish, "A partial book must stay unpublished");
        rejects(() -> builder.add(Auctions.page(page(NOW, 0, 2, 1), 0)), "Duplicate page");
        var copy = page(NOW, 0, 2, 1);
        copy.addProperty("page", 1);
        builder.add(Auctions.page(copy, 1));
        var result = builder.finish();
        equal(result.pages(), 2, "Complete book published");
        equal(result.groups().values().iterator().next().size(), 5, "Deduplicate same auction across pages");
    }

    private static void scheduling() throws Exception {
        var now = new AtomicLong(NOW);
        List<Hypixel.Feed> calls = new ArrayList<>();
        try (var service = new MarketService((f, p) -> {
            calls.add(f);
            return f == Hypixel.Feed.AUCTIONS ? page(now.get(), p, 2, 1) : feed(f, now.get(), p);
        }, now::get)) {
            service.step(OFF);
            check(calls.isEmpty(), "No network while disabled");
            for (int i = 0; i < 10; i++) service.step(BAZAAR);
            check(calls.equals(List.of(Hypixel.Feed.BAZAAR, Hypixel.Feed.ELECTION, Hypixel.Feed.ITEMS)), "No repeat or AH fetch from Bazaar");
            check(service.snapshot().taxKnown(now.get()), "Fresh mayor");
            check(!service.snapshot().taxKnown(now.get() + 30 * 60_000), "Stale mayor");
            check(!service.snapshot().usable(false, NOW + MarketService.BAZAAR_MAX_AGE + 1), "Stale Bazaar hidden");
            service.step(BACKGROUND);
            service.step(BACKGROUND);
            equal(calls.size(), 4, "Background only adds sale samples");
            service.step(AUCTIONS);
            check(service.snapshot().auctions() == null && service.snapshot().scanned() == 1, "First page progress without publishing");
            service.step(AUCTIONS);
            check(service.snapshot().auctions() != null && service.snapshot().scanned() == 0, "Complete pages released together");
            service.step(AUCTIONS);
            equal(calls.size(), 6, "Full scan cooldown");
            now.addAndGet(64_999);
            service.step(BAZAAR);
            equal(calls.size(), 6, "No early poll");
            now.incrementAndGet();
            service.step(BAZAAR);
            equal(calls.size(), 7, "Market refresh on time");
            equal(service.snapshot().bazaar().updated(), now.get(), "New snapshot selected");
        }
    }

    private static void failureRecovery() throws Exception {
        var now = new AtomicLong(NOW);
        var calls = new AtomicInteger();
        try (var service = new MarketService((f, p) -> {
            if (calls.incrementAndGet() == 1) throw new Hypixel.Status(429, 150_000L);
            return feed(f, now.get(), p);
        }, now::get)) {
            service.step(BAZAAR);
            now.addAndGet(149_999);
            service.step(AUCTIONS);
            equal(calls.get(), 1, "Global 429 delay respects Retry-After across tabs");
            now.incrementAndGet();
            service.step(BAZAAR);
            check(service.snapshot().usable(false, now.get()) && service.snapshot().lanes()
                    .get(Hypixel.Feed.BAZAAR).failures() == 0, "Recovers after limit");
        }
        var count = new AtomicInteger();
        try (var service = new MarketService((f, p) -> {
            if (f == Hypixel.Feed.BAZAAR && count.incrementAndGet() > 1) throw new IOException("offline");
            return feed(f, now.get(), p);
        }, now::get)) {
            service.step(BAZAAR);
            var lastGood = service.snapshot().bazaar();
            now.addAndGet(66_000);
            service.step(BAZAAR);
            check(lastGood == service.snapshot().bazaar() && service.snapshot().lanes()
                    .get(Hypixel.Feed.BAZAAR).failures() == 1, "Keep last good book on transient failure");
        }
    }

    private static void ranking() throws Exception {
        var prefs = new Settings();
        var list = Bazaar.ideas(Bazaar.read(bazaar(NOW)), Map.of(), prefs, false);
        check(list.size() > 3, "Multiple opportunities");
        for (var sort : Settings.Sort.values()) {
            Ranking.sort(list, sort, false);
            for (int i = 1; i < list.size(); i++) {
                Idea a = list.get(i - 1), b = list.get(i);
                check(switch (sort) {
                    case SPEED -> a.hourly() >= b.hourly();
                    case PROFIT -> a.profit() >= b.profit();
                    case RETURN -> a.roi() >= b.roi();
                }, "Descending " + sort);
            }
        }
        prefs.stars.add(list.getFirst().key());
        equal(Ranking.filter(list, "", true, prefs).size(), 1, "Favorites");
        check(!Ranking.filter(list, "shard_chill", false, prefs).isEmpty(), "Search internal ID");
        check(Ranking.filter(list, "no matches", false, prefs).isEmpty(), "Empty filter result");
        var bins = Auctions.ideas(auctions(page(NOW, 0, 1, 9)),
                new Auctions.Tape().add(Auctions.ended(ended(NOW)), NOW), prefs, false, NOW);
        Ranking.sort(bins, Settings.Sort.SPEED, true);
        check(bins.getFirst().id().equals("ITEM_0"), "Observed sales outrank asking prices");
    }
}
