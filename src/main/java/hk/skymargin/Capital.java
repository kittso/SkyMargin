package hk.skymargin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Conservative exit marks and concurrent capital limits. Values in ledger ticks, never customer balances. */
final class Capital {
    private Capital() {}
    record Position(Ledger.Lot lot, long exit, long breakEven, long goal, long venueFee) {
        boolean known() { return exit != Long.MIN_VALUE; }
        long pnl() { return known() ? exit - lot.cost() : 0; }
        double roi() { return 100.0 * pnl() / lot.cost(); }
    }
    record Value(List<Position> rows, long pricedCost, long proceeds, int missing) {
        long floating() { return proceeds - pricedCost; }
    }
    record Plan(long available, long retained, long limit, long used, long net, long stress,
                List<Idea> picks, boolean simulated) {}
    private record Mark(long gross, long fee, int size) {}

    static long fee(long gross, boolean ah, Settings prefs, boolean derpy) {
        if (!ah) return Bazaar.saleTax(gross, prefs.tax(derpy));
        long coins = Math.ceilDiv(gross, 10);
        return (Auctions.listingFee(coins) + prefs.reserve + Auctions.claimTax(coins, prefs.quad(derpy))) * 10;
    }

    /** Legal minimum unit quote in ticks for BZ, or a whole-coins BIN for a single auction lot. */
    static long target(Ledger.Lot lot, int gain, Settings prefs, boolean derpy) {
        long required = Math.ceilDiv(lot.cost() * (100L + gain), 100);
        if (!lot.ah()) {
            long net = 100_000L - prefs.tax(derpy);
            long gross = required / net * 100_000 + Math.ceilDiv(required % net * 100_000, net);
            return Math.ceilDiv(gross, lot.count());
        }
        // Fees are non-decreasing, including jumps at 10M and above 100M. Each iteration gives a lower bound.
        long ask = Math.ceilDiv(required, 10) * 10;
        for (int i = 0; i < 80; i++) {
            long need = Math.ceilDiv(required + fee(ask, true, prefs, derpy), 10) * 10;
            if (need <= ask) return ask;
            long plateau = prefs.quad(derpy) ? 10_416_660L : 10_101_010L;
            if (ask >= 10_000_000L && ask < plateau) need = Math.max(need, plateau);
            ask = need;
        }
        throw new IllegalStateException("Unable to price BIN fees");
    }

    static Value value(Ledger.State state, MarketService.Snapshot snap, Settings prefs, long now) {
        boolean derpy = snap.derpyNow(now);
        Map<String,Bazaar.Product> products = Production.products(snap.usable(false, now) ? snap.bazaar() : null);
        Map<String,Long> totals = new HashMap<>();
        for (var lot : state.lots()) if (!lot.ah()) totals.merge(lot.id(), (long) lot.count(), Long::sum);
        var remaining = new HashMap<String,Mark>();
        // Price each item once. Two lots must not independently consume the same best bid.
        for (var entry : totals.entrySet()) {
            var product = products.get(entry.getKey());
            if (product == null || entry.getValue() > 71_680 || product.bids().best() >= product.asks().best()) continue;
            int count = entry.getValue().intValue();
            long gross = Production.fill(product.bids(), count);
            if (gross > 0) remaining.put(entry.getKey(), new Mark(gross, fee(gross, false, prefs, derpy), count));
        }
        long pricedCost = 0, proceeds = 0;
        int missing = 0;
        List<Position> results = new ArrayList<>();
        for (var lot : state.lots()) {
            long exit = Long.MIN_VALUE, fees = 0;
            if (lot.ah() && lot.mark() > 0 && lot.markedAt() <= now && now - lot.markedAt() < EventBook.DAY) {
                fees = fee(lot.mark(), true, prefs, derpy);
                exit = lot.mark() - fees;
            } else if (!lot.ah() && remaining.containsKey(lot.id())) {
                var m = remaining.get(lot.id());
                long value = Ledger.portion(m.gross, lot.count(), m.size);
                fees = Ledger.portion(m.fee, lot.count(), m.size);
                exit = value - fees;
                remaining.put(lot.id(), new Mark(m.gross - value, m.fee - fees, m.size - lot.count()));
            }
            if (exit == Long.MIN_VALUE) missing++;
            else {
                pricedCost += lot.cost();
                proceeds += exit;
            }
            results.add(new Position(lot, exit, target(lot, 0, prefs, derpy), target(lot, prefs.takeProfit, prefs, derpy), fees));
        }
        return new Value(List.copyOf(results), pricedCost, proceeds, missing);
    }

    static long reserve(Ledger.State state, Settings prefs) {
        return Math.ceilDiv((state.empty() ? prefs.budget * 10 : state.base()) * prefs.cashReserve, 100);
    }
    static long available(Ledger.State state, Settings prefs) {
        long balance = state.empty() ? prefs.budget * 10 : state.cash();
        return Math.clamp(balance - reserve(state, prefs), 0L, prefs.budget * 10);
    }
    static Plan allocate(Ledger.State state, MarketService.Snapshot market, Settings prefs, long now, boolean strict) {
        long budget = available(state, prefs);
        long limit = (state.empty() ? prefs.budget * 10 : state.base()) * prefs.itemLimit / 100;
        Map<String, Long> held = new HashMap<>();
        for (var lot : state.lots()) held.merge(lot.id(), lot.cost(), Long::sum);
        var candidates = new ArrayList<Idea>();
        var copy = prefs.copy();
        int rate = prefs.tax(market.derpyNow(now));
        var map = Production.products(market.usable(false, now) ? market.bazaar() : null);
        for (var p : map.values()) {
            long room = Math.min(budget, limit - held.getOrDefault(p.id(), 0L));
            if (room < 10 || p.asks().orders() < 3 || p.bids().orders() < 3 ||
                    Math.min(p.sellsWeek(), p.buysWeek()) < 7000 || p.asks().best() * 100 > p.bids().best() * 125) continue;
            copy.budget = room / 10;
            var signal = Bazaar.evaluate(p, market.catalog().get(p.id()), copy, rate);
            if (signal != null && (!strict || ((Idea.Order) signal.details()).priceDropNet() > 0)) candidates.add(signal);
        }
        candidates.sort(Comparator.comparingDouble((Idea x) -> {
            var o = (Idea.Order) x.details();
            return (strict ? o.priceDropNet() : x.profit()) / o.minutes();
        }).reversed().thenComparing(Idea::id));
        long used = 0, net = 0, stress = 0;
        List<Idea> selected = new ArrayList<>();
        for (var idea : candidates) {
            if (selected.size() >= prefs.slots || budget - used < 10) break;
            if (Math.round(idea.cost() * 10) > budget - used) {
                copy.budget = (budget - used) / 10;
                idea = Bazaar.evaluate(map.get(idea.id()), market.catalog().get(idea.id()), copy, rate);
            }
            if (idea == null || strict && ((Idea.Order) idea.details()).priceDropNet() <= 0) continue;
            selected.add(idea);
            used += Math.round(idea.cost() * 10);
            net += Math.round(idea.profit() * 10);
            stress += Math.round(((Idea.Order) idea.details()).priceDropNet() * 10);
        }
        return new Plan(budget, reserve(state, prefs), limit, used, net, stress, List.copyOf(selected), state.empty());
    }
}
