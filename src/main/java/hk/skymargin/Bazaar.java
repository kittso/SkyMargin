package hk.skymargin;

import static hk.skymargin.MarketJson.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Prices and batch fees are kept in tenths of a coin until the display boundary. */
final class Bazaar {
    private static final long MAX_PRICE = 5_000_000_000L;   // 500M coins
    private static final long MAX_OFFER = 10_000_000_000L;  // 1B coins
    private static final double HANDLING_MIN = 0.75;
    private Bazaar() {}

    record Level(long price, long amount) {}
    record Side(long best, long depth, int orders, List<Level> levels) {
        long grossExit(int count) {
            long gross = 0;
            for (Level level : levels) {
                long fill = Math.min(count, level.amount);
                gross += level.price * fill;
                count -= (int) fill;
                if (count == 0) return gross;
            }
            throw new IllegalArgumentException("Insufficient visible depth");
        }
    }
    record Product(String id, Side bids, Side asks, long sellsWeek, long buysWeek) {}
    record Book(long updated, int seen, List<Product> products) {}

    static Book read(JsonObject doc) throws IOException {
        JsonObject products = object(doc, "products");
        if (products.isEmpty()) throw new IOException("No Bazaar products");
        List<Product> results = new ArrayList<>();
        for (var entry : products.entrySet()) {
            if (!validId(entry.getKey()) || !entry.getValue().isJsonObject()) continue;
            JsonObject data = entry.getValue().getAsJsonObject();
            JsonObject quick = object(data, "quick_status");
            // Hypixel names each side for the instant taker. Instant sells fill OUR buy order.
            Side bids = summary(array(data, "sell_summary"), true);
            Side asks = summary(array(data, "buy_summary"), false);
            long sells = number(quick, "sellMovingWeek");
            long buys = number(quick, "buyMovingWeek");
            if (bids != null && asks != null && sells > 0 && buys > 0) {
                results.add(new Product(entry.getKey(), bids, asks, sells, buys));
            }
        }
        return new Book(number(doc, "lastUpdated"), products.size(), List.copyOf(results));
    }

    private static Side summary(JsonArray orders, boolean bids) {
        long best = 0, depth = 0;
        int participants = 0;
        // Do not assume an ordering in the payload. Ignore invalid or zero-sized quotes.
        long[] prices = new long[Math.min(orders.size(), 30)];
        for (int i = 0; i < prices.length; i++) {
            if (!orders.get(i).isJsonObject()) continue;
            JsonObject level = orders.get(i).getAsJsonObject();
            JsonElement raw = level.get("pricePerUnit");
            long amount = number(level, "amount");
            long count = number(level, "orders");
            if (amount <= 0 || amount > 1_000_000_000_000L || count <= 0 || count > amount ||
                    raw == null || !raw.isJsonPrimitive() || !raw.getAsJsonPrimitive().isNumber()) continue;
            double ticks = raw.getAsDouble() * 10;
            long price = Math.round(ticks);
            if (!Double.isFinite(ticks) || price <= 0 || price > MAX_PRICE || Math.abs(price - ticks) > 1e-4) continue;
            prices[i] = price;
            if (best == 0 || (bids ? price > best : price < best)) best = price;
        }
        if (best == 0) return null;
        List<Level> levels = new ArrayList<>();
        for (int i = 0; i < prices.length; i++) {
            if (prices[i] == 0 || Math.abs(prices[i] - best) * 100 > best * 2) continue;
            JsonObject level = orders.get(i).getAsJsonObject();
            long amount = number(level, "amount");
            levels.add(new Level(prices[i], amount));
            depth += amount;
            participants += (int) Math.min(1_000_000, number(level, "orders"));
        }
        var byPrice = Comparator.comparingLong(Level::price);
        levels.sort(bids ? byPrice.reversed() : byPrice);
        return new Side(best, depth, participants, List.copyOf(levels));
    }

    static List<Idea> ideas(Book book, Map<String, Item> names, Settings prefs, boolean derpy) {
        List<Idea> result = new ArrayList<>();
        int tax = prefs.tax(derpy);
        for (Product p : book.products) {
            Idea idea = evaluate(p, names.get(p.id), prefs, tax);
            if (idea != null) result.add(idea);
        }
        return result;
    }

    static Idea evaluate(Product p, Item item, Settings prefs, int tax) {
        if (p.bids.orders < 2 || p.asks.orders < 2 || p.buysWeek <= 0 || p.sellsWeek <= 0) return null;
        long bid = p.bids.best + 1, ask = p.asks.best - 1;
        // Skip crossed books, potential manipulation and orders that lose money after tax.
        if (bid <= 1 || ask > MAX_PRICE || ask <= bid || ask * 100 > bid * 145
                || ask * (100_000 - tax) <= bid * 100_000) return null;

        // The buy and sell legs happen in sequence. Neither gets the whole market.
        double minutesPerUnit = (7 * 24 * 60 * 100.0 / prefs.share) * (1.0 / p.sellsWeek + 1.0 / p.buysWeek);
        long fillable = (long) Math.floor((prefs.minutes - HANDLING_MIN) / minutesPerUnit);
        boolean single = (item != null && item.single()) || p.id.startsWith("ENCHANTMENT_");
        long cap = Math.min(Math.min(prefs.budget * 10 / bid, MAX_OFFER / ask), single ? 256L : 71_680L);
        int count = (int) Math.min(Math.min(cap, fillable), Math.min(p.bids.depth, p.asks.depth));
        if (count < 1) return null;
        long gross = ask * count, capital = bid * count;
        long fees = saleTax(gross, tax);
        if (gross <= capital + fees) return null;

        // What if we have to sell immediately into the current book? Include visible slippage.
        long exit = p.bids.grossExit(count);
        double netExit = (exit - saleTax(exit, tax) - capital) / 10.0;
        // Stress case, with the new offer price rounded down to a legal tick.
        long discounted = (ask * 98 / 100) * count;
        double priceDropNet = (discounted - saleTax(discounted, tax) - capital) / 10.0;
        double breakEven = Math.ceilDiv(bid * 100_000, 100_000 - tax) / 10.0;
        double minutes = HANDLING_MIN + count * minutesPerUnit;
        return new Idea("BZ:" + p.id, p.id, item == null ? fallbackName(p.id) : item.name(), count,
                bid / 10.0, ask / 10.0, fees / 10.0, new Idea.Order(minutes, p.sellsWeek, p.buysWeek,
                p.bids.depth, p.asks.depth, breakEven, netExit, priceDropNet, tax));
    }

    static long saleTax(long gross, int tax) {
        return gross / 100_000 * tax + Math.ceilDiv((gross % 100_000) * tax, 100_000);
    }
}
