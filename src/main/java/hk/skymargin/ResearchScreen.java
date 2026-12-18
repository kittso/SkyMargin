package hk.skymargin;

import static hk.skymargin.MarketTabs.Tab.*;
import static hk.skymargin.Numbers.*;
import static hk.skymargin.Panel.*;
import static hk.skymargin.ResearchService.*;
import static hk.skymargin.Trends.Metric.*;
import static hk.skymargin.Trends.Period.*;
import static org.lwjgl.glfw.GLFW.*;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class ResearchScreen extends Screen {
    private final SkyMargin.Session session;
    private final MarketScreen parent;
    private final Settings prefs;
    private final List<Area> hits = new ArrayList<>();
    private final PriceChart plot = new PriceChart();
    private Screen returnTo;
    private MarketTabs.Tab tab;
    private Resales.Feed feed = Resales.Feed.DAY;
    private Resales.Sort sort = Resales.Sort.REPEATS;
    private boolean budget, regular = true;
    private Trends.Metric metric;
    private Trends.Period period, effective;
    private int days = 1;
    private boolean rising = true, active = true, candles, full;
    private String query = "", pin = "", pinName = "";
    private Resales.Pair selected;
    private List<Trends.Move> moves = List.of();
    private List<Resales.Row> flips = List.of();
    private Resales.Row currentFlip;
    private Trends.Move focus;
    private ResearchService.State state;
    private MarketService.Snapshot live;
    private long nextCheck;
    private int scroll, x, y, w, h, list, step, visible, searchWidth;
    private EditBox search;
    private long noticeEnd;
    private String notice;

    ResearchScreen(SkyMargin.Session session, MarketScreen parent, MarketTabs.Tab tab, Idea item) {
        super(Component.literal("SkyMargin"));
        this.session = session;
        this.parent = parent;
        this.tab = tab;
        prefs = session.prefs;
        metric = session.auction ? Trends.Metric.AH : BUY;
        period = ah() ? DAY_WEEK : DAY_AGO;
        if (item != null) {
            pin = item.id();
            pinName = item.name();
        }
    }

    static ResearchScreen forEvent(SkyMargin.Session session, MarketScreen parent, Screen source,
                                   EventBook.Asset item, int span) {
        var screen = new ResearchScreen(session, parent, TRENDS, null);
        screen.metric = item.ah() ? Trends.Metric.AH : BUY;
        screen.period = item.ah() ? DAY_WEEK : DAY_MEDIAN;
        screen.pin = item.id();
        screen.pinName = item.name(session.research.state());
        screen.days = span;
        screen.returnTo = source;
        return screen;
    }

    private void events(EventBook.Event event, boolean anchor) {
        // Only keep one round trip when navigating repeatedly between an event and its chart.
        returnTo = null;
        var item = anchor && !id().isEmpty() ? new EventBook.Asset(id(), ah()) : null;
        minecraft.gui.setScreen(new CalendarScreen(session, parent, this, event, item));
    }

    private boolean trend() { return tab == TRENDS; }
    private boolean ah() { return metric == Trends.Metric.AH; }
    private String t(String zh, String en) { return prefs.english ? en : zh; }
    private int bottom() { return y + h - 21; }
    private int content() { return y + 56; }
    private int topRow() { return content() + 17; }
    private int count() { return trend() ? moves.size() : flips.size(); }
    private String id() { return !pin.isEmpty() ? pin : focus == null ? "" : focus.quote().id(); }
    private boolean wide() { return w >= 548 && h >= 271; }
    private boolean compactBar() { return w < 490; }
    private void clamp() { scroll = Math.clamp(scroll, 0, Math.max(0, count() - visible)); }
    private int toolbarSize() {
        if (trend()) return compactBar() ? 44 + 66 + 44 + 44 + 16 : 54 + 54 + 80 + 68 + 70 + 20;
        return compactBar() ? 55 + 48 + 51 + 40 + 16 : 62 + 58 + 61 + 70 + 73 + 65 + 24;
    }
    private void redraw() { hits.clear(); rebuildWidgets(); }

    @Override protected void init() {
        w = Math.min(736, width - 10);
        h = Math.min(410, height - 10);
        x = (width - w) / 2;
        y = (height - h) / 2;
        list = wide() ? trend() ? Math.clamp(w * 43 / 100, 234, 319) : w - Math.clamp(w / 3, 218, 245) : w;
        step = h >= 288 ? 29 : 25;
        visible = Math.max(1, (bottom() - topRow()) / step);
        if (!wide() && (trend() && !pin.isEmpty() || !trend() && selected != null)) full = true;
        search = null;
        if (!full) {
            searchWidth = w - 14 - toolbarSize();
            String hint = t("搜尋物品或 ID", "Find item or ID");
            var box = new EditBox(font, x + 13, y + 37, searchWidth - 22, 11, Component.literal(hint));
            box.setBordered(false);
            box.setTextShadow(false);
            box.setTextColor(WHITE);
            box.setMaxLength(64);
            box.setValue(query);
            box.setHint(Component.literal(hint));
            box.setResponder(value -> {
                query = value;
                reset();
            });
            search = addRenderableWidget(box);
        }
        refresh(true);
    }

    @Override protected void setInitialFocus() {}
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { refresh(false); }

    boolean hasFlips() { return !trend() && !flips.isEmpty(); }
    boolean hasChart() {
        return trend() && effective == period && !id().isEmpty() && state.chart(id(), ah()) != null;
    }

    MarketService.Demand marketDemand(MarketService.Demand fallback) {
        if (trend()) return fallback == MarketService.Demand.BACKGROUND
                ? MarketService.Demand.TRACK_EVENTS : MarketService.Demand.EVENTS;
        if (feed == Resales.Feed.OPEN) return MarketService.Demand.AUCTIONS;
        return fallback == MarketService.Demand.BACKGROUND ? fallback : MarketService.Demand.SALES;
    }

    ResearchService.Request researchDemand() {
        if (!trend()) return feed == Resales.Feed.DAY ? SOLD : OFF;
        return new Request(false, metric, period.days, full || wide() ? id() : "");
    }

    private void reset() {
        scroll = 0;
        pin = pinName = "";
        selected = null;
        refresh(true);
    }

    private void refresh(boolean force) {
        long now = System.currentTimeMillis();
        var s = session.research.state();
        var m = session.market.snapshot();
        boolean changed = state == null || (trend()
                ? state.board(ah()) != s.board(ah()) || state.prices(period.days) != s.prices(period.days)
                : state.sales() != s.sales() || live.tape() != m.tape() || live.auctions() != m.auctions()
                  || live.derpyNow(now) != m.derpyNow(now));
        live = m;
        state = s;
        if (!force && !changed && now < nextCheck) return;
        nextCheck = now + (trend() || feed == Resales.Feed.DAY ? 20_000 : 3000);
        if (trend()) {
            var board = state.stale(ah(), now) ? null : state.board(ah());
            var ref = state.prices(period.days);
            effective = period;
            if (period.days > 0 && (ref == null || board == null ||
                    !utc(board.updated()).minusDays(period.days).equals(ref.day()))) effective = DAY_MEDIAN;
            moves = Trends.rank(board, ref, metric, effective, rising, active && query.isBlank(), query);
            focus = null;
            if (!pin.isEmpty() && board != null && board.quotes().containsKey(pin)) {
                focus = Trends.move(board.quotes().get(pin), metric, effective, board.updated(), ref);
            } else if (pin.isEmpty() && !moves.isEmpty()) focus = moves.getFirst();
        } else {
            List<Resales.Pair> pairs;
            if (feed == Resales.Feed.DAY) {
                pairs = state.sales() == null ? List.of() : state.sales().pairs();
            } else {
                var sample = Resales.live(m.tape(), m.auctions(), now, m.derpyNow(now));
                pairs = feed == Resales.Feed.OPEN ? sample.open() : sample.sold();
            }
            flips = Resales.rank(pairs, prefs, sort, budget, regular, query, now);
            currentFlip = selected == null ? null : flips.stream().filter(row -> row.pair().equals(selected)).findFirst().orElse(null);
            if (selected != null && currentFlip == null) {
                selected = null;
                if (full) {
                    full = false;
                    redraw();
                }
            }
            if (currentFlip == null && !flips.isEmpty()) currentFlip = flips.getFirst();
        }
        clamp();
    }

    private void jump(MarketTabs.Tab next) {
        if (next == WORKSHOP || next == PORTFOLIO) {
            DeskScreen.open(session, parent, next);
            return;
        }
        if (next == EVENTS) {
            events(null, false);
            return;
        }
        returnTo = null;
        if (next == BAZAAR || next == BIN) {
            parent.openList(next == BIN, "");
            return;
        }
        tab = next;
        full = false;
        query = pin = pinName = "";
        selected = null;
        scroll = 0;
        redraw();
    }

    private void openChart(String id, String name) {
        tab = TRENDS;
        metric = Trends.Metric.AH;
        period = DAY_WEEK;
        pin = id;
        pinName = name;
        query = "";
        full = !wide();
        scroll = 0;
        redraw();
    }

    private void setMetric(Trends.Metric next) {
        boolean wasAh = ah();
        metric = next;
        if (wasAh != ah()) {
            period = ah() ? DAY_WEEK : DAY_AGO;
            reset();
        } else refresh(true);
    }

    private void cyclePeriod() {
        period = switch (period) {
            case DAY_AGO -> WEEK_AGO;
            case WEEK_AGO -> DAY_MEDIAN;
            case DAY_MEDIAN -> DAY_AGO;
            case DAY_WEEK -> DAY_MONTH;
            case DAY_MONTH -> HOUR_DAY;
            case HOUR_DAY -> DAY_WEEK;
        };
        scroll = 0;
        refresh(true);
    }

    private void setFeed(Resales.Feed next) {
        feed = next;
        sort = feed == Resales.Feed.DAY ? Resales.Sort.REPEATS : Resales.Sort.LATEST;
        reset();
    }

    private void choose(int index, boolean enter) {
        if (index < 0 || index >= count()) return;
        if (trend()) {
            focus = moves.get(index);
            pin = focus.quote().id();
            pinName = focus.quote().name();
        } else {
            currentFlip = flips.get(index);
            selected = currentFlip.pair();
        }
        if (index < scroll) scroll = index;
        if (index >= scroll + visible) scroll = index - visible + 1;
        if (!full && enter) {
            full = true;
            redraw();
        }
    }

    private void back() {
        if (search != null && search.isFocused()) clearFocus();
        else if (returnTo != null && (!full || !wide())) minecraft.gui.setScreen(returnTo);
        else if (full) {
            full = false;
            if (!wide()) {
                pin = pinName = "";
                selected = null;
            }
            redraw();
        } else minecraft.gui.setScreen(parent);
    }

    private Resales.Pair pair() {
        return currentFlip == null ? null : currentFlip.pair();
    }

    private void copy(String name) {
        minecraft.keyboardHandler.setClipboard(name);
        notice = t("已複製  ", "Copied  ") + name;
        noticeEnd = System.currentTimeMillis() + 2200;
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0x9a040910);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        hits.clear();
        var p = new Panel(g, font, mx, my, hits);
        long now = System.currentTimeMillis();
        p.fill(x - 1, y - 1, w + 2, h + 2, LINE);
        p.fill(x, y, w, h, BG);
        MarketTabs.render(p, x, y, w, prefs.english, tab, this::jump, () -> {
            prefs.english = !prefs.english;
            session.save();
            redraw();
        }, () -> {
            minecraft.gui.setScreen(parent);
            parent.configure();
        }, this::onClose);
        toolbar(p);
        if (!full) drawList(p, now);
        if (full || wide()) {
            int left = full ? x : x + list, size = full ? w : w - list;
            p.fill(left, content(), size, bottom() - content(), RAIL);
            p.fill(left, content(), 1, bottom() - content(), LINE);
            if (trend()) drawChart(p, left, size, mx, now);
            else drawPair(p, left, size);
        }
        status(p, now);
        super.extractRenderState(g, mx, my, delta);
    }

    private String periodName(Trends.Period value) {
        return switch (value) {
            case DAY_AGO -> t("24h 前", "24h ago");
            case WEEK_AGO -> t("7 日前", "7d ago");
            case DAY_MEDIAN -> t("日中位", "Day med.");
            case HOUR_DAY -> "1h / 24h";
            case DAY_WEEK -> "24h / 7d";
            case DAY_MONTH -> "24h / 30d";
        };
    }
    private String priceLabel() {
        return switch (metric) {
            case BUY -> t("即買", "Buy");
            case SELL -> t("即賣", "Sell");
            case AH -> t("成交中位", "Sold med.");
        };
    }

    private String feedName(Resales.Feed f) {
        return switch (f) {
            case DAY -> t("日結", "Daily");
            case LIVE -> t("已轉售", "Sold");
            case OPEN -> t("再放盤", "Relisted");
        };
    }
    private String sortName() {
        return switch (sort) {
            case NET -> feed == Resales.Feed.OPEN ? t("潛力", "If sold") : t("淨賺", "Net");
            case REPEATS -> t("常見", "Popular");
            case QUICK -> t("最快", "Fast");
            case LATEST -> t("最新", "Latest");
        };
    }

    private void toolbar(Panel p) {
        int left = x + 7, top = y + 32;
        if (full) {
            p.button(t("< 返回列表", "< List"), left, top, 65, 19, false, this::back, "Esc");
            String info = trend() ? (ah() ? "AH  " : "BZ  ") + priceLabel() + "   ·   " + periodName(effective)
                    : feedName(feed) + "   ·   " + sortName();
            p.clipped(info, left + 75, top + 6, w - 93, MUTED);
            return;
        }
        p.fill(left, top, searchWidth, 19, INPUT);
        p.fill(left, top + 18, searchWidth, 1, search.isFocused() ? GREEN : LINE);
        if (!query.isEmpty()) p.button("x", left + searchWidth - 15, top + 2, 13, 15, false,
                () -> search.setValue(""), t("清除", "Clear"));
        left += searchWidth;
        boolean small = compactBar();
        if (trend()) {
            if (!small) {
                p.button(ah() ? "AH" : "Bazaar", left + 4, top, 54, 19, true,
                        () -> setMetric(ah() ? BUY : Trends.Metric.AH), t("切換 Bazaar 同拍賣場", "Switch Bazaar / Auction House"));
                left += 58;
                p.button(priceLabel(), left + 4, top, 54, 19, false, () -> {
                    if (!ah()) setMetric(metric == BUY ? SELL : BUY);
                }, ah() ? t("每小時成交中位價，包含唔同升級", "Hourly sale medians across upgrades")
                        : t("切換即買價同即賣價，未扣稅", "Switch instant buy / sell, before tax"));
                left += 58;
            } else {
                String label = ah() ? "AH" : "BZ " + priceLabel();
                p.button(label, left + 4, top, 44, 19, true,
                        () -> setMetric(metric == BUY ? SELL : metric == SELL ? Trends.Metric.AH : BUY),
                        t("即買 / 即賣 / 拍賣成交", "Buy / Sell / Auction House"));
                left += 48;
            }
            int bw = small ? 66 : 80;
            p.button((!small && !ah() ? t("比較 ", "vs ") : "") + periodName(period), left + 4, top, bw,
                    19, false, this::cyclePeriod, ah() ? t("比較兩段時間嘅成交中位價", "Compare median sale prices over two windows")
                            : t("切換 24h 前、7 日前、24h 中位價", "24h ago, 7d ago or 24h median"));
            left += bw + 4;
            bw = small ? 44 : 68;
            p.button(rising ? t("升幅榜", "Gainers") : t("跌幅榜", "Losers"), left + 4, top, bw, 19, true,
                    () -> { rising = !rising; reset(); }, t("切換升幅同跌幅排序", "Toggle highest gain / loss"));
            left += bw + 4;
            p.button(active && query.isBlank() ? t("活躍", "Active") : t("全部", "All"), left + 4, top,
                    small ? 44 : 70, 19, active && query.isBlank(), () -> {
                        if (!query.isEmpty()) search.setValue("");
                        else active = !active;
                        reset();
                    }, ah() ? t("活躍只計過去 24h 至少 20 宗成交", "Active requires 20 sales per day")
                            : t("雙邊每週至少 7k 件，差價最多 35%", "7k+ traded on each side per week, spread at most 35%"));
        } else {
            if (small) {
                p.button(feedName(feed), left + 4, top, 55, 19, true,
                        () -> setFeed(Resales.Feed.values()[(feed.ordinal() + 1) % 3]),
                        t("日結 / 最近成交 / 重新放盤", "Daily / recent sales / relists"));
                left += 59;
            } else {
                for (var type : Resales.Feed.values()) {
                    int size = switch (type) { case DAY -> 62; case LIVE -> 58; case OPEN -> 61; };
                    p.button(feedName(type), left + 4, top, size, 19, feed == type, () -> setFeed(type),
                            switch (type) {
                                case DAY -> t("最近一日已配對嘅完整 BIN 成交", "Last published UTC day of matched BIN sales");
                                case LIVE -> t("本次抽樣 30 分鐘內買完再賣出", "Both sales observed in the last 30 minutes");
                                case OPEN -> t("買入後再放盤，未確認賣出", "Listed again after purchase, sale unconfirmed");
                            });
                    left += size + 4;
                }
            }
            int bw = small ? 48 : 70;
            p.button((small ? "" : t("排序 ", "Sort ")) + sortName(), left + 4, top, bw, 19, true, () -> {
                sort = Resales.Sort.values()[(sort.ordinal() + 1) % Resales.Sort.values().length];
                reset();
            }, t("常見 / 淨賺 / 最快 / 最新", "Popular / Net / Fast / Latest"));
            left += bw + 4;
            bw = small ? 51 : 73;
            p.button(budget ? "≤ " + compact(prefs.budget) : t("不限本金", "Any cost"), left + 4, top, bw, 19,
                    budget, () -> { budget = !budget; reset(); }, t("按設定本金篩選", "Use your budget cap"));
            left += bw + 4;
            p.button(regular ? t("一般", "Filter") : t("全部", "All"), left + 4, top, small ? 40 : 65, 19,
                    regular, () -> { regular = !regular; reset(); }, t("一般只計買入至少 10k、轉售最多三倍價",
                            "Filter out buys below 10k and price jumps above 3x"));
        }
    }

    private void drawList(Panel p, long now) {
        int first = x + 28, r = x + list - 10, title = content() + 5;
        p.fill(x, content(), list, 17, TOP);
        int a = r - (trend() ? 58 : 55), b = a - 62;
        boolean extra = !trend() && list >= 375;
        String heading = trend() ? !query.isBlank() ? t("搜尋", "Search") : rising ? t("升幅", "Gainers") : t("跌幅", "Losers")
                : sort == Resales.Sort.REPEATS ? t("常見轉售", "Popular") : t("物品", "Item");
        p.clipped(heading + "  " + count(), first, title, (extra ? b : a) - first - 54, MUTED);
        if (trend()) {
            p.right(priceLabel(), a, title, MUTED);
            p.right(periodName(effective), r, title, effective == period ? GREEN : GOLD);
        } else {
            if (extra) p.right(t("次數", "Count"), b, title, sort == Resales.Sort.REPEATS ? GREEN : MUTED);
            p.right(feed == Resales.Feed.OPEN ? t("再放盤", "Relist") : t("持貨", "Held"), a, title,
                    sort == Resales.Sort.QUICK ? GREEN : MUTED);
            p.right(feed == Resales.Feed.OPEN ? t("若賣出", "If sold") : t("估計淨賺", "Est. net"), r, title,
                    sort == Resales.Sort.NET ? GREEN : MUTED);
        }
        if (count() == 0) {
            empty(p, now);
            return;
        }
        for (int i = 0; i < visible && scroll + i < count(); i++) {
            int index = scroll + i, top = topRow() + i * step;
            boolean chosen = trend() ? moves.get(index).quote().id().equals(id()) : flips.get(index).pair().equals(pair());
            boolean over = p.hover(x, top, list - 4, step);
            int ty = top + (step - 19) / 2, mid = top + (step - 8) / 2;
            p.fill(x, top, list, step, over ? HOVER : chosen ? ACTIVE : index % 2 == 0 ? BG : EVEN);
            if (chosen) p.fill(x, top, 2, step, GREEN);
            p.center(Integer.toString(index + 1), x + 14, mid, chosen ? GREEN : MUTED);
            if (trend()) {
                Trends.Move row = moves.get(index);
                int end = a - 48;
                p.clipped(row.quote().name(), first, ty, end - first, WHITE);
                String info = compact(row.base()) + " > " + compact(row.price());
                if (!row.liquid()) info += t("  薄盤", "  thin");
                p.clipped(info, first, ty + 11, end - first, row.liquid() ? MUTED : GOLD);
                p.right(compact(row.price()), a, mid, WHITE);
                p.right(PriceChart.signed(row.change()), r, mid, row.change() >= 0 ? GREEN : RED);
                if (over && p.hover(a - 45, top, 99, step)) {
                    String from = row.baseTime() > 0 ? PriceChart.stamp(row.baseTime()) : periodName(effective);
                    p.tip(from + "  " + coins(row.base()) + " > " + coins(row.price()));
                }
            } else {
                var row = flips.get(index);
                var pair = row.pair();
                int end = (extra ? b - 31 : a - 54);
                p.clipped(pair.name(), first, ty, end - first, WHITE);
                String info = compact(pair.paid()) + " > " + compact(pair.price());
                if (!extra && row.occurrences() > 1) info += "   x" + row.occurrences();
                p.clipped(info, first, ty + 11, end - first, MUTED);
                if (extra) p.right("x" + row.occurrences(), b, mid, BLUE);
                p.right(age(pair.duration()), a, mid, WHITE);
                p.right("+" + compact(pair.net(prefs)), r, mid, pair.open() ? GOLD : GREEN);
                if (over && p.hover(a - 44, top, 97, step))
                    p.tip(PriceChart.stamp(pair.bought()) + " > " + PriceChart.stamp(pair.time()));
            }
            p.hit(x, top, list - 4, step, () -> choose(index, !wide()));
        }
        if (count() > visible) {
            int track = bottom() - topRow() - 4;
            int length = Math.clamp(track * visible / count(), 10, track);
            p.fill(x + list - 4, topRow() + 2, 2, track, TOP);
            p.fill(x + list - 4, topRow() + 2 + (track - length) * scroll / (count() - visible),
                    2, length, MUTED);
        }
    }

    private void empty(Panel p, long now) {
        String title, sub;
        int center = x + list / 2;
        int mid = (topRow() + bottom()) / 2 - 10;
        String job = trend() ? ah() ? ResearchService.AH : BZ : SALES;
        boolean archive = !trend() && feed == Resales.Feed.DAY;
        if ((trend() && state.stale(ah(), now)) || archive && state.sales() == null) {
            var failure = state.failures().get(job);
            if (failure != null) {
                title = t("暫時未能取得資料", "Market unavailable");
                sub = t("自動重試  ", "Retry in  ") + age(failure.retry() - now);
            } else {
                title = archive ? t("核對每日轉售紀錄", "Matching daily sales") : t("讀取升跌榜", "Loading movers");
                sub = archive ? t("首次約 17 MB，之後用快取", "About 17 MB on first load") : "SkyAH";
                int length = Math.min(136, list - 36);
                p.fill(center - length / 2, mid + 31, length, 2, LINE);
                p.fill(center - length / 2 + (int) (now / 13 % (length - 24)), mid + 31, 24, 2, GREEN);
            }
        } else if (!trend() && feed != Resales.Feed.DAY && query.isBlank()) {
            boolean listing = feed == Resales.Feed.OPEN;
            title = listing ? t("暫未配對到再放盤", "No matched relists yet") : t("暫未配對到轉售", "No matched resales yet");
            if (listing && live.pages() > 0) sub = t("掃描緊拍賣  ", "Scanning BIN  ") + live.scanned() + "/" + live.pages();
            else sub = t("保留 30 分鐘抽樣，或去睇日結", "30 min sample · try Daily for more");
        } else {
            title = t("未有符合條件嘅項目", "No matching items");
            sub = t("清除搜尋或更改篩選", "Clear the search or adjust filters");
        }
        p.center(p.fit(title, list - 12), center, mid, WHITE);
        p.center(p.fit(sub, list - 12), center, mid + 15, MUTED);
    }

    private void drawPair(Panel p, int left, int width) {
        var item = pair();
        int inset = Math.max(10, (width - 363) / 2), l = left + inset, r = left + width - inset;
        int top = content() + 9, room = bottom() - content();
        if (item == null) {
            p.text("Auction House  ·  BIN", l, top, GREEN);
            String[] notes = {
                t("核對同一件貨嘅獨立編號", "Same unique item, same build."),
                t("前一位買家要係下一位賣家", "Buyer becomes the next seller."),
                t("只顯示估計扣費後有賺嘅樣本", "Positive estimates after fees only."),
                t("抽樣會漏單，日結只計同日轉售", "Daily matches stay within one UTC day.")
            };
            for (int i = 0; i < notes.length; i++) p.clipped(notes[i], l, top + 24 + i * 16, r - l, MUTED);
            return;
        }
        boolean open = item.open();
        int accent = open ? GOLD : GREEN;
        boolean tiny = room < 202;
        int end = bottom() - 23, cursor = top + (tiny ? 16 : 28);
        int gap = Math.clamp((end - cursor - 23) / (tiny ? 8 : 10), 10, 21);
        p.clipped("§l" + item.name(), l, top, r - l, WHITE);
        if (!tiny) {
            p.text(open ? t("再放盤，未成交", "Relisted · unsold") : t("已轉售  ·  BIN", "Resold  ·  BIN"), l, top + 13, accent);
            p.right("x" + item.count(), r, top + 13, MUTED);
        }
        detail(p, l, r, cursor, t("買入價", "Paid"), coins(item.paid()), BLUE);
        detail(p, l, r, cursor += gap, open ? t("叫價", "Asking") : t("賣出價", "Sold for"), coins(item.price()), BLUE);
        detail(p, l, r, cursor += gap, t("估計費用及稅", "Est. fees & tax"), "-" + coins(item.listing(prefs) + item.tax(prefs)), MUTED);
        if (p.hover(l, cursor - 2, r - l, gap)) p.tip(t("上架及時間費 ", "Listing + time ") + coins(item.listing(prefs))
                + t("  ·  領款稅 ", "  ·  Claim tax ") + coins(item.tax(prefs)));
        detail(p, l, r, cursor += gap, open ? t("若賣出可賺", "If sold") : t("估計淨賺", "Est. net"), "+" + coins(item.net(prefs)), accent);
        detail(p, l, r, cursor += gap, t("估計回報", "Est. ROI"), PriceChart.signed(item.roi(prefs)), accent);
        detail(p, l, r, cursor += gap, open ? t("到再放盤", "To relist") : t("持貨時間", "Time held"), age(item.duration()), WHITE);
        if (!tiny) {
            detail(p, l, r, cursor += gap, t("買入時間", "Bought at"), PriceChart.stamp(item.bought()), MUTED);
            detail(p, l, r, cursor += gap, open ? t("再放盤時間", "Relisted at") : t("賣出時間", "Sold at"),
                    PriceChart.stamp(item.time()), MUTED);
        }
        detail(p, l, r, cursor += gap, open ? t("同名潛利 / 放盤", "Positive / listed") : t("同名有賺 / 樣本", "Positive / total"),
                currentFlip.occurrences() + " / " + currentFlip.samples(), BLUE);
        long typical = currentFlip.medianNet();
        detail(p, l, r, cursor += gap, open ? t("潛在盈虧中位", "If sold · median") : t("盈虧中位", "Median P/L"),
                (typical > 0 ? "+" : "") + coins(typical), typical > 0 ? BLUE : RED);
        if (p.hover(l, cursor - gap, r - l, 2 * gap)) p.tip(t("同 ID 同名，計埋蝕錢樣本。升級可以不同。",
                "Same ID and name, losses included. Upgrades can vary."));
        if (!tiny) detail(p, l, r, cursor + gap, open ? t("再放盤時間中位", "Median to list") : t("持貨時間中位", "Median hold"),
                age(currentFlip.medianTime()), BLUE);
        String warning = open ? t("未確認售出，淨賺只係假設", "Unsold · profit is hypothetical")
                : item.price() > 3 * item.paid() ? t("異常價差，留意非一般交易", "Outlier · check transfer prices")
                : feed == Resales.Feed.DAY && state.sales() != null && !state.sales().taxKnown()
                ? t("當日稅率未明，按設定估算", "Tax unknown · using settings")
                : t("過去成交，未計其他額外成本", "Past sale · excludes other costs");
        p.clipped(warning, l, end - 13, r - l, GOLD);
        int third = (r - l - 8) / 3;
        p.button(t("走勢", "Chart"), l, end, third, 17, true, () -> openChart(item.id(), item.name()), item.id());
        p.button(t("睇 BIN", "Find BIN"), l + third + 4, end, third, 17, false,
                () -> parent.openList(true, item.id()), t("搜尋符合條件嘅 BIN 機會", "Search qualifying BIN opportunities"));
        p.button(t("複製名", "Copy"), l + 2 * (third + 4), end, third, 17, false, () -> copy(item.name()), item.name());
    }

    private void detail(Panel p, int l, int r, int top, String label, String value, int color) {
        p.clipped(label, l, top, r - l - p.width(value) - 4, MUTED);
        p.right(value, r, top, color);
    }

    private void drawChart(Panel p, int left, int width, int mx, long now) {
        int l = left + 10, r = left + width - 10, size = r - l;
        int top = content() + 8, height = bottom() - content();
        boolean small = height < 207;
        String id = id();
        if (id.isEmpty()) {
            p.clipped(t("揀物品睇走勢", "Pick an item to chart"), l, top, size, GREEN);
            p.clipped(t("搜尋可以睇埋榜外物品", "Search also covers items outside the rankings."), l, top + 19, size, MUTED);
            return;
        }
        String name = focus == null ? pinName : focus.quote().name();
        String headline = focus == null ? "" : coins(focus.price());
        p.clipped("§l" + name, l, top, size - p.width(headline) - 9, WHITE);
        p.right(headline, r, top, WHITE);
        if (!small && focus != null) {
            String reference = focus.baseTime() > 0 ? PriceChart.stamp(focus.baseTime()) : periodName(effective);
            String compare = (ah() ? t("中位 ", "Med. ") : "") + reference + "   " + coins(focus.base()) + "    >    " + coins(focus.price());
            p.clipped(compare, l, top + 14, size - 65, MUTED);
            p.right(PriceChart.signed(focus.change()), r, top + 14, focus.change() >= 0 ? GREEN : RED);
        } else if (!small) p.clipped(id, l, top + 14, size, MUTED);
        int control = top + (small ? 13 : 29);
        int span = Math.min(47, (size - 124) / 3 - 4);
        int n = 0;
        for (int duration : new int[]{1, 7, 30}) {
            p.button(duration == 1 ? "24h" : duration + "d", l + n++ * (span + 3), control, span, 17,
                    days == duration, () -> days = duration, t("圖表範圍", "Chart range"));
        }
        p.button(t("活動", "Events"), r - 118, control, 54, 17, false, () -> events(null, true),
                t("金色代表相關活動，紫色代表更新日。按圖頂色條睇詳情", "Gold for related events, purple for patch dates. Click a strip for details."));
        p.button(candles ? t("K 線", "Candles") : t("折線", "Line"), r - 60, control, 60, 17, candles,
                () -> candles = !candles, t("切換折線同抽樣 K 線", "Toggle line / sampled OHLC"));
        int plotY = control + 22;
        int buttonY = bottom() - 22;
        boolean infoRow = height >= 226;
        int chartH = buttonY - plotY - (infoRow ? 22 : 6);
        Trends.Series series = state.chart(id, ah());
        long asOf = !ah() && focus != null && state.bazaar() != null ? state.bazaar().updated() : now;
        var window = plot.prepare(series, metric, days, asOf, size, focus);
        var failure = state.failures().get(chartKey(id, ah()));
        if (window == null) {
            int center = (l + r) / 2;
            String message = series != null ? t("呢段時間樣本不足", "Too few samples in this range")
                    : failure != null ? t("未能讀取呢款物品嘅走勢", "History unavailable for this item")
                    : t("正在讀取價格走勢", "Loading price history");
            p.fill(l, plotY, size, chartH, INPUT);
            p.center(p.fit(message, size - 12), center, plotY + chartH / 2 - 8, WHITE);
            p.center(p.fit(series != null ? t("試下揀更長時間", "Try a longer range")
                    : failure != null ? t("自動重試  ", "Retry in  ") + age(failure.retry() - now)
                    : ah() ? "SkyAH" : "Skytrack", size - 12), center, plotY + chartH / 2 + 6, MUTED);
        } else {
            plot.markers(session.schedule(now), new EventBook.Asset(id, ah()), e -> events(e, true));
            plot.paint(p, l, plotY, size, chartH, mx, candles, prefs.english);
            if (infoRow) {
                boolean stale = now - window.last().time() > (ah() ? 3 * Trends.HOUR : Trends.HOUR / 2);
                String caption = (ah() ? t("每小時成交中位", "Hourly sales med.") : priceLabel())
                        + "   ·   " + window.points().size() + t(" 點", " pts") + "   ·   " + PriceChart.stamp(window.last().time());
                String volume = focus == null ? "" : compact(focus.quote().volume()) + (ah() ? t(" 宗/日", " /day") : t(" 件/週", " /wk"));
                p.clipped(caption, l, buttonY - 15, size - p.width(volume) - 6, stale ? GOLD : MUTED);
                p.right(volume, r, buttonY - 15, BLUE);
                if (p.hover(l, buttonY - 18, size, 14)) p.tip(ah()
                        ? t("成交包括唔同升級，右方係過去 24h 成交宗數", "Includes upgrades. Volume is the last 24h sale count.")
                        : t("右方係七日即買、即賣量中較低嗰邊", "Volume is the smaller of the two weekly trade totals."));
            }
        }
        int part = (size - 8) / 3;
        p.button(ah() ? t("睇 BIN", "Find BIN") : t("睇差價", "Find spread"),
                l, buttonY, part, 17, true, () -> parent.openList(ah(), id), t("搜尋主頁符合條件嘅機會", "Search qualifying opportunities"));
        p.button(t("複製名", "Copy name"), l + part + 4, buttonY, part, 17, false, () -> copy(name), id);
        p.button(full ? t("返回", "Back") : t("放大", "Expand"), l + 2 * (part + 4), buttonY, part, 17, false, () -> {
            if (full) back();
            else {
                pin = id;
                pinName = name;
                full = true;
                redraw();
            }
        }, null);
    }

    private void status(Panel p, long now) {
        int top = bottom(), left = x + 8, right = x + w - 7;
        p.fill(x, top, w, 21, RAIL);
        p.fill(x, top, w, 1, LINE);
        boolean archive = !trend() && feed == Resales.Feed.DAY;
        if (trend() && !ah() && w > 490) right = source(p, right, top, "Skytrack", "https://skytrack.twango.dev/");
        if (trend() || archive) right = source(p, right, top, "Data by SkyAH", "https://skyah.net/");
        else right = source(p, right, top, "Hypixel", "https://api.hypixel.net/");
        String status;
        int color = MUTED;
        if (now < noticeEnd) {
            status = notice;
            color = GREEN;
        } else if (trend()) {
            if (state.stale(ah(), now)) {
                status = state.failures().containsKey(ah() ? ResearchService.AH : BZ)
                        ? t("報價過期或未能連線，會重試", "Quotes unavailable · retrying")
                        : t("讀取市價中", "Loading market");
                color = GOLD;
            } else if (period != effective) {
                boolean failed = state.failures().containsKey(dayKey(period.days));
                status = (failed ? t("歷史檔未有資料", "Reference unavailable") : t("載入歷史檔中", "Loading history"))
                        + t("  ·  暫比 24h 中位價", "  ·  vs 24h median for now");
                color = GOLD;
            } else {
                String about = ah() ? t("比較成交中位價，含不同升級", "Sale medians incl. upgrades")
                        : priceLabel() + t("價  ·  比較 ", "  ·  vs ") + periodName(period);
                status = PriceChart.clock(state.board(ah()).updated()) + "  ·  " + about;
                if (w > 577) status += t("   ·   圖表用本地時間", "   ·   Chart in local time");
            }
        } else if (archive) {
            var sales = state.sales();
            status = sales == null ? t("核對上一個完整交易日", "Checking latest day") :
                    sales.day() + " UTC   ·   " + (sort == Resales.Sort.REPEATS
                    ? t("每款顯示最近一宗", "Latest match per item") : t("同日買入及賣出", "Same-day resales"));
            if (w > 580) status += t("   ·   時間按本地顯示", "   ·   Times shown locally");
        } else {
            var lane = live.lanes().get(Hypixel.Feed.ENDED);
            boolean open = feed == Resales.Feed.OPEN;
            if (lane.failures() > 0 || live.blockedUntil() > now || open && live.lanes().get(Hypixel.Feed.AUCTIONS).failures() > 0) {
                status = t("Hypixel 暫未更新，會自動重試", "Hypixel unavailable · retrying");
                color = GOLD;
            } else {
                status = t("30 分鐘抽樣  ·  ", "30 min sample  ·  ") + live.tape().batches().size() + t(" 批", " batches");
                if (open) {
                    color = GOLD;
                    status += t("  ·  未成交", "  ·  unsold");
                    if (live.pages() > 0) status += "  " + live.scanned() + "/" + live.pages();
                }
            }
        }
        p.clipped(status, left, top + 7, right - left - 4, color);
    }

    private int source(Panel p, int right, int top, String label, String url) {
        int size = p.width(label) + 10;
        boolean hover = p.hover(right - size, top + 2, size, 17);
        p.right(label, right - 5, top + 7, hover ? GREEN : BLUE);
        if (hover) p.tip(url);
        p.hit(right - size, top + 2, size, 17, () -> ConfirmLinkScreen.confirmLinkNow(this, url));
        return right - size - 2;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        for (int i = hits.size() - 1; i >= 0; i--) {
            var area = hits.get(i);
            if (area.contains(event.x(), event.y())) {
                clearFocus();
                area.action().run();
                return true;
            }
        }
        if (super.mouseClicked(event, doubleClick)) return true;
        if (search != null && event.x() >= x + 7 && event.x() < x + 7 + searchWidth
                && event.y() >= y + 32 && event.y() < y + 51) {
            setFocused(search);
            return true;
        }
        clearFocus();
        return false;
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (vertical == 0) return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
        if (trend() && (full || mouseX >= x + list)) {
            days = vertical > 0 ? days == 30 ? 7 : 1 : days == 1 ? 7 : 30;
        } else if (!full) {
            scroll -= (int) Math.copySign(Math.max(1, Math.ceil(Math.abs(vertical))), vertical);
            clamp();
        }
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        int code = event.key();
        if (code == GLFW_KEY_ESCAPE) {
            back();
            return true;
        }
        if (code == GLFW_KEY_ENTER || code == GLFW_KEY_KP_ENTER) {
            clearFocus();
            if (full) back();
            else if (count() > 0) choose(Math.max(0, currentIndex()), true);
            return true;
        }
        if (search != null && search.isFocused()) return super.keyPressed(event);
        if (session.key.matches(event)) {
            onClose();
            return true;
        }
        if (code == GLFW_KEY_F && event.hasControlDownWithQuirk() && search != null) {
            setFocused(search);
            return true;
        }
        if ((code == GLFW_KEY_DOWN || code == GLFW_KEY_UP) && count() > 0) {
            choose(Math.clamp(currentIndex() + (code == GLFW_KEY_DOWN ? 1 : -1), 0, count() - 1), false);
            return true;
        }
        if (code == GLFW_KEY_LEFT || code == GLFW_KEY_RIGHT) {
            jump(code == GLFW_KEY_LEFT ? trend() ? FLIPS : BIN : trend() ? EVENTS : TRENDS);
            return true;
        }
        return super.keyPressed(event);
    }

    private int currentIndex() {
        if (trend()) return moves.indexOf(focus);
        for (int i = 0; i < flips.size(); i++) if (flips.get(i).pair().equals(pair())) return i;
        return -1;
    }
}
