package hk.skymargin;

import static hk.skymargin.MarketJson.*;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Public-calendar rules. Milliseconds on the real time line, never local wall-clock arithmetic for game time. */
final class EventBook {
    static final long MIN = 60_000L, HOUR = 60 * MIN, DAY = 24 * HOUR;
    static final long EPOCH = 1_560_275_700_000L, GAME_DAY = 20 * MIN, MONTH = 31 * GAME_DAY, YEAR = 12 * MONTH;
    static final long TERM_OFFSET = 2 * MONTH + 26 * GAME_DAY;
    private static final Pattern OFFICIAL = Pattern.compile("https://(?:www\\.)?hypixel\\.net/threads/(?:[A-Za-z0-9_-]+\\.)?[0-9]{3,12}/?");
    private static final DateTimeFormatter NEWS_DATE = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT);

    record Asset(String id, boolean ah) {
        String key() { return (ah ? "AH " : "BZ ") + id; }
        String name(ResearchService.State state) {
            var board = state.board(ah);
            var quote = board == null ? null : board.quotes().get(id);
            return quote == null ? fallbackName(id) : quote.name();
        }
    }

    enum Kind {
        FISH("釣魚節", "Fishing Festival", "GREAT_WHITE_SHARK_TOOTH", "SHARK_FIN", "ENCHANTED_SHARK_FIN",
                "TIGER_SHARK_TOOTH", "BLUE_SHARK_TOOTH", "NURSE_SHARK_TOOTH", "SHARK_BAIT",
                "@SHARK_SCALE_CHESTPLATE", "@RAZOR_SHARP_SHARK_TOOTH_NECKLACE"),
        SPOOKY("萬聖節", "Spooky Festival", "PURPLE_CANDY", "GREEN_CANDY", "SPOOKY_SHARD", "@CANDY_ARTIFACT"),
        SPOOKY_FISH("萬聖釣魚", "Spooky Fishing", "WEREWOLF_SKIN", "ECTOPLASM", "SOUL_FRAGMENT", "SPOOKY_BAIT"),
        JERRY("保衛工場", "Season of Jerry", "GREEN_GIFT", "RED_GIFT", "WHITE_GIFT"),
        WINTER("冬季島", "Winter Island", "ENCHANTED_ICE", "ICE_BAIT", "WHITE_GIFT", "RED_GIFT", "GREEN_GIFT"),
        NEW_YEAR("新年慶典", "New Year Celebration", "@NEW_YEAR_CAKE", "@NEW_YEAR_CAKE_BAG"),
        ZOO("巡迴動物園", "Traveling Zoo", "@PET_ELEPHANT", "@PET_BLUE_WHALE", "@PET_TIGER", "@PET_MONKEY"),
        HUNT("兔仔尋寶", "Hoppity's Hunt", "SUPREME_CHOCOLATE_BAR", "@DARK_CACAO_TRUFFLE"),
        FEAST("豐收盛宴", "Harvest Feast", "FEAST_FLASK", "FEAST_BURGER", "CORNUCOPIA"),
        GRAND("盛大宴會", "Grand Feast", "FEAST_FLASK", "FEAST_BURGER", "CORNUCOPIA"),
        MINING("採礦節", "Mining Fiesta", "GLOSSY_GEMSTONE", "REFINED_MINERAL", "@MINERAL_CHESTPLATE"),
        MYTH("神話儀式", "Mythological Ritual", "GRIFFIN_FEATHER", "DAEDALUS_STICK", "ENCHANTMENT_ULTIMATE_CHIMERA_1",
                "MYTHOS_FRAGMENT", "BRAIDED_GRIFFIN_FEATHER", "@PET_GRIFFIN", "@ANTIQUE_REMEDIES"),
        STOCK("股票拍賣", "Stock Exchange", "STOCK_OF_STONKS"),
        CARNIVAL("嘉年華", "Carnival", "@CARNIVAL_MASK_BAG"),
        GIFTS("派對禮物", "A Time for Giving", "PARTY_GIFT"),
        QUAD("四倍稅", "Quad Tax"),
        ELECTION("市長交接", "New mayor"),
        VOTE("投票開始", "Election opens"),
        JACOB("農耕比賽", "Jacob's Farming Contest", "JACOBS_TICKET", "ENCHANTMENT_TURBO_WHEAT_1"),
        DARK("黑市拍賣", "Dark Auction", "@MIDAS_SWORD", "@ENDER_ARTIFACT"),
        FIRE("限時發售", "Fire Sale"),
        NEWS("更新公告", "Patch notes");

        final String zh, en;
        final List<Asset> assets;
        Kind(String zh, String en, String... ids) {
            this.zh = zh;
            this.en = en;
            List<Asset> related = new ArrayList<>();
            for (String id : ids) {
                boolean ah = id.startsWith("@");
                related.add(new Asset(ah ? id.substring(1) : id, ah));
            }
            assets = List.copyOf(related);
        }
        boolean hourly() { return this == JACOB || this == DARK; }
        boolean special() { return this == NEWS || this == FIRE; }
        boolean point() { return this == ELECTION || this == VOTE || this == DARK; }
    }

    record Event(Kind kind, long start, long end, String detail, String url, List<Asset> assets) {
        Event(Kind kind, long start, long end, String detail) {
            this(kind, start, end, detail, "", kind.assets);
        }
        String key() { return kind + "/" + start + "/" + (kind.special() ? detail : ""); }
        String name(boolean english) {
            if (kind == Kind.NEWS) return detail;
            if (kind == Kind.FIRE) return "Fire Sale  ·  " + fallbackName(assets.getFirst().id);
            return english ? kind.en : kind.zh + "  ·  " + kind.en;
        }
        boolean active(long time) { return start <= time && time < end; }
        boolean relevant(Asset asset) { return assets.contains(asset) || Guide.INSTANCE.related(kind, asset); }
        boolean visible(long from, long to) { return end > from && start <= to; }
        boolean matchesText(String query) {
            if (query.isBlank()) return true;
            if (matches(query, kind.en, kind.zh + " " + detail)) return true;
            for (var asset : assets) if (matches(query, asset.id, fallbackName(asset.id))) return true;
            return false;
        }
    }

    record Term(long start, long end, String mayor, String minister, Set<String> perks, String ministerPerk) {
        String owner(String perk) {
            if (perks.contains(perk)) return mayor;
            return ministerPerk.equals(perk) ? minister : "";
        }
        boolean active(long time) { return start <= time && time < end; }
    }

    record Data(Term current, List<Event> news, List<Event> sales, long newsAt, long salesAt) {
        Data() { this(null, List.of(), List.of(), 0, 0); }
        Data election(Term term) { return new Data(term, news, sales, newsAt, salesAt); }
        Data news(List<Event> values, long at) { return new Data(current, values, sales, at, salesAt); }
        Data sales(List<Event> values, long at) { return new Data(current, news, values, newsAt, at); }
    }

    record Schedule(List<Event> events, Term current, long now) {
        List<Event> past(Kind kind) {
            return events.stream().filter(e -> e.kind == kind && e.end <= now).toList();
        }
        Event next(Event selected) {
            for (var e : events) {
                if (e.kind == selected.kind && e.start > selected.start) return e;
            }
            return null;
        }
        List<Event> markers(Asset item, long from, long to) {
            List<Event> result = new ArrayList<>();
            for (var e : events) {
                if (e.start > to) break;
                if (e.end <= from || e.kind.hourly() && to - from > 2 * DAY) continue;
                if (e.kind == Kind.NEWS || e.kind == Kind.QUAD || e.relevant(item)) result.add(e);
            }
            return List.copyOf(result);
        }
    }

    static long termStart(long now) {
        return EPOCH + TERM_OFFSET + Math.floorDiv(now - EPOCH - TERM_OFFSET, YEAR) * YEAR;
    }

    static Term election(JsonObject doc) {
        JsonObject mayor = object(doc, "mayor");
        long updated = number(doc, "lastUpdated");
        long year = number(object(mayor, "election"), "year");
        String name = safe(mayor, "name");
        if (updated < EPOCH || name.isEmpty()) return null;
        long start = termStart(updated);
        // Hypixel's election year is zero-based. Reject lagging data at the transition.
        if (year >= 0 && year != Math.floorDiv(start - EPOCH, YEAR)) return null;
        Set<String> perks = new HashSet<>();
        for (var p : array(mayor, "perks")) if (p.isJsonObject()) {
            var perk = p.getAsJsonObject();
            String text = safe(perk, "name");
            if (!text.isBlank()) perks.add(text);
        }
        var minister = object(mayor, "minister");
        return new Term(start, start + YEAR, name, safe(minister, "name"), Set.copyOf(perks),
                safe(object(minister, "perk"), "name"));
    }

    private static String safe(JsonObject row, String field) {
        String text = clean(string(row, field));
        return text.length() <= 128 ? text : "";
    }

    /** A dated historical term needs explicit perk evidence. Never infer a perk from votes or name alone. */
    static List<Term> history(JsonObject manifest) {
        Map<Long, Term> terms = new HashMap<>();
        Set<Long> conflicts = new HashSet<>();
        for (var d : array(manifest, "days")) if (d.isJsonObject()) {
            for (var p : array(d.getAsJsonObject(), "mayors")) if (p.isJsonObject()) {
                var row = p.getAsJsonObject();
                long from = number(row, "from"), to = number(row, "to");
                if (from < EPOCH / 1000 || to <= from || to > 4_102_444_800L || to - from > 86400) continue;
                String name = safe(row, "name");
                if (name.isEmpty() || !row.has("perks")) continue;
                var perks = new HashSet<String>();
                for (var item : array(row, "perks")) if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString())
                    perks.add(clean(item.getAsString()));
                long start = termStart((from + to) * 500L);
                var term = new Term(start, start + YEAR, name, safe(row, "minister"),
                        Set.copyOf(perks), safe(row, "minister_perk"));
                var old = terms.putIfAbsent(start, term);
                if (old != null && !old.equals(term)) conflicts.add(start);
            }
        }
        conflicts.forEach(terms::remove);
        return terms.values().stream().sorted(Comparator.comparingLong(Term::start)).toList();
    }

    static List<Event> news(JsonObject doc, long now, ZoneId zone) throws IOException {
        if (!doc.has("items") || !doc.get("items").isJsonArray()) throw new IOException("Missing news feed");
        List<Event> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (var e : array(doc, "items")) if (e.isJsonObject()) {
            JsonObject row = e.getAsJsonObject();
            String title = safe(row, "title"), link = string(row, "link");
            if (title.isEmpty() || !OFFICIAL.matcher(link).matches() || !seen.add(link)) continue;
            try {
                String label = safe(row, "text").replaceFirst("(?i)^(\\d{1,2})(?:st|nd|rd|th) ", "$1 ");
                LocalDate date = LocalDate.parse(label, NEWS_DATE);
                long from = date.atStartOfDay(zone).toInstant().toEpochMilli();
                long to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
                if (from > now + 2 * DAY || from < now - 400 * DAY) continue;
                result.add(new Event(Kind.NEWS, from, to, title, link, List.of()));
            } catch (DateTimeParseException ignored) {
                // No guessed publication instants for an unknown or partial date.
            }
            if (result.size() >= 32) break;
        }
        if (result.isEmpty() && !array(doc, "items").isEmpty()) throw new IOException("No dated news");
        return List.copyOf(result);
    }

    static List<Event> sales(JsonObject doc, long now) throws IOException {
        if (!doc.has("sales") || !doc.get("sales").isJsonArray()) throw new IOException("Missing sale feed");
        List<Event> result = new ArrayList<>();
        for (var e : array(doc, "sales")) if (e.isJsonObject()) {
            var row = e.getAsJsonObject();
            long from = number(row, "start"), to = number(row, "end");
            String id = string(row, "item_id");
            if (!validId(id) || from < now - 31 * DAY || from > now + 60 * DAY || to <= from || to - from > 31 * DAY) continue;
            result.add(new Event(Kind.FIRE, from, to, id, "", List.of(new Asset(id, true))));
            if (result.size() >= 100) break;
        }
        return List.copyOf(result);
    }

    private static void add(Map<String, Event> map, Kind kind, long start, long length, String detail) {
        Event event = new Event(kind, start, start + length, detail);
        map.putIfAbsent(event.key(), event);
    }

    private static void ownerEvent(Map<String, Event> map, Term t, String perk, String required, Kind kind) {
        if (t.owner(perk).equalsIgnoreCase(required)) add(map, kind, t.start, t.end - t.start, required);
    }

    private static void mayorEvents(Map<String, Event> map, Term t) {
        if (t.owner("Fishing Festival").equalsIgnoreCase("Marina")) {
            long first = t.start - TERM_OFFSET + 3 * MONTH;
            for (long start = first; start < t.end; start += MONTH) add(map, Kind.FISH, start, HOUR, "Marina");
        }
        // The mayor perk is confirmed for this term. Individual Stonks auctions have different cutoffs.
        ownerEvent(map, t, "Stock Exchange", "Diaz", Kind.STOCK);
        ownerEvent(map, t, "Mining Fiesta", "Cole", Kind.MINING);
        ownerEvent(map, t, "Mythological Ritual", "Diana", Kind.MYTH);
        ownerEvent(map, t, "Grand Feast", "Finnegan", Kind.GRAND);
        ownerEvent(map, t, "Chivalrous Carnival", "Foxy", Kind.CARNIVAL);
        ownerEvent(map, t, "A Time for Giving", "Foxy", Kind.GIFTS);
        if (t.mayor.equalsIgnoreCase("Derpy") || !t.owner("QUAD TAX").isEmpty())
            add(map, Kind.QUAD, t.start, t.end - t.start, "Derpy");
    }

    static Schedule generate(Data data, List<Term> history, long now) {
        // A visible event seven days out can need another seven days of confirmed dates for NEXT.
        long from = now - 36 * DAY, until = now + 14 * DAY;
        Map<String, Event> result = new LinkedHashMap<>();
        Term current = data.current != null && data.current.active(now) ? data.current : null;
        Set<Long> feasts = new HashSet<>();
        var terms = new ArrayList<Term>();
        for (Term t : history) if (t.end <= now && t.end >= from) terms.add(t);
        if (current != null) terms.add(current);
        for (Term t : terms) {
            mayorEvents(result, t);
            if (t.owner("Grand Feast").equalsIgnoreCase("Finnegan")) feasts.add(t.start);
        }
        long year = EPOCH + Math.floorDiv(from - EPOCH, YEAR) * YEAR;
        for (; year <= until; year += YEAR) {
            add(result, Kind.HUNT, year, 3 * MONTH, "");
            add(result, Kind.ELECTION, year + TERM_OFFSET, MIN, "");
            add(result, Kind.ZOO, year + 3 * MONTH, HOUR, "");
            add(result, Kind.ZOO, year + 9 * MONTH, HOUR, "");
            add(result, Kind.VOTE, year + 5 * MONTH + 26 * GAME_DAY, MIN, "");
            if (!feasts.contains(year + TERM_OFFSET)) add(result, Kind.FEAST, year + 6 * MONTH, 3 * MONTH, "");
            long spooky = year + 7 * MONTH + 28 * GAME_DAY;
            add(result, Kind.SPOOKY, spooky, HOUR, "");
            add(result, Kind.SPOOKY_FISH, spooky - HOUR, 3 * HOUR, "");
            add(result, Kind.WINTER, year + 9 * MONTH, 3 * MONTH, "");
            add(result, Kind.JERRY, year + 11 * MONTH + 23 * GAME_DAY, HOUR, "");
            add(result, Kind.NEW_YEAR, year + 11 * MONTH + 28 * GAME_DAY, HOUR, "");
        }
        for (long h = Math.floorDiv(from, HOUR) * HOUR; h <= now + DAY + HOUR; h += HOUR) {
            add(result, Kind.JACOB, h + 15 * MIN, 20 * MIN, "");
            add(result, Kind.DARK, h + 55 * MIN, MIN, "");
        }
        for (var event : data.sales) result.put(event.key(), event);
        for (var event : data.news) result.put(event.key(), event);
        var sorted = result.values().stream().filter(e -> e.kind.special() || e.visible(from, until))
                .sorted(Comparator.comparingLong(Event::start).thenComparing(e -> e.kind.ordinal())).toList();
        return new Schedule(sorted, current, now);
    }

    private Data last;
    private List<Term> terms;
    private Schedule cached;

    Schedule get(Data data, List<Term> history, long now) {
        if (cached == null || last != data || terms != history || now / MIN != cached.now / MIN) {
            cached = generate(data, history, now);
            last = data;
            terms = history;
        }
        return cached;
    }

    static String clockLabel(long now) {
        var inGame = Math.floorDiv(now - EPOCH, GAME_DAY);
        return "Y" + (1 + Math.floorDiv(inGame, 372)) + "  M" + (1 + Math.floorMod(inGame, 372) / 31)
                + "  D" + (1 + Math.floorMod(inGame, 31));
    }
}
