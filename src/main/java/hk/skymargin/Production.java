package hk.skymargin;

import static hk.skymargin.Guide.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** All book levels and cashflows are in tenths of a coin. Do not extrapolate beyond visible depth. */
final class Production {
    private Production() {}
    enum Type { CRAFT, FORGE, NPC }
    record Part(String id, int units, long cost) {}
    record Plan(Type type, String id, Recipe recipe, List<Part> inputs, int runs, int count,
                boolean order, long cost, long gross, long fees, long instantNet, long shock, double minutes) {
        long net() { return gross - fees - cost; }
        double returnPct() { return 100.0 * net() / cost; }
        double hourly() { return 6.0 * net() / minutes; }
        double exchangeMinutes() { return minutes - (type == Type.FORGE ? recipe.seconds() / 60.0 : 0); }
        String name() { return INSTANCE.name(id); }
    }
    static Map<String, Bazaar.Product> products(Bazaar.Book book) {
        if (book == null) return Map.of();
        Map<String, Bazaar.Product> quotes = new HashMap<>();
        for (var p : book.products()) quotes.put(p.id(), p);
        return quotes;
    }
    static long fill(Bazaar.Side side, int count) {
        if (count <= 0 || side == null || side.depth() < count) return -1;
        long total = 0;
        for (var level : side.levels()) {
            int take = (int) Math.min(level.amount(), count);
            total = Math.addExact(total, Math.multiplyExact(level.price(), take));
            count -= take;
            if (count == 0) return total;
        }
        return -1;
    }
    static boolean valid(Bazaar.Product p) {
        return p != null && p.bids().orders() >= 2 && p.asks().orders() >= 2 &&
                p.asks().best() > p.bids().best() && p.sellsWeek() > 0 && p.buysWeek() > 0;
    }
    private static double duration(long units, long volume, Settings prefs) {
        return 7 * 24 * 60 * 100.0 * units / volume / prefs.share;
    }
    static long after(long gross, int tax) { return gross - Bazaar.saleTax(gross, tax); }
    private static final long ORDER_MAX = 10_000_000_000L;
    private static final int MAX_BATCH = 71_680;

    static Plan craft(Recipe recipe, int runs, Map<String, Bazaar.Product> quotes, Settings prefs,
                      boolean derpy, boolean order, long capital) {
        if (recipe == null || (!recipe.craft() && !recipe.forge()) || runs < 1 || runs > 64 ||
                recipe.forge() && (recipe.seconds() <= 0 || runs != 1) || recipe.count() < 1 ||
                recipe.count() > MAX_BATCH / runs || recipe.parts().isEmpty()) return null;
        int count = runs * recipe.count();
        var output = quotes.get(recipe.out());
        if (!valid(output) || INSTANCE.market(recipe.out()) == Market.LOCK) return null;
        long cost = 0;
        var inputs = new ArrayList<Part>();
        for (var entry : recipe.parts().entrySet()) {
            String key = entry.getKey();
            if (entry.getValue() <= 0 || entry.getValue() > Integer.MAX_VALUE / runs || recipe.out().equals(key)) return null;
            int units = entry.getValue() * runs;
            long paid;
            if (key.equals(COIN)) paid = 10L * units;
            else {
                var product = quotes.get(key);
                if (!valid(product) || units > MAX_BATCH || INSTANCE.market(key) == Market.LOCK) return null;
                paid = fill(product.asks(), units);
            }
            if (paid <= 0 || paid > capital - cost) return null;
            cost += paid;
            inputs.add(new Part(key, units, paid));
        }
        int tax = prefs.tax(derpy);
        long bidExit = fill(output.bids(), count);
        long sale = order ? (output.asks().best() - 1) * count : bidExit;
        if (sale < 1 || order && (sale > ORDER_MAX || output.asks().depth() < count
                || output.asks().best() - 1 <= output.bids().best() || output.asks().best() * 100 > output.bids().best() * 145))
            return null;
        long fees = Bazaar.saleTax(sale, tax);
        double minutes = 0.75 + runs * 0.04 + recipe.seconds() / 60.0 + (order ? duration(count, output.buysWeek(), prefs) : 0);
        long instant = bidExit < 0 ? Long.MIN_VALUE : after(bidExit, tax) - cost;
        long shock = after(sale * 98 / 100, tax) - Math.ceilDiv(cost * 102, 100);
        return new Plan(recipe.forge() ? Type.FORGE : Type.CRAFT, recipe.out(), recipe, List.copyOf(inputs),
                runs, count, order, cost, sale, fees, instant, shock, minutes);
    }

    static Plan npc(Bazaar.Product product, MarketJson.Item meta, int requested, Settings prefs,
                    boolean order, long capital) {
        if (!valid(product) || meta == null || meta.npc() <= 0 || requested < 1 || requested > MAX_BATCH
                || meta.single() && requested > 256 || INSTANCE.market(product.id()) == Market.LOCK) return null;
        long ask = fill(product.asks(), requested);
        long cost = order ? (product.bids().best() + 1) * requested : ask;
        if (cost <= 0 || cost > capital || order && (cost > ORDER_MAX || product.bids().depth() < requested
                || product.bids().best() + 1 >= product.asks().best())) return null;
        long gross = meta.npc() * requested;
        // Conservative per-batch guard. The client cannot know how much of a player's daily allowance is left.
        if (gross > 5_000_000_000L) return null;
        double minutes = 0.75 + (order ? duration(requested, product.sellsWeek(), prefs) : 0);
        return new Plan(Type.NPC, product.id(), null, List.of(new Part(product.id(), requested, cost)), requested,
                requested, order, cost, gross, 0, ask < 0 ? Long.MIN_VALUE : gross - ask,
                gross - Math.ceilDiv(cost * 102, 100), minutes);
    }

    static List<Plan> rank(Type type, int runs, boolean order, boolean includeLoss, boolean byReturn,
                           String query, MarketService.Snapshot snapshot, Settings prefs, long now, long capital) {
        if (!snapshot.usable(false, now) || capital <= 0) return List.of();
        Map<String, Bazaar.Product> quotes = products(snapshot.bazaar());
        List<Plan> result = new ArrayList<>();
        if (type == Type.NPC) {
            for (var product : quotes.values()) {
                var plan = npc(product, snapshot.catalog().get(product.id()), runs, prefs, order, capital);
                if (order && !includeLoss && product.asks().best() * 100 > product.bids().best() * 145) continue;
                if (eligible(plan, includeLoss, query, prefs.minutes)) result.add(plan);
            }
        } else {
            for (Recipe r : INSTANCE.recipes) {
                if (type == Type.FORGE ? !r.forge() : !r.craft()) continue;
                Plan plan = craft(r, type == Type.FORGE ? 1 : runs, quotes, prefs, snapshot.derpyNow(now), order, capital);
                if (eligible(plan, includeLoss, query, prefs.minutes)) result.add(plan);
            }
        }
        Comparator<Plan> cmp = byReturn ? Comparator.comparingDouble(Plan::returnPct) :
                type == Type.FORGE ? Comparator.comparingDouble(Plan::hourly) : Comparator.comparingLong(Plan::net);
        result.sort(cmp.reversed().thenComparing(Plan::id));
        return List.copyOf(result);
    }

    private static boolean eligible(Plan plan, boolean all, String query, int minutes) {
        if (plan == null || !all && (plan.net() <= 0 || plan.returnPct() > 200 ||
                plan.order() && plan.exchangeMinutes() > minutes)) return false;
        if (MarketJson.matches(query, plan.id, plan.name())) return true;
        for (var part : plan.inputs) if (MarketJson.matches(query, part.id, INSTANCE.name(part.id))) return true;
        return false;
    }
}
