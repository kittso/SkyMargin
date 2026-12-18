package hk.skymargin;

import static hk.skymargin.MarketJson.*;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Public BIN trades only. No player or auction identifier leaves the matcher. All times in milliseconds. */
final class Resales {
    private Resales() {}

    enum Sort { REPEATS, NET, QUICK, LATEST }
    enum Feed { DAY, LIVE, OPEN }
    record Pair(String id, String name, int count, long paid, long price, long bought, long time,
                long expires, boolean quad) {
        boolean open() { return expires > 0; }
        boolean valid() {
            return id != null && validId(id) && name != null && !name.isBlank() && name.length() <= 128 &&
                    clean(name).equals(name) && count >= 1 && count <= 64 && bought > 0 && time > bought &&
                    time - bought <= 86_400_000L && paid >= 1 && paid <= 50_000_000_000L
                    && price >= 1 && price <= 50_000_000_000L;
        }
        String group() { return id + "\n" + name; }
        long duration() { return time - bought; }
        long listing(Settings prefs) { return Auctions.listingFee(price) + prefs.reserve; }
        long tax(Settings prefs) { return Auctions.claimTax(price, prefs.quad(quad)); }
        long net(Settings prefs) { return price - paid - listing(prefs) - tax(prefs); }
        double roi(Settings prefs) { return 100.0 * net(prefs) / (paid + listing(prefs)); }
    }
    record Row(Pair pair, int occurrences, int samples, long medianNet, long medianTime) {}
    record Live(List<Pair> sold, List<Pair> open) {}

    private static final class Stats {
        private final List<Long> net = new ArrayList<>();
        private final List<Long> hold = new ArrayList<>();
        int wins;
        long medianNet, medianTime;

        void add(Pair pair, Settings prefs) {
            long profit = pair.net(prefs);
            net.add(profit);
            hold.add(pair.duration());
            if (profit > 0) wins++;
        }

        void finish() {
            medianNet = median(net);
            medianTime = median(hold);
        }

        private static long median(List<Long> values) {
            values.sort(Long::compare);
            int half = values.size() / 2;
            if (values.size() % 2 == 1) return values.get(half);
            return Math.round((values.get(half - 1) + values.get(half)) / 2.0);
        }
    }

    static List<Row> rank(List<Pair> pairs, Settings prefs, Sort sort, boolean budget, boolean conservative,
                          String text, long now) {
        var filtered = new ArrayList<Pair>();
        var counts = new HashMap<String, Stats>();
        for (Pair p : pairs) {
            if (!p.valid() || p.open() && p.expires <= now) continue;
            if (budget && p.paid + p.listing(prefs) > prefs.budget) continue;
            // Flag unusually large transfers. They are poor evidence for a repeatable trade.
            if (conservative && (p.price > p.paid * 3 || p.paid < 10_000)) continue;
            if (!matches(text, p.id, p.name)) continue;
            counts.computeIfAbsent(p.group(), ignored -> new Stats()).add(p, prefs);
            if (p.net(prefs) > 0) filtered.add(p);
        }
        counts.values().forEach(Stats::finish);
        var rows = new ArrayList<Row>();
        for (Pair p : filtered) {
            var stats = counts.get(p.group());
            rows.add(new Row(p, stats.wins, stats.net.size(), stats.medianNet, stats.medianTime));
        }
        Comparator<Row> gain = Comparator.comparingLong((Row r) -> r.pair.net(prefs)).reversed();
        Comparator<Row> latest = Comparator.comparingLong((Row r) -> r.pair.time).reversed();
        Comparator<Row> order = switch (sort) {
            case REPEATS -> Comparator.comparingInt(Row::occurrences).reversed().thenComparing(latest);
            case NET -> gain;
            case QUICK -> Comparator.comparingLong(r -> r.pair.duration());
            case LATEST -> latest;
        };
        rows.sort(order.thenComparing(gain).thenComparing(latest).thenComparing(r -> r.pair.name));
        if (sort == Sort.REPEATS) {
            Set<String> seen = new HashSet<>();
            rows.removeIf(r -> !seen.add(r.pair.group()));
        }
        return List.copyOf(rows);
    }

    static Live live(Auctions.Tape tape, Auctions.Book book, long now, boolean quad) {
        List<Auctions.Sale> all = new ArrayList<>();
        Set<String> closed = new HashSet<>();
        for (var batch : tape.batches()) {
            if (batch.updated() < now - Auctions.SALES_WINDOW || batch.updated() > now + 60_000) continue;
            for (var sale : batch.sales()) {
                if (sale.time() >= now - Auctions.SALES_WINDOW && sale.time() <= now + 60_000
                        && closed.add(sale.auction()) && !sale.instance().isEmpty()) all.add(sale);
            }
        }
        all.sort(Comparator.comparingLong(Auctions.Sale::time));
        Map<String, Auctions.Sale> last = new HashMap<>();
        List<Pair> sold = new ArrayList<>(), open = new ArrayList<>();
        for (var sale : all) {
            var prev = last.put(sale.instance(), sale);
            if (prev == null || prev.seller().isEmpty() || sale.seller().isEmpty() || sale.buyer().isEmpty()
                    || !sale.seller().equals(prev.buyer()) || sale.buyer().equals(prev.seller())
                    || !sale.item().equals(prev.item()) || sale.time() <= prev.time()) continue;
            ItemIdentity item = sale.item();
            sold.add(new Pair(item.id(), item.name(), item.count(), prev.price(), sale.price(),
                    prev.time(), sale.time(), 0, quad));
        }
        if (book != null && book.oldest() >= now - Auctions.MAX_AGE && book.newest() <= now + 60_000) {
            for (var purchase : last.values()) {
                var lot = book.relists().get(purchase.instance());
                if (lot == null || closed.contains(lot.auction()) || lot.ends() <= now || lot.start() <= purchase.time()
                        || purchase.seller().isEmpty() || purchase.buyer().isEmpty()
                        || !purchase.buyer().equals(lot.seller()) || !lot.item().equals(purchase.item())) continue;
                ItemIdentity item = lot.item();
                open.add(new Pair(item.id(), item.name(), item.count(), purchase.price(), lot.price(),
                        purchase.time(), lot.start(), lot.ends(), quad));
            }
        }
        return new Live(List.copyOf(sold), List.copyOf(open));
    }

    /** One chronological UTC-day stream. Only the preceding purchase per unique instance is needed. */
    static final class Matcher {
        private record Previous(String buyer, String profile, String seller, String auction, long paid,
                                long time, String signature) {}
        private final Map<String, Previous> last = new HashMap<>();
        private final List<Pair> pairs = new ArrayList<>();
        private final MessageDigest sha;

        Matcher() {
            try {
                sha = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException impossible) {
                throw new AssertionError(impossible);
            }
        }

        void accept(JsonObject row, boolean quad) {
            JsonObject nbt = object(row, "nbt");
            JsonObject extra = object(object(nbt, "tag"), "ExtraAttributes");
            String instance = uuid(extra, "uuid");
            if (instance.isEmpty()) return;
            Previous prev = last.remove(instance);
            if (!flag(row, "bin")) return;
            String id = string(row, "item_id");
            String auction = uuid(row, "auction_id"), buyer = uuid(row, "buyer"), seller = uuid(row, "seller");
            String buyerProfile = uuid(row, "buyer_profile"), sellerProfile = uuid(row, "seller_profile");
            long time = number(row, "time"), price = number(row, "price"), count = number(row, "count");
            String nbtId = string(extra, "id");
            if (!validId(id) || !(id.equals(nbtId) || nbtId.equals("PET") && id.startsWith("PET_"))
                    || number(nbt, "Count") != count ||
                    count <= 0 || count > 64 || auction.isEmpty() || seller.isEmpty() || buyer.isEmpty() ||
                    buyer.equals(seller) || buyerProfile.isEmpty() || sellerProfile.isEmpty() ||
                    time < 1 || time > 4_102_444_800L || price < 1 || price > 50_000_000_000L) return;
            // Match the complete stored NBT, including lore and upgrades. Fail closed if its representation changes.
            String signature = HexFormat.of().formatHex(sha.digest(nbt.toString().getBytes(StandardCharsets.UTF_8)));
            last.put(instance, new Previous(buyer, buyerProfile, seller, auction, price, time, signature));
            long start = number(row, "start");
            if (prev == null || !prev.buyer.equals(seller) || !prev.profile.equals(sellerProfile)
                    || prev.seller.equals(buyer) || prev.auction.equals(auction) || prev.time >= time
                    || start < prev.time || start > time || !signature.equals(prev.signature)) return;
            Pair pair = new Pair(id, clean(string(row, "name")), (int) count, prev.paid, price,
                    prev.time * 1000, time * 1000, 0, quad);
            if (pair.valid()) pairs.add(pair);
        }

        List<Pair> finish() { return List.copyOf(pairs); }
    }
}
