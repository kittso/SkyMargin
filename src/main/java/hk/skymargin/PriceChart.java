package hk.skymargin;

import static hk.skymargin.Numbers.*;
import static hk.skymargin.Panel.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Stock-style chart of observed prices. No synthetic ticks, trades or volume. */
final class PriceChart {
    private static final DateTimeFormatter STAMP = format("MM/dd HH:mm");
    private static final DateTimeFormatter DATE = format("MM/dd");
    private static final DateTimeFormatter TIME = format("HH:mm");
    private static final int GRID = 0xff253647;
    private static final int UP_SHADE = 0xff0e2828, DOWN_SHADE = 0xff2b1c24;

    private static DateTimeFormatter format(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withZone(ZoneId.systemDefault());
    }
    static String stamp(long time) { return STAMP.format(Instant.ofEpochMilli(time)); }
    static String clock(long time) { return TIME.format(Instant.ofEpochMilli(time)); }
    static String signed(double value) { return (value > 0 ? "+" : "") + percent(value); }

    private Trends.Series data;
    private Trends.Metric metric;
    private Trends.Move anchor;
    private int days;
    private long sampleTime;
    private Trends.Window window;
    private List<Trends.Candle> line = List.of(), bars = List.of();
    private int pixels;
    private double min, max;
    private EventBook.Schedule schedule;
    private EventBook.Asset asset;
    private Trends.Window marked;
    private List<EventBook.Event> events = List.of();
    private java.util.function.Consumer<EventBook.Event> open;

    void markers(EventBook.Schedule current, EventBook.Asset item, java.util.function.Consumer<EventBook.Event> action) {
        open = action;
        if (marked == window && current == schedule && item.equals(asset)) return;
        marked = window;
        asset = item;
        schedule = current;
        events = current.markers(item, window.from(), window.to());
    }

    private void paintMarkers(Panel p, int left, int top, int height, boolean en) {
        int right = left + pixels;
        for (var e : events) {
            boolean patch = e.kind() == EventBook.Kind.NEWS;
            int tint = patch ? 0xffc497ff : GOLD;
            int a = Math.clamp(left + column(e.start()), left, right - 1);
            int b = Math.clamp(left + column(e.end()), a + 1, right);
            int lo = Math.max(left, Math.min(a, right - 4));
            int size = Math.max(4, b - lo);
            // Keep a dedicated upper strip for date-only updates, even during long mayor effects.
            int strip = top - (patch ? 10 : 5);
            boolean over = p.hover(lo, strip, size, 5);
            p.fill(lo, strip, size, 4, over ? WHITE : tint);
            if (e.start() >= window.from() && events.size() <= 40) {
                for (int i = 1; i < height; i += over ? 3 : 6)
                    p.fill(a, top + i, 1, 2, over ? tint : patch ? 0xff644974 : 0xff735933);
            }
            if (over) {
                var date = DATE.format(Instant.ofEpochMilli(e.start()));
                String range = patch ? date + (en ? " (date only)" : " (只有日期)") :
                        stamp(e.start()) + (e.kind().point() ? "" : " - " + stamp(e.end()));
                p.tip(e.name(en) + "  ·  " + range + (en ? "  ·  Click for details" : "  ·  按此睇詳情"));
            }
            p.hit(lo, strip, size, 5, () -> open.accept(e));
        }
    }

    Trends.Window prepare(Trends.Series input, Trends.Metric mode, int span, long now, int width, Trends.Move quote) {
        int plotWidth = Math.max(24, width - 51);
        if (data == input && metric == mode && days == span && pixels == plotWidth && java.util.Objects.equals(anchor, quote) &&
                Math.abs(now - sampleTime) < 60_000) return window;
        data = input;
        anchor = quote;
        metric = mode;
        days = span;
        pixels = plotWidth;
        sampleTime = now;
        window = Trends.window(data, metric, days, sampleTime, anchor);
        if (window != null) {
            double low = window.low().value(), high = window.high().value();
            double pad = Math.max((high - low) * 0.075, high * 0.0003);
            min = Math.max(0, low - pad);
            max = high + pad;
            line = Trends.candles(window, pixels);
            int count = Math.min(Math.max(8, pixels / 8), Math.max(6, window.points().size() / 3));
            bars = Trends.candles(window, count);
        }
        return window;
    }

    private int column(long time) {
        return (int) Math.round((time - window.from()) * (pixels - 1.0) / (window.to() - window.from()));
    }

    private int y(double price, int top, int height) {
        return top + (int) Math.round((max - price) / (max - min) * (height - 1));
    }

    void paint(Panel p, int left, int top, int width, int height, int mx, boolean candles, boolean en) {
        int track = events.isEmpty() || height < 74 ? 0 : 10;
        int chartTop = top + 15 + track, h = height - 30 - track;
        int right = left + pixels, base = chartTop + h;
        int color = window.change() >= 0 ? GREEN : RED;
        boolean hover = p.hover(left, chartTop, pixels, h);
        p.fill(left, chartTop, pixels, h, INPUT);
        if (!candles) paintLines(p, left, chartTop, h, color, true);
        int steps = h >= 130 ? 4 : 2;
        for (int i = 0; i <= steps; i++) {
            int y = chartTop + (h - 1) * i / steps;
            double value = max - (max - min) * i / steps;
            p.fill(left, y, pixels, 1, GRID);
            p.right(axis(value), left + width, y - 4, MUTED);
        }
        for (int i = 0; i <= 4; i++) {
            long time = window.from() + i * (window.to() - window.from()) / 4;
            int x = left + column(time);
            p.fill(x, chartTop, 1, h, GRID);
            String label = (days == 1 ? TIME : DATE).format(Instant.ofEpochMilli(time));
            int textX = Math.clamp(x - p.width(label) / 2, left, right - p.width(label));
            p.text(label, textX, base + 5, MUTED);
        }
        int baseline = y(window.first().value(), chartTop, h);
        for (int dx = 0; dx < pixels; dx += 6) p.fill(left + dx, baseline, 3, 1, 0xff59677b);

        if (track > 0) paintMarkers(p, left, chartTop, h - 1, en);
        if (candles) paintCandles(p, left, chartTop, h);
        else paintLines(p, left, chartTop, h, color, false);
        String change = signed(window.change());
        long time = window.from() + Math.round((mx - left) * (window.to() - window.from()) / (double) (pixels - 1));
        if (hover) {
            if (candles) {
                Trends.Candle bar = nearest(time);
                int x = left + column((bar.start() + bar.end()) / 2);
                crosshair(p, left, chartTop, h, x, bar.close(), bar.close() >= bar.open() ? GREEN : RED);
                String values = "O " + compact(bar.open()) + "   H " + compact(bar.high()) +
                        "   L " + compact(bar.low()) + "   C " + compact(bar.close());
                p.clipped(stamp(bar.start()) + "   " + values, left, top, width, WHITE);
                p.tip(stamp(bar.start()) + " - " + stamp(bar.end()) + "  ·  " + bar.count() +
                        (en ? " samples" : " 個樣本"));
            } else {
                Trends.Point near = window.nearest(time);
                int x = left + column(near.time());
                crosshair(p, left, chartTop, h, x, near.value(), color);
                String info = stamp(near.time()) + "   " + coins(near.value());
                if (near.sales() > 0) info += "   " + near.sales() + (en ? " sales" : " 宗成交");
                double pct = (near.value() / window.first().value() - 1) * 100;
                p.clipped(info, left, top, width - 67, WHITE);
                p.right(signed(pct), left + width, top, pct >= 0 ? GREEN : RED);
            }
        } else {
            String info = (en ? "Low " : "低 ") + compact(window.low().value()) +
                    (en ? "    High " : "    高 ") + compact(window.high().value());
            String delta = (en ? "Chart " : "圖內 ") + (days == 1 ? "24h" : days + "d") + "  " + change;
            p.clipped(info, left, top, width - p.width(delta) - 6, WHITE);
            p.right(delta, left + width, top, color);
        }
    }

    private void crosshair(Panel p, int left, int top, int h, int x, double value, int color) {
        int y = y(value, top, h);
        for (int i = 0; i < h; i += 4) p.fill(x, top + i, 1, 2, MUTED);
        for (int i = 0; i < pixels; i += 4) p.fill(left + i, y, 2, 1, MUTED);
        p.fill(x - 2, y - 2, 5, 5, color);
        p.fill(x - 1, y - 1, 3, 3, WHITE);
    }

    private String axis(double value) {
        if (max - min < max / 60 && max < 1_000_000) return coins(value);
        return compact(value);
    }

    private Trends.Candle nearest(long time) {
        Trends.Candle best = bars.getFirst();
        for (var bar : bars) {
            if (Math.abs((bar.start() + bar.end()) / 2 - time) <
                    Math.abs((best.start() + best.end()) / 2 - time)) best = bar;
        }
        return best;
    }

    private void paintCandles(Panel p, int left, int top, int h) {
        int half = Math.clamp(pixels / Math.max(1, bars.size()) / 3, 1, 4);
        for (var bar : bars) {
            int x = left + column((bar.start() + bar.end()) / 2);
            int color = bar.close() >= bar.open() ? GREEN : RED;
            int high = y(bar.high(), top, h), low = y(bar.low(), top, h);
            int open = y(bar.open(), top, h), close = y(bar.close(), top, h);
            p.fill(x, high, 1, low - high + 1, color);
            p.fill(x - half, Math.min(open, close), half * 2 + 1, Math.max(1, Math.abs(open - close) + 1), color);
        }
    }

    private void paintLines(Panel p, int left, int top, int h, int color, boolean fill) {
        int priorX = 0, priorY = 0;
        long prior = 0;
        int shade = color == GREEN ? UP_SHADE : DOWN_SHADE;
        for (var bar : line) {
            int x = left + column(bar.end()), end = y(bar.close(), top, h);
            int high = y(bar.high(), top, h), low = y(bar.low(), top, h);
            if (prior > 0 && bar.start() - prior <= window.gap() && x > priorX) {
                int start = y(bar.open(), top, h), last = priorY;
                for (int j = priorX + 1; j <= x; j++) {
                    int py = priorY + (start - priorY) * (j - priorX) / (x - priorX);
                    if (fill) p.fill(j, py, 1, top + h - py, shade);
                    else p.fill(j, Math.min(last, py), 1, Math.abs(py - last) + 1, color);
                    last = py;
                }
            }
            if (fill) p.fill(x, high, 1, top + h - high, shade);
            else p.fill(x, high, 1, low - high + 1, color);
            priorX = x;
            priorY = end;
            prior = bar.end();
        }
        if (!fill) {
            p.fill(priorX - 2, priorY - 2, 5, 5, color);
            p.fill(priorX - 1, priorY - 1, 3, 3, WHITE);
        }
    }
}
