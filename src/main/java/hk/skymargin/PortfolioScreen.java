package hk.skymargin;

import static hk.skymargin.Numbers.*;
import static hk.skymargin.Panel.*;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.screens.Screen;

/** A local, opt-in ledger with an indicative portfolio, not a connection to the player's purse. */
final class PortfolioScreen extends DeskScreen {
    private enum View { HOME, HOLDINGS, PLAN, JOURNAL, RESULTS }
    private View view = View.HOME;
    private Ledger.State state;
    private Capital.Value value;
    private Capital.Plan plan;
    private boolean strict = true;
    private int index, split, stride;
    private int sales, wins, atGoal, atRisk;
    private long day, week, month;
    private long confirmAt;
    private List<Long> curve = List.of();
    private List<Performance.Result> results = List.of();
    private int days = 30;
    private boolean byRoi;
    private String selected = "";

    PortfolioScreen(SkyMargin.Session session, MarketScreen root, Screen parent) {
        super(session, root, parent, MarketTabs.Tab.PORTFOLIO);
    }
    void afterEntry(Ledger.Action action) {
        index = scroll = 0;
        selected = "";
        expanded = false;
        view = switch (action) {
            case DEPOSIT, WITHDRAW -> View.HOME;
            case BUY, MARK -> View.HOLDINGS;
            case SELL -> View.JOURNAL;
        };
        if (action == Ledger.Action.BUY) index = Math.max(0, ledger.state().lots().size() - 1);
    }
    private String tabName(View dest) {
        return switch (dest) {
            case HOME -> t("總覽", "Home");
            case HOLDINGS -> t("持倉", "Lots");
            case PLAN -> t("分配", "Plan");
            case JOURNAL -> t("流水", "Log");
            case RESULTS -> t("實績", wide() ? "Results" : "P/L");
        };
    }
    private String actionName(Ledger.Action action) {
        return switch (action) {
            case DEPOSIT -> t("入金", "Deposit");
            case WITHDRAW -> t("出金", "Withdraw");
            case BUY -> t("買入", "Buy");
            case SELL -> t("賣出", "Sell");
            case MARK -> t("估值", "Mark");
        };
    }
    private void show(View next) {
        view = next;
        index = scroll = 0;
        selected = "";
        expanded = false;
        confirmAt = 0;
        redraw();
    }
    @Override void setup() {
        split = w * 45 / 100;
        stride = wide() ? 30 : 25;
        visible = Math.max(1, (bottom - top - 44) / stride);
    }
    @Override int count() {
        return switch (view) {
            case HOME -> 0;
            case PLAN -> plan.picks().size();
            case HOLDINGS -> value.rows().size();
            case JOURNAL -> state.lines().size();
            case RESULTS -> results.size();
        };
    }
    @Override int current() { return index; }
    @Override void choose(int i, boolean enter) {
        if (i < 0 || i >= count()) return;
        index = i;
        confirmAt = 0;
        if (view == View.PLAN) selected = plan.picks().get(i).id();
        reveal(i);
        if (enter && !wide() && !expanded) { expanded = true; redraw(); }
    }

    @Override void update(long now) {
        state = ledger.state();
        if (view == View.RESULTS) results = Performance.rank(state, now, days, byRoi);
        value = Capital.value(state, market, prefs, now);
        if (view == View.PLAN || view == View.HOME) {
            plan = Capital.allocate(state, market, prefs, now, strict);
            if (!selected.isEmpty()) for (int i = 0; i < plan.picks().size(); i++) {
                if (selected.equals(plan.picks().get(i).id())) { index = i; break; }
            }
        }
        if (view == View.HOME) {
            day = state.realizedSince(now - EventBook.DAY);
            week = state.realizedSince(now - 7L * EventBook.DAY);
            month = state.realizedSince(now - 30L * EventBook.DAY);
            sales = wins = atGoal = atRisk = 0;
            var points = new ArrayList<Long>();
            points.add(0L);
            long cumulative = 0;
            for (var row : state.lines()) if (row.entry().action() == Ledger.Action.SELL) {
                if (row.profit() > 0) wins++;
                sales++;
                cumulative += row.profit();
                points.add(cumulative);
            }
            curve = List.copyOf(points.subList(Math.max(0, points.size() - 61), points.size()));
            for (var pos : value.rows()) if (pos.known()) {
                if (pos.roi() >= prefs.takeProfit) atGoal++;
                if (pos.roi() <= -prefs.stopLoss) atRisk++;
            }
        }
        index = Math.clamp(index, 0, Math.max(0, count() - 1));
        if (count() == 0) expanded = false;
        if (index > 0 && scroll == 0 && view == View.HOLDINGS && index >= visible) reveal(index);
    }

    @Override String footer(long now) {
        if (ledger.protectedFile()) return (ledger.usingBackup() ? t("備份  ·  ","Backup  ·  ") : "") +
                EntryScreen.problem(Ledger.Error.PROTECTED, prefs.english);
        if (view == View.RESULTS) return t("實績按本機賣出記錄統計，唔包括未賣出嘅貨。", "Based on logged sales only. Open stock is excluded.");
        return view == View.JOURNAL ? t("只儲存喺呢個 Modrinth 設定檔，最新一筆可以撤銷。", "Local to this installation. Only the newest entry can be undone.") :
                super.footer(now) + (wide() ? t("   ·   手動記帳，唔會自動落單", "   ·   Manual journal only") : "");
    }
    private void fund(boolean add) { minecraft.gui.setScreen(EntryScreen.funding(session, root, this, add)); }
    private void tabs(Panel p) {
        int a = y + 32;
        int l = x + 7;
        int size = wide() ? Math.min(62, (w - 254) / 5) : Math.min(50, (w - 155) / 5);
        for (var key : View.values()) {
            p.button(tabName(key), l, a, size, 19, key == view, () -> show(key), null);
            l += size + 3;
        }
        int width = wide() ? 72 : 40;
        int u = right - 7 - width;
        p.button(wide() ? t("+ 記買入","+ Log buy") : t("記買入","+ Log"), u, a, width, 19, false,
                () -> record("", "", false, 1, 0), t("記低已買入嘅物品同實際成本","Log a completed purchase and its actual cost"));
        p.button(wide() ? t("- 出金","- Withdraw") : t("出金","Out"), u - width - 3, a, width, 19, false,
                () -> fund(false), t("記錄抽走嘅本金","Log a withdrawal"));
        p.button(wide() ? t("+ 入金","+ Deposit") : t("入金","In"), u - 2 * width - 6, a, width, 19, state.empty(),
                () -> fund(true), t("只係記帳，唔會轉移金幣","Record coins in your ledger only"));
    }
    private void adjust(int i) {
        switch (i) {
            case 0 -> prefs.cashReserve = cycle(prefs.cashReserve, 0, 10, 20, 30, 50);
            case 1 -> prefs.itemLimit = cycle(prefs.itemLimit, 10, 20, 25, 33, 50, 100);
            case 2 -> prefs.slots = cycle(prefs.slots, 1, 3, 5, 8);
            case 3 -> prefs.takeProfit = cycle(prefs.takeProfit, 2, 5, 10, 15, 20, 30);
            case 4 -> prefs.stopLoss = cycle(prefs.stopLoss, 2, 5, 10, 15, 20, 30);
            default -> throw new IllegalArgumentException();
        }
        session.save();
        refresh(true);
    }
    private void controls(Panel p, int l, int r, int a, boolean small) {
        String[] tips = {t("最低現金儲備佔帳面本金比例","Minimum cash as a share of book capital"),
                t("同一物品嘅總成本上限，會扣除持倉","Cost limit per item including open lots"),
                t("同一輪建議最多買幾種貨","Maximum distinct proposals per round"),
                t("扣費後目標回報率","Target gain after fees"),
                t("估計損失到此水平時標紅","Flag estimated losses at this level")};
        String[] labels = small ? new String[]{t("留","R"),t("限","Cap"),t("種","N"),t("盈","+"),t("蝕","-")} :
                new String[]{t("現金儲備","Reserve"),t("單項上限","Per item"),t("候選數量","Slots"),t("目標回報","Target"),t("虧損提示","Loss flag")};
        int[] limits = {prefs.cashReserve, prefs.itemLimit, prefs.slots, prefs.takeProfit, prefs.stopLoss};
        int step = (r - l + 3) / 5;
        for (int i = 0; i < 5; i++) {
            final int j = i;
            String shown = limits[i] + (i == 2 ? "" : "%");
            p.button(labels[i] + " " + shown, l + step * i, a, step - 3, 19, false, () -> adjust(j), tips[i]);
        }
    }
    private void card(Panel p, int l, int a, int width, String title, long n, int color, boolean known) {
        p.fill(l, a, width, 36, RAIL);
        p.clipped(title, l + 6, a + 6, width - 12, MUTED);
        String text = known ? money(n) : "—";
        String shown = p.width(text) < width - 11 ? text : shortMoney(n);
        p.clipped(shown, l + 6, a + 21, width - 12, color);
        if (!shown.equals(text) && p.hover(l, a, width, 36)) p.tip(text);
    }

    private void home(Panel p) {
        int l = x + 7, r = right - 7, a = top + 2, size = (r - l + 4) / 4;
        card(p, l, a, size - 4, t("現金","Cash"), state.cash(), WHITE, true);
        card(p, l + size, a, size - 4, t("持倉成本","Cost"), state.cost(), BLUE, true);
        card(p, l + size * 2, a, size - 4, wide() ? t("已實現盈虧","Realized P/L") : t("已實現","Realized"),
                state.realized(), tint(state.realized()), true);
        card(p, l + size * 3, a, size - 4, wide() ? t("浮動盈虧 · 已估值","Open P/L · priced") : t("浮動","Open P/L"),
                value.floating(), tint(value.floating()), value.pricedCost() > 0);
        a += 43;
        long base = state.base(), available = plan.available();
        String freeLabel = plan.simulated() ? t("模擬可用","Sim budget") : t("可用現金","Available");
        String target = t("達標 ","Target ") + atGoal + t("    風險 ","    Risk ") + atRisk +
                t("    待估 ","    Unpriced ") + value.missing();
        if (!wide() || bottom - top < 243) {
            int mid = (l + r) / 2;
            line(p, l, mid - 6, a, freeLabel, shortMoney(available), GREEN);
            line(p, mid + 5, r, a, t("預留","Keep"), shortMoney(plan.retained()), GOLD);
            line(p, l, mid - 6, a + 15, t("近 7 日","7d"), signedMoney(week), tint(week));
            line(p, mid + 5, r, a + 15, t("已賣出","Sales"), Integer.toString(sales), WHITE);
            p.clipped(state.empty() ? t("先入金記帳，未入金前用設定本金試算。","Log a deposit or try Plan with a simulated budget.") :
                    target, l, a + 34, r - l, GOLD);
            controls(p, l, r, bottom - 48, true);
            p.button(t("查看分配","See plan"), mid + 2, bottom - 24, r - mid - 2, 19, true, () -> show(View.PLAN), null);
            p.button(state.empty() ? t("記錄本金","Log deposit") : t("查看持倉","View lots"), l, bottom - 24, mid - l - 2,
                    19, false, () -> { if (state.empty()) fund(true); else show(View.HOLDINGS); }, null);
            return;
        }
        int mid = (l + r) / 2;
        int end = bottom - 56;
        p.fill(l, a, mid - l - 3, end - a, RAIL);
        p.fill(mid + 2, a, r - mid - 2, end - a, RAIL);
        int lo = l + 9, hi = mid - 12;
        int gap = Math.clamp((end - a - 35) / 9, 12, 18);
        p.text(t("資金分佈","Capital"), lo, a + 9, GREEN);
        p.right(state.empty() ? t("未入金 · 模擬","Simulation") : t("本機帳簿","Local journal"), hi, a + 9, GOLD);
        int u = a + 28;
        line(p, lo, hi, u, t("淨入金","Net deposits"), money(state.funded()), WHITE); u += gap;
        line(p, lo, hi, u, t("估計總資產","Est. equity"),
                value.missing() > 0 ? t("待估值","Incomplete") : money(state.cash() + value.proceeds()), value.missing() > 0 ? GOLD : WHITE); u += gap;
        line(p, lo, hi, u, freeLabel, money(available), GREEN); u += gap;
        line(p, lo, hi, u, t("現金儲備目標","Cash reserve target"), money(plan.retained()), GOLD); u += gap;
        line(p, lo, hi, u, t("單項成本上限","Limit per item"), money(plan.limit()), BLUE); u += gap;
        long total = plan.simulated() ? prefs.budget * 10 : base;
        int width = hi - lo;
        int held = total > 0 ? (int) (width * (double) state.cost() / total) : 0;
        int usable = total > 0 ? (int) (width * (double) available / total) : 0;
        p.fill(lo, u + 1, width, 5, INPUT);
        if (total > 0) p.fill(lo, u + 1, width, 5, GOLD);
        p.fill(lo, u + 1, held, 5, BLUE);
        p.fill(hi - usable, u + 1, usable, 5, GREEN);
        if (p.hover(lo, u - 2, width, 10)) p.tip(t("持倉成本 / 保留及未分配現金 / 可用本金","Cost / retained and unused cash / available"));
        u += gap;
        p.clipped(state.empty() ? t("先入金記帳，分配頁可先試算。", "Deposit to start or try a simulated plan.") : target,
                lo, u, hi - lo, atRisk > 0 ? RED : MUTED);
        if (u + 30 < end)
            p.clipped(state.empty() ? t("模擬本金  ","Simulated capital  ") + money(prefs.budget * 10) :
                    t("已估值批次  ","Priced lots  ") + (value.rows().size() - value.missing()) + " / " + value.rows().size(),
                    lo, u + 16, hi - lo, MUTED);

        lo = mid + 12; hi = r - 10; u = a + 28;
        p.text(t("已實現回報","Realized results"), lo, a + 9, GREEN);
        p.right(t("賣出 ","Sales ") + sales, hi, a + 9, WHITE);
        line(p, lo, hi, u, t("過去 24 小時","Last 24 hours"), signedMoney(day), tint(day)); u += gap;
        line(p, lo, hi, u, t("過去 7 日","Last 7 days"), signedMoney(week), tint(week)); u += gap;
        line(p, lo, hi, u, t("過去 30 日","Last 30 days"), signedMoney(month), tint(month)); u += gap;
        line(p, lo, hi, u, t("賺錢交易比例","Profitable sales"), sales == 0 ? "—" : percent(100.0 * wins / sales), WHITE);
        u += gap;
        p.clipped(t("累計盈虧 · 最近 60 筆賣出","Cumulative P/L · last 60 sales"), lo, u, hi - lo, MUTED);
        if (end - u > 26) graph(p, lo, u + 13, hi, end - 9);
        controls(p, l, r, bottom - 49, false);
        int each = (r - l - 8) / 3;
        p.button(t("查看持倉","Open positions"), l, bottom - 24, each, 19, false, () -> show(View.HOLDINGS), null);
        p.button(t("試算資金分配","Allocation plan"), l + each + 4, bottom - 24, each, 19, true, () -> show(View.PLAN), null);
        p.button(state.empty() ? t("記錄第一筆本金","Log first deposit") : t("查看交易流水","Trade journal"), l + each * 2 + 8, bottom - 24, each, 19,
                state.empty(), () -> { if (state.empty()) fund(true); else show(View.JOURNAL); }, null);
    }
    private void graph(Panel p, int l, int a, int r, int b) {
        p.fill(l, a, r - l, b - a, INPUT);
        if (curve.size() < 2) {
            p.center(t("賣出後顯示盈虧","Log a sale to see results"), (l + r) / 2, (a + b) / 2 - 4, MUTED);
            return;
        }
        long low = java.util.Collections.min(curve), high = java.util.Collections.max(curve);
        boolean labels = b - a >= 36;
        int start = l + (labels ? 54 : 5), end = r - 5, u = a + (labels ? 6 : 3), v = b - (labels ? 7 : 4);
        if (low == high) { low--; high++; }
        if (labels) {
            p.right(shortMoney(high), start - 6, u - 3, MUTED);
            p.right(shortMoney(low), start - 6, v - 4, MUTED);
            p.fill(start, u, end - start, 1, LINE);
            p.fill(start, v, end - start, 1, LINE);
        }
        double factor = (double) (v - u) / (high - low);
        if (low < 0 && high > 0) p.fill(start, u + (int)(high * factor), end - start, 1, LINE);
        int prevX = start, prevY = 0;
        for (int i = 0; i < curve.size(); i++) {
            long profit = curve.get(i);
            int px = start + i * (end - start) / (curve.size() - 1);
            int py = u + (int) Math.round((high - profit) * factor);
            if (i > 0) {
                int color = tint(profit - curve.get(i - 1));
                int y0 = prevY;
                for (int xx = prevX + 1; xx <= px; xx++) {
                    int yy = prevY + (py - prevY) * (xx - prevX) / (px - prevX);
                    p.fill(xx, Math.min(y0, yy), 1, Math.abs(y0 - yy) + 1, color);
                    y0 = yy;
                }
            }
            if (curve.size() < 16 || i == curve.size() - 1) p.fill(px - 1, py - 1, 3, 3, WHITE);
            int step = (end - start) / (curve.size() - 1);
            if (p.hover(px - step / 2, a, step + 1, b - a))
                p.tip("#" + (sales - curve.size() + i + 1) + "   " + signedMoney(profit));
            prevX = px; prevY = py;
        }
    }

    private Ledger.Line past(int i) { return state.lines().get(state.lines().size() - 1 - i); }
    private String flag(Capital.Position pos) {
        if (!pos.known()) return t("待估值","Unpriced");
        if (pos.roi() >= prefs.takeProfit) return t("達標","Target");
        if (pos.roi() <= -prefs.stopLoss) return t("虧損提示","Loss flag");
        return t("持有","Open");
    }
    private void header(Panel p, long now) {
        int l = x + 7, r = right - 7;
        p.fill(x, top, w, 40, RAIL);
        if (expanded) {
            p.button(t("< 返回","< Back"), l, top + 2, 52, 16, false, this::back, null);
            l += 58;
        }
        int a = top + 6;
        switch (view) {
            case HOLDINGS -> {
                int button = wide() ? 117 : 73;
                p.clipped((wide() ? t("持倉成本  ","Open cost  ") : "") + shortMoney(state.cost()) +
                        t("    待估值  ", "    Unpriced  ") + value.missing(), l, a, r - l - button - 4, WHITE);
                String alert = prefs.positionAlerts ? t("提示 開","Alerts on") : t("提示 關","Alerts off");
                p.button((wide() ? "BZ  " : "") + alert, r - button, top + 2, button, 17, prefs.positionAlerts, () -> {
                    prefs.positionAlerts = !prefs.positionAlerts;
                    session.save();
                    notifyText(!prefs.positionAlerts ? t("已關閉持倉提示","Position alerts off") : session.watching ?
                            t("已有報價更新時檢查持倉","Watching incoming quotes") :
                            t("收新報價時提示，關面板後需另開背景更新","To watch while closed, enable Watch in Setup"));
                }, t("收到報價時提示達標或虧損，背景更新另設", "Notify on new quotes. Background refresh is separate."));
                p.clipped(t("扣費後目標  +","Gain target  +") + prefs.takeProfit +
                        t("%     虧損提示  -","%     Flag  -") + prefs.stopLoss + "%", x + 7, a + 17, w - 14, MUTED);
            }
            case PLAN -> {
                int btn = wide() ? 102 : 65;
                String title = (plan.simulated() ? t("模擬","Sim") : t("分配","Plan")) + "   " + shortMoney(plan.used()) +
                        " / " + shortMoney(plan.available());
                if (wide()) title += t("    預留 ","    Reserve ") + shortMoney(plan.retained()) +
                        t("    單項上限 ","    Limit ") + shortMoney(plan.limit());
                p.clipped(title, l, a, r - l - btn - 5, WHITE);
                p.button(strict ? t("穩健","Strict") : t("一般","Normal"), r - btn, top + 2, btn, 16, strict,
                        () -> { strict = !strict; selected = ""; index = scroll = 0; refresh(true); },
                        t("穩健只揀售價跌 2% 仍有淨利嘅買賣","Strict requires profit after a 2% drop in sale price"));
                String detail = t("預計淨利  ","Net  ") + shortMoney(plan.net()) +
                        t("    售價 -2%   ","    Sale -2%  ") + shortMoney(plan.stress());
                if (wide()) detail += t("     未用  ","     Remaining  ") + shortMoney(plan.available() - plan.used()) +
                        t("    買賣單需全部成交","    Assumes all orders fill");
                p.clipped(detail, x + 7, a + 17, w - 14, plan.stress() < 0 ? GOLD : GREEN);
            }
            case JOURNAL -> {
                int btn = 106;
                p.clipped(t("流水  ","Entries  ") + count() + (wide() ? t("    現金  ","    Cash  ") + money(state.cash()) : ""),
                        l, a, r - l - btn - 5, WHITE);
                p.clipped(t("最新排先   ·   以本機入帳時間計算","Newest first   ·   Recorded locally"), x + 7, a + 17, w - 14, MUTED);
                if (count() > 0 && !ledger.protectedFile())
                    p.button(now - confirmAt < 7500 ? t("確認撤銷 #","Undo #") + count() : t("撤銷最新一筆","Undo latest"),
                            r - btn, top + 3, btn, 19, now - confirmAt < 7500,
                            this::undo, t("只撤銷最新一筆，按兩次確認","Press twice to remove the latest entry"));
            }
            case RESULTS -> {
                p.button(days == 0 ? t("全部","All") : days + "d", r - 113, top + 2, 49, 17, true,
                        () -> { days = cycle(days,7,30,0); show(View.RESULTS); }, t("近 7 日、30 日、全部","7 days, 30 days or all"));
                p.button(byRoi ? "ROI" : t("淨利","Profit"), r - 61, top + 2, 61, 17, false,
                        () -> { byRoi = !byRoi; show(View.RESULTS); }, t("切換排序","Change ranking"));
                p.clipped(t("已賣物品  ","Markets  ") + count(), l, a, r - l - 120, WHITE);
                p.clipped(t("按市場同 ID 合併，成本已包括買入費用","Grouped by market and ID. Cost includes purchase fees."),
                        x + 7, a + 17, w - 14, MUTED);
            }
            default -> {}
        }
    }
    private void undo() {
        long now = System.currentTimeMillis();
        if (now - confirmAt >= 7500) { confirmAt = now; return; }
        if (now - confirmAt < 300) return;
        confirmAt = 0;
        var result = ledger.undo();
        if (result == Ledger.Error.NONE) {
            show(View.JOURNAL);
            notifyText(t("已撤銷最新記錄","Last entry undone"));
        } else notifyText(EntryScreen.problem(result, prefs.english));
    }
    private void drawList(Panel p) {
        int end = wide() ? x + split : right;
        for (int i = scroll; i < Math.min(count(), scroll + visible); i++) {
            int a = top + 42 + (i - scroll) * stride;
            row(p, x, a, end - x, stride, i);
            String name, sub, amount;
            int color;
            switch (view) {
                case HOLDINGS -> {
                    var pos = value.rows().get(i);
                    var lot = pos.lot();
                    name = lot.name() + "  ×" + lot.count();
                    sub = "#" + lot.no() + (lot.ah() ? "  BIN   " : "  BZ   ") + flag(pos) +
                            (pos.known() ? "  " + percent(pos.roi()) : "");
                    amount = pos.known() ? shortMoney(pos.pnl()) : "—";
                    color = pos.known() ? tint(pos.pnl()) : MUTED;
                }
                case PLAN -> {
                    var idea = plan.picks().get(i);
                    name = (i + 1) + "   " + idea.name();
                    sub = "×" + idea.count() + t("    成本  ","    Cost  ") + compact(idea.cost()) + "    " + percent(idea.roi());
                    amount = "+" + compact(idea.profit());
                    color = GREEN;
                }
                case JOURNAL -> {
                    var line = past(i);
                    var entry = line.entry();
                    name = actionName(entry.action()) + "   " + entry.name();
                    sub = "#" + (count() - i) + "    " + PriceChart.stamp(entry.time());
                    amount = entry.action() == Ledger.Action.MARK ? shortMoney(entry.gross()) :
                            (line.change() > 0 ? "+" : "") + shortMoney(line.change());
                    color = entry.action() == Ledger.Action.MARK ? BLUE : tint(line.change());
                }
                case RESULTS -> {
                    var stats = results.get(i);
                    name = (stats.ah() ? "BIN   " : "BZ   ") + stats.name();
                    sub = stats.trades() + t(" 筆    勝率 "," sales    Win ") + percent(stats.winRate()) +
                            "     ROI  " + percent(stats.roi());
                    amount = (stats.profit() > 0 ? "+" : "") + shortMoney(stats.profit());
                    color = tint(stats.profit());
                }
                default -> throw new IllegalStateException();
            }
            int left = x + 9, r = end - 10;
            p.clipped(name, left, a + 4, r - left - p.width(amount) - 7, WHITE);
            p.right(amount, r, a + 4, color);
            p.clipped(sub, left, a + stride - 11, r - left, MUTED);
        }
        bar(p, end, top + 42, visible * stride);
    }
    private void holding(Panel p, int l, int r, long now) {
        var pos = value.rows().get(index);
        var lot = pos.lot();
        int a = top + 48, gap = bottom - top >= 237 ? 16 : 11;
        boolean roomy = gap > 11;
        String flag = flag(pos);
        p.clipped(lot.name() + "   ×" + lot.count(), l, a, r - l - p.width(flag) - 8, WHITE);
        p.right(flag, r, a, pos.known() ? tint(pos.pnl()) : GOLD); a += gap;
        if (roomy) {
            p.clipped("#" + lot.no() + (lot.ah() ? "   BIN   " : "   BZ   ") + PriceChart.stamp(lot.time()) +
                    "   ·   " + age(now - lot.time()), l, a, r - l, MUTED); a += gap + 3;
        }
        line(p, l, r, a, lot.ah() ? t("整批成本","Lot cost") : t("平均成本 / 件","Avg. cost / unit"),
                Numbers.coins(lot.cost() / (10.0 * lot.count())), WHITE); a += gap;
        line(p, l, r, a, lot.ah() ? t("扣費後估值","Net mark") : t("整批即賣淨值","Net exit"),
                pos.known() ? money(pos.exit()) : "—", WHITE); a += gap;
        if (roomy && pos.known()) {
            line(p, l, r, a, t("估計賣出費用","Estimated fees"), money(pos.venueFee()), MUTED); a += gap;
        }
        line(p, l, r, a, t("浮動盈虧","Open P/L"), pos.known() ? signedMoney(pos.pnl()) + "   " + percent(pos.roi()) : "—",
                tint(pos.pnl())); a += gap;
        line(p, l, r, a, lot.ah() ? t("整批回本價","Break-even BIN") : t("回本單價","Break-even / unit"),
                money(pos.breakEven()), BLUE); a += gap;
        line(p, l, r, a, t("目標售價  +","Sell target  +") + prefs.takeProfit + "%", money(pos.goal()), GREEN); a += gap;
        if (roomy && bottom - a > 47) line(p, l, r, a, t("虧損提示線","Loss flag"), "-" + prefs.stopLoss + "%", GOLD);
        String hint = lot.ah() ? pos.known() ? t("手動估值有效至  ","Marked until  ") + PriceChart.stamp(lot.markedAt() + EventBook.DAY) :
                t("請輸入目前整批 BIN 估值，有效 24 小時。","Mark the full BIN lot. Expires after 24 h.") :
                pos.known() ? t("同一物品合併估值，按數量分攤。","Shared exit depth, allocated by units.") :
                        t("報價或整體買盤不足，暫不估值。","Price or combined bid depth unavailable.");
        p.clipped(hint, l, bottom - 36, r - l, MUTED);
        int size = (r - l - 6) / 3;
        p.button(t("走勢","Chart"), l, bottom - 22, size, 18, false, () -> focusAsset(lot.id(), lot.ah()), null);
        if (lot.ah()) p.button(t("手動估值","Mark BIN"), l + size + 3, bottom - 22, size, 18, false,
                () -> minecraft.gui.setScreen(EntryScreen.disposal(session, root, this, lot, true, 0)), null);
        else p.button(t("加倉","Add lot"), l + size + 3, bottom - 22, size, 18, false,
                () -> record(lot.id(), lot.name(), false, 1, 0), null);
        p.button(t("記賣出","Log sale"), l + 2 * size + 6, bottom - 22, size, 18, true,
                () -> minecraft.gui.setScreen(EntryScreen.disposal(session, root, this, lot, false, 0)),
                t("請輸入實際成交價，可記錄部分賣出","Enter actual sale and fees. Partial Bazaar sales supported"));
    }

    private void proposal(Panel p, int l, int r) {
        var idea = plan.picks().get(index);
        var order = (Idea.Order) idea.details();
        int a = top + 48, gap = bottom - top >= 249 ? 16 : 11;
        boolean big = gap > 11;
        p.clipped(idea.name() + "   ×" + idea.count(), l, a, r - l, WHITE); a += gap;
        line(p, l, r, a, t("掛買 → 掛賣","Bid → Offer"), coins(idea.buy()) + "  →  " + coins(idea.sell()), BLUE); a += gap;
        line(p, l, r, a, t("佔用本金","Cost"), coins(idea.cost()), WHITE); a += gap;
        line(p, l, r, a, t("估計淨利","Est. net"), coins(idea.profit()) + "   " + percent(idea.roi()), GREEN); a += gap;
        line(p, l, r, a, t("售價 -2%","Sale -2%"), coins(order.priceDropNet()), tint(order.priceDropNet())); a += gap;
        line(p, l, r, a, t("即賣盈虧","Quick exit"), coins(order.quickExit()), tint(order.quickExit())); a += gap;
        line(p, l, r, a, t("估計需時","Est. duration"), minutes(order.minutes()), WHITE); a += gap;
        if (big) {
            line(p, l, r, a, t("回本單價","Break-even / unit"), coins(order.breakEven()), BLUE); a += gap;
            line(p, l, r, a, t("估計稅項","Tax"), coins(idea.fees()), MUTED); a += gap;
            if (bottom - a >= 38) p.clipped(t("買賣單要排隊，未計競爭對手改價。","Queue and repricing can change results."), l, a, r - l, GOLD);
        }
        int size = (r - l - 3) / 2;
        p.button(t("查看走勢","Price chart"), l, bottom - 22, size, 18, false,
                () -> focusAsset(idea.id(), false), null);
        p.button(t("記錄買入","Log purchase"), l + size + 3, bottom - 22, size, 18, true,
                () -> minecraft.gui.setScreen(EntryScreen.buy(session, root, this, idea)), null);
    }
    private void journal(Panel p, int l, int r) {
        var row = past(index);
        var entry = row.entry();
        int a = top + 48, gap = bottom - top >= 235 ? 18 : 11;
        p.clipped("#" + (count() - index) + "    " + actionName(entry.action()) + "    " + PriceChart.stamp(entry.time()),
                l, a, r - l, BLUE); a += gap;
        if (!entry.id().isEmpty()) {
            p.clipped((entry.ah() ? "BIN   " : "BZ   ") + entry.name() + "  ×" + entry.count(), l, a, r - l, WHITE);
            a += gap;
            if (entry.lot() > 0) {
                line(p, l, r, a, t("對應買入批次","Purchase lot"), "#" + entry.lot(), WHITE); a += gap;
            }
        }
        line(p, l, r, a, t("總額","Gross"), money(entry.gross()), WHITE); a += gap;
        line(p, l, r, a, t("費用","Fees"), money(entry.fee()), MUTED); a += gap;
        line(p, l, r, a, t("現金變動","Cash flow"), signedMoney(row.change()), tint(row.change())); a += gap;
        if (entry.action() == Ledger.Action.SELL) {
            line(p, l, r, a, t("實際盈虧","Realized"), signedMoney(row.profit()), tint(row.profit())); a += gap;
        }
        line(p, l, r, a, t("記帳後結餘","Cash after"), money(row.cash()), WHITE);
    }
    private void performance(Panel p, int l, int r) {
        var stats = results.get(index);
        int a = top + 48, gap = Math.clamp((bottom - a - 24) / 9, 10, 17);
        boolean roomy = gap >= 14;
        p.clipped(stats.name() + (stats.ah() ? "   BIN" : "   BZ"),l,a,r-l,WHITE); a += gap;
        line(p,l,r,a,t("已實現淨利","Realized net"),signedMoney(stats.profit()) + "    " + percent(stats.roi()),tint(stats.profit())); a += gap;
        line(p,l,r,a,t("賣出數量","Sold"),stats.units() + (stats.ah() ? t(" 批"," lots") : t(" 件"," units")),WHITE); a += gap;
        line(p,l,r,a,t("賺錢筆數","Winners"),stats.winners() + " / " + stats.trades() + "    " + percent(stats.winRate()),BLUE); a += gap;
        line(p,l,r,a,t("已賣部分成本","Sold cost"),money(stats.cost()),WHITE); a += gap;
        line(p,l,r,a,t("銷售總額 / 費用","Gross / Fees"),money(stats.proceeds()) + " / " + money(stats.fees()),WHITE); a += gap;
        line(p,l,r,a,t("平均持貨時間","Avg. hold"),stats.meanHold() < 0 ? "—" : age(stats.meanHold()),WHITE); a += gap;
        if (roomy) {
            line(p,l,r,a,t("每筆平均淨利","Net per sale"),coins(stats.profit() / (10.0 * stats.trades())),tint(stats.profit())); a += gap;
            p.clipped(stats.ah() ? t("同 ID 會合併不同附魔、屬性同等級。","BIN totals combine upgrades and levels.") :
                    t("分批賣出每次計一筆，只計已賣成本。","Each partial sale counts once. Sold cost only."),l,a,r-l,MUTED);
        }
        p.button(t("查看價格走勢","Price chart"),l,bottom-22,r-l,18,false,() -> focusAsset(stats.id(),stats.ah()),null);
    }
    @Override void draw(Panel p, long now) {
        tabs(p);
        if (view == View.HOME) { home(p); return; }
        header(p, now);
        if (count() == 0) {
            String message = view == View.RESULTS ? t("呢段時間未有賣出記錄","No sales recorded for this period") :
                    view == View.JOURNAL ? t("暫時未有記錄","No journal entries yet") :
                    view == View.HOLDINGS ? t("暫時未有持倉","No open lots") :
                            plan.available() == 0 ? t("扣除現金儲備後冇可用本金","No cash above the reserve") :
                            quotes.isEmpty() ? t("等候市場更新","Waiting for fresh data") :
                                    t("暫無通過篩選嘅買賣","No orders passed these limits");
            p.center(message, x + w / 2, top + 62, GOLD);
            String tip = view == View.RESULTS ? t("揀其他時段，或到持倉記錄實際賣出。","Try another period or log a sale from Lots.") :
                    view == View.PLAN ? t("可調整總覽上限，或者等下一輪報價。","Adjust limits in Home or wait for new quotes.") :
                    t("先記錄本金，再記低真正成交嘅買入。","Log your starting cash, then your purchases.");
            p.center(p.fit(tip, w - 18), x + w / 2, top + 80, MUTED);
            p.button(state.empty() ? t("+ 入金","+ Deposit") : t("返回總覽","Home"), x + w / 2 - 47, top + 101, 94, 19,
                    true, () -> { if (state.empty()) fund(true); else show(View.HOME); }, null);
            return;
        }
        if (!expanded) {
            drawList(p);
            if (!wide()) return;
            split(p, x + split, top + 40);
        }
        int l = x + (wide() ? split : 0) + 9, r = right - 9;
        switch (view) {
            case HOLDINGS -> holding(p, l, r, now);
            case PLAN -> proposal(p, l, r);
            case JOURNAL -> journal(p, l, r);
            case RESULTS -> performance(p, l, r);
            default -> {}
        }
    }
}
