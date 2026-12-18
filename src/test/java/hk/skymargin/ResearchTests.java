package hk.skymargin;

import static hk.skymargin.Fixtures.*;
import static hk.skymargin.Trends.*;
import com.github.luben.zstd.Zstd;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ResearchTests {
    private static final LocalDate DATE = LocalDate.of(2026, 12, 13);
    private static final long START = DATE.toEpochDay() * 86400;
    private static final long NOW = (START + 86400 + 321) * 1000;
    private static int checks;

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    private static void same(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < 0.0001, message + ": " + actual + " != " + expected);
    }
    private static void reject(MarketTests.MayFail fn, String message) throws Exception {
        try {
            fn.run();
        } catch (IOException | IllegalArgumentException e) {
            checks++;
            return;
        }
        throw new AssertionError(message);
    }

    static void run() throws Exception {
        ownership();
        live();
        filters();
        historical();
        archives();
        chart();
        System.out.println("PASS " + checks + " checks across 6 resale and price history test groups.");
    }

    private static JsonObject trade(int id, int seller, int buyer, long time, long price) {
        var row = new JsonObject();
        row.addProperty("item_id", "WOLF_RING");
        row.addProperty("name", "Wolf Ring");
        row.addProperty("count", 1);
        row.addProperty("bin", true);
        row.addProperty("auction_id", uuid(id));
        row.addProperty("seller", uuid(seller));
        row.addProperty("buyer", uuid(buyer));
        row.addProperty("seller_profile", uuid(seller + 101));
        row.addProperty("buyer_profile", uuid(buyer + 101));
        row.addProperty("time", time);
        row.addProperty("start", time - 30);
        row.addProperty("price", price);
        var extra = new JsonObject();
        extra.addProperty("uuid", "00112233-4455-6677-8899-aabbccddeeff");
        extra.addProperty("id", "WOLF_RING");
        var tag = new JsonObject();
        tag.add("ExtraAttributes", extra);
        var nbt = new JsonObject();
        nbt.add("tag", tag);
        nbt.addProperty("Count", 1);
        row.add("nbt", nbt);
        return row;
    }

    private static List<Resales.Pair> matched(JsonObject... rows) {
        var matcher = new Resales.Matcher();
        for (var row : rows) matcher.accept(row, false);
        return matcher.finish();
    }

    private static void ownership() {
        var a = trade(1, 3, 4, START + 100, 915_000);
        var b = trade(2, 4, 5, START + 200, 1_200_000);
        var c = trade(3, 5, 6, START + 300, 1_400_000);
        var both = matched(a, b, c);
        check(both.size() == 2, "Three consecutive trades give only two pairs");
        same(both.getLast().paid(), 1_200_000, "Never skip the intermediate price");
        same(both.getFirst().duration(), 100_000, "Seconds converted to milliseconds");
        same(both.getFirst().net(new Settings()), 259_800, "Listing, reserve and claim tax");
        check(matched(a, b, b).size() == 1, "Duplicated auction");
        check(matched(b, a).isEmpty(), "Reversed chain");
        for (String key : List.of("auction_id", "seller", "buyer", "seller_profile", "name", "item_id")) {
            var broken = b.deepCopy();
            broken.remove(key);
            check(matched(a, broken).isEmpty(), "Missing " + key);
        }
        var changed = b.deepCopy();
        changed.getAsJsonObject("nbt").addProperty("star", 1);
        check(matched(a, changed).isEmpty(), "Changed equipment excluded");
        changed = b.deepCopy();
        changed.getAsJsonObject("nbt").getAsJsonObject("tag").getAsJsonObject("ExtraAttributes")
                .addProperty("uuid", uuid(33));
        check(matched(a, changed).isEmpty(), "Different unique items");
        changed = b.deepCopy();
        changed.addProperty("seller_profile", uuid(11));
        check(matched(a, changed).isEmpty(), "Different profile");
        changed = b.deepCopy();
        changed.addProperty("seller", uuid(11));
        check(matched(a, changed).isEmpty(), "Different owner even with same profile");
        changed = b.deepCopy();
        changed.addProperty("start", START + 90);
        check(matched(a, changed).isEmpty(), "Listing predates purchase");
        check(matched(a, trade(2, 4, 3, START + 210, 1_200_000)).isEmpty(), "Round trip to initial seller");
        check(matched(a, trade(2, 7, 5, START + 210, 1_200_000)).isEmpty(), "Intervening owner");
        check(matched(a, trade(1, 4, 6, START + 210, 1_200_000)).isEmpty(), "Same auction id");
        check(MarketJson.uuid(uuid(0)).isEmpty(), "Empty UUID");
        check(MarketJson.uuid("00112233-4455-6677-8899-AABBCCDDEEFF").equals("00112233445566778899aabbccddeeff"),
                "UUID normalized");
    }

    private static void live() throws Exception {
        String item = nbt("WOLF_RING", "Wolf Ring", 1, 0, 33);
        String other = nbt("WOLF_RING", "Wolf Ring", 1, 0, 34);
        var a = sale(1, 1_000_000L, NOW - 90_000, item);
        var b = sale(2, 1_800_000L, NOW - 40_000, item);
        b.addProperty("seller", uuid(55));
        b.addProperty("buyer", uuid(65));
        var doc = ended(NOW);
        JsonArray transactions = new JsonArray();
        transactions.add(a);
        doc.add("auctions", transactions);
        var one = new Auctions.Tape().add(Auctions.ended(doc), NOW);
        var listing = listing(2, 55, 1_800_000L, NOW, item);
        listing.addProperty("start", NOW - 80_000);
        var page = page(NOW, 0, 1, 0);
        page.getAsJsonArray("auctions").add(listing);
        var builder = new Auctions.Builder();
        builder.add(Auctions.page(page, 0));
        var book = builder.finish();
        check(book.groups().isEmpty() && book.relists().size() == 1, "Relists independent of comparables");
        var open = Resales.live(one, book, NOW, false);
        check(open.open().size() == 1 && open.sold().isEmpty(), "Asks cannot be counted as sales");
        check(open.open().getFirst().open(), "Expiry must be present");
        var changedPage = page.deepCopy();
        changedPage.getAsJsonArray("auctions").get(0).getAsJsonObject().addProperty("item_bytes",
                nbt("WOLF_RING", "Wolf Ring", 1, 4, 33));
        var changedBuilder = new Auctions.Builder();
        changedBuilder.add(Auctions.page(changedPage, 0));
        check(Resales.live(one, changedBuilder.finish(), NOW, false).open().isEmpty(),
                "Upgraded equipment cannot be used as a relist");
        var ownerPage = page.deepCopy();
        ownerPage.getAsJsonArray("auctions").get(0).getAsJsonObject().addProperty("auctioneer", uuid(68));
        var ownerBuilder = new Auctions.Builder();
        ownerBuilder.add(Auctions.page(ownerPage, 0));
        check(Resales.live(one, ownerBuilder.finish(), NOW, false).open().isEmpty(), "Different relister");
        check(Resales.live(one, book, NOW + Auctions.MAX_AGE + 1, false).open().isEmpty(), "Expired scan");
        transactions.add(b);
        transactions.add(a);
        var tape = one.add(Auctions.ended(doc), NOW);
        var result = Resales.live(tape, book, NOW, true);
        check(result.sold().size() == 1 && result.open().isEmpty(), "Confirmed close removes active ask");
        var sold = result.sold().getFirst();
        check(sold.quad() && !sold.open() && sold.duration() == 50_000, "Tax and timestamps");
        check(Resales.live(tape, book, NOW + Auctions.SALES_WINDOW + 1, false).sold().isEmpty(), "Old sample");
        b.addProperty("item_bytes", other);
        check(Resales.live(one.add(Auctions.ended(doc), NOW), book, NOW, false).sold().isEmpty(), "Same model but different instance");
        b.addProperty("item_bytes", nbt("WOLF_RING", "Wolf Ring", 1, 3, 33));
        check(Resales.live(one.add(Auctions.ended(doc), NOW), null, NOW, false).sold().isEmpty(), "New upgrades");
        page.getAsJsonArray("auctions").add(listing(4, 55, 1_820_000L, NOW, item));
        page.getAsJsonArray("auctions").get(1).getAsJsonObject().addProperty("start", NOW - 60_000);
        builder = new Auctions.Builder();
        builder.add(Auctions.page(page, 0));
        check(builder.finish().relists().isEmpty(), "Duplicated UID is not reliable");
        var reads = new ArrayList<Hypixel.Feed>();
        try (var service = new MarketService((f, p) -> {
            reads.add(f); return feed(f, NOW, p);
        }, () -> NOW)) {
            for (int i = 0; i < 5; i++) service.step(MarketService.Demand.SALES);
            check(reads.equals(List.of(Hypixel.Feed.ELECTION, Hypixel.Feed.ENDED)), "Sales tab avoids full BIN scan");
        }
    }

    private static void filters() {
        var prefs = new Settings();
        var cheap = new Resales.Pair("A", "Wolf Ring", 1, 100_000, 130_000, NOW - 80_000, NOW - 20_000, 0, false);
        var fast = new Resales.Pair("A", "Wolf Ring", 1, 150_000, 200_000, NOW - 20_000, NOW - 10_000, 0, false);
        var big = new Resales.Pair("B", "Wolf Hat", 1, 11_000_000, 20_000_000, NOW - 50_000, NOW, 0, false);
        var suspicious = new Resales.Pair("B", "Wolf Hat", 1, 10_000, 20_000_000, NOW - 40_000, NOW, 0, false);
        var loss = new Resales.Pair("A", "Wolf Ring", 1, 200_000, 200_010, NOW - 6000, NOW - 5000, 0, false);
        var list = List.of(cheap, fast, big, suspicious, loss);
        var popular = Resales.rank(list, prefs, Resales.Sort.REPEATS, false, true, "", NOW);
        check(popular.size() == 2 && popular.getFirst().occurrences() == 2, "Frequency among profitable samples");
        check(popular.getFirst().pair().equals(fast), "Latest matched pair per product");
        check(popular.getFirst().samples() == 3 && popular.getFirst().medianNet() == cheap.net(prefs),
                "Median includes unprofitable resales");
        check(popular.getFirst().medianTime() == 10_000, "Typical duration includes all matches");
        check(Resales.rank(list, prefs, Resales.Sort.QUICK, false, true, "", NOW).getFirst().pair().equals(fast), "Shortest hold");
        check(Resales.rank(list, prefs, Resales.Sort.NET, false, true, "", NOW).getFirst().pair().equals(big), "Profit sort");
        check(Resales.rank(list, prefs, Resales.Sort.NET, true, true, "", NOW).size() == 2, "Budget filter");
        check(Resales.rank(list, prefs, Resales.Sort.NET, false, false, "wolf hat", NOW).size() == 2, "Include unusual trades");
        check(Resales.rank(list, prefs, Resales.Sort.LATEST, false, true, "", NOW).getFirst().pair().equals(big), "Latest sort");
        check(Resales.rank(list, prefs, Resales.Sort.LATEST, false, true, "other", NOW).isEmpty(), "Unmatched search");
    }

    private static JsonObject parse(String json) { return JsonParser.parseString(json).getAsJsonObject(); }

    private static void historical() throws Exception {
        check(HistoryClient.chartUrl("ENCHANTMENT_X:1", false).toString().equals(
                "https://skytrack.twango.dev/data/items/enchantment-x.1.json"), "Skytrack slug");
        check(HistoryClient.chartUrl("WOLF_RING", true).toString().equals(
                "https://api.skyah.net/v1/history/WOLF_RING?res=hour"), "SkyAH hourly");
        for (String invalid : List.of("", "/../", "https://example.org/", "A#q", "X?Y", ".."))
            reject(() -> HistoryClient.chartUrl(invalid, false), "Refuse external path");
        var board = parse("""
                {"products":{
                  "B":{"name":"Wolf Ring","buy":135,"sell":102,"buy_day":90,"sell_day":100,"sell_volume_week":7000,"buy_volume_week":50000},
                  "C":{"name":"Wolf Fur","buy":156,"sell":133,"buy_day":139,"sell_day":150,"sell_volume_week":80000,"buy_volume_week":12000},
                  "D":{"name":"Wolf Claw","buy":6500,"sell":1,"buy_day":30,"sell_day":1,"buy_volume_week":20000,"sell_volume_week":9},
                  "F":{"name":"Wolf Bone","buy":0,"sell":null,"buy_day":0,"sell_day":0}
                }}
                """);
        board.addProperty("updated", NOW / 1000);
        var market = readBoard(board, false, NOW);
        var ranking = rank(market, null, Metric.BUY, Period.DAY_MEDIAN, true, true, "");
        check(ranking.size() == 2 && ranking.getFirst().quote().id().equals("B"), "Filtered gainers");
        same(ranking.getFirst().change(), 50, "Median based change");
        check(rank(market, null, Metric.BUY, Period.DAY_MEDIAN, true, false, "").getFirst().quote().id().equals("D"),
                "All permits thin markets");
        var falling = rank(market, null, Metric.SELL, Period.DAY_MEDIAN, false, true, "");
        check(falling.size() == 1 && falling.getFirst().quote().id().equals("C"), "Sell price falling");
        check(rank(market, null, Metric.BUY, Period.DAY_AGO, true, true, "").isEmpty(), "No fabricated reference");
        check(rank(market, null, Metric.BUY, Period.DAY_MEDIAN, false, true, "Wolf Ring").size() == 1,
                "Search also covers opposite direction");
        reject(() -> readBoard(board, false, NOW + HOUR), "Reject old price snapshot");
        var ah = parse("""
                {"items":{"CAT":{"name":"Cat","hour":{"p50":700,"sales":3},"day":{"p50":500,"sales":21},
                    "week":{"p50":400},"month":{"p50":1000}}}}
                """);
        ah.addProperty("data_updated", NOW / 1000);
        var marketAh = readBoard(ah, true, NOW);
        var cat = marketAh.quotes().get("CAT");
        same(move(cat, Metric.AH, Period.DAY_WEEK, NOW, null).change(), 25, "Day versus week medians");
        same(move(cat, Metric.AH, Period.DAY_MONTH, NOW, null).change(), -50, "Day versus month medians");
        same(move(cat, Metric.AH, Period.HOUR_DAY, NOW, null).change(), 40, "Hour versus day medians");
    }

    private static DayFiles.File manifest(byte[] bytes, boolean sales, int count) {
        return new DayFiles.File(DATE, bytes.length, count, DayFiles.checksum(bytes), sales);
    }

    private static void archives() throws Exception {
        var temp = Files.createTempDirectory("skymargin-test-");
        var cache = new HistoryCache(temp);
        try {
            var a = trade(1, 3, 4, START + 50, 900_000);
            var b = trade(2, 4, 5, START + 111, 1_900_000);
            var raw = (a + "\n" + b).getBytes(StandardCharsets.UTF_8);
            byte[] bytes = Zstd.compress(raw);
            var file = manifest(bytes, true, 2);
            var list = parse("{\"days\":[{\"day\":\"" + DATE + "\",\"bytes\":" + bytes.length + ",\"sha256\":\""
                    + file.sha() + "\",\"sales\":2,\"mayors\":[{\"name\":\"Derpy\",\"from\":" + START +
                    ",\"to\":" + (START + 86400) + "}]}]}");
            check(DayFiles.lookup(list, DATE, true).equals(file), "Read correct manifest day");
            reject(() -> DayFiles.lookup(list, DATE.plusDays(1), true), "Missing date");
            var sales = DayFiles.readSales(file, bytes, DayFiles.terms(list, DATE));
            check(sales.taxKnown() && sales.pairs().size() == 1 && sales.pairs().getFirst().quad(), "Historical mayor");
            check(!DayFiles.readSales(file, bytes, List.of()).taxKnown(), "Unknown mayor marked");
            cache.save(sales);
            check(cache.sales(file).equals(sales), "Sales cache round trip");
            try (var zip = new java.util.zip.GZIPInputStream(Files.newInputStream(temp.resolve("sold.gz")))) {
                String saved = new String(zip.readAllBytes(), StandardCharsets.ISO_8859_1);
                check(!saved.contains(uuid(4)) && !saved.contains(uuid(2)), "No player or auction IDs on disk");
            }
            reject(() -> DayFiles.readSales(manifest(bytes, true, 3), bytes, List.of()), "Incomplete file");
            var reversed = Zstd.compress((b + "\n" + a).getBytes(StandardCharsets.UTF_8));
            reject(() -> DayFiles.readSales(manifest(reversed, true, 2), reversed, List.of()), "Out-of-order file");
            var wrong = new DayFiles.File(DATE, bytes.length, 2, "0".repeat(64), true);
            reject(() -> DayFiles.readSales(wrong, bytes, List.of()), "A valid stream with wrong checksum must fail");
            bytes[bytes.length - 1] ^= 4;
            reject(() -> DayFiles.readSales(file, bytes, List.of()), "Checksum mismatch");
            check(cache.sales(manifest(bytes, true, 2)) == null, "Revised day invalidates cache");
            byte[] prices = Zstd.compress(("{\"product_id\":\"CAT\",\"t\":[" + (START + 100) + "," +
                    (START + 320) + "," + (START + 400) + "],\"buy\":[300,307.2,308.9],\"sell\":[280,290,291],"
                    + "\"buy_orders\":[[[1,2,3]]],\"unused\":null}\n").getBytes(StandardCharsets.UTF_8));
            var ref = manifest(prices, false, 1);
            var market = DayFiles.readPrices(ref, prices);
            cache.save(market, 1);
            cache.save(market, 7);
            var q = new Quote("CAT", "Cat", 617.8, 600, 500, 490, 0, 0, 0, 0, 12345, 0);
            for (var reference : List.of(market, cache.prices(ref, 1), cache.prices(ref, 7))) {
                same(reference.nearest("CAT", NOW - DAY, Metric.BUY).value(), 308.9, "Five minute sample");
                same(reference.nearest("CAT", NOW - DAY, Metric.SELL).value(), 291, "Matched sell side");
                same(move(q, Metric.BUY, Period.DAY_AGO, NOW, reference).change(), 100, "24h aligned comparison");
                same(move(q, Metric.BUY, Period.WEEK_AGO, NOW + DAY * 6, reference).change(), 100, "7d comparison");
                check(reference.nearest("CAT", NOW, Metric.BUY) == null, "Ignore other days");
                check(reference.nearest("CAT", NOW - DAY + HOUR, Metric.BUY) == null, "No price across gaps");
            }
            Files.writeString(temp.resolve("day.gz"), "truncated");
            check(cache.prices(ref, 1) == null, "Corruption treated as a cache miss");
        } finally {
            try (var files = Files.list(temp)) {
                for (var p : files.toList()) Files.deleteIfExists(p);
            }
            Files.deleteIfExists(temp);
        }
    }

    private static void chart() throws Exception {
        long t = NOW / 1000;
        var doc = parse("{\"bazaar\":{\"raw\":[[" + (t - 60) + ",135,125],[" + (t - 120) +
                ",130,115],[" + (t - 300) + ",115,100],[" + (t - 180) + ",95,90],[" + (t - 60) +
                ",125,109],[" + (t + 86400) + ",500,500],[1,999,999],[12]]}}");
        var s = readSeries(doc, "FERN", false, NOW);
        check(s.samples().size() == 4, "Filter invalid, duplicate and future points");
        var w = window(s, Metric.BUY, 1, NOW);
        same(w.low().value(), 95, "Chart low");
        same(w.high().value(), 130, "Chart high");
        same(w.nearest(NOW - 175_000).value(), 95, "Crosshair nearest sample");
        same(w.nearest(NOW + HOUR).value(), 125, "Crosshair at end");
        same(w.nearest(NOW - DAY).value(), 115, "Crosshair at start");
        var bars = candles(w, 1);
        check(bars.size() == 1, "Candle bucket count");
        var c = bars.getFirst();
        check(c.open() == 115 && c.close() == 125 && c.high() == 130 && c.low() == 95 && c.count() == 4,
                "OHLC uses measured samples");
        var quote = new Quote("FERN", "Fern", 150, 125, 110, 100, 0, 0, 0, 0, 150000, 0);
        var anchor = new Move(quote, 150, 100, NOW - DAY + 52_000, true);
        var aligned = window(s, Metric.BUY, 1, NOW, anchor);
        same(aligned.change(), anchor.change(), "Matching comparison and chart share endpoints");
        same(aligned.first().time(), anchor.baseTime(), "Actual reference time");
        same(aligned.last().time(), NOW, "Snapshot closes chart");
        same(window(s, Metric.BUY, 7, NOW, anchor).first().value(), 115, "Do not mix baselines");
        check(window(s, Metric.BUY, 1, NOW + DAY * 2) == null, "Insufficient points");
        check(window(s, Metric.AH, 30, NOW) == null, "Do not mix markets");
        same(window(s, Metric.SELL, 1, NOW).first().value(), 100, "Sell side chart");
        var ah = parse("{\"item\":\"FERN\",\"res\":\"hour\",\"rows\":[{\"time\":" + (t-3600) +
                ",\"sales\":0,\"p50\":777},{\"time\":" + (t-7200) + ",\"sales\":3,\"p50\":650}]}");
        check(readSeries(ah, "FERN", true, NOW).samples().size() == 1, "Ignore zero-sale hours");
        reject(() -> readSeries(ah, "POT", true, NOW), "Different item");
    }
}
