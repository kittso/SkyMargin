package hk.skymargin;

import static hk.skymargin.EventBook.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Fixed, chronological, non-overlapping observation windows. Prices per unit, not fills. */
final class EventStudy {
    private EventStudy() {}

    enum Plan {
        BEFORE("開場前", "Pre-event"), OPEN("開場時", "At open"),
        AFTER("完場後", "Recovery"), NEXT("到下場前", "Next event");
        final String zh, en;
        Plan(String zh, String en) { this.zh = zh; this.en = en; }
    }
    record Interval(long from, long to) {
        boolean contains(long time) { return from <= time && time < to; }
    }
    record Timing(Interval entry, Interval exit) {}
    record Comparison(double cost, double proceeds, double roi, double move) {}
    record Stats(Timing timing, int samples, int gains, double median, double movement, double typicalCost,
                 double typicalExit, int positiveMoves, int tax) {
        boolean enough() { return samples >= 3; }
        boolean favorable() {
            return enough() && median > 0 && movement > 0 && gains * 5 >= 3 * samples
                    && positiveMoves * 5 >= 3 * samples;
        }
    }
    record Reaction(double prior, double later, int beforeCount, int afterCount) {
        double change() { return 100 * (later / prior - 1); }
    }
    record Row(Asset asset, Stats stats, boolean pending) {
        boolean usable() { return stats.timing != null && stats.enough(); }
    }

    /** Only related Bazaar instruments, same tax and holding period for every row. */
    static List<Row> rank(Schedule calendar, Event event, ResearchService.State state,
                          Plan plan, int tax, boolean orders, long now) {
        List<Row> result = new ArrayList<>();
        for (var asset : event.assets()) {
            if (asset.ah()) continue;
            var history = state.chart(asset.id(), false);
            var stats = evaluate(calendar, event, history, plan, tax, orders, now);
            boolean pending = history == null && !state.failures().containsKey(ResearchService.chartKey(asset.id(), false));
            result.add(new Row(asset, stats, pending));
        }
        result.sort(Comparator.comparingDouble((Row row) -> row.usable() ? row.stats.median : Double.NEGATIVE_INFINITY)
                .reversed().thenComparing(row -> row.asset.id()));
        return List.copyOf(result);
    }
    private record Level(double ask, double bid, int count) {}

    static Timing timing(Plan plan, Event event, Event next) {
        long s = event.start(), e = event.end();
        if (event.kind().point() || event.kind().special()) return null;
        if (event.kind().hourly()) {
            return plan == Plan.OPEN
                    ? new Timing(new Interval(s - 30 * MIN, s - 10 * MIN), new Interval(s, s + 20 * MIN)) : null;
        }
        return switch (plan) {
            case BEFORE -> new Timing(new Interval(s - 90 * MIN, s - HOUR), new Interval(s - 30 * MIN, s));
            case OPEN -> new Timing(new Interval(s - HOUR, s - 30 * MIN), new Interval(s, s + 30 * MIN));
            case AFTER -> new Timing(new Interval(e, e + 30 * MIN), new Interval(e + 2 * HOUR, e + 150 * MIN));
            case NEXT -> next == null || next.kind() != event.kind() || next.start() < e + 2 * HOUR
                    || next.start() > e + 7 * DAY ? null : new Timing(new Interval(e, e + 30 * MIN),
                    new Interval(next.start() - HOUR, next.start() - 30 * MIN));
        };
    }

    static double median(List<Double> input) {
        if (input.isEmpty()) return Double.NaN;
        input.sort(Double::compare);
        int n = input.size();
        return (input.get((n - 1) / 2) + input.get(n / 2)) / 2.0;
    }

    private static int firstAt(List<Trends.Sample> samples, long target) {
        int left = 0, right = samples.size();
        while (left < right) {
            int mid = (left + right) >>> 1;
            if (samples.get(mid).time() < target) left = mid + 1;
            else right = mid;
        }
        return left;
    }

    private static Level level(Trends.Series series, Interval interval, boolean twoSided) {
        if (series == null || series.samples().isEmpty()) return null;
        var asks = new ArrayList<Double>();
        var bids = new ArrayList<Double>();
        long first = 0, last = 0;
        var data = series.samples();
        for (int i = firstAt(data, interval.from); i < data.size(); i++) {
            var p = data.get(i);
            if (p.time() >= interval.to) break;
            if (p.buy() <= 0 || twoSided && (p.sell() <= 0 || p.sell() > p.buy())) continue;
            if (asks.isEmpty()) first = p.time();
            last = p.time();
            asks.add(p.buy());
            bids.add(p.sell());
        }
        long duration = interval.to - interval.from;
        long grain = series.ah() ? HOUR : 5 * MIN;
        int required = (int) Math.max(2, duration / (grain * 2));
        if (asks.size() < required || last - first < duration / 3) return null;
        return new Level(median(asks), median(bids), asks.size());
    }

    static Comparison compare(Trends.Series data, Timing time, int tax, boolean orders, long cutoff) {
        if (data == null || data.ah() || time == null || time.entry.to > time.exit.from
                || time.exit.to > cutoff || time.exit.to > data.updated() + 5 * MIN) return null;
        Level in = level(data, time.entry, true), out = level(data, time.exit, true);
        if (in == null || out == null) return null;
        double buy = orders ? in.bid + 0.1 : in.ask;
        double sell = orders ? out.ask - 0.1 : out.bid;
        if (buy <= 0 || sell <= 0 || orders && (buy >= in.ask || sell <= out.bid)) return null;
        double net = sell * (1 - tax / 100_000.0);
        return new Comparison(buy, sell, (net / buy - 1) * 100, (out.ask / in.ask - 1) * 100);
    }

    static Stats evaluate(Schedule calendar, Event selected, Trends.Series data, Plan plan, int tax,
                          boolean orders, long now) {
        var history = calendar.events().stream().filter(e -> e.kind() == selected.kind()).toList();
        List<Double> results = new ArrayList<>(), returns = new ArrayList<>(),
                costs = new ArrayList<>(), exits = new ArrayList<>();
        int gains = 0, positive = 0;
        Timing target = timing(plan, selected, calendar.next(selected));
        // When inspecting past occurrences, exclude any quote that was unknown at the entry decision.
        long cutoff = Math.min(now, target == null ? selected.start() : target.entry.from);
        for (int i = history.size() - 1; i >= 0 && results.size() < 30; i--) {
            Event event = history.get(i);
            if (event.start() >= selected.start() || event.start() < cutoff - 30 * DAY) continue;
            Event next = i + 1 < history.size() ? history.get(i + 1) : null;
            Comparison c = compare(data, timing(plan, event, next), tax, orders, cutoff);
            if (c == null) continue;
            results.add(c.roi);
            if (c.roi > 0) gains++;
            if (c.move > 0) positive++;
            costs.add(c.cost);
            exits.add(c.proceeds);
            returns.add(c.move);
        }
        return new Stats(target, results.size(), gains, median(results), median(returns), median(costs),
                median(exits), positive, tax);
    }

    /** A patch has a date but no known timestamp. Exclude the entire date on both sides. */
    static Reaction reaction(Trends.Series series, Event selected, long now) {
        if (series == null || series.samples().isEmpty()) return null;
        long width = selected.kind() == Kind.NEWS ? DAY : series.ah() ? 6 * HOUR : 30 * MIN;
        long after = selected.kind() == Kind.NEWS ? selected.end() : selected.start();
        if (after + width > now || selected.start() - width < series.samples().getFirst().time() -
                (series.ah() ? HOUR : 5 * MIN)) return null;
        Level before = level(series, new Interval(selected.start() - width, selected.start()), false);
        Level following = level(series, new Interval(after, after + width), false);
        if (before == null || following == null) return null;
        return new Reaction(before.ask, following.ask, before.count, following.count);
    }

    static double breakEven(double buy, int tax) {
        return Math.ceil(buy * 10 / (1 - tax / 100_000.0) - 1e-8) / 10.0;
    }
}
