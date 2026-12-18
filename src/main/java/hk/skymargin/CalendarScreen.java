package hk.skymargin;

import static hk.skymargin.EventBook.*;
import static hk.skymargin.EventStudy.Plan.*;
import static hk.skymargin.MarketTabs.Tab.*;
import static hk.skymargin.Numbers.*;
import static hk.skymargin.Panel.*;
import static hk.skymargin.PriceChart.*;
import static org.lwjgl.glfw.GLFW.*;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Native event browser. The schedule, quotes and price windows are all immutable snapshots. */
final class CalendarScreen extends Screen {
    private enum Group {
        UPCOMING("未來 7 日", "Next 7d"), HOURLY("每小時", "Hourly"),
        PAST("回顧", "Past"), NEWS("公告", "News");
        final String zh, en;
        Group(String zh, String en) { this.zh = zh; this.en = en; }
    }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT)
            .withZone(ZoneId.systemDefault());
    private static final List<Asset> BENCHMARKS = List.of(new Asset("BOOSTER_COOKIE", false),
            new Asset("ENCHANTED_DIAMOND", false), new Asset("STOCK_OF_STONKS", false),
            new Asset("GREAT_WHITE_SHARK_TOOTH", false), new Asset("PURPLE_CANDY", false),
            new Asset("GREEN_GIFT", false), new Asset("HYPERION", true));
    private final SkyMargin.Session session;
    private final Settings prefs;
    private final MarketScreen root;
    private final Screen back;
    private final Asset anchor;
    private final List<Area> hits = new ArrayList<>();
    private final EnumMap<EventStudy.Plan, EventStudy.Stats> studies = new EnumMap<>(EventStudy.Plan.class);
    private Group group = Group.UPCOMING;
    private Schedule schedule;
    private List<Event> rows = List.of();
    private Event current;
    private boolean picked, expanded, orders;
    private boolean comparing;
    private int page;
    private List<EventStudy.Row> peers = List.of();
    private ResearchService.State comparisonState;
    private List<Asset> items = List.of();
    private Asset item;
    private EventStudy.Plan plan = OPEN;
    private Trends.Series series;
    private EventStudy.Reaction reaction;
    private String query = "";
    private EditBox search;
    private int scroll, x, y, w, h, list, step, visible, fieldWidth;
    private int lastTax = -1;
    private long nextStudy;
    private boolean dirty = true;

    CalendarScreen(SkyMargin.Session session, MarketScreen root, Screen back, Event focus, Asset anchor) {
        super(Component.literal("SkyMargin"));
        this.session = session;
        this.prefs = session.prefs;
        this.root = root;
        this.back = back;
        this.anchor = anchor;
        if (focus != null) {
            current = focus;
            group = section(focus, System.currentTimeMillis());
            picked = true;
        }
    }

    private String t(String zh, String en) { return prefs.english ? en : zh; }
    private boolean wide() { return w >= 548 && h >= 301; }
    private boolean detail() { return expanded || wide(); }
    private int bottom() { return y + h - 21; }
    private int content() { return y + (expanded ? 27 : 56); }
    private int first() { return content() + 17; }
    private void clamp() { scroll = Math.clamp(scroll, 0, Math.max(0, rows.size() - visible)); }
    private void redraw() { hits.clear(); rebuildWidgets(); }
    private static String date(long time) { return DATE.format(Instant.ofEpochMilli(time)); }

    @Override protected void init() {
        w = Math.min(736, width - 10);
        h = Math.min(410, height - 10);
        x = (width - w) / 2;
        y = (height - h) / 2;
        if (wide()) expanded = false;
        else if (current != null && schedule == null) expanded = true;
        list = wide() ? Math.clamp(w * 41 / 100, 214, 302) : w;
        step = h >= 288 ? 29 : 25;
        visible = Math.max(1, (bottom() - first()) / step);
        search = null;
        if (!expanded) {
            fieldWidth = w < 484 ? w - 220 : Math.min(224, w - 300);
            String hint = t("搜尋活動、物品或 ID", "Find event, item or ID");
            var box = new EditBox(font, x + 13, y + 37, fieldWidth - 18, 11, Component.literal(hint));
            box.setBordered(false);
            box.setTextShadow(false);
            box.setTextColor(WHITE);
            box.setMaxLength(64);
            box.setValue(query);
            box.setHint(Component.literal(hint));
            box.setResponder(value -> {
                query = value;
                picked = false;
                current = null; // Re-evaluate the matching asset even when the event itself is unchanged.
                scroll = 0;
                refresh(true);
            });
            search = addRenderableWidget(box);
        }
        refresh(true);
    }

    @Override protected void setInitialFocus() {}
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { refresh(false); }

    ResearchService.Request researchDemand() {
        if (!detail() || item == null) return ResearchService.OFF;
        if (comparing) {
            // Pull only missing charts in the selected basket, one at a time, through the usual reader.
            long now = System.currentTimeMillis();
            var state = session.research.state();
            for (var asset : current.assets()) {
                if (asset.ah() || state.chart(asset.id(), false) != null) continue;
                var error = state.failures().get(ResearchService.chartKey(asset.id(), false));
                if (error == null || error.retry() <= now)
                    return new ResearchService.Request(false, Trends.Metric.BUY, 0, asset.id());
            }
        }
        var metric = item.ah() ? Trends.Metric.AH : Trends.Metric.BUY;
        return new ResearchService.Request(false, metric, 0, item.id());
    }

    private static Group section(Event e, long now) {
        if (e.kind().special()) return Group.NEWS;
        if (e.end() <= now) return Group.PAST;
        return e.kind().hourly() ? Group.HOURLY : Group.UPCOMING;
    }

    private boolean inGroup(Event e, long now) {
        return switch (group) {
            case UPCOMING -> e.kind() != Kind.NEWS && !e.kind().hourly() && e.end() > now && e.start() < now + 7 * DAY;
            case HOURLY -> e.kind().hourly() && e.end() > now && e.start() < now + DAY;
            case PAST -> !e.kind().special() && e.end() <= now && e.end() >= now - 30 * DAY
                    && (!e.kind().hourly() || !query.isBlank() || picked && e.equals(current));
            case NEWS -> e.kind().special();
        };
    }

    private Event preferred() {
        if (rows.isEmpty()) return null;
        if (picked && current != null && rows.contains(current)) return current;
        if (anchor != null) {
            for (var e : rows) if (e.relevant(anchor)) return e;
        }
        if (group == Group.UPCOMING) {
            for (var e : rows) if (e.kind() == Kind.FISH) return e;
        }
        if (group == Group.NEWS) {
            for (var e : rows) if (e.kind() == Kind.NEWS) return e;
        }
        return rows.getFirst();
    }

    private void refresh(boolean force) {
        long now = System.currentTimeMillis();
        Schedule fresh = session.schedule(now);
        if (force || schedule != fresh) {
            boolean initial = schedule == null;
            schedule = fresh;
            if (initial && anchor != null && current == null) {
                Event related = null;
                for (var e : schedule.events()) {
                    if (!e.relevant(anchor)) continue;
                    related = e;
                    if (e.end() > now) break;
                }
                group = related == null || related.start() >= now + 7 * DAY ? Group.NEWS : section(related, now);
            }
            // Keep the just-finished event selected so its post-event windows remain visible.
            if (picked && current != null && current.end() <= now && !current.kind().special()) group = Group.PAST;
            Comparator<Event> sort = Comparator.comparingLong(Event::start);
            if (group == Group.NEWS || group == Group.PAST) sort = sort.reversed();
            else sort = Comparator.comparingLong(e -> e.active(now) ? e.end() : e.start());
            rows = schedule.events().stream().filter(e -> inGroup(e, now) && e.matchesText(query))
                    .sorted(sort).toList();
            var choice = preferred();
            if (choice == null || !choice.equals(current) || initial || items.isEmpty()) select(choice);
            if (force || initial) reveal();
            clamp();
            dirty = true;
            if (expanded && current == null) {
                expanded = false;
                redraw();
                return;
            }
        }
        updateStudy(now);
    }

    private void select(Event event) {
        comparing = false;
        peers = List.of();
        current = event;
        item = null;
        items = List.of();
        series = null;
        orders = false;
        dirty = true;
        if (current == null) return;
        List<Asset> basket = new ArrayList<>();
        if (anchor != null && (event.relevant(anchor) || event.assets().isEmpty()
                || back instanceof AtlasScreen from && from.selectedKind() == event.kind()
                && Guide.INSTANCE.entries(event.kind()).containsKey(anchor.id()))) basket.add(anchor);
        for (var asset : event.assets().isEmpty() ? BENCHMARKS : event.assets()) if (!basket.contains(asset)) basket.add(asset);
        items = List.copyOf(basket);
        item = items.stream().filter(a -> !query.isBlank() && MarketJson.matches(query, a.id(),
                a.name(session.research.state()))).findFirst().orElse(items.getFirst());
        plan = event.kind() == Kind.FISH && EventStudy.timing(NEXT, event, schedule.next(event)) != null ? NEXT
                : event.kind().hourly() ? OPEN : event.end() <= System.currentTimeMillis() ? AFTER : OPEN;
    }

    private void updateStudy(long now) {
        if (item == null || !detail()) return;
        var state = session.research.state();
        var data = state.chart(item.id(), item.ah());
        int rate = prefs.tax(session.market.snapshot().derpyNow(now));
        if (comparing && (dirty || comparisonState != state || rate != lastTax || now >= nextStudy)) {
            comparisonState = state;
            peers = EventStudy.rank(schedule, current, state, plan, rate, orders, now);
        }
        if (!dirty && data == series && rate == lastTax && now < nextStudy) return;
        nextStudy = (Math.floorDiv(now, MIN) + 1) * MIN;
        lastTax = rate;
        series = data;
        studies.clear();
        if (!item.ah() && !current.assets().isEmpty() && !current.kind().special() && !current.kind().point()) {
            for (var option : EventStudy.Plan.values()) {
                if (!current.kind().hourly() || option == OPEN)
                    studies.put(option, EventStudy.evaluate(schedule, current, series, option, rate, orders, now));
            }
        }
        reaction = EventStudy.reaction(series, current, now);
        dirty = false;
    }

    private void reveal() {
        if (current == null) return;
        int index = rows.indexOf(current);
        if (index < 0) return;
        if (index < scroll) scroll = index;
        if (index >= scroll + visible) scroll = index - visible + 1;
    }

    private void choose(int index, boolean open) {
        if (index < 0 || index >= rows.size()) return;
        picked = true;
        if (!rows.get(index).equals(current)) select(rows.get(index));
        reveal();
        if (open && !wide() && !expanded) {
            expanded = true;
            redraw();
        } else updateStudy(System.currentTimeMillis());
    }

    private void cycle(int offset) {
        if (items.isEmpty()) return;
        comparing = false;
        item = items.get(Math.floorMod(items.indexOf(item) + offset, items.size()));
        dirty = true;
        updateStudy(System.currentTimeMillis());
    }

    private void switchGroup(Group next) {
        group = next;
        comparing = false;
        picked = expanded = false;
        query = "";
        scroll = 0;
        redraw();
    }

    private void jump(MarketTabs.Tab tab) {
        switch (tab) {
            case BAZAAR, BIN -> root.openList(tab == BIN, "");
            case FLIPS, TRENDS -> minecraft.gui.setScreen(new ResearchScreen(session, root, tab, null));
            case EVENTS -> switchGroup(Group.UPCOMING);
            case WORKSHOP, PORTFOLIO -> DeskScreen.open(session, root, tab);
        }
    }

    private void back() {
        if (search != null && search.isFocused()) clearFocus();
        else if (comparing) comparing = false;
        else if (expanded) {
            expanded = false;
            redraw();
        } else minecraft.gui.setScreen(back);
    }

    private void chart() {
        if (item == null) return;
        long age = System.currentTimeMillis() - current.start();
        int days = age > 6 * DAY ? 30 : current.kind().hourly() ? 1 : 7;
        minecraft.gui.setScreen(ResearchScreen.forEvent(session, root, this, item, days));
    }

    private void alarm(EventAlarms.Alarm event) {
        if (!prefs.alerts.remove(event) && event.valid() && event.expires() > System.currentTimeMillis()
                && prefs.alerts.size() < 128) prefs.alerts.add(event);
        session.save();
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
        MarketTabs.render(p, x, y, w, prefs.english, EVENTS, this::jump, () -> {
            prefs.english = !prefs.english;
            session.save();
            redraw();
        }, () -> {
            minecraft.gui.setScreen(root);
            root.configure();
        }, this::onClose);
        if (!expanded) {
            toolbar(p, now);
            drawList(p, now);
        }
        if (detail()) {
            int start = expanded ? x : x + list;
            p.fill(start, content(), x + w - start, bottom() - content(), RAIL);
            p.fill(start, content(), 1, bottom() - content(), LINE);
            if (current != null) drawDetail(p, start + 9, x + w - 9, now);
            else p.clipped(t("揀左邊嘅活動睇詳情", "Choose an event for details"), start + 10, content() + 12,
                    x + w - start - 16, MUTED);
        }
        footer(p, now);
        super.extractRenderState(g, mx, my, delta);
    }

    private void toolbar(Panel p, long now) {
        int l = x + 7, top = y + 32;
        p.fill(l, top, fieldWidth, 19, INPUT);
        p.fill(l, top + 18, fieldWidth, 1, search.isFocused() ? GREEN : LINE);
        l += fieldWidth + 5;
        int right = x + w - 7;
        int size = Math.min(68, (right - l - 9) / 4);
        for (var option : Group.values()) {
            String hint = switch (option) {
                case UPCOMING -> t("包括進行中嘅活動，按下個開場或完場時間排", "Ongoing and upcoming events by next start or end");
                case HOURLY -> t("未來 24 小時，農耕比賽唔預測作物", "Next 24h. Contest crops are unknown.");
                case PAST -> t("過去 30 日，搜尋 Jacob 或 Dark 可睇每小時活動", "Past 30 days. Search Jacob or Dark for hourly events.");
                case NEWS -> t("Hypixel 公告日期同限時發售", "Official update dates and Fire Sales");
            };
            p.button(t(option.zh, option.en), l, top, size, 19, option == group, () -> switchGroup(option), hint);
            l += size + 3;
        }
        String time = t("本地 ", "Local ") + clock(now);
        if (right - l >= 59) {
            p.button(t("物品圖鑑", "Items"), l + 2, top, 56, 19, false, this::atlas,
                    t("所有活動嘅掉落、用品、兌換同配方", "All event drops, gear, trades and recipes"));
            l += 62;
        }
        if (right - l >= p.width(time) + 4) p.right(time, right, top + 5, BLUE);
    }

    private void atlas() {
        if (back instanceof AtlasScreen previous && current != null && previous.selectedKind() == current.kind()
                && item != null && item.id().equals(previous.selectedId())) minecraft.gui.setScreen(previous);
        else minecraft.gui.setScreen(new AtlasScreen(session, root, back instanceof AtlasScreen ? root : this, current, item));
    }

    private String when(Event e, long now) {
        if (e.kind() == Kind.NEWS) return t("公告日", "Patch date");
        if (e.end() <= now) return t("已完結", "Ended");
        if (e.active(now)) return e.kind().point() ? t("進行中", "Live") : t("餘 ", "Left ") + age(e.end() - now);
        long wait = e.start() - now;
        if (wait > DAY) return (wait / DAY) + "d " + (wait / HOUR % 24) + "h";
        return t("仲有 ", "In ") + age(wait);
    }

    private String timeLabel(Event e) {
        if (e.kind() == Kind.NEWS) return date(e.start());
        return stamp(e.start()) + (e.kind().point() ? "" : " - " +
                (date(e.start()).equals(date(e.end())) ? clock(e.end()) : stamp(e.end())));
    }

    private void drawList(Panel p, long now) {
        int r = x + list - 9;
        p.fill(x, content(), list, 17, TOP);
        String title = group == Group.NEWS ? t("官方公告 / 限時發售", "Updates / Fire Sales") :
                group == Group.PAST ? t("已完結活動", "Past events") : t("活動時間", "Event times");
        p.clipped(title + "  ·  " + rows.size(), x + 8, content() + 5, list - 106, WHITE);
        p.right(t("本地時間", "Local time"), r, content() + 5, MUTED);
        if (rows.isEmpty()) {
            boolean loading = group == Group.NEWS && session.market.snapshot().events().newsAt() == 0;
            String msg = loading ? t("等候官方公告", "Waiting for Hypixel") : t("未搵到符合嘅活動", "No matching events");
            p.center(p.fit(msg, list - 14), x + list / 2, first() + 19, GOLD);
            if (!query.isBlank()) p.button(t("清除搜尋", "Clear search"), x + list / 2 - 48, first() + 39, 96, 18, false,
                    () -> switchGroup(group), null);
            return;
        }
        for (int i = scroll; i < rows.size() && i - scroll < visible; i++) {
            Event e = rows.get(i);
            int top = first() + (i - scroll) * step;
            boolean marked = e.equals(current);
            boolean over = p.hover(x, top, list - 3, step);
            p.fill(x, top, list - 3, step, over ? HOVER : marked ? ACTIVE : i % 2 == 0 ? BG : EVEN);
            if (marked) p.fill(x, top, 2, step, GREEN);
            String flag = when(e, now);
            int color = e.kind() == Kind.NEWS ? 0xffc497ff : e.active(now) ? GREEN : e.end() > now ? GOLD : MUTED;
            String alert = prefs.alerts.contains(new EventAlarms.Alarm(e)) ? " *" : "";
            int textY = top + (step - 21) / 2;
            p.clipped(e.name(prefs.english) + alert, x + 8, textY, list - 18, marked ? GREEN : WHITE);
            p.clipped(timeLabel(e), x + 8, textY + 12, list - p.width(flag) - 21, MUTED);
            p.right(flag, r, textY + 12, color);
            final int index = i;
            p.hit(x, top, list - 3, step, () -> choose(index, true));
        }
        if (rows.size() > visible) {
            int track = visible * step;
            int thumb = Math.max(12, track * visible / rows.size());
            p.fill(r + 6, first(), 2, track, LINE);
            p.fill(r + 6, first() + (track - thumb) * scroll / (rows.size() - visible), 2, thumb, GREEN);
        }
    }


    private void drawDetail(Panel p, int l, int r, long now) {
        int height = bottom() - content();
        boolean rich = height >= 274, small = height < 212;
        int title = content() + (rich ? 10 : 5);
        int nameX = l, limit = r;
        if (expanded) {
            p.button("<", l, title - 2, 17, 14, false, this::back, t("返回活動列表", "Back to list"));
            nameX += 21;
        }
        if (current.kind() == Kind.NEWS) {
            limit -= 71;
            var url = current.url();
            p.button(t("官方原文", "Official"), limit + 3, title - 2, 68, 15, false,
                    () -> ConfirmLinkScreen.confirmLinkNow(this, url), url);
        } else if (!current.kind().special() && current.end() > now && (!current.kind().point() || current.start() > now)) {
            var event = new EventAlarms.Alarm(current);
            boolean on = prefs.alerts.contains(event);
            String label = on ? t("已設提醒", "Alert on") : t("提醒 10m", "Alert 10m");
            limit -= 68;
            p.button(label, limit + 3, title - 2, 65, 15, on, () -> alarm(event),
                    t("只限今場，開場及完場前 10 分鐘喺遊戲內提示。撳多次取消",
                      "In-game reminder 10 minutes before this start and end. Click again to cancel."));
        }
        if (Guide.INSTANCE.supports(current.kind()) || current.kind() == Kind.FIRE) {
            limit -= 55;
            p.button(t("圖鑑", "Items"), limit + 3, title - 2, 52, 15, false, this::atlas,
                    t("掉落、裝備、材料同成品", "Drops, equipment, inputs and outputs"));
        }
        p.clipped("§l" + current.name(prefs.english), nameX, title, limit - nameX - 4, WHITE);
        int top = title + (rich ? 19 : 15);
        String status = when(current, now);
        String time = timeLabel(current);
        if (!current.detail().isBlank() && !current.kind().special()) time += "   ·   " + current.detail();
        p.clipped(time, l, top, r - l - p.width(status) - 5, MUTED);
        p.right(status, r, top, current.active(now) && current.kind() != Kind.NEWS ? GREEN : GOLD);
        top += rich ? 22 : small ? 13 : 17;
        if (comparing) {
            drawComparison(p, l, r, top, now);
            return;
        }
        var state = session.research.state();
        int n = items.indexOf(item) + 1;
        boolean benchmark = current.assets().isEmpty();
        String id = item.key();
        String basket = benchmark ? t("對照", "Ref") : item.ah() ? "AH" : "BZ";
        String itemName = basket + "  ·  " + item.name(state) + (items.size() > 1 ? "    " + n + "/" + items.size() : "");
        int end = r - 55;
        p.button(t("走勢", "Chart"), end + 4, top, 51, 17, false, this::chart,
                t("按圖頂色條可以再睇活動詳情", "Click the chart strips to open event details"));
        if (!studies.isEmpty() && current.assets().stream().filter(a -> !a.ah()).limit(2).count() >= 2) {
            end -= 56;
            p.button(t("比較", "Compare"), end + 4, top, 52, 17, false, () -> {
                comparing = dirty = true;
                page = 0;
                updateStudy(System.currentTimeMillis());
            }, t("逐款讀取同場 Bazaar 歷史價，比較相同時段回報", "Load related Bazaar histories and compare the same window"));
        }
        if (items.size() > 1) {
            p.button("<", l, top, 18, 17, false, () -> cycle(-1), t("上一款", "Previous item"));
            p.button(">", end - 18, top, 18, 17, false, () -> cycle(1), t("下一款", "Next item"));
            p.button(itemName, l + 21, top, end - l - 42, 17, true, () -> cycle(1),
                    item.name(state) + "  ·  " + id + t("  ·  按此切換物品", "  ·  Click to cycle items"));
        } else p.clipped(itemName, l, top + 5, end - l - 3, GREEN);
        top += rich ? 25 : small ? 20 : 22;
        var board = state.stale(item.ah(), now) ? null : state.board(item.ah());
        Trends.Quote q = board == null ? null : board.quotes().get(item.id());
        String quote;
        if (q == null || !item.ah() && (q.buy() <= 0 || q.sell() <= 0)) {
            quote = t("暫無最新報價", "No current quote");
            q = null;
        } else if (item.ah()) {
            quote = t("24h 成交中位 ", "24h median ") + coins(q.day()) + "    ·    " + q.volume() + t(" 宗", " sales");
        } else {
            quote = t("即買 ", "Ask ") + coins(q.buy()) + t("    即賣 ", "    Bid ") + coins(q.sell());
        }
        if (studies.isEmpty()) {
            String source = item.ah() ? "Auction House" : "Bazaar";
            p.clipped(quote, l, top, r - l - p.width(source) - 4, WHITE);
            p.right(source, r, top, BLUE);
        } else {
            p.clipped(quote, l, top, r - l - 73, WHITE);
            p.button(orders ? t("掛單試算", "Orders") : t("即買即賣", "Instant"), r - 69, top - 3, 69, 15, orders,
                    () -> { orders = !orders; dirty = true; updateStudy(System.currentTimeMillis()); },
                    t("即買即賣用兩邊市價。掛單假設買賣兩張單都成交", "Instant uses ask then bid. Orders assume both sides fill."));
        }
        top += rich ? 21 : small ? 15 : 18;
        if (studies.isEmpty()) context(p, l, r, top, now);
        else trade(p, l, r, top, q, now);
    }

    private void drawComparison(Panel p, int l, int r, int top, long now) {
        int height = bottom() - top;
        boolean compact = height < 200;
        int stride = compact ? 17 : height > 246 ? 23 : 20;
        int perPage = Math.max(1, (height - (compact ? 77 : 99)) / stride);
        int pages = Math.max(1, Math.ceilDiv(peers.size(), perPage));
        page = Math.clamp(page, 0, pages - 1);
        int pending = (int) peers.stream().filter(EventStudy.Row::pending).count();
        String title = t("同場比較", "Related BZ") + "   " + (peers.size() - pending) + "/" + peers.size()
                + "   ·   " + t("稅 ", "Tax ") + Numbers.tax(lastTax);
        p.clipped(title, l, top + 4, r - l - 133, WHITE);
        p.button(orders ? t("掛單試算", "Orders") : t("即買即賣", "Instant"), r - 127, top, 67, 17, orders,
                () -> { orders = !orders; dirty = true; updateStudy(System.currentTimeMillis()); },
                t("掛單假設兩張單都成交", "Orders assume both sides fill"));
        p.button(t("返回", "Back"), r - 56, top, 56, 17, false, () -> comparing = false, "Esc");
        top += compact ? 20 : 23;
        int part = (r - l + 3) / studies.size(), i = 0;
        for (var option : studies.keySet()) {
            int a = l + i++ * part;
            p.button(t(option.zh, option.en), a, top, i == studies.size() ? r - a : part - 3, 17,
                    plan == option, () -> {
                        plan = option;
                        page = 0;
                        dirty = true;
                        updateStudy(System.currentTimeMillis());
                    }, null);
        }
        top += compact ? 20 : 23;
        int right = r - 4, won = right - (compact ? 51 : 65), change = won - (compact ? 42 : 57);
        int nameWidth = change - l - (compact ? 54 : 68);
        p.fill(l, top, r - l, 15, TOP);
        p.text(t("物品", "Item"), l + 4, top + 3, MUTED);
        p.right(t("即買升跌", "Ask Δ"), change, top + 3, MUTED);
        p.right(t("有賺", "Wins"), won, top + 3, MUTED);
        p.right(t("淨回報", "Net ROI"), right, top + 3, WHITE);
        top += 15;
        for (int n = page * perPage; n < peers.size() && n < (page + 1) * perPage; n++) {
            var row = peers.get(n);
            var asset = row.asset();
            var stats = row.stats();
            boolean hover = p.hover(l, top, r - l, stride);
            boolean ok = row.usable();
            p.fill(l, top, r - l, stride, hover ? HOVER : item.equals(asset) ? ACTIVE : n % 2 == 0 ? BG : EVEN);
            int textY = top + (stride - 8) / 2;
            String name = asset.name(session.research.state());
            p.clipped(name, l + 4, textY, nameWidth, item.equals(asset) ? GREEN : WHITE);
            p.right(ok ? signed(stats.movement()) : "--", change, textY, MUTED);
            p.right(row.pending() ? "..." : stats.gains() + "/" + stats.samples(), won, textY, BLUE);
            String result = ok ? signed(stats.median()) : row.pending() ? "..." : "--";
            p.right(result, right, textY, ok ? stats.median() > 0 ? GREEN : RED : MUTED);
            if (hover) p.tip(name + "  ·  " + (stats.timing() == null ? t("未有確認嘅下一場", "No confirmed next event")
                    : !ok ? t("未夠 3 次完整觀察", "Fewer than 3 complete observations")
                    : t("按此睇買賣時段同風險", "Click for times and risks")));
            p.hit(l, top, r - l, stride, () -> {
                item = asset;
                comparing = false;
                dirty = true;
                updateStudy(System.currentTimeMillis());
            });
            top += stride;
        }
        if (!compact && bottom() - top >= 37) p.clipped(t("按各次扣稅回報嘅中位數排序，最少 3 次", "Ranked by median net ROI from at least 3 samples"),
                l, top + 6, r - l, MUTED);
        int limit = r;
        if (pages > 1) {
            limit -= 79;
            p.button("<", limit + 3, bottom() - 18, 19, 15, false, () -> page = Math.floorMod(page - 1, pages), null);
            p.center((page + 1) + "/" + pages, limit + 41, bottom() - 14, WHITE);
            p.button(">", r - 19, bottom() - 18, 19, 15, false, () -> page = (page + 1) % pages, null);
        }
        String note = studies.get(plan).timing() == null ? t("未有可配對嘅下場", "No confirmed next event") :
                orders ? t("假設兩張單都成交，未計排隊", "Assumes both orders fill. No queues.")
                : t("以歷史盤口試算，未計滑價", "Past quotes. Excludes slippage.");
        p.clipped(note, l, bottom() - 14, limit - l, GOLD);
    }

    private String missing(long now) {
        var state = session.research.state();
        var failure = state.failures().get(ResearchService.chartKey(item.id(), item.ah()));
        if (series != null) return t("可比較嘅價格樣本不足", "Too few comparable observations");
        if (failure == null) return t("讀取歷史價格中", "Loading price history");
        return t("未有歷史價格，下次重試 ", "History unavailable. Retry in ") + age(failure.retry() - now);
    }

    private void line(Panel p, int l, int r, int top, String label, String value, int color) {
        p.clipped(label, l, top, r - l - p.width(value) - 4, MUTED);
        p.right(value, r, top, color);
    }

    private String interval(EventStudy.Interval time) {
        return stamp(time.from()) + " - " + (date(time.from()).equals(date(time.to())) ? clock(time.to()) : stamp(time.to()));
    }

    private void period(Panel p, int l, int r, int top, boolean buy, EventStudy.Interval time, long now) {
        if (now < time.from()) {
            var alert = new EventAlarms.Alarm(current, item, time, buy);
            boolean on = prefs.alerts.contains(alert);
            p.button(on ? t("已設", "On") : t("提醒", "Alert"), r - 42, top - 2, 42, 13, on, () -> alarm(alert),
                    on ? t("取消呢個時段嘅提示", "Cancel this watch reminder")
                    : prefs.alerts.size() >= 128 ? t("提醒已滿，請先取消其他提醒", "Alert limit reached")
                    : t("提前 10 分鐘提醒你睇價，唔會自動落單", "In-game price check reminder 10 minutes before this window. No trades."));
            r -= 49;
        }
        String state = time.contains(now) ? t("當前", "Now") : time.to() <= now ? t("已過", "Past") : age(time.from() - now);
        p.text(buy ? t("買入", "Buy") : t("賣出", "Sell"), l, top, buy ? GREEN : GOLD);
        p.clipped(interval(time), l + 33, top, r - l - 37 - p.width(state), WHITE);
        p.right(state, r, top, time.contains(now) ? GREEN : MUTED);
    }

    private void trade(Panel p, int l, int r, int top, Trends.Quote q, long now) {
        int room = bottom() - top;
        boolean rich = room >= 170, compact = room < 128;
        int stride = rich ? 20 : compact ? 13 : 16;
        int cell = (r - l + 3) / studies.size();
        int pos = 0;
        for (var e : studies.entrySet()) {
            var option = e.getKey();
            var test = e.getValue();
            int a = l + pos++ * cell;
            int size = pos == studies.size() ? r - a : cell - 3;
            String label = t(option.zh, option.en);
            String hint = switch (option) {
                case BEFORE -> t("開場前 90 至 60 分鐘入，最後半小時出", "Buy 90-60 min before, sell in the final 30 min");
                case OPEN -> current.kind().hourly() ? t("提前 30 至 10 分鐘入，場內出", "Buy 30-10 min before, sell during the contest")
                        : t("開場前 60 至 30 分鐘入，頭半小時出", "Buy 60-30 min before, sell in the first 30 min");
                case AFTER -> t("完場後頭半小時入，兩小時後出", "Buy in the first 30 min after, sell 2h later");
                case NEXT -> t("完場後頭半小時入，下場前 60 至 30 分鐘出", "Buy just after this event, sell 60-30 min before the next");
            };
            p.button(label, a, top, size, 17, plan == option, () -> plan = option, hint);
            if (rich) {
                boolean valid = test.timing() != null && test.enough();
                p.fill(a, top + 17, size, 15, option == plan ? ACTIVE : BG);
                p.center(valid ? signed(test.median()) : "--", a + size / 2, top + 20,
                        !valid ? MUTED : test.median() > 0 ? GREEN : RED);
                p.hit(a, top + 17, size, 15, () -> plan = option);
                if (p.hover(a, top + 17, size, 15)) p.tip(t("扣稅後回報中位數，最少 3 次", "Median net return, at least 3 observations"));
            }
        }
        top += rich ? 40 : compact ? 20 : 23;
        var stat = studies.get(plan);
        var timing = stat.timing();
        if (timing == null) {
            p.clipped(t("未有 7 日內可配對嘅下一場", "No confirmed next event within 7 days"), l, top, r - l, GOLD);
            p.clipped(t("可以揀其他時段比較", "Pick another window to compare"), l, top + stride, r - l, MUTED);
            return;
        }
        period(p, l, r, top, true, timing.entry(), now);
        period(p, l, r, top + stride, false, timing.exit(), now);
        top += 2 * stride;
        int tax = stat.tax();
        String samples = stat.samples() == 0 ? "0" : stat.gains() + "/" + stat.samples();
        String caption = t("扣稅 ", "Tax ") + Numbers.tax(tax) + t("  ·  有賺 ", "  ·  Wins ") + samples;
        if (orders) caption += t("  ·  假設成交", "  ·  If filled");
        String net = stat.enough() ? t("中位 ", "Med. ") + signed(stat.median()) : t("不足 3 次", "< 3 samples");
        line(p, l, r, top, caption, net, !stat.enough() ? GOLD : stat.median() > 0 ? GREEN : RED);
        if (p.hover(l, top - 2, r - l, 13)) p.tip(t("過去 30 日最多 30 場，統一按而家設定嘅稅率重算。冇計滑價或排隊",
                "Up to 30 prior events in 30 days, using today's tax setting. Excludes slippage and queues."));
        top += stride;
        if (rich) {
            String change = stat.enough() ? signed(stat.movement()) : "--";
            String actual = reaction != null ? signed(reaction.change()) : "--";
            line(p, l, r, top, t("同期即買價升跌中位 ", "Median ask change ") + change,
                    t("今場開場前後 ", "At open ") + actual, BLUE);
            if (p.hover(l, top - 2, r - l, 14)) p.tip(t("右邊比較今場開場前後各 30 分鐘嘅即買中位價，唔等同實際回報",
                    "Right side compares median asks 30 minutes either side of this start, before costs."));
            top += stride;
        }
        if (q != null && q.buy() >= q.sell() && (!orders || q.buy() - q.sell() > 0.1)) {
            double cost = orders ? q.sell() + 0.1 : q.buy();
            String be = t("打和賣價 ", "Break-even ") + coins(EventStudy.breakEven(cost, tax));
            line(p, l, r, top, t("現價入貨 ", "Entry now ") + coins(cost), be, WHITE);
        } else p.clipped(t("未有合適嘅即時價差", "No suitable spread right now"), l, top, r - l, GOLD);
        top += stride;
        String note = message(stat, q, now);
        boolean strong = note.startsWith("+ ");
        int bar = Math.min(top + (rich ? 4 : 0), bottom() - 16);
        p.fill(l, bar, r - l, 15, strong ? ACTIVE : BG);
        p.clipped(note, l + 4, bar + 3, r - l - 8, strong ? GREEN : GOLD);
        if (bottom() - bar >= 32) {
            p.clipped(orders ? t("試算假設兩張單都成交，冇計排隊及滑價", "Assumes both orders fill. No queues or slippage.")
                    : t("歷史報價試算，唔保證成交或重演", "Historical quotes only. No guarantee of a repeat."),
                    l, bar + 20, r - l, MUTED);
        }
    }


    private String message(EventStudy.Stats s, Trends.Quote q, long now) {
        if (series == null) return missing(now);
        if (!s.enough()) return t("樣本不足，先觀察多幾場", "Too few samples to judge this window");
        if (s.timing().exit().to() <= now) return t("時段已過，以上只用入場前已知數據", "Past window. Uses only earlier observations.");
        if (!s.favorable()) return t("觀望  ·  過往未見穩定嘅扣稅後升幅", "Watch  ·  No consistent net gain in this window");
        if (q == null || q.volume() < 7000 || q.sell() < 1 || q.sell() > q.buy() || q.buy() > q.sell() * 1.35 ||
                orders && q.buy() - q.sell() <= 0.1 || series.updated() + 30 * MIN < now)
            return t("觀望  ·  報價、成交量或價差未達要求", "Watch  ·  Check data freshness, volume and spread");
        if (prefs.taxMode == Settings.TaxMode.AUTO && (!session.market.snapshot().taxKnown(now)
                || schedule.current() == null || s.timing().exit().to() > schedule.current().end()))
            return t("觀望  ·  賣出時嘅市長稅率未確認", "Watch  ·  Tax at the planned exit is unconfirmed");
        if (s.timing().entry().to() <= now)
            return s.timing().exit().contains(now) ? t("賣出觀察期  ·  先用實際成本核對稅後利潤", "Exit window  ·  Check tax against your own cost")
                    : t("買入期已過，持貨可留意上面嘅賣出時段", "Entry passed  ·  Watch the exit if already holding");
        double cost = orders ? q.sell() + 0.1 : q.buy();
        if (cost > prefs.budget || cost >= s.typicalExit() * (1.0 - s.tax() / 100_000.0))
            return t("觀望  ·  現價超出本金或過往稅後賣價", "Watch  ·  Price exceeds budget or past net exit");
        return s.timing().entry().contains(now) ? t("+ 買入觀察期  ·  先核對盤口深度", "+ Entry window  ·  Check depth before buying")
                : t("+ 過往表現較好  ·  到買入時段再核對報價", "+ Positive history  ·  Recheck price at entry");
    }

    private void context(Panel p, int l, int r, int top, long now) {
        boolean patch = current.kind() == Kind.NEWS;
        int room = bottom() - top;
        int gap = room >= 170 ? 23 : room >= 119 ? 17 : 14;
        String width = patch ? "24h" : item.ah() ? "6h" : "30m";
        String label = patch ? t("公告日前後各 ", "Either side of date  ") + width :
                t("開場前後各 ", "Either side of start  ") + width;
        String type = item.ah() ? t("成交中位價", "Sales med.") : t("即買中位價", "Ask med.");
        p.fill(l, top, r - l, 18, TOP);
        p.clipped(label, l + 5, top + 5, r - l - p.width(type) - 15, WHITE);
        p.right(type, r - 5, top + 5, BLUE);
        top += gap + 8;
        if (reaction != null) {
            line(p, l, r, top, t("之前 ", "Before ") + "  ·  " + reaction.beforeCount() + t(" 點", " pts"),
                    coins(reaction.prior()), WHITE);
            line(p, l, r, top + gap, t("之後 ", "After ") + "  ·  " + reaction.afterCount() + t(" 點", " pts"),
                    coins(reaction.later()), WHITE);
            line(p, l, r, top + 2 * gap, t("報價變動", "Observed change"), signed(reaction.change()),
                    reaction.change() >= 0 ? GREEN : RED);
        } else {
            long finish = (patch ? current.end() : current.start()) + (patch ? DAY : item.ah() ? 6 * HOUR : 30 * MIN);
            String text = finish > now ? t("比較時段未完結", "Comparison window still open") : missing(now);
            p.clipped(text, l, top, r - l, GOLD);
            p.clipped(finish > now ? t("最早可比較 ", "Earliest comparison ") + stamp(finish)
                    : t("可試其他物品或較近期嘅活動", "Try another item or a more recent event"), l, top + gap, r - l, MUTED);
        }
        top += 3 * gap;
        p.fill(l, top, r - l, 1, LINE);
        top += 7;
        String caution = patch ? t("官方只提供日期，已略過公告當日。", "Date only. The full announcement day is excluded.")
                : item.ah() ? t("AH 價格包括唔同升級，唔推算買賣利潤。", "AH sales include upgrades. No profit estimate.")
                : t("對照物品只作市場參考。", "Reference items give market context only.");
        p.clipped(caution, l, top, r - l, GOLD);
        p.clipped(t("同期升跌有其他因素，未必由呢件事引起。", "Coinciding price moves can have other causes."),
                l, top + gap, r - l, MUTED);
        if (patch && bottom() - top > 3 * gap) {
            p.clipped(t("喺任何物品走勢撳紫色條，就可以用嗰件物品比較。", "Click a purple strip on any chart to compare that item."),
                    l, top + 2 * gap, r - l, BLUE);
        }
    }

    private int source(Panel p, int right, int top, String label, String url) {
        int size = p.width(label) + 10;
        boolean over = p.hover(right - size, top + 2, size, 17);
        p.right(label, right - 5, top + 7, over ? GREEN : BLUE);
        if (over) p.tip(url);
        p.hit(right - size, top + 2, size, 17, () -> ConfirmLinkScreen.confirmLinkNow(this, url));
        return right - size - 2;
    }

    private void footer(Panel p, long now) {
        int top = bottom(), right = x + w - 4;
        p.fill(x, top, w, 21, RAIL);
        p.fill(x, top, w, 1, LINE);
        if (w >= 470 && item != null && !item.ah()) right = source(p, right, top, "Skytrack", "https://skytrack.twango.dev/");
        right = source(p, right, top, "Data by SkyAH", "https://skyah.net/");
        var mayor = schedule.current();
        String text = clockLabel(now) + "   ·   " + (mayor == null ? t("市長未確認", "Mayor unconfirmed") :
                mayor.mayor() + (mayor.minister().isBlank() ? "" : "  /  " + mayor.minister()));
        if (w >= 625) text += "   ·   " + ZoneId.systemDefault();
        int color = mayor == null ? GOLD : MUTED;
        var market = session.market.snapshot();
        if (!session.saved) {
            text = t("設定只喺本次遊戲生效", "Could not save settings");
            color = RED;
        } else if (group == Group.NEWS && (market.lanes().get(Hypixel.Feed.NEWS).failures() > 0
                || market.lanes().get(Hypixel.Feed.FIRE_SALES).failures() > 0)) {
            text = t("公告或限時發售未能更新，會自動重試", "Some feeds are stale. Retrying.");
            color = GOLD;
        } else if (market.lanes().get(Hypixel.Feed.ELECTION).failures() > 0) {
            text = t("市長資料未能更新，請核對遊戲日曆", "Mayor feed unavailable. Check the in-game calendar.");
            color = GOLD;
        }
        p.clipped(text, x + 8, top + 7, right - x - 11, color);
        if (p.hover(x + 8, top + 3, right - x - 11, 15)) p.tip(t("按本地時間顯示。未確認嘅臨時場次唔會預測",
                "Times in your device zone. Unannounced extra events are omitted.") + "  ·  " + ZoneId.systemDefault());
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
        if (search != null && event.x() >= x + 7 && event.x() < x + 7 + fieldWidth
                && event.y() >= y + 32 && event.y() < y + 51) {
            setFocused(search);
            return true;
        }
        clearFocus();
        return false;
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (vertical == 0) return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
        if (comparing && (expanded || mouseX >= x + list)) page += vertical < 0 ? 1 : -1;
        else if (expanded || wide() && mouseX >= x + list) cycle(vertical < 0 ? 1 : -1);
        else {
            scroll -= (int) Math.copySign(Math.max(1, Math.ceil(Math.abs(vertical))), vertical);
            clamp();
        }
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == GLFW_KEY_ESCAPE) {
            back();
            return true;
        }
        if (key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER) {
            clearFocus();
            if (expanded) chart();
            else if (current != null) choose(rows.indexOf(current), true);
            return true;
        }
        if (search != null && search.isFocused()) return super.keyPressed(event);
        if (session.key.matches(event)) {
            onClose();
            return true;
        }
        if (key == GLFW_KEY_F && event.hasControlDownWithQuirk() && search != null) {
            setFocused(search);
            return true;
        }
        if ((key == GLFW_KEY_DOWN || key == GLFW_KEY_UP) && !rows.isEmpty()) {
            choose(Math.clamp(rows.indexOf(current) + (key == GLFW_KEY_DOWN ? 1 : -1), 0, rows.size() - 1), false);
            return true;
        }
        if (key == GLFW_KEY_LEFT || key == GLFW_KEY_RIGHT) {
            if (expanded) cycle(key == GLFW_KEY_LEFT ? -1 : 1);
            else jump(key == GLFW_KEY_LEFT ? TRENDS : WORKSHOP);
            return true;
        }
        return super.keyPressed(event);
    }

    Event selection() { return current; }
    boolean ready() { return series != null; }
    boolean compared() { return comparing && !peers.isEmpty() && peers.stream().noneMatch(EventStudy.Row::pending); }
}
