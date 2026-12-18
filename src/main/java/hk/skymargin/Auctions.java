package hk.skymargin;

import static hk.skymargin.MarketJson.*;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class Auctions {
    static final int MAX_PAGES = 120;
    static final long SALES_WINDOW = 30 * 60_000L;
    static final long MAX_AGE = 10 * 60_000L;
    private static final long MAX_PRICE = 50_000_000_000L;
    private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{32}");

    private Auctions() {}

    record Listing(String auction, String seller, ItemIdentity item, String tier, long price, long ends,
                   String instance, long start) {}
    record Page(long updated, int page, int pages, int seen, List<Listing> listings) {}
    record Book(long oldest, long newest, int seen, int pages, Map<ItemIdentity, List<Listing>> groups,
                Map<String, Listing> relists) {}
    record Sale(String auction, ItemIdentity item, long price, long time, String instance, String seller,
                String buyer) {}
    record Batch(long updated, List<Sale> sales) {}
    record Tape(List<Batch> batches) {
        Tape() { this(List.of()); }

        Tape add(Batch current, long now) {
            List<Batch> keep = new ArrayList<>();
            for (Batch batch : batches) {
                if (batch.updated >= now - SALES_WINDOW && batch.updated != current.updated) keep.add(batch);
            }
            if (current.updated >= now - SALES_WINDOW && current.updated <= now + 60_000L) keep.add(current);
            return new Tape(List.copyOf(keep));
        }
    }

    static Page page(JsonObject doc, int expected) throws IOException {
        long pages = number(doc, "totalPages");
        if (pages <= 0 || pages > MAX_PAGES || expected < 0 || number(doc, "page") != expected || expected >= pages ||
                !doc.has("auctions") || !doc.get("auctions").isJsonArray())
            throw new IOException("Invalid auction pagination");
        var entries = array(doc, "auctions");
        if (entries.isEmpty()) throw new IOException("Empty auction page");
        List<Listing> result = new ArrayList<>();
        for (JsonElement e : entries) {
            if (!e.isJsonObject()) continue;
            JsonObject row = e.getAsJsonObject();
            if (!flag(row, "bin") || flag(row, "claimed") || number(row, "highest_bid_amount") > 0
                    || !array(row, "bids").isEmpty()) continue;
            long price = number(row, "starting_bid"), ends = number(row, "end");
            String auction = string(row, "uuid"), seller = string(row, "auctioneer"), tier = string(row, "tier");
            if (price < 1 || price > MAX_PRICE || ends <= number(doc, "lastUpdated")
                    || !UUID.matcher(auction).matches() || !UUID.matcher(seller).matches()
                    || tier.isEmpty() || tier.length() > 32) continue;
            ItemIdentity.Decoded item = ItemIdentity.decodeDetailed(string(row, "item_bytes"));
            if (item == null) continue;
            result.add(new Listing(auction, uuid(seller), item.comparable(), tier, price, ends,
                    item.instance(), number(row, "start")));
        }
        return new Page(number(doc, "lastUpdated"), expected, (int) pages, entries.size(), List.copyOf(result));
    }

    static Batch ended(JsonObject doc) throws IOException {
        if (!doc.has("auctions") || !doc.get("auctions").isJsonArray()) throw new IOException("No sales data");
        List<Sale> results = new ArrayList<>();
        for (JsonElement e : array(doc, "auctions")) {
            if (!e.isJsonObject()) continue;
            JsonObject row = e.getAsJsonObject();
            if (!flag(row, "bin")) continue;
            String auction = string(row, "auction_id"), buyer = string(row, "buyer");
            long price = number(row, "price"), time = number(row, "timestamp");
            if (!UUID.matcher(auction).matches() || !UUID.matcher(buyer).matches()
                    || buyer.equals(string(row, "seller")) || price < 1 || price > MAX_PRICE || time < 1) continue;
            ItemIdentity.Decoded item = ItemIdentity.decodeDetailed(string(row, "item_bytes"));
            if (item != null) results.add(new Sale(auction, item.comparable(), price, time, item.instance(),
                    uuid(row, "seller"), uuid(buyer)));
        }
        return new Batch(number(doc, "lastUpdated"), List.copyOf(results));
    }

    /** Publish only after every page returned. The CDN may serve adjacent pages from different minutes. */
    static final class Builder {
        private final Set<String> seen = new HashSet<>();
        private final Map<ItemIdentity, List<Listing>> groups = new HashMap<>();
        private long oldest = Long.MAX_VALUE;
        private long newest;
        private int total;
        private int next;
        private int pages;

        void add(Page page) throws IOException {
            if (page.page != next || (next > 0 && Math.abs(page.pages - pages) > 1))
                throw new IOException("Auction snapshot changed");
            // Pages are cached separately. A newer page may reveal an extra page at the end.
            // Never silently omit it or accept a scan missing a page we were told to expect.
            pages = Math.max(page.pages, pages);
            oldest = Math.min(oldest, page.updated);
            newest = Math.max(newest, page.updated);
            total += page.seen;
            next++;
            for (Listing listing : page.listings) {
                if (seen.add(listing.auction)) {
                    groups.computeIfAbsent(listing.item, ignored -> new ArrayList<>()).add(listing);
                }
            }
        }

        int pageCount() { return pages; }

        Book finish() throws IOException {
            if (next == 0 || next != pages || newest - oldest > MAX_AGE)
                throw new IOException("Incomplete or inconsistent auction snapshot");
            // A unique relist can be linked to a purchase even when there are too few comparable BINs.
            Map<String, Listing> relists = new HashMap<>();
            Set<String> ambiguous = new HashSet<>();
            for (var group : groups.values()) {
                for (Listing lot : group) {
                    if (!lot.instance.isEmpty() && lot.start > 0 && lot.start <= newest
                            && relists.put(lot.instance, lot) != null) ambiguous.add(lot.instance);
                }
            }
            ambiguous.forEach(relists::remove);
            groups.values().removeIf(group -> group.size() < 4);
            groups.replaceAll((key, group) -> {
                group.sort(Comparator.comparingLong(Listing::price).thenComparing(Listing::auction));
                return List.copyOf(group);
            });
            return new Book(oldest, newest, total, pages, Map.copyOf(groups), Map.copyOf(relists));
        }
    }

    static List<Idea> ideas(Book book, Tape tape, Settings prefs, boolean derpy, long now) {
        List<Idea> result = new ArrayList<>();
        if (book.oldest < now - MAX_AGE || book.newest > now + 60_000L) return result;
        Map<ItemIdentity, List<Long>> sold = new HashMap<>();
        Set<String> closed = new HashSet<>();
        int samples = 0;
        for (Batch batch : tape.batches) {
            if (batch.updated < now - SALES_WINDOW || batch.updated > now + 60_000L) continue;
            samples++;
            for (Sale sale : batch.sales) {
                if (sale.time >= now - SALES_WINDOW && sale.time <= now + 60_000L && closed.add(sale.auction)) {
                    sold.computeIfAbsent(sale.item, ignored -> new ArrayList<>()).add(sale.price);
                }
            }
        }
        for (var entry : book.groups.entrySet()) {
            List<Listing> open = new ArrayList<>();
            Set<String> sellers = new HashSet<>();
            for (Listing listing : entry.getValue()) {
                if (listing.ends <= now || closed.contains(listing.auction)) continue;
                open.add(listing);
                sellers.add(listing.seller);
            }
            if (sellers.size() < 4) continue;
            Listing cheapest = open.getFirst();
            if (cheapest.price >= prefs.budget || cheapest.ends <= now + 30_000L) continue;
            long next = open.get(1).price;
            // Other cheap listings from a single seller still count against the floor.
            // Require three independent sellers within 15% of the next price.
            Set<String> near = new HashSet<>();
            for (Listing other : open) {
                if (other.price * 100 > next * 115) break;
                if (!other.seller.equals(cheapest.seller) && cheapest.tier.equals(other.tier)) near.add(other.seller);
            }
            if (near.size() < 3) continue;
            List<Long> sales = sold.getOrDefault(entry.getKey(), List.of());
            if (prefs.soldOnly && sales.isEmpty()) continue;
            long reference = 0;
            if (!sales.isEmpty()) {
                sales.sort(Long::compare);
                reference = sales.get((sales.size() - 1) / 4);
            }
            long target = Math.min(next, reference > 0 ? reference : next) * 99 / 100;
            if (target <= cheapest.price || (sales.size() < 3 && target * 100 > cheapest.price * 165)) continue;
            long listing = listingFee(target);
            long claim = claimTax(target, prefs.quad(derpy));
            if (cheapest.price + listing + prefs.reserve > prefs.budget ||
                    target <= cheapest.price + listing + prefs.reserve + claim) continue;
            ItemIdentity item = cheapest.item;
            result.add(new Idea("AH:" + item.signature(), item.id(), item.name(), item.count(), cheapest.price,
                    target, listing + prefs.reserve + claim, new Idea.Lot(listing, prefs.reserve, claim, next,
                    sellers.size(), sales.size(), samples, reference, cheapest.ends, cheapest.tier, cheapest.auction)));
        }
        return result;
    }

    static long listingFee(long price) {
        int permille = price > 100_000_000 ? 25 : price >= 10_000_000 ? 20 : 10;
        return Math.ceilDiv(price * permille, 1000);
    }

    static long claimTax(long price, boolean quad) {
        return Math.min(Math.max(0, price - 1_000_000), Math.ceilDiv(price * (quad ? 4 : 1), 100));
    }
}
