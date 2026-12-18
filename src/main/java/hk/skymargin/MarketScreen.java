package hk.skymargin;

import static hk.skymargin.Numbers.*;
import static hk.skymargin.Panel.*;
import static org.lwjgl.glfw.GLFW.*;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class MarketScreen extends Screen {
    private enum View { LIST, DETAIL, SETTINGS }

    private final SkyMargin.Session session;
    private final List<Area> hits = new ArrayList<>();
    private Settings prefs;
    private Settings draft;
    private boolean draftWatch;
    private View view = View.LIST;
    private EditBox field;
    private String query = "", budget = "";
    private boolean starsOnly;
    private String selectedKey;
    private int scroll;
    private int x, y, w, h, tableWidth, rail, rowHeight, visible, searchWidth;
    private List<Idea> all = List.of(), rows = List.of();
    private MarketService.Snapshot data;
    private long nextCheck;
    private String notice;
    private long noticeUntil;

    MarketScreen(SkyMargin.Session session) {
        super(Component.literal("SkyMargin"));
        this.session = session;
        prefs = session.prefs;
    }

    private String t(String zh, String en) { return prefs.english ? en : zh; }
    private boolean ah() { return session.auction; }
    private int bottom() { return y + h - 21; }
    private int content() { return y + 56; }
    private int firstRow() { return content() + 17; }
    private int optionsWidth() { return Math.min(w - 22, 374); }
    private int optionsLeft() { return x + (w - optionsWidth()) / 2; }
    private int optionsStep() { return Math.min(32, (h - 78) / 7); }
    private int optionsTop() { return y + 33 + Math.max(0, (h - 78 - 7 * optionsStep()) / 3); }
    private int optionValueX() { return optionsLeft() + optionsWidth() / 2; }
    private int optionValueWidth() { return optionsWidth() - optionsWidth() / 2; }
    private int budgetWidth() { return w >= 410 ? 96 : 70; }
    private int sortWidth() { return w >= 410 ? 93 : 68; }

    @Override protected void init() {
        w = Math.min(736, width - 10);
        h = Math.min(410, height - 10);
        x = (width - w) / 2;
        y = (height - h) / 2;
        rail = w >= 527 && h >= 273 ? Math.clamp(w / 3, 198, 230) : 0;
        tableWidth = w - rail;
        rowHeight = h >= 288 ? 29 : 25;
        visible = Math.max(1, (bottom() - firstRow()) / rowHeight);
        searchWidth = w - 20 - budgetWidth() - sortWidth() - 26;
        field = null;
        if (view == View.LIST) {
            field = edit(x + 13, y + 37, searchWidth - 22, query, 48,
                    t("搜尋物品或 ID", "Search item or ID"));
            field.setResponder(s -> {
                query = s;
                resetFilter();
            });
        } else if (view == View.SETTINGS) {
            field = edit(optionValueX() + 6, optionsTop() + (optionsStep() - 9) / 2,
                    optionValueWidth() - 12, budget, 17, "10m");
            field.setResponder(s -> budget = s);
        }
        refresh(true);
    }

    private EditBox edit(int left, int top, int size, String value, int limit, String hint) {
        EditBox box = new EditBox(font, left, top, size, 11, Component.literal(hint));
        box.setBordered(false);
        box.setTextShadow(false);
        box.setTextColor(WHITE);
        box.setMaxLength(limit);
        box.setValue(value);
        box.setHint(Component.literal(hint));
        return addRenderableWidget(box);
    }

    @Override protected void setInitialFocus() {}
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { refresh(false); }
    boolean hasQuotes() { return !rows.isEmpty() && data.usable(ah(), System.currentTimeMillis()); }

    private void refresh(boolean force) {
        MarketService.Snapshot next = session.market.snapshot();
        long now = System.currentTimeMillis();
        boolean changed = data == null || data.derpyNow(now) != next.derpyNow(now)
                || (ah() ? data.auctions() != next.auctions() || data.tape() != next.tape()
                : data.bazaar() != next.bazaar() || data.catalog() != next.catalog());
        data = next;
        if (!force && !changed && now < nextCheck && (all.isEmpty() || data.usable(ah(), now))) return;
        nextCheck = now + (ah() ? 3000 : 10_000);
        all = Ranking.opportunities(data, prefs, ah(), now);
        rows = Ranking.filter(all, query, starsOnly, prefs);
        if (selectedKey != null && selection() == null) {
            selectedKey = null;
            if (view == View.DETAIL) {
                message(t("報價已更新，請重新揀選。", "Quote changed. Select a new row."));
                show(View.LIST);
            }
        }
        clampScroll();
    }

    private Idea selection() {
        if (selectedKey != null) {
            for (Idea row : rows) if (row.key().equals(selectedKey)) return row;
            return null;
        }
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void clampScroll() { scroll = Math.clamp(scroll, 0, Math.max(0, rows.size() - visible)); }

    private void resetFilter() {
        scroll = 0;
        selectedKey = null;
        rows = Ranking.filter(all, query, starsOnly, prefs);
    }

    private void message(String s) {
        notice = s;
        noticeUntil = System.currentTimeMillis() + 2800;
    }

    private void show(View next) {
        view = next;
        hits.clear();
        rebuildWidgets();
    }

    private void tab(boolean auction) {
        if (session.auction == auction && view == View.LIST) return;
        session.auction = auction;
        starsOnly = false;
        scroll = 0;
        query = "";
        selectedKey = null;
        show(View.LIST);
    }

    private void select(Idea idea) {
        selectedKey = idea.key();
        if (rail == 0) show(View.DETAIL);
    }

    private void favorite(Idea idea) {
        if (!prefs.stars.remove(idea.key())) prefs.stars.add(idea.key());
        session.save();
        if (starsOnly && !prefs.stars.contains(idea.key())) {
            selectedKey = null;
            if (view == View.DETAIL) show(View.LIST);
        }
        refresh(true);
    }

    private void copy(Idea idea) {
        minecraft.keyboardHandler.setClipboard(idea.name());
        message(t("已複製物品名  ", "Copied  ") + idea.name());
    }

    void configure() {
        draft = prefs.copy();
        draftWatch = session.watching;
        budget = Settings.budgetText(prefs.budget);
        show(View.SETTINGS);
        setFocused(field);
        field.moveCursorToEnd(false);
        field.setHighlightPos(0);
    }

    private void applySettings() {
        long value = Settings.parseBudget(budget);
        if (value <= 0) {
            message(t("本金要介乎 1 至 50b，例如 2.5m", "Budget must be 1 to 50b, e.g. 2.5m"));
            setFocused(field);
            return;
        }
        draft.budget = value;
        prefs = session.prefs = draft;
        session.watching = draftWatch;
        session.save();
        selectedKey = null;
        scroll = 0;
        show(View.LIST);
    }

    private void sort() {
        prefs.sort = cycle(List.of(Settings.Sort.values()), prefs.sort);
        session.save();
        scroll = 0;
        selectedKey = null;
        refresh(true);
    }

    private static <T> T cycle(List<T> values, T current) {
        return values.get((values.indexOf(current) + 1) % values.size());
    }

    private String sortLabel() {
        return switch (prefs.sort) {
            case SPEED -> ah() ? t("成交優先", "Sales") : t("每小時淨賺", "Coins/h");
            case PROFIT -> t("每轉淨賺", "Profit");
            case RETURN -> t("回報率", "ROI");
        };
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0x9a040910);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        hits.clear();
        Panel p = new Panel(g, font, mx, my, hits);
        long now = System.currentTimeMillis();
        p.fill(x - 1, y - 1, w + 2, h + 2, LINE);
        p.fill(x, y, w, h, BG);
        drawHeader(p);
        if (view == View.SETTINGS) {
            drawSettings(p);
        } else if (view == View.DETAIL) {
            Idea row = selection();
            if (row != null) drawDetail(p, row, x, y + 28, w, bottom() - y - 28, now);
        } else {
            drawToolbar(p);
            drawList(p, now);
            if (rail > 0) {
                int left = x + tableWidth;
                p.fill(left, content(), rail, bottom() - content(), RAIL);
                Idea row = selection();
                if (row != null) drawDetail(p, row, left, content(), rail, bottom() - content(), now);
                else drawGuide(p, left, content(), rail);
            }
        }
        drawStatus(p, now);
        super.extractRenderState(g, mx, my, delta);
    }

    private void drawHeader(Panel p) {
        if (view == View.LIST) {
            MarketTabs.render(p, x, y, w, prefs.english, ah() ? MarketTabs.Tab.BIN : MarketTabs.Tab.BAZAAR,
                    target -> {
                        switch (target) {
                            case BAZAAR, BIN -> tab(target == MarketTabs.Tab.BIN);
                            case FLIPS, TRENDS -> research(target, null);
                            case EVENTS -> minecraft.gui.setScreen(new CalendarScreen(session, this, this, null, null));
                            case WORKSHOP -> minecraft.gui.setScreen(new WorkshopScreen(session, this, this, ""));
                            case PORTFOLIO -> minecraft.gui.setScreen(new PortfolioScreen(session, this, this));
                        }
                    }, () -> {
                        prefs.english = !prefs.english;
                        session.save();
                        show(View.LIST);
                    }, this::configure, this::onClose);
            return;
        }
        p.fill(x, y, w, 27, RAIL);
        p.fill(x, y + 26, w, 1, LINE);
        p.mark(x + 9, y + 7);
        p.text("§lSkyMargin", x + 29, y + 9, WHITE);
        int right = x + w;
        p.center(view == View.SETTINGS ? t("掃描設定", "Scan settings") : t("交易詳情", "Trade details"),
                x + w / 2 + 4, y + 9, GREEN);
        p.button(t("< 返回", "< Back"), right - 63, y + 4, 56, 18, false,
                () -> show(View.LIST), "Esc");
    }

    private void research(MarketTabs.Tab tab, Idea item) {
        minecraft.gui.setScreen(new ResearchScreen(session, this, tab, item));
    }

    void openList(boolean auction, String id) {
        session.auction = auction;
        view = View.LIST;
        starsOnly = false;
        scroll = 0;
        query = id;
        selectedKey = null;
        minecraft.gui.setScreen(this);
    }

    private void drawToolbar(Panel p) {
        int left = x + 7, top = y + 32;
        p.fill(left, top, searchWidth, 19, INPUT);
        p.fill(left, top + 18, searchWidth, 1, field.isFocused() ? GREEN : LINE);
        if (!query.isEmpty()) {
            p.button("x", left + searchWidth - 15, top + 2, 13, 15, false, () -> field.setValue(""), t("清除", "Clear"));
        }
        left += searchWidth + 4;
        p.button((w >= 410 ? t("本金  ", "Budget  ") : "$ ") + compact(prefs.budget), left, top,
                budgetWidth(), 19, false, this::configure, t("修改本金上限", "Edit budget cap"));
        left += budgetWidth() + 4;
        p.button((w >= 410 ? t("排序  ", "Sort  ") : "") + sortLabel(), left, top, sortWidth(), 19,
                true, this::sort, t("切換排序", "Cycle sorting"));
        left += sortWidth() + 4;
        p.button(starsOnly ? "★" : "☆", left, top, 20, 19, starsOnly, () -> {
            starsOnly = !starsOnly;
            resetFilter();
        }, t("只顯示已收藏而符合條件嘅項目", "Show matching favorites only"));
    }

    private void drawList(Panel p, long now) {
        int right = x + tableWidth - 11;
        int profit = right - (ah() ? 53 : 60);
        int roi = profit - 58;
        boolean quantity = tableWidth >= 365;
        int endName = roi - 46 - (quantity ? 46 : 0);
        int first = x + 28;
        int title = content() + 5;
        p.fill(x, content(), tableWidth, 17, TOP);
        p.clipped(t("物品", "Item") + "  " + rows.size(), first, title, endName - first, MUTED);
        if (quantity) p.right(t("數量", "Qty"), roi - 46, title, MUTED);
        p.right("ROI", roi, title, prefs.sort == Settings.Sort.RETURN ? GREEN : MUTED);
        p.right(t("淨賺", "Net"), profit, title, prefs.sort == Settings.Sort.PROFIT ? GREEN : MUTED);
        p.right(ah() ? t("成交樣本", "Sales") : t("估算 /h", "Est /h"), right, title,
                prefs.sort == Settings.Sort.SPEED ? GREEN : MUTED);
        if (!hasQuotes()) {
            empty(p, now);
            return;
        }
        Idea active = selection();
        for (int i = 0; i < visible && scroll + i < rows.size(); i++) {
            int index = scroll + i;
            Idea row = rows.get(index);
            int top = firstRow() + rowHeight * i;
            int line = top + (rowHeight - 19) / 2;
            boolean selected = active == row && (rail > 0 || selectedKey != null);
            boolean over = p.hover(x, top, tableWidth - 4, rowHeight);
            p.fill(x, top, tableWidth, rowHeight, over ? HOVER : selected ? ACTIVE : index % 2 == 0 ? BG : EVEN);
            if (selected) p.fill(x, top, 2, rowHeight, GREEN);
            boolean star = prefs.stars.contains(row.key());
            p.center(star ? "★" : "" + (index + 1), x + 14, top + (rowHeight - 8) / 2, star ? GOLD : MUTED);
            p.clipped(row.name(), first, line, endName - first - 1, WHITE);
            String quotes = compact(row.buy()) + " > " + compact(row.sell());
            if (!quantity) quotes += "  x" + compact(row.count());
            p.clipped(quotes, first, line + 11, endName - first, MUTED);
            int base = top + (rowHeight - 8) / 2;
            if (quantity) p.right(coins(row.count()), roi - 46, base, WHITE);
            p.right(percent(row.roi()), roi, base, row.roi() >= 20 ? GOLD : MUTED);
            p.right(compact(row.profit()), profit, base, GREEN);
            if (row.details() instanceof Idea.Lot lot) {
                p.right(lot.sales() == 0 ? t("只看叫價", "Ask only") : "" + lot.sales(), right, base,
                        lot.sales() == 0 ? GOLD : BLUE);
            } else {
                p.right(compact(row.hourly()), right, base, WHITE);
            }
            p.hit(x, top, tableWidth - 3, rowHeight, () -> select(row));
        }
        if (rows.size() > visible) {
            int track = visible * rowHeight;
            int thumb = Math.max(8, track * visible / rows.size());
            int pos = scroll * (track - thumb) / (rows.size() - visible);
            p.fill(x + tableWidth - 3, firstRow(), 2, track, LINE);
            p.fill(x + tableWidth - 3, firstRow() + pos, 2, thumb, MUTED);
        }
    }

    private void empty(Panel p, long now) {
        var state = data.lanes().get(ah() ? Hypixel.Feed.AUCTIONS : Hypixel.Feed.BAZAAR);
        int middle = x + tableWidth / 2;
        int top = (firstRow() + bottom()) / 2 - 14;
        String main, sub;
        if (data.blockedUntil() > now || state.failures() > 0) {
            main = data.blockedUntil() > now ? t("API 暫時限流", "API rate limit") : t("未能讀取市價", "Market unavailable");
            sub = t("自動重試  ", "Retry in  ") + age(Math.max(state.next(), data.blockedUntil()) - now);
        } else if (!data.usable(ah(), now)) {
            boolean stale = ah() ? data.auctions() != null : data.bazaar() != null;
            main = stale ? t("舊報價已隱藏", "Stale quotes hidden") :
                    ah() ? t("正在核對一口價拍賣", "Comparing BIN auctions") : t("正在讀取市場", "Reading Bazaar");
            sub = ah() && data.pages() > 0 ? data.scanned() + " / " + data.pages() + t(" 頁", " pages")
                    : t("等候 Hypixel 公開數據", "Waiting for Hypixel data");
            int length = Math.min(160, tableWidth - 50);
            p.fill(middle - length / 2, top + 32, length, 2, LINE);
            if (ah() && data.pages() > 0) {
                p.fill(middle - length / 2, top + 32, length * data.scanned() / data.pages(), 2, GREEN);
            } else {
                p.fill(middle - length / 2 + (int) ((now / 12) % (length - 25)), top + 32, 25, 2, GREEN);
            }
        } else {
            main = starsOnly ? t("暫時冇收藏項目符合條件", "No matching favorites") : t("暫時冇符合條件嘅項目", "No matching opportunities");
            sub = !query.isBlank() || starsOnly ? t("清除搜尋或收藏篩選再試", "Clear search or favorites to see more")
                    : ah() && prefs.soldOnly ? t("等候更多成交樣本，或調整篩選", "Collect more sales or adjust filters")
                    : t("可調整本金或時間上限", "Try changing the budget or time limit");
        }
        p.center(p.fit(main, tableWidth - 16), middle, top, WHITE);
        p.center(p.fit(sub, tableWidth - 16), middle, top + 15, MUTED);
    }

    private void drawGuide(Panel p, int left, int top, int size) {
        p.text(ah() ? "Auction House" : "Bazaar", left + 12, top + 15, GREEN);
        String[] lines = ah() ? new String[]{
                t("只比較同款、同數量嘅 BIN", "Compare identical BIN lots."),
                t("至少四個賣家，扣除上架費同稅", "4+ sellers, less fees and tax."),
                t("叫價未必等於成交價", "Asking prices may never sell.")}
                : new String[]{t("買單入貨，再掛賣單", "Buy order, then sell offer."),
                t("按七日成交量估算時間", "Time uses 7-day trade volume."),
                t("兩邊都要等成交", "Both legs take time to fill.")};
        for (int i = 0; i < lines.length; i++) p.clipped(lines[i], left + 12, top + 38 + 16 * i, size - 24, MUTED);
    }

    private void drawDetail(Panel p, Idea row, int left, int top, int size, int height, long now) {
        p.fill(left, top, size, height, RAIL);
        p.fill(left, top, 1, height, LINE);
        int inset = Math.max(10, (size - 350) / 2);
        int l = left + inset, r = left + size - inset;
        boolean major = height >= 250;
        int start = top + (major ? 14 : 7);
        p.clipped("§l" + row.name(), l, start, r - l - 43, WHITE);
        p.button(t("記帳", "Log"), r - 39, start - 3, 39, 14, false,
                () -> minecraft.gui.setScreen(EntryScreen.buy(session, this, this, row)),
                t("只記低你已完成嘅買入，唔會落單", "Log a completed purchase. No order is sent."));
        String sub = row.details() instanceof Idea.Lot lot ? lot.tier() + "  x" + row.count()
                : t("每轉  x", "Batch  x") + coins(row.count());
        p.text(sub, l, start + 13, MUTED);
        p.right("+" + percent(row.roi()), r, start + 13, row.roi() >= 20 ? GOLD : GREEN);
        int line = start + (major ? 34 : 26);
        int actions = top + height - (major ? 29 : 23);
        boolean expanded = height >= 222;
        int step = Math.clamp((actions - line - 15) / (expanded ? 12 : 10), 10, 19);
        if (row.details() instanceof Idea.Order order) {
            pair(p, l, r, line, t("買單單價", "Buy order /ea"), coins(row.buy()), BLUE);
            pair(p, l, r, line + step, t("賣單單價", "Sell offer /ea"), coins(row.sell()), BLUE);
            pair(p, l, r, line + step * 2, t("所需本金", "Capital"), coins(row.cost()), WHITE);
            pair(p, l, r, line + step * 3, t("賣出稅 ", "Tax ") + tax(order.tax()), "-" + coins(row.fees()), MUTED);
            pair(p, l, r, line + step * 4, t("每轉淨賺", "Net per batch"), "+" + coins(row.profit()), GREEN);
            pair(p, l, r, line + step * 5, t("估算每小時", "Est. coins/h"), compact(row.hourly()), GREEN);
            pair(p, l, r, line + step * 6, t("預計時間", "Est. time"), minutes(order.minutes()), WHITE);
            pair(p, l, r, line + step * 7, t("打和賣價", "Break-even /ea"), coins(order.breakEven()), WHITE);
            pair(p, l, r, line + step * 8, t("即賣情境", "Exit now"), coins(order.quickExit()), RED);
            pair(p, l, r, line + step * 9, t("每小時成交量", "Units/h"),
                    compact(order.sellsWeek() / 168.0) + " / " + compact(order.buysWeek() / 168.0), MUTED);
            if (expanded) {
                pair(p, l, r, line + step * 10, t("買賣盤深度", "Depth"),
                        compact(order.bidDepth()) + " / " + compact(order.askDepth()), MUTED);
                pair(p, l, r, line + step * 11, t("賣價跌 2% 後", "If ask falls 2%"),
                        (order.priceDropNet() > 0 ? "+" : "") + coins(order.priceDropNet()),
                        order.priceDropNet() < 0 ? RED : WHITE);
                if (p.hover(l, line + step * 10, r - l, step)) p.tip(t("最優價格 2% 以內嘅可見買單 / 賣單件數", "Visible bid / ask units within 2% of each best price."));
                if (p.hover(l, line + step * 11, r - l, step)) p.tip(t("假設入貨價不變，賣價跌 2% 後嘅整轉淨賺。", "Batch profit at the same cost and a 2% lower sell offer."));
            }
            if (p.hover(l, line + step * 8, r - l, step)) p.tip(t("假設全數即賣畀現時買單，已扣稅同滑價。", "Estimated instant-sale P/L after tax and visible slippage."));
            if (p.hover(l, line + step * 9, r - l, step)) p.tip(t("七日平均即賣 / 即買件數", "7-day average instant sells / instant buys, units per hour"));
            String note = row.roi() >= 20 ? t("差價大，留意價格波動", "Wide gap · check prices")
                    : t("掛單等成交  ·  假設佔 ", "Order fills  ·  Assumed ") + prefs.share + "%";
            p.clipped(note, l, actions - 12, r - l, row.roi() >= 20 ? GOLD : MUTED);
        } else if (row.details() instanceof Idea.Lot lot) {
            pair(p, l, r, line, t("整組買入", "Buy lot"), coins(row.buy()), BLUE);
            pair(p, l, r, line + step, t("第二低叫價", "Next BIN"), coins(lot.nextPrice()), WHITE);
            pair(p, l, r, line + step * 2, t("成交參考", "Sales ref."), lot.sales() == 0 ? "--" : coins(lot.soldReference()), WHITE);
            pair(p, l, r, line + step * 3, t("整組轉售", "Relist lot"), coins(row.sell()), BLUE);
            pair(p, l, r, line + step * 4, t("上架及時間費", "Listing + time"), "-" + coins(lot.listingFee() + lot.timeReserve()), MUTED);
            pair(p, l, r, line + step * 5, t("領款稅", "Claim tax"), "-" + coins(lot.claimTax()), MUTED);
            pair(p, l, r, line + step * 6, t("估算淨賺", "Est. net"), "+" + coins(row.profit()), GREEN);
            pair(p, l, r, line + step * 7, t("同款賣家", "Sellers"), "" + lot.profiles(), WHITE);
            pair(p, l, r, line + step * 8, t("成交 / 抽樣次數", "Sales / samples"), lot.sales() + " / " + lot.samples(), WHITE);
            pair(p, l, r, line + step * 9, t("剩餘時間", "Time left"), age(lot.ends() - now), MUTED);
            if (expanded) {
                pair(p, l, r, line + step * 10, t("所需本金", "Upfront cost"), coins(row.required()), WHITE);
                pair(p, l, r, line + step * 11, t("時間費預留", "Time reserve"), coins(lot.timeReserve()), MUTED);
            }
            String note = lot.sales() == 0 ? t("只看叫價，未見同款成交", "Asks only · no sale seen")
                    : t("成交只屬抽樣，請核對放盤", "Sample only · check listing");
            p.clipped(note, l, actions - 12, r - l, GOLD);
        }
        boolean star = prefs.stars.contains(row.key());
        int idWidth = row.isOrder() ? 0 : 28;
        int part = (r - l - 6 - idWidth) / 3;
        p.button(star ? t("★ 已藏", "★ Saved") : t("☆ 收藏", "☆ Save"), l, actions, part, 17, star,
                () -> favorite(row), null);
        p.button(t("走勢", "Chart"), l + part + 3, actions, part, 17, false,
                () -> research(MarketTabs.Tab.TRENDS, row), t("睇歷史價格", "See price history"));
        p.button(t("複製名", "Copy"), l + part * 2 + 6, actions, part, 17, false,
                () -> copy(row), row.id());
        if (row.details() instanceof Idea.Lot lot) {
            p.button("ID", r - 25, actions, 25, 17, false, () -> {
                minecraft.keyboardHandler.setClipboard(lot.auctionId());
                message(t("已複製拍賣 ID", "Auction ID copied"));
            }, t("複製拍賣 ID  ", "Copy auction ID  ") + lot.auctionId());
        }
    }

    private void pair(Panel p, int l, int r, int top, String label, String value, int color) {
        p.clipped(label, l, top, r - l - p.width(value) - 4, MUTED);
        p.right(value, r, top, color);
    }

    private void drawSettings(Panel p) {
        int left = optionsLeft();
        int value = optionValueX(), vw = optionValueWidth(), step = optionsStep(), top = optionsTop();
        int bHeight = Math.min(20, step - 2);
        p.text(t("本金上限", "Budget cap"), left, top + (step - 8) / 2, WHITE);
        int editTop = top + (step - bHeight) / 2;
        p.fill(value, editTop, vw, bHeight, INPUT);
        p.fill(value, editTop + bHeight - 1, vw, 1, Settings.parseBudget(budget) < 0 ? RED : field.isFocused() ? GREEN : LINE);
        if (p.hover(value, editTop, vw, bHeight)) p.tip(t("例如 500k、2.5m 或 1b", "Examples: 500k, 2.5m, 1b"));
        option(p, 1, t("Bazaar 每轉時限", "Bazaar time limit"), draft.minutes + " min",
                () -> draft.minutes = cycle(Settings.WINDOWS, draft.minutes),
                t("包括買入、賣出同 45 秒操作時間", "Includes both fills and 45 seconds for manual steps."));
        option(p, 2, t("估計成交佔比", "Assumed share"), draft.share + "%",
                () -> draft.share = cycle(Settings.SHARES, draft.share),
                t("假設攞到每邊幾多成交量，較低較保守", "Share of each side's flow. Lower values are more conservative."));
        option(p, 3, "Bazaar Flipper", "Lv " + draft.flipper + "   /   " + tax(1250 - draft.flipper * 125),
                () -> draft.flipper = (draft.flipper + 1) % 3,
                t("按自己嘅 Community Shop 等級設定", "Match your Community Shop upgrade."));
        boolean known = data.taxKnown(System.currentTimeMillis());
        String mode = switch (draft.taxMode) {
            case NORMAL -> t("一般稅率", "Normal tax");
            case QUAD -> "Derpy  x4";
            case AUTO -> t("自動", "Auto") + (known ? data.derpy() ? "  x4" : "  x1" : "  ? (x1)");
        };
        option(p, 4, t("市長稅率", "Mayor tax"), mode,
                () -> draft.taxMode = cycle(List.of(Settings.TaxMode.values()), draft.taxMode),
                t("自動模式未確認市長時會暫用一般稅率", "Auto uses normal tax until the mayor is known."));
        option(p, 5, t("BIN 時間費預留", "BIN time reserve"), coins(draft.reserve),
                () -> draft.reserve = cycle(Settings.RESERVES, draft.reserve),
                t("預留上架時長費用，實際金額請以遊戲為準", "Allowance for auction duration. Check the actual fee in game."));
        option(p, 6, t("BIN 成交篩選", "BIN evidence"), draft.soldOnly ? t("只顯示有成交", "Sales only") : t("包括叫價", "Include asks"),
                () -> draft.soldOnly = !draft.soldOnly, t("成交只涵蓋抽樣到嘅 30 分鐘內交易", "Only observed sales in the past 30 minutes."));
        int actionY = bottom() - 21;
        int half = optionsWidth() / 2;
        p.button((draftWatch ? t("背景更新  開", "Watch  ON") : t("背景更新  關", "Watch  OFF")),
                left, actionY, half - 2, 18, draftWatch, () -> draftWatch = !draftWatch,
                t("關閉面板後繼續更新 Bazaar 同成交樣本，離開世界即停", "Keep Bazaar and sales samples fresh until leaving this world."));
        p.button(t("套用設定", "Apply"), value + 2, actionY, vw - 2, 18, true, this::applySettings, "Enter");
    }

    private void option(Panel p, int index, String label, String text, Runnable action, String tooltip) {
        int gap = optionsStep(), top = optionsTop() + index * gap, bh = Math.min(20, gap - 2);
        p.clipped(label, optionsLeft(), top + (gap - 8) / 2, optionsWidth() / 2 - 5, WHITE);
        p.button(text, optionValueX(), top + (gap - bh) / 2, optionValueWidth(), bh, false, action, tooltip);
    }

    private void drawStatus(Panel p, long now) {
        int b = bottom(), l = x + 8, r = x + w - 8;
        p.fill(x, b, w, 21, RAIL);
        p.fill(x, b, w, 1, LINE);
        if (notice != null && now < noticeUntil) {
            p.clipped(notice, l, b + 7, w - 16, GREEN);
            return;
        }
        if (!session.saved) {
            p.clipped(t("未能儲存設定，今次仍然有效。", "Could not save preferences. Changes apply to this session."), l, b + 7, w - 16, RED);
            return;
        }
        if (view == View.SETTINGS) {
            p.clipped(t("本金可用 k / m / b。按 Esc 放棄修改。", "Use k / m / b. Press Esc to cancel."), l, b + 7, w - 16, MUTED);
            return;
        }
        var state = data.lanes().get(ah() ? Hypixel.Feed.AUCTIONS : Hypixel.Feed.BAZAAR);
        long updated = ah() ? data.auctions() == null ? 0 : data.auctions().oldest()
                : data.bazaar() == null ? 0 : data.bazaar().updated();
        boolean error = state.failures() > 0 || data.blockedUntil() > now;
        boolean stale = updated != 0 && !data.usable(ah(), now);
        String status;
        if (error) {
            status = (state.status() > 0 ? "HTTP " + state.status() : t("連線失敗", "Offline"))
                    + t("  重試 ", "  Retry ") + age(Math.max(state.next(), data.blockedUntil()) - now);
            if (updated != 0) status += "  ·  " + t("快取 ", "Cache ") + age(now - updated);
        } else if (ah() && data.pages() > 0) {
            status = t("掃描中 ", "Scanning ") + data.scanned() + "/" + data.pages()
                    + (updated != 0 ? "  ·  " + t("快取 ", "Cache ") + age(now - updated) : "");
        } else if (updated == 0) {
            status = t("連接市場中", "Connecting");
        } else {
            status = (ah() ? t("最舊報價 ", "Oldest ") : t("報價 ", "Quote ")) + age(now - updated)
                    + t(" 前", " ago");
            if (w > 515) status += "   /   " + t("再查 ", "Next ") + age(state.next() - now);
        }
        boolean unknown = prefs.taxMode == Settings.TaxMode.AUTO && !data.taxKnown(now);
        String tax = ah() ? (prefs.quad(data.derpyNow(now)) ? "Derpy x4" : t("已扣費", "After fees"))
                : t("稅 ", "Tax ") + tax(prefs.tax(data.derpyNow(now)));
        if (unknown) tax += " ?";
        if (ah() && data.lanes().get(Hypixel.Feed.ENDED).failures() > 0)
            tax = t("成交未更新", "Sales offline");
        String note = w > 450 ? t("估算不保證成交", "Estimates only") : t("估算", "Est.");
        String rightText = tax + "  ·  " + note;
        if (!ah() && w > 550) rightText = prefs.minutes + " min  ·  " +
                t("假設佔 ", "Share ") + prefs.share + "%  ·  " + rightText;
        if (session.watching) rightText = t("背景開", "Watch") + "  ·  " + rightText;
        int color = stale || error ? RED : updated == 0 || now - updated > 180_000 ? GOLD : GREEN;
        p.fill(l, b + 9, 4, 4, color);
        p.clipped(status, l + 9, b + 7, r - l - p.width(rightText) - 14, color);
        p.right(rightText, r, b + 7, unknown ? GOLD : MUTED);
        if (p.hover(l, b, w - 16, 20)) {
            p.tip(unknown ? t("未能確認市長，暫按一般稅率估算", "Mayor unknown. Normal tax assumed.")
                    : ah() ? t("分頁更新時間可能唔同，買前請核對叫價", "Pages can be from different minutes. Recheck the BIN.")
                    : t("成交時間按七日均量估算。按設定修改佔比。", "Time uses 7-day volumes. Change your assumed share in Setup."));
        }
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        for (int i = hits.size() - 1; i >= 0; i--) {
            Area hit = hits.get(i);
            if (hit.contains(event.x(), event.y())) {
                clearFocus();
                hit.action().run();
                return true;
            }
        }
        if (super.mouseClicked(event, doubleClick)) return true;
        if (field != null && event.x() >= field.getX() - 6 && event.x() < field.getX() + field.getWidth() + 6
                && event.y() >= field.getY() - 5 && event.y() < field.getY() + 15) {
            setFocused(field);
            return true;
        }
        clearFocus();
        return false;
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (view == View.LIST && vertical != 0) {
            scroll -= (int) Math.copySign(Math.max(1, Math.ceil(Math.abs(vertical))), vertical);
            clampScroll();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == GLFW_KEY_ESCAPE) {
            if (view != View.LIST) show(View.LIST);
            else if (field.isFocused()) clearFocus();
            else onClose();
            return true;
        }
        if (key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER) {
            if (view == View.SETTINGS) applySettings();
            else if (view == View.LIST && selection() != null) {
                clearFocus();
                selectedKey = selection().key();
                show(View.DETAIL);
            }
            return true;
        }
        if (field != null && field.isFocused()) return super.keyPressed(event);
        if (session.key.matches(event)) {
            onClose();
            return true;
        }
        if (view == View.LIST) {
            if (key == GLFW_KEY_F && event.hasControlDownWithQuirk()) {
                setFocused(field);
                return true;
            }
            if (key == GLFW_KEY_LEFT || key == GLFW_KEY_RIGHT) {
                if (ah() && key == GLFW_KEY_RIGHT) DeskScreen.open(session, this, MarketTabs.Tab.FLIPS);
                else if (!ah() && key == GLFW_KEY_LEFT) DeskScreen.open(session, this, MarketTabs.Tab.PORTFOLIO);
                else tab(key == GLFW_KEY_RIGHT);
                return true;
            }
            if ((key == GLFW_KEY_UP || key == GLFW_KEY_DOWN) && !rows.isEmpty()) {
                int index = Math.clamp(rows.indexOf(selection()) + (key == GLFW_KEY_DOWN ? 1 : -1), 0, rows.size() - 1);
                selectedKey = rows.get(index).key();
                if (index < scroll) scroll = index;
                if (index >= scroll + visible) scroll = index - visible + 1;
                return true;
            }
        }
        return super.keyPressed(event);
    }
}
