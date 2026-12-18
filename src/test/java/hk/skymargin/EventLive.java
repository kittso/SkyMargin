package hk.skymargin;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import static hk.skymargin.EventBook.*;

/** Optional real-data integration test. Reads the public calendar plus one historical chart, with no credentials. */
final class EventLive {
    private EventLive() {}
    static void run() throws Exception {
        long now = System.currentTimeMillis();
        try (var client = new Hypixel(); var prices = new HistoryClient()) {
            var term = EventBook.election(client.fetch(Hypixel.Feed.ELECTION, 0));
            if (term == null || !term.active(now)) throw new AssertionError("No current term");
            Thread.sleep(1100L);
            var announcements = EventBook.news(client.fetch(Hypixel.Feed.NEWS, 0), now, ZoneId.systemDefault());
            Thread.sleep(1100L);
            var sales = EventBook.sales(client.fetch(Hypixel.Feed.FIRE_SALES, 0), now);
            var calendar = EventBook.generate(new Data(term, announcements, sales, now, now),
                    EventBook.history(prices.days(false)), now);
            System.out.printf("Term %s, %s to %s. %d updates and %d Fire Sales.%n",
                    term.mayor(), Instant.ofEpochMilli(term.start()), Instant.ofEpochMilli(term.end()),
                    announcements.size(), sales.size());
            var target = calendar.events().stream().filter(e -> e.kind() == Kind.FISH && e.end() > now)
                    .findFirst().orElseGet(() -> calendar.events().stream()
                            .filter(e -> e.kind() == Kind.SPOOKY && e.end() > now).findFirst().orElseThrow());
            var item = target.assets().getFirst();
            var series = Trends.readSeries(prices.series(item.id(), false), item.id(), false, System.currentTimeMillis());
            System.out.printf("%s %s to %s. %s, %d quotes, %d chart markers (30d).%n", target.kind().en,
                    PriceChart.stamp(target.start()), PriceChart.stamp(target.end()), item.id(), series.samples().size(),
                    calendar.markers(item, now - 30 * DAY, now).size());
            for (var plan : EventStudy.Plan.values()) {
                var test = EventStudy.evaluate(calendar, target, series, plan, 1250, false, now);
                if (test.timing() == null) continue;
                System.out.printf(Locale.ROOT, "%s %s to %s, gains %d/%d, net median %.2f%%, gross ask move %.2f%%%n",
                        plan.name(), PriceChart.stamp(test.timing().entry().from()),
                        PriceChart.stamp(test.timing().exit().from()), test.gains(), test.samples(), test.median(), test.movement());
            }
            if (!announcements.isEmpty()) {
                var latest = announcements.getFirst();
                var reaction = EventStudy.reaction(series, latest, now);
                System.out.printf("Latest %s, %s, %s%n", latest.detail(), latest.url(), reaction == null
                        ? "no complete window" : PriceChart.signed(reaction.change()));
            }
        }
    }
}
