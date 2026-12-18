package hk.skymargin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/** Realized results by market and item. No open quotes, deposits, marks or unsold units. */
final class Performance {
    private Performance() {}
    record Result(String id, boolean ah, String name, int trades, long units, int winners,
                  long proceeds, long fees, long cost, long profit, long heldMillis, int timed) {
        double roi() { return 100.0 * profit / cost; }
        double winRate() { return 100.0 * winners / trades; }
        long meanHold() { return timed == 0 ? -1 : heldMillis / timed; }
    }
    static List<Result> rank(Ledger.State state, long now, int days, boolean byRoi) {
        long start = days <= 0 ? 0 : now - days * EventBook.DAY;
        var rows = new LinkedHashMap<String, Result>();
        for (var line : state.lines()) {
            var e = line.entry();
            if (e.action() != Ledger.Action.SELL || e.time() > now || e.time() < start) continue;
            var original = state.lines().get(e.lot() - 1).entry();
            long elapsed = e.time() - original.time();
            String key = (e.ah() ? "AH " : "BZ ") + e.id();
            var prior = rows.get(key);
            if (prior == null) {
                String label = e.ah() ? e.name().replaceFirst(" ×[0-9]+$", "") : e.name();
                prior = new Result(e.id(),e.ah(),label,0,0,0,0,0,0,0,0,0);
            }
            rows.put(key,new Result(prior.id(),prior.ah(),prior.name(),prior.trades()+1,
                    prior.units()+e.count(),prior.winners()+(line.profit()>0 ? 1 : 0),
                    prior.proceeds()+e.gross(),prior.fees()+e.fee(),prior.cost()+line.change()-line.profit(),
                    prior.profit()+line.profit(),prior.heldMillis()+Math.max(0,elapsed),prior.timed()+(elapsed>=0 ? 1 : 0)));
        }
        var results = new ArrayList<>(rows.values());
        Comparator<Result> cmp = byRoi ? Comparator.comparingDouble(Result::roi) : Comparator.comparingLong(Result::profit);
        results.sort(cmp.reversed().thenComparing(Result::id).thenComparing(Result::ah));
        return List.copyOf(results);
    }
}
