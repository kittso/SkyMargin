package hk.skymargin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

final class HistoryCheck {
    private static JsonObject read(Path root, String name) throws Exception {
        try (var file = Files.newBufferedReader(root.resolve(name))) {
            return JsonParser.parseReader(file).getAsJsonObject();
        }
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        var manifest = read(root, "sales.json");
        var bz = read(root, "bzd.json");
        LocalDate date = LocalDate.parse(MarketJson.string(manifest, "last_day"));
        var info = DayFiles.lookup(manifest, date, true);
        long t = System.currentTimeMillis();
        var sales = DayFiles.readSales(info, Files.readAllBytes(root.resolve("sales.zst")), DayFiles.terms(bz, date));
        System.out.printf("%s: %,d auctions, %,d pairs, tax %s / %dms%n",date, info.rows(), sales.pairs().size(),
                sales.taxKnown(), System.currentTimeMillis()-t);
        Settings prefs = new Settings();
        for (var order : Resales.Sort.values()) {
            var top = Resales.rank(sales.pairs(), prefs, order, false, true, "", Long.MAX_VALUE);
            System.out.println(order + " " + top.size() + " " + top.stream().limit(3)
                    .map(m -> m.pair().name() + " " + m.pair().net(prefs) + " x" + m.occurrences()).toList());
        }
        t = System.currentTimeMillis();
        var prices = DayFiles.readPrices(DayFiles.lookup(bz, date, false), Files.readAllBytes(root.resolve("bz.zst")));
        System.out.printf("%,d products / %dms%n", prices.items().size(), System.currentTimeMillis()-t);
        for (boolean ah : List.of(false, true)) {
            var board = read(root, ah ? "ah.json" : "bz.json");
            var parsed = Trends.readBoard(board, ah, MarketJson.number(board, "updated") * 1000);
            var result = Trends.rank(parsed, prices, ah ? Trends.Metric.AH : Trends.Metric.BUY,
                    ah ? Trends.Period.DAY_WEEK : Trends.Period.DAY_AGO, true, true, "");
            System.out.println((ah ? "AH " : "BZ ") + result.size() + " " + result.stream().limit(4)
                    .map(m -> m.quote().name() + " " + Numbers.percent(m.change())).toList());
            var chart = Trends.readSeries(read(root, ah ? "ahhistory.json" : "track.json"),
                    ah ? "ASPECT_OF_THE_END" : "ENCHANTED_DIAMOND", ah, parsed.updated()+60_000);
            System.out.println("History " + chart.samples().size());
            if (result.isEmpty() || chart.samples().isEmpty() || sales.pairs().isEmpty())
                throw new AssertionError("Expected real rows");
        }
    }
}
