package hk.skymargin;

import static hk.skymargin.EventBook.*;
import static hk.skymargin.EventBook.Kind.*;
import static hk.skymargin.EventStudy.*;
import static hk.skymargin.EventStudy.Plan.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class EventTests {
    private static final long NOW = at("2026-12-14T10:00:00Z");
    private static final ZoneId HKT = ZoneId.of("Asia/Hong_Kong");
    private static int count;
    private static long at(String time) { return Instant.parse(time).toEpochMilli(); }
    private static JsonObject parse(String text) { return JsonParser.parseString(text).getAsJsonObject(); }
    private static void check(boolean test, String message) {
        count++;
        if (!test) throw new AssertionError(message);
    }
    private static void near(double n, double expected, String message) {
        check(Math.abs(n - expected) < 0.00001, message + " " + n + " != " + expected);
    }

    static void run() throws Exception {
        clock();
        perks();
        feeds();
        scheduling();
        windows();
        prices();
        notifications();
        System.out.println("PASS " + count + " checks across 7 event, timing, news and alert test groups.");
    }

    private static JsonObject marina() {
        return parse("""
            {"success":true,"lastUpdated":%d,
             "mayor":{"name":"Marina","election":{"year":530},"perks":[{"name":"Fishing Festival"}],
                      "minister":{"name":"Diana","perk":{"name":"Mythological Ritual"}}},
             "current":{"candidates":[{"name":"Cole","perks":[{"name":"Mining Fiesta"}]}]}}
            """.formatted(NOW));
    }
    private static Schedule sample(long at) { return generate(new Data().election(election(marina())), List.of(), at); }

    private static void clock() {
        check(EPOCH == at("2019-06-11T17:55:00Z"), "epoch");
        check(YEAR == 124 * HOUR && MONTH == 620 * MIN && GAME_DAY == 20 * MIN, "SkyBlock time");
        check(clockLabel(EPOCH).equals("Y1  M1  D1"), "year 1");
        check(clockLabel(EPOCH - MIN).equals("Y0  M12  D31"), "before epoch");
        check(clockLabel(EPOCH + YEAR - 1).equals("Y1  M12  D31"), "midnight left");
        check(clockLabel(EPOCH + YEAR).equals("Y2  M1  D1"), "midnight");
        check(termStart(NOW) == at("2026-12-11T07:15:00Z"), "current mayor starts");
        check(termStart(NOW) + YEAR == at("2026-12-16T11:15:00Z"), "next mayor starts");
        check(termStart(termStart(NOW) - 1) == termStart(NOW) - YEAR, "one ms before next term");
        var current = sample(NOW);
        var fish = current.events().stream().filter(e -> e.kind() == FISH).toList();
        check(fish.size() == 12, "12 festivals in verified term");
        for (int i = 0; i < fish.size(); i++) {
            Event e = fish.get(i);
            check(e.end() - e.start() == HOUR && e.start() == termStart(NOW) + 5 * GAME_DAY + i * MONTH, "festival " + i);
            check(e.active(e.start()) && e.active(e.end() - 1) && !e.active(e.end()), "exclusive end " + i);
        }
        var live = fish.stream().filter(e -> e.active(NOW)).findFirst().orElseThrow();
        check(live.start() == at("2026-12-14T09:15:00Z"), "17:15 HKT");
        check(current.next(live).start() == at("2026-12-14T19:35:00Z"), "03:35 HKT");
        check(current.next(fish.getLast()) == null, "no presumed reelection");
        check(current.past(FISH).size() == 7, "only seven completed at 18:00");
        check(current.events().stream().anyMatch(e -> e.kind() == MYTH && e.active(NOW)), "minister effect");
        check(current.events().stream().noneMatch(e -> e.kind() == MINING), "candidate ignored");
        check(current.events().stream().anyMatch(e -> e.kind() == JACOB && e.start() == NOW + 15 * MIN && e.end() == NOW + 35 * MIN), "contest");
        check(current.events().stream().anyMatch(e -> e.kind() == DARK && e.start() == NOW + 55 * MIN), "dark auction");
        check(current.events().stream().anyMatch(e -> e.kind() == JERRY && e.start() == at("2026-12-15T03:15:00Z")), "Jerry");
        var year = termStart(NOW) - TERM_OFFSET;
        check(current.events().stream().anyMatch(e -> e.kind() == SPOOKY && e.start() == year + 245 * GAME_DAY), "spooky date");
        check(current.events().stream().anyMatch(e -> e.kind() == SPOOKY_FISH && e.start() == year + 242 * GAME_DAY && e.end() - e.start() == 3 * HOUR), "fishing period");
        check(current.events().stream().anyMatch(e -> e.kind() == NEW_YEAR && e.end() == year + YEAR), "new year end");
        check(current.events().stream().anyMatch(e -> e.kind() == ZOO && e.start() == year + 9 * MONTH), "zoo");
        check(current.events().stream().anyMatch(e -> e.kind() == VOTE && e.start() == year + 181 * GAME_DAY), "vote opens");
        check(current.events().stream().anyMatch(e -> e.kind() == FEAST && e.start() == year + 6 * MONTH), "harvest");
        check(current.events().stream().anyMatch(e -> e.kind() == WINTER && e.active(NOW)), "winter island");
        check(current.events().stream().anyMatch(e -> e.kind() == HUNT && e.start() == year + YEAR), "egg hunt");
        var distant = current.events().stream().filter(e -> e.kind() == SPOOKY && e.start() > NOW && e.start() < NOW + 7 * DAY)
                .findFirst().orElseThrow();
        check(current.next(distant) != null && current.next(distant).start() == distant.start() + YEAR,
                "confirmed next event outside visible week");
        check(timing(NEXT, distant, current.next(distant)) != null, "cross-week comparison");
        check(live.matchesText("white shark tooth") && live.matchesText("釣魚") && live.matchesText("MARINA")
                && !live.matchesText("Purple candy"), "event search");
        check(current.markers(FISH.assets.getFirst(), NOW - DAY, NOW).size() == 3, "relevant chart markers");
        check(current.markers(new Asset("OTHER_ITEM", false), NOW - DAY, NOW).isEmpty(), "unrelated");
        check(current.markers(JACOB.assets.getFirst(), NOW - 3 * DAY, NOW).stream().noneMatch(e -> e.kind().hourly()), "declutter");
        check(current.markers(JACOB.assets.getFirst(), NOW - DAY, NOW).stream().filter(e -> e.kind().hourly()).count() == 24, "hourly at one day");
        var cache = new EventBook();
        var data = new Data();
        var first = cache.get(data, List.of(), NOW);
        check(first == cache.get(data, List.of(), NOW + 50_000), "same-minute snapshot");
        check(first != cache.get(data, List.of(), NOW + MIN), "refresh by minute");
    }

    private static void perks() {
        var missing = Fixtures.election(NOW, "Marina");
        check(generate(new Data().election(election(missing)), List.of(), NOW).events().stream()
                .noneMatch(e -> e.kind() == FISH), "no guessed perk");
        var wrongYear = marina();
        wrongYear.getAsJsonObject("mayor").getAsJsonObject("election").addProperty("year", 529);
        check(election(wrongYear) == null, "lagged election");
        check(election(new JsonObject()) == null, "no mayor data");
        check(sample(termStart(NOW) + YEAR).current() == null, "term expired");
        check(sample(termStart(NOW) + YEAR).events().stream().noneMatch(e -> e.kind() == FISH), "expired perk");
        long start = termStart(NOW);
        for (var k : List.of(MINING, STOCK, CARNIVAL, GIFTS, GRAND, QUAD, FISH)) {
            String owner = switch (k) {
                case MINING -> "Cole";
                case STOCK -> "Diaz";
                case CARNIVAL, GIFTS -> "Foxy";
                case GRAND -> "Finnegan";
                case FISH -> "Marina";
                default -> "Derpy";
            };
            String perk = k == CARNIVAL ? "Chivalrous Carnival" : k.en;
            var term = new Term(start, start + YEAR, "Diana", owner, Set.of(), k == QUAD ? "QUAD TAX" : perk);
            var c = generate(new Data().election(term), List.of(), NOW);
            var list = c.events().stream().filter(e -> e.kind() == k).toList();
            check(!list.isEmpty(), "minister for " + k);
            if (k == MINING) check(list.size() == 1 && list.getFirst().end() - list.getFirst().start() == YEAR, "whole term mining");
            if (k == GRAND) check(c.events().stream().noneMatch(e -> e.kind() == FEAST && term.active(e.start())), "grand feast supersedes autumn");
            if (k == STOCK) check(list.size() == 1 && list.getFirst().end() == start + YEAR, "Diaz perk, not auction deadlines");
        }
        long from = (start - YEAR + HOUR) / 1000;
        String row = """
                {"name":"Marina","perks":["Fishing Festival"],"from":%d,"to":%d}
                """.formatted(from, from + 3 * 3600);
        String doc = "{\"days\":[{\"mayors\":[%s]}]}";
        var known = history(parse(doc.formatted(row + "," + row)));
        check(known.size() == 1 && known.getFirst().end() == start, "merge partial days");
        check(generate(new Data(), known, NOW).past(FISH).size() == 12, "historical perks");
        check(history(parse(doc.formatted(row + "," + row.replace("Marina", "Diana")))).isEmpty(), "conflicting term rejected");
        check(history(parse(doc.formatted(row.replace("perks", "unknown")))).isEmpty(), "undocumented perk ignored");
    }

    private static void feeds() throws Exception {
        var doc = parse("""
              {"success":true,"items":[
                  {"text":"8th December 2026","title":"§aSkyBlock v0.28","link":"https://hypixel.net/threads/6179435/"},
                  {"text":"8th December 2026","title":"Duplicate","link":"https://hypixel.net/threads/6179435/"},
                  {"text":"12th December 2026","title":"Bad","link":"https://hypixel.net.evil.invalid/threads/1111/"},
                  {"text":"10th December 2026","title":"Bad","link":"https://evil.invalid/?q=https://hypixel.net/threads/1234/"},
                  {"text":"5th December 2026","title":"Query","link":"https://hypixel.net/threads/4312/?redirect=abc"},
                  {"text":"30th February 2026","title":"Bad date","link":"https://hypixel.net/threads/3333/"},
                  {"text":"2nd January 2019","title":"Old","link":"https://hypixel.net/threads/4444/"},
                  {"text":"3rd December 2026","title":"Small update","link":"https://www.hypixel.net/threads/patch-notes.1256/"}
              ]}
            """);
        var items = news(doc, NOW, HKT);
        check(items.size() == 2, "trusted news only");
        Event patch = items.getFirst();
        check(patch.start() == at("2026-12-07T16:00:00Z") && patch.end() == patch.start() + DAY, "local date only");
        check(patch.detail().equals("SkyBlock v0.28"), "strip formatting");
        check(news(doc, NOW, ZoneId.of("UTC")).getFirst().start() == patch.start() + 8 * HOUR, "timezone adjustment");
        var american = ZoneId.of("America/New_York");
        var spring = news(parse(doc.toString().replace("8th December", "8th March")), NOW, american).getFirst();
        var autumn = news(parse(doc.toString().replace("8th December", "1st November")), NOW, american).getFirst();
        check(spring.end() - spring.start() == 23 * HOUR, "skip the whole 23-hour date at DST start");
        check(autumn.end() - autumn.start() == 25 * HOUR, "skip the whole 25-hour date at DST end");
        check(news(parse("{\"items\":[]}"), NOW, HKT).isEmpty(), "no announcements");
        boolean failed = false;
        try { news(parse("{\"items\":[{}]}"), NOW, HKT); } catch (IOException e) { failed = true; }
        check(failed, "reject bad feed");
        check(MarketJson.read(new StringReader(doc.toString()), false).has("items"), "news without timestamp");
        failed = false;
        try { MarketJson.read(new StringReader(doc.toString())); } catch (IOException e) { failed = true; }
        check(failed, "market still requires timestamp");
        var fire = sales(parse("""
             {"sales":[
               {"item_id":"PET_SKIN_PENGUIN_SLED","start":%d,"end":%d},
               {"item_id":"BAD/PATH","start":%d,"end":%d},
               {"item_id":"INVALID","start":%d,"end":%d}
             ]}
             """.formatted(NOW, NOW + DAY, NOW, NOW + DAY, NOW, NOW - DAY)), NOW);
        check(fire.size() == 1 && fire.getFirst().assets().getFirst().ah(), "valid Fire Sale only");
        var c = generate(new Data().news(items, NOW).sales(fire,NOW), List.of(), NOW);
        check(c.markers(new Asset("ANY_ITEM", true), patch.start(), patch.end()).contains(patch), "global patch marker");
        check(c.markers(new Asset("ANY_ITEM", true), patch.end(), patch.end() + HOUR).isEmpty(), "patch is one date");
        check(!c.markers(fire.getFirst().assets().getFirst(), NOW, NOW + HOUR).isEmpty(), "fire sale item marker");
        check(c.markers(new Asset("ANY_ITEM", true), NOW, NOW + HOUR).isEmpty(), "no unrelated sale marker");
    }

    private static void scheduling() throws Exception {
        long[] clock = {NOW};
        var called = new ArrayList<Hypixel.Feed>();
        try (var service = new MarketService((feed, page) -> {
            called.add(feed);
            return switch (feed) {
                case ELECTION -> marina();
                case NEWS -> parse("{\"success\":true,\"items\":[]}");
                case FIRE_SALES -> parse("{\"success\":true,\"sales\":[]}");
                default -> Fixtures.feed(feed, clock[0], page);
            };
        }, () -> clock[0])) {
            service.step(MarketService.Demand.OFF);
            check(called.isEmpty(), "offline by default");
            for (int i = 0; i < 8; i++) service.step(MarketService.Demand.EVENTS);
            check(called.equals(List.of(Hypixel.Feed.ELECTION, Hypixel.Feed.NEWS, Hypixel.Feed.FIRE_SALES)), "scoped feeds");
            check(service.snapshot().events().newsAt() == NOW && service.snapshot().events().salesAt() == NOW, "received times");
            check(service.snapshot().events().current().mayor().equals("Marina"), "published mayor");
            clock[0] += 5 * MIN;
            for (int i = 0; i < 4; i++) service.step(MarketService.Demand.EVENTS);
            check(called.size() == 5 && called.getLast() == Hypixel.Feed.FIRE_SALES, "five minute feeds");
            clock[0] += 10 * MIN;
            for (int i = 0; i < 5; i++) service.step(MarketService.Demand.EVENTS);
            check(called.size() == 8 && called.get(6) == Hypixel.Feed.NEWS, "news refresh");
            service.step(MarketService.Demand.TRACK_EVENTS);
            check(called.getLast() == Hypixel.Feed.BAZAAR, "explicit background mode");
        }
    }

    private static void windows() {
        var fish = new Event(FISH, NOW, NOW + HOUR, "Marina");
        var next = new Event(FISH, NOW + MONTH, NOW + MONTH + HOUR, "Marina");
        check(timing(BEFORE, fish, next).entry().from() == NOW - 90 * MIN, "pre-entry");
        check(timing(BEFORE, fish, next).exit().to() == NOW, "pre-exit");
        check(timing(OPEN, fish, next).entry().from() == NOW - HOUR, "opening entry");
        check(timing(OPEN, fish, next).exit().from() == NOW, "opening exit");
        check(timing(AFTER, fish, next).entry().from() == fish.end(), "post entry");
        check(timing(AFTER, fish, next).exit().to() == fish.end() + 150 * MIN, "post exit");
        check(timing(NEXT, fish, next).exit().from() == next.start() - HOUR, "next event exit");
        check(timing(NEXT, fish, null) == null && timing(NEXT, fish, fish) == null, "no extrapolated dates");
        check(timing(NEXT, fish, new Event(SPOOKY, NOW + DAY, NOW + DAY + HOUR, "")) == null, "wrong type");
        check(timing(NEXT, fish, new Event(FISH, NOW + 8 * DAY, NOW + 8 * DAY + HOUR, "")) == null, "term too distant");
        check(timing(OPEN, new Event(DARK, NOW, NOW + MIN, ""), null) == null, "point");
        check(timing(OPEN, new Event(NEWS, NOW, NOW + DAY, ""), null) == null, "no timed news");
        var contest = new Event(JACOB, NOW, NOW + 20 * MIN, "");
        check(timing(BEFORE, contest, null) == null, "hourly unsupported");
        check(timing(OPEN, contest, null).exit().to() == contest.end(), "contest end");
        var sample = timing(OPEN, fish, next).exit();
        check(sample.contains(NOW) && !sample.contains(sample.to()), "exclusive exit");
        near(breakEven(100, 1250), 101.3, "tick rounding");
        near(breakEven(950, 5000), 1000, "quad break-even");
        near(median(new ArrayList<>(List.of(1.0, 7.0, 6.0, 3.0))), 4.5, "even median");
        check(Double.isNaN(median(new ArrayList<>())), "empty median");
    }


    private static Trends.Series series(List<Trends.Sample> data, boolean ah) {
        return new Trends.Series("TEST", ah, data.isEmpty() ? 0 : data.getLast().time(), List.copyOf(data));
    }
    private static void prices() {
        List<Trends.Sample> data = new ArrayList<>();
        List<Event> events = new ArrayList<>();
        for (int i = -5; i <= 2; i++) {
            long start = NOW + i * MONTH;
            events.add(new Event(FISH, start, start + HOUR, "Marina"));
            for (int j = -12; j < 6; j++) {
                double ask = j < 0 ? 100 : i == -1 ? 90 : i >= 0 ? 800 : 125;
                if (j == 2) ask = 500;
                data.add(new Trends.Sample(start + j * 5 * MIN, ask, ask - 5, 0));
            }
        }
        var calendar = new Schedule(events, null, NOW);
        var s = series(data, false);
        var first = events.getFirst();
        var open = timing(OPEN, first, null);
        var trade = compare(s, open, 1250, false, NOW);
        near(trade.cost(), 100, "instant enter at ask");
        near(trade.proceeds(), 120, "instant exit at bid");
        near(trade.roi(), 18.5, "taxed net return");
        near(trade.move(), 25, "gross change");
        near(compare(s, open, 5000, false, NOW).roi(), 14, "quad");
        var orders = compare(s, open, 1250, true, NOW);
        near(orders.cost(), 95.1, "order bid");
        near(orders.proceeds(), 124.9, "order ask");
        check(compare(s, open, 1250, false, open.exit().to() - 1) == null, "incomplete sale");
        check(compare(s, open, 1250, false, open.exit().to()) != null, "complete sale");
        check(compare(series(data, true), open, 1250, false, NOW) == null, "AH not tradable as quotes");
        check(compare(series(data.subList(4, 24), false), open, 1250, false, NOW) == null, "too few quotes");
        check(compare(series(List.of(), false), open, 1250, false, NOW) == null, "empty");
        var stats = evaluate(calendar, events.get(5), s, OPEN, 1250, false, NOW + 3 * DAY);
        check(stats.samples() == 5 && stats.gains() == 4 && stats.positiveMoves() == 4, "exclude future samples and current row");
        check(stats.favorable() && stats.enough(), "positive signal");
        near(stats.median(), 18.5, "median excludes outlier");
        near(stats.typicalCost(), 100, "median cost");
        near(stats.typicalExit(), 120, "median exit");
        var early = evaluate(calendar, events.get(2), s, OPEN, 1250, false, NOW);
        check(early.samples() == 2 && !early.enough() && !early.favorable(), "no look-ahead");
        check(evaluate(calendar, events.get(6), s, OPEN, 1250, false, NOW).samples() == 5, "not-yet-observed event");
        check(!new Stats(open, 4, 2, 1, 5, 50, 55, 3, 1250).favorable(), "too few wins");
        check(!new Stats(open, 4, 3, 1, -5, 50, 55, 3, 1250).favorable(), "orders cannot disguise declining price");
        check(!new Stats(open, 4, 3, 1, 5, 50, 55, 2, 1250).favorable(), "too few price increases");
        check(!new Stats(open, 4, 3, 0, 5, 50, 55, 3, 1250).favorable(), "zero net return");
        check(reaction(series(List.of(), false), first, NOW) == null, "empty reaction");
        near(reaction(s, first, NOW).change(), 25, "30 minute price move");
        check(reaction(s, events.get(5), NOW) == null, "early reaction");
        List<Trends.Sample> patch = new ArrayList<>();
        for (int i = -24; i < 48; i++) {
            double quote = i < 0 ? 160 : i < 24 ? 4000 : 200;
            patch.add(new Trends.Sample(NOW + i * HOUR, quote, quote, 5));
        }
        var news = new Event(NEWS, NOW, NOW + DAY, "Update");
        var measured = reaction(series(patch, true), news, NOW + 2 * DAY);
        near(measured.change(), 25, "excludes whole publication date");
        check(measured.beforeCount() == 24 && measured.afterCount() == 24, "24 hour samples");
        check(reaction(series(patch, true), news, NOW + 2 * DAY - 1) == null, "no partial patch day");
        check(reaction(series(patch, true), events.get(5), NOW + DAY).beforeCount() == 6, "6 AH sales bins");
        var charts = new java.util.HashMap<String,Trends.Series>();
        charts.put(ResearchService.chartKey("SHARK_FIN", false), s);
        var down = data.stream().map(p -> new Trends.Sample(p.time(), 100, 90, 0)).toList();
        charts.put(ResearchService.chartKey("BLUE_SHARK_TOOTH", false), series(down, false));
        var state = new ResearchService.State(null, null, null, null, null, charts, java.util.Map.of(), "");
        var peers = rank(calendar, events.get(5), state, OPEN, 1250, false, NOW);
        check(peers.size() == 7 && peers.stream().noneMatch(row -> row.asset().ah()), "only related BZ items");
        check(peers.getFirst().asset().id().equals("SHARK_FIN") && peers.getFirst().usable(), "net ranking");
        check(peers.get(1).stats().median() < 0 && peers.get(1).usable(), "include negative results");
        check(peers.stream().filter(Row::pending).count() == 5, "unloaded items stay pending");
        check(peers.stream().filter(Row::usable).count() == 2, "no assumption for absent items");
        var ranked = rank(calendar, events.getLast(), state, NEXT, 1250, true, NOW);
        check(ranked.stream().noneMatch(Row::usable), "no next date means no suggested return");
    }

    private static void notifications() throws Exception {
        var book = new EventAlarms();
        var event = new Event(FISH, NOW, NOW + HOUR, "Marina");
        var alarm = new EventAlarms.Alarm(event);
        var alerts = Set.of(alarm);
        check(book.due(alerts, NOW - 10 * MIN - 1).isEmpty(), "early");
        var start = book.due(alerts, NOW - 10 * MIN);
        check(start.size() == 1 && !start.getFirst().ending(), "start alert");
        check(book.due(alerts, NOW - MIN).isEmpty(), "start deduplicated");
        check(book.due(alerts, NOW + MIN).isEmpty(), "no late start");
        var end = book.due(alerts, NOW + 52 * MIN);
        check(end.size() == 1 && end.getFirst().ending(), "end alert");
        check(book.due(alerts, NOW + 56 * MIN).isEmpty(), "end deduplicated");
        check(book.due(alerts, NOW + HOUR).isEmpty(), "expired");
        check(!new EventAlarms.Alarm(NEWS, NOW, NOW + HOUR).valid(), "no news alerts");
        check(!new EventAlarms.Alarm(null, NOW, NOW + HOUR).valid(), "no unknown kind");
        check(!new EventAlarms.Alarm(FISH, NOW, NOW).valid(), "bad times");
        check(book.due(Set.of(new EventAlarms.Alarm(DARK, NOW, NOW + MIN)), NOW).isEmpty(), "no point end");
        var interval = new Interval(NOW, NOW + 30 * MIN);
        var buy = new EventAlarms.Alarm(event, FISH.assets.getFirst(), interval, true);
        var sell = new EventAlarms.Alarm(event, FISH.assets.getFirst(), interval, false);
        check(buy.valid() && sell.valid() && !buy.equals(sell), "independent price reminders");
        check(book.due(Set.of(buy, sell), NOW - 11 * MIN).isEmpty(), "no premature price notice");
        check(book.due(Set.of(buy, sell), NOW - 9 * MIN).size() == 2, "both notices");
        check(book.due(Set.of(buy, sell), NOW - 2 * MIN).isEmpty(), "deduplicate price notifications");
        check(book.due(Set.of(buy, sell), NOW + 25 * MIN).isEmpty(), "no second alert after window starts");
        check(!new EventAlarms.Alarm(event, new Asset("UNKNOWN", false), interval, true).valid(), "unknown item");
        check(!new EventAlarms.Alarm(event, FISH.assets.getLast(), interval, true).valid(), "AH has no trading window");
        check(!new EventAlarms.Alarm(FISH, NOW, NOW + HOUR, FISH.assets.getFirst().id(), EventAlarms.Phase.BUY).valid(),
                "reject out-of-range alert duration");
        var cancelled = new EventAlarms();
        check(cancelled.due(alerts, NOW - MIN).size() == 1 && cancelled.due(Set.of(), NOW - 45_000).isEmpty()
                && cancelled.due(alerts, NOW - 30_000).size() == 1, "cancel and explicitly re-enable an alert");
        var dir = Files.createTempDirectory("skymargin-notify");
        var file = dir.resolve("prefs.json");
        try {
            var old = new Settings();
            Files.writeString(file, "{\"budget\":456789}");
            var migrated = Settings.read(file);
            check(migrated.budget == 456789 && migrated.alerts.isEmpty(), "existing preferences migrate");
            long time = System.currentTimeMillis() + HOUR;
            var future = new EventAlarms.Alarm(FISH, time, time + HOUR);
            old.alerts.add(future);
            old.alerts.add(new EventAlarms.Alarm(NEWS, time, time + DAY));
            old.alerts.add(new EventAlarms.Alarm(FISH, EPOCH, EPOCH + HOUR));
            check(old.write(file), "write alarm");
            check(Settings.read(file).alerts.equals(Set.of(future)), "only valid future alert");
            check(old.copy().alerts.contains(future), "settings copy");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(dir);
        }
    }
}
