package hk.skymargin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import static hk.skymargin.Ledger.*;

/** Extended deterministic checks. With a snapshot directory, evaluate the actual archived order book too. */
final class CapitalAudit {
    private static final long NOW = 1_792_000_000_000L;

    private static void verify(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void targets(Random rand) {
        Settings prefs = new Settings();
        for (int n = 0; n < 100_000; n++) {
            boolean ah = rand.nextBoolean(), derpy = rand.nextBoolean();
            prefs.flipper = rand.nextInt(3);
            prefs.reserve = Settings.RESERVES.get(rand.nextInt(Settings.RESERVES.size()));
            long cost = switch (n % 5) {
                case 0 -> 9_000_000 + rand.nextInt(1_500_000);
                case 1 -> 90_000_000 + rand.nextInt(12_000_000);
                case 2 -> 920_000_000 + rand.nextInt(100_000_000);
                default -> 1 + rand.nextLong(LIMIT - 1);
            };
            int count = ah ? 1 : 1 + rand.nextInt(1_000_000);
            var lot = new Lot(1,"X","X",ah,count,cost,NOW,0,0);
            int gain = rand.nextInt(31);
            long sell = Capital.target(lot,gain,prefs,derpy);
            long gross = sell * count;
            long previous = gross - (ah ? 10 : count);
            long required = (cost * (100 + gain) + 99) / 100;
            verify(gross - Capital.fee(gross,ah,prefs,derpy) >= required, "target too low");
            verify(previous - Capital.fee(previous,ah,prefs,derpy) < required, "target not minimal");
        }
        System.out.println("PASS 100,000 randomized tax / return boundaries");
    }

    private static void journals(Random rand) {
        for (int n = 0; n < 1000; n++) {
            var list = new ArrayList<Entry>();
            list.add(Entry.cash(true,NOW,1_000_000_000L));
            int units = 500 + rand.nextInt(500);
            long basis = units * (100 + rand.nextInt(200)) + rand.nextInt(1000);
            list.add(Entry.buy(NOW,"A","A",false,units,basis,15));
            var lot = Ledger.replay(list).lots().getFirst();
            long net = 0;
            int left = units;
            while (left > 0) {
                int sold = 1 + rand.nextInt(Math.min(100,left));
                left -= sold;
                long cash = sold * (50 + rand.nextInt(300)), fees = rand.nextInt(10);
                list.add(Entry.sell(NOW,lot,sold,cash,fees));
                net += cash - fees;
            }
            var closed = Ledger.replay(list);
            verify(closed.realized() == net - basis - 15 && closed.cash() == 1_000_000_000L + closed.realized()
                    && closed.cost() == 0, "conservation across partial sales");
            var result = Performance.rank(closed,NOW,0,true).getFirst();
            verify(result.profit() == closed.realized() && result.cost() == basis + 15 &&
                    result.units() == units, "reconcile totals");
        }
        System.out.println("PASS 1,000 randomized partial-sale journals");
    }

    private static void snapshot(Path dir) throws Exception {
        Bazaar.Book quotes;
        Map<String, MarketJson.Item> meta;
        try (var bz = Files.newBufferedReader(dir.resolve("bazaar.json"));
             var items = Files.newBufferedReader(dir.resolve("items.json"))) {
            quotes = Bazaar.read(MarketJson.read(bz));
            meta = MarketJson.catalog(MarketJson.read(items));
        }
        // Historical what-if. Use only the file's own as-of time and default tax.
        long now = quotes.updated();
        var snapshot = new MarketService.Snapshot(quotes,null,new Auctions.Tape(),meta,false,now,Map.of(),
                0,0,0,new EventBook.Data());
        var state = Ledger.replay(List.of());
        int checks = 0;
        for (boolean strict : List.of(true,false)) for (int reserve : List.of(0,10,20,30,50))
            for (int slots : List.of(1,3,5,8)) for (int limit : List.of(10,20,25,33,50,100))
                for (long cash : List.of(1L,500_000L,10_000_000L,50_000_000_000L)) {
                    var prefs = new Settings();
                    prefs.budget = cash;
                    prefs.cashReserve = reserve;
                    prefs.itemLimit = limit;
                    prefs.slots = slots;
                    var plan = Capital.allocate(state,snapshot,prefs,now,strict);
                    verify(plan.used() <= plan.available() && plan.used() + plan.retained() <= prefs.budget * 10 &&
                            plan.picks().size() <= slots, "allocation budget");
                    verify(plan.picks().stream().map(Idea::id).distinct().count() == plan.picks().size(), "unique markets");
                    for (var idea : plan.picks()) verify(Math.round(idea.cost()*10) <= plan.limit() && idea.profit() > 0 &&
                            (!strict || ((Idea.Order)idea.details()).priceDropNet() > 0), "allocation risk");
                    checks++;
                }
        System.out.println("PASS " + checks + " scenarios on " + quotes.products().size() + " two-sided Bazaar markets");
        var prefs = new Settings();
        for (var type : Production.Type.values()) for (boolean order : List.of(false,true)) {
            var plans = Production.rank(type,1,order,false,false,"",snapshot,prefs,now,Capital.available(state,prefs));
            for (var item : plans) verify(item.cost() == item.inputs().stream().mapToLong(Production.Part::cost).sum()
                    && item.net() > 0 && item.shock() <= item.net() && (!order || item.exchangeMinutes() <= prefs.minutes),
                    "workshop totals");
            System.out.println(type + (order ? " posted " : " instant ") + plans.size() +
                    " as of " + java.time.Instant.ofEpochMilli(now));
        }
    }

    static void run(Path dir) throws Exception {
        var rand = new Random(3182980);
        targets(rand);
        journals(rand);
        if (dir != null) snapshot(dir);
    }
}
