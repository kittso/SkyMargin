package hk.skymargin;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;

public final class Tests {
    private static JsonObject json(Path file) throws IOException {
        try (var reader = Files.newBufferedReader(file)) { return MarketJson.read(reader); }
    }

    static void preview(Path root, long budget) throws IOException {
        Settings s = new Settings();
        s.budget = budget;
        var meta = MarketJson.catalog(json(root.resolve("items.json")));
        boolean derpy = MarketJson.derpy(json(root.resolve("election.json")));
        var bazaar = Bazaar.read(json(root.resolve("bazaar.json")));
        var ideas = Bazaar.ideas(bazaar, meta, s, derpy);
        System.out.printf(Locale.ROOT, "Bazaar %,d products / %,d two-sided / %,d matches @ %,d coins · %s%n",
                bazaar.seen(), bazaar.products().size(), ideas.size(), budget, java.time.Instant.ofEpochMilli(bazaar.updated()));
        ideas.stream().sorted(Comparator.comparingDouble(Idea::hourly).reversed()).limit(12).forEach(i -> {
            var order = (Idea.Order) i.details();
            System.out.printf(Locale.ROOT, "%-27s %,6d × %,10.1f -> %,10.1f  net %,10.1f · %.1fm · %,10.0f/h · %.1f%%%n",
                    i.name(), i.count(), i.buy(), i.sell(), i.profit(), order.minutes(), i.hourly(), i.roi());
        });
    }

    private static void live(boolean includeAh) throws Exception {
        try (Hypixel api = new Hypixel()) {
            var bazaar = Bazaar.read(api.fetch(Hypixel.Feed.BAZAAR, 0));
            boolean derpy = MarketJson.derpy(api.fetch(Hypixel.Feed.ELECTION, 0));
            var names = MarketJson.catalog(api.fetch(Hypixel.Feed.ITEMS, 0));
            Settings s = new Settings();
            var ideas = Bazaar.ideas(bazaar, names, s, derpy);
            System.out.printf("Bazaar %d / %d at %s (Derpy %s)%n", ideas.size(), bazaar.seen(),
                    java.time.Instant.ofEpochMilli(bazaar.updated()), derpy);
            ideas.stream().sorted(Comparator.comparingDouble(Idea::hourly).reversed()).limit(5).forEach(System.out::println);
            if (!includeAh) return;
            var batch = Auctions.ended(api.fetch(Hypixel.Feed.ENDED, 0));
            Auctions.Tape tape = new Auctions.Tape().add(batch, System.currentTimeMillis());
            System.out.println("Recent BIN sales: " + batch.sales().size());
            Auctions.Builder builder = new Auctions.Builder();
            int pages = 1;
            for (int p = 0; p < pages; p++) {
                if (p != 0) Thread.sleep(850L);
                var page = Auctions.page(api.fetch(Hypixel.Feed.AUCTIONS, p), p);
                builder.add(page);
                pages = builder.pageCount();
                if (p % 5 == 0 || p + 1 == pages)
                    System.out.printf("AH %d/%d: %d eligible, %ds old%n", p + 1, pages, page.listings().size(),
                            (System.currentTimeMillis() - page.updated()) / 1000);
            }
            var book = builder.finish();
            var rows = Auctions.ideas(book, tape, s, derpy, System.currentTimeMillis());
            System.out.printf("AH %d entries, %d comparable variants, %d opportunities%n",
                    book.seen(), book.groups().size(), rows.size());
            rows.stream().sorted(Comparator.comparingDouble(Idea::profit).reversed()).limit(8).forEach(i ->
                System.out.println(i.name() + " x" + i.count() + " " + i.buy() + " -> " + i.sell() +
                " = " + i.profit() + " (" + ((Idea.Lot)i.details()).sales() + " sampled sales)"));
        }
    }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("live") && args.length > 1 && args[1].equals("calendar")) {
            EventLive.run();
            return;
        }
        if (args[0].equals("live") && args.length > 1 && args[1].equals("history")) {
            ResearchLive.run(args.length > 2 && args[2].equals("week"));
            return;
        }
        if (args[0].equals("test")) {
            MarketTests.run();
            ResearchTests.run();
            EventTests.run();
            CapitalTests.run();
        }
        if (args[0].equals("live")) live(args.length > 1 && args[1].equals("ah"));
        if (args[0].equals("preview")) {
            if (args.length > 1 && args[1].equals("capital")) {
                CapitalAudit.run(args.length > 2 ? Path.of(args[2]) : null);
                return;
            }
            preview(Path.of(args.length > 1 ? args[1] : ".local/data"),
                    args.length > 2 ? Settings.parseBudget(args[2]) : 10_000_000L);
        }
    }
}
