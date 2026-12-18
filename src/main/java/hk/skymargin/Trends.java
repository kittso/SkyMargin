package hk.skymargin;

import static hk.skymargin.MarketJson.*;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class Trends {
    private Trends() {}

    static final long DAY = 86_400_000L;
    static final long HOUR = 3_600_000L;
    enum Metric { BUY, SELL, AH }
    enum Period {
        DAY_AGO(1), WEEK_AGO(7), DAY_MEDIAN(0), HOUR_DAY(0), DAY_WEEK(0), DAY_MONTH(0);
        final int days;
        Period(int days) { this.days = days; }
    }
    record Quote(String id, String name, double buy, double sell, double buyDay, double sellDay,
                 double hour, double day, double week, double month, long volume, long lastHour) {}
    record Board(boolean ah, long updated, Map<String, Quote> quotes) {}
    record Move(Quote quote, double price, double base, long baseTime, boolean liquid) {
        double change() { return (price / base - 1) * 100; }
    }
    record Point(long time, double value, long sales) {}
    record Sample(long time, double buy, double sell, long sales) {}
    record Series(String id, boolean ah, long updated, List<Sample> samples) {}
    record Window(List<Point> points, Point low, Point high, long from, long to, long gap) {
        Point first() { return points.getFirst(); }
        Point last() { return points.getLast(); }
        double change() { return (last().value / first().value - 1) * 100; }
        Point nearest(long time) {
            int left = 0, right = points.size() - 1;
            while (left < right) {
                int mid = (left + right) >>> 1;
                if (points.get(mid).time < time) left = mid + 1;
                else right = mid;
            }
            if (left > 0 && time - points.get(left - 1).time <= points.get(left).time - time) left--;
            return points.get(left);
        }
    }

    record Candle(long start, long end, double open, double high, double low, double close, int count) {}

    static List<Candle> candles(Window window, int buckets) {
        long width = Math.ceilDiv(window.to - window.from + 1, Math.max(1, buckets));
        List<Candle> bars = new ArrayList<>();
        int i = 0;
        while (i < window.points.size()) {
            Point first = window.points.get(i++);
            double high = first.value, low = first.value;
            long bucket = (first.time - window.from) / width;
            int start = i - 1;
            while (i < window.points.size() && (window.points.get(i).time - window.from) / width == bucket) {
                Point point = window.points.get(i++);
                high = Math.max(high, point.value);
                low = Math.min(low, point.value);
            }
            Point last = window.points.get(i - 1);
            bars.add(new Candle(first.time, last.time, first.value, high, low, last.value, i - start));
        }
        return List.copyOf(bars);
    }

    static double price(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return 0;
        double n = e.getAsDouble();
        return n >= 0.01 && n <= 100_000_000_000.0 ? n : 0;
    }

    static Board readBoard(JsonObject doc, boolean ah, long now) throws IOException {
        long updated = number(doc, ah ? "data_updated" : "updated");
        if (updated <= 0 || updated > (now + 60_000L) / 1000 || updated < (now - 30 * 60_000) / 1000)
            throw new IOException("Outdated market board");
        var quotes = new java.util.HashMap<String, Quote>();
        for (var entry : object(doc, ah ? "items" : "products").entrySet()) {
            String id = entry.getKey();
            if (!validId(id) || !entry.getValue().isJsonObject()) continue;
            JsonObject row = entry.getValue().getAsJsonObject();
            String name = clean(string(row, "name"));
            if (name.isEmpty() || name.length() > 128) name = fallbackName(id);
            if (ah) {
                JsonObject hour = object(row, "hour"), day = object(row, "day");
                double daily = price(day.get("p50"));
                if (daily == 0) continue;
                quotes.put(id, new Quote(id, name, 0, 0, 0, 0, price(hour.get("p50")), daily,
                        price(object(row, "week").get("p50")), price(object(row, "month").get("p50")),
                        Math.max(0, number(day, "sales")), Math.max(0, number(hour, "sales"))));
            } else {
                long volume = Math.min(number(row, "buy_volume_week"), number(row, "sell_volume_week"));
                quotes.put(id, new Quote(id, name, price(row.get("buy")), price(row.get("sell")),
                        price(row.get("buy_day")), price(row.get("sell_day")), 0, 0, 0, 0,
                        Math.max(0, volume), 0));
            }
        }
        if (quotes.isEmpty()) throw new IOException("Empty market board");
        return new Board(ah, updated * 1000, Map.copyOf(quotes));
    }

    static Move move(Quote quote, Metric metric, Period period, long now, DayFiles.Prices archive) {
        double current, reference;
        long at = 0;
        boolean liquid;
        if (metric == Metric.AH) {
            current = period == Period.HOUR_DAY ? quote.hour : quote.day;
            reference = switch (period) {
                case HOUR_DAY -> quote.day;
                case DAY_WEEK -> quote.week;
                case DAY_MONTH -> quote.month;
                default -> 0;
            };
            liquid = quote.volume >= 20 && (period != Period.HOUR_DAY || quote.lastHour >= 3);
        } else {
            current = metric == Metric.BUY ? quote.buy : quote.sell;
            if (period == Period.DAY_MEDIAN) {
                reference = metric == Metric.BUY ? quote.buyDay : quote.sellDay;
            } else {
                if (archive == null || period.days == 0) return null;
                Point point = archive.nearest(quote.id, now - period.days * DAY, metric);
                if (point == null) return null;
                at = point.time;
                reference = point.value;
            }
            liquid = quote.volume >= 7000 && quote.sell >= 1 && quote.buy >= quote.sell && quote.buy <= quote.sell * 1.35;
        }
        if (current <= 0 || reference <= 0) return null;
        return new Move(quote, current, reference, at, liquid);
    }

    static List<Move> rank(Board board, DayFiles.Prices archive, Metric metric, Period period,
                           boolean rising, boolean active, String query) {
        if (board == null || board.ah != (metric == Metric.AH)) return List.of();
        List<Move> moves = new ArrayList<>();
        for (Quote q : board.quotes.values()) {
            if (!matches(query, q.id, q.name)) continue;
            Move move = move(q, metric, period, board.updated, archive);
            if (move == null || active && !move.liquid || query.isBlank()
                    && (rising ? move.price <= move.base : move.price >= move.base)) continue;
            moves.add(move);
        }
        var byChange = Comparator.comparingDouble(Move::change);
        moves.sort((rising ? byChange.reversed() : byChange).thenComparing(m -> m.quote.id));
        return List.copyOf(moves);
    }

    static Series readSeries(JsonObject doc, String id, boolean ah, long now) throws IOException {
        if (!validId(id)) throw new IOException("Invalid item");
        if (ah && (!id.equals(string(doc, "item")) || !"hour".equals(string(doc, "res"))))
            throw new IOException("Different history requested");
        Map<Long, Sample> times = new TreeMap<>();
        var rows = ah ? array(doc, "rows") : array(object(doc, "bazaar"), "raw");
        if (rows.size() > 50_000) throw new IOException("Oversize history");
        for (JsonElement e : rows) {
            long time;
            double buy, sell;
            long volume = 0;
            if (ah) {
                if (!e.isJsonObject()) continue;
                JsonObject row = e.getAsJsonObject();
                time = number(row, "time");
                volume = number(row, "sales");
                if (volume <= 0) continue;
                buy = sell = price(row.get("p50"));
            } else {
                if (!e.isJsonArray() || e.getAsJsonArray().size() < 3) continue;
                var a = e.getAsJsonArray();
                time = (long) price(a.get(0));
                buy = price(a.get(1));
                sell = price(a.get(2));
            }
            if (time > (now + 60_000L) / 1000 || time < (now - 36 * DAY) / 1000 || buy == 0 && sell == 0) continue;
            times.put(time, new Sample(time * 1000, buy, sell, volume));
        }
        if (times.isEmpty()) throw new IOException("No reported prices");
        List<Sample> samples = List.copyOf(times.values());
        return new Series(id, ah, samples.getLast().time, samples);
    }

    static Window window(Series series, Metric metric, int days, long now) {
        return window(series, metric, days, now, null);
    }

    static Window window(Series series, Metric metric, int days, long now, Move anchor) {
        if (series == null || series.ah != (metric == Metric.AH) || days < 1 || days > 30) return null;
        long from = now - days * DAY;
        boolean current = metric != Metric.AH && anchor != null && anchor.quote.id.equals(series.id);
        boolean aligned = current && anchor.baseTime > 0 && Math.abs(anchor.baseTime - from) <= 300_000;
        if (aligned) from = anchor.baseTime;
        var points = new ArrayList<Point>();
        if (aligned) points.add(new Point(from, anchor.base, 0));
        int measured = 0;
        for (var s : series.samples) {
            if (s.time < from || s.time > now) continue;
            if (aligned && s.time == from || current && s.time == now) continue;
            double value = metric == Metric.SELL ? s.sell : s.buy;
            if (value <= 0) continue;
            points.add(new Point(s.time, value, s.sales));
            measured++;
        }
        if (measured < 2) return null;
        if (current) points.add(new Point(now, anchor.price, 0));
        Point low = null, high = null;
        for (var p : points) {
            double value = p.value;
            if (low == null || value < low.value) low = p;
            if (high == null || value > high.value) high = p;
        }
        return new Window(List.copyOf(points), low, high, from, now,
                metric == Metric.AH ? HOUR * 2 : HOUR / 2);
    }
}
