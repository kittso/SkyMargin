package hk.skymargin;

import static hk.skymargin.Numbers.*;
import static hk.skymargin.Panel.*;
import static hk.skymargin.Production.*;

import java.util.List;
import net.minecraft.client.gui.screens.Screen;

/** An ingredient-level comparison. All amounts are for one complete batch. */
final class WorkshopScreen extends DeskScreen {
    private Type type = Type.CRAFT;
    private int runs = 1, index, split, searchWidth, offset, lines;
    private boolean order, includeLoss, byReturn;
    private List<Plan> plans = List.of();
    private long capital;
    private String selected = "";

    WorkshopScreen(SkyMargin.Session session, MarketScreen root, Screen parent, String initialQuery) {
        super(session, root, parent, MarketTabs.Tab.WORKSHOP);
        query = initialQuery;
        includeLoss = !query.isBlank();
        if (includeLoss && Guide.INSTANCE.produces(query).stream().anyMatch(Guide.Recipe::forge)) type = Type.FORGE;
    }
    @Override void setup() {
        split = w * 47 / 100;
        visible = (bottom - top - 41) / 24;
        searchWidth = wide() ? Math.min(199, w - 409) : Math.min(125, w - 210);
        findBox(searchWidth);
    }
    @Override int count() { return plans.size(); }
    @Override int current() { return index; }
    @Override void resetSearch() { selected = ""; offset = 0; index = scroll = 0; }
    @Override void choose(int i, boolean enter) {
        if (i < 0 || i >= count()) return;
        index = i;
        selected = plans.get(i).id();
        offset = 0;
        reveal(i);
        if (enter && !wide() && !expanded) { expanded = true; redraw(); }
    }
    @Override void update(long now) {
        capital = Capital.available(ledger.state(), prefs);
        plans = rank(type, runs, order, includeLoss, byReturn, query, market, prefs, now, capital);
        index = 0;
        if (!selected.isEmpty()) for (int i = 0; i < plans.size(); i++)
            if (plans.get(i).id().equals(selected)) { index = i; break; }
        if (plans.isEmpty() && expanded) { expanded = false; }
        if (plans.isEmpty() || !selected.equals(plans.get(index).id())) offset = 0;
    }
    private void rerank() { resetSearch(); refresh(true); }
    private String mode(Type value) {
        return switch (value) {
            case CRAFT -> t("合成","Craft");
            case FORGE -> t("鍛造","Forge");
            case NPC -> "NPC";
        };
    }
    private String method() {
        return type == Type.NPC ? (order ? t("掛買單","Bid") : t("即買","Buy now")) :
                (order ? t("掛賣單","Offer") : t("即賣","Sell now"));
    }
    private String metric() {
        return byReturn ? "ROI" : type == Type.FORGE ? t("每小時","Per h") : t("淨利","Profit");
    }
    @Override String footer(long now) {
        return super.footer(now) + (wide() ? "   ·   " + t("按可見盤量試算，先核實解鎖同限額", "Check recipes and limits before trading") : "");
    }
    @Override int sources(Panel p, int r) {
        return source(p, r, "NEU", "https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO");
    }
    private void controls(Panel p) {
        int a = y + 32;
        if (expanded) {
            p.button(t("< 返回","< Back"), x + 7, a, 54, 19, false, this::back, null);
            p.text(mode(type) + "   " + method() + "   ×" + runs, x + 71, a + 5, GREEN);
            return;
        }
        int l = x + 11 + searchWidth, size = wide() ? 53 : 29;
        if (wide()) {
            for (var value : Type.values()) {
                p.button(mode(value), l, a, size, 19, type == value, () -> {
                    type = value; runs = 1; order = false; rerank();
                }, null);
                l += size + 3;
            }
        } else {
            p.button(mode(type), l, a, 40, 19, true, () -> {
                type = Type.values()[(type.ordinal() + 1) % 3]; runs = 1; order = false; rerank();
            }, t("合成 / 鍛造 / NPC","Craft / Forge / NPC"));
            l += 43;
        }
        int methodW = wide() ? 67 : 50;
        p.button(method(), l, a, methodW, 19, order, () -> { order = !order; rerank(); },
                type == Type.NPC ? t("即買或掛買單，再賣畀 NPC", "Instant buy or post a bid, then sell to the NPC") :
                        t("材料一律即買，成品可即賣或掛賣單", "Instant-buy inputs. Sell now or post an offer"));
        l += methodW + 3;
        int batchW = wide() ? 52 : 41;
        p.button("×" + runs, l, a, batchW, 19, false, () -> {
            runs = type == Type.CRAFT ? cycle(runs, 1, 10, 64) : type == Type.NPC ? cycle(runs, 1, 64, 640, 6400) : 1;
            rerank();
        }, type == Type.FORGE ? t("每個爐位只計一件配方", "One recipe per forge slot") : t("更改批量", "Change batch size"));
        l += batchW + 3;
        int only = wide() ? 61 : 43;
        p.button(includeLoss ? t("全部","All") : order ? "≤" + prefs.minutes + "m" : t("有賺","Gains"), l, a, only, 19, !includeLoss,
                () -> { includeLoss = !includeLoss; rerank(); },
                t("預設只睇預算時間內嘅正回報，鍛造時間另計。全部包括慢單同虧損。", "Filter uses time budget excluding forge time. All includes slow orders and losses."));
        if (wide() && right - (l + only) >= 65 && !query.isBlank())
            p.button(t("清除","Clear"), l + only + 3, a, 52, 19, false,
                    () -> { query = ""; resetSearch(); redraw(); }, null);
    }
    @Override void draw(Panel p, long now) {
        controls(p);
        if (!expanded) {
            int r = wide() ? x + split : right;
            p.fill(x, top, r - x, 21, RAIL);
            p.clipped(mode(type) + "   " + plans.size() + "   ·   " +
                    (ledger.state().empty() ? t("模擬 ", "Sim ") : t("可用 ", "Free ")) + shortMoney(capital),
                    x + 8, top + 6, r - x - 75, BLUE);
            p.button(metric(), r - 64, top + 2, 58, 17, true, () -> { byReturn = !byReturn; rerank(); },
                    t("按淨利或回報率排序","Rank by earnings or ROI"));
            p.text(t("成品 / 件數", "Item / Qty"), x + 8, top + 27, MUTED);
            p.right(t("成本","Cost"), r - 84, top + 27, MUTED);
            p.right(metric(), r - 10, top + 27, MUTED);
            if (plans.isEmpty()) {
                p.clipped(capital <= 0 ? t("可用本金不足", "No spending room") : quotes.isEmpty() ?
                        t("載入市場報價中", "Waiting for market data") :
                        t("暫無符合條件嘅交易", "No matching trades"), x + 8, top + 53, r - x - 16, GOLD);
                p.clipped(t("試下「全部」、減少批量或清除搜尋。", "Try All, a smaller batch or clear the filter."),
                        x + 8, top + 70, r - x - 16, MUTED);
                if (!query.isBlank()) p.button(t("清除搜尋","Clear filter"), x + 8, top + 90, 80, 18, false,
                        () -> { query = ""; resetSearch(); redraw(); }, null);
            }
            for (int i = scroll; i < Math.min(count(), scroll + visible); i++) {
                Plan plan = plans.get(i);
                int a = top + 40 + (i - scroll) * 24;
                row(p, x, a, r - x, 24, i);
                p.clipped(plan.name(), x + 8, a + 3, r - x - 155, WHITE);
                p.text("×" + plan.count() + "   " + (byReturn ? shortMoney(plan.net()) : percent(plan.returnPct())),
                        x + 8, a + 14, MUTED);
                p.right(shortMoney(plan.cost()), r - 84, a + 8, WHITE);
                p.right(byReturn ? percent(plan.returnPct()) : type == Type.FORGE ? compact(plan.hourly()) :
                        shortMoney(plan.net()), r - 10, a + 8, tint(plan.net()));
            }
            bar(p, r, top + 40, visible * 24);
            if (!wide()) return;
            split(p, r, top);
        }
        if (!plans.isEmpty()) detail(p, x + (wide() ? split : 0) + 10, right - 10, plans.get(index));
        else if (wide()) {
            p.text(t("成本點計？", "How prices work"), x + split + 12, top + 13, GREEN);
            String[] notes = {t("材料或成品欠缺報價、盤量不足都會略過。", "Missing prices or insufficient depth are skipped."),
                    t("掛單等候時間按近七日成交量估算。", "Order time uses seven-day volume."),
                    t("保留現金同本金上限會限制每批成本。", "Budget and cash reserve limit each batch."),
                    t("NPC 價由官方物品資料提供。", "NPC prices come from the item API.")};
            for (int i = 0; i < notes.length; i++) p.clipped(notes[i], x + split + 12, top + 40 + 18 * i,
                    w - split - 20, MUTED);
        }
    }

    private void detail(Panel p, int l, int r, Plan plan) {
        boolean roomy = bottom - top >= 237;
        int a = top + 7, gap = roomy ? 14 : 11;
        String batch = "×" + plan.count();
        p.clipped(plan.name(), l, a, r - l - p.width(batch) - 6, WHITE);
        p.right(batch, r, a, BLUE);
        a += roomy ? 19 : 12;
        if (roomy) {
            line(p, l, r, a, method() + "   ·   " + t("每件售價","Unit sale"),
                    coins(plan.gross() / (10.0 * plan.count())), WHITE);
            a += gap;
        }
        line(p, l, r, a, t("總成本","Total input"), money(plan.cost()), WHITE); a += gap;
        line(p, l, r, a, t("總收入 / 稅","Gross / Tax"), money(plan.gross()) + "  /  " + money(plan.fees()), WHITE); a += gap;
        p.fill(l - 3, a - 1, r - l + 6, gap, plan.net() > 0 ? ACTIVE : INPUT);
        line(p, l, r, a + 1, t("每批淨利","Net / batch"),
                signedMoney(plan.net()) + "   " + percent(plan.returnPct()), tint(plan.net())); a += gap + 2;
        line(p, l, r, a, type == Type.NPC ? t("成本 +2%", "Cost +2%") :
                t("成本 +2%  售價 -2%", "Cost +2%  Sale -2%"), signedMoney(plan.shock()), tint(plan.shock())); a += gap;
        if (order && roomy) {
            line(p, l, r, a, type == Type.NPC ? t("即買淨利","Buy now net") : t("即賣淨利","Sell now net"),
                    plan.instantNet() == Long.MIN_VALUE ? t("盤量不足", "Low depth") : signedMoney(plan.instantNet()),
                    tint(plan.instantNet())); a += gap;
        }
        String duration = plan.minutes() >= 60 ? age((long) (plan.minutes() * 60_000)) : minutes(plan.minutes());
        if (type == Type.FORGE) {
            line(p, l, r, a, t("每爐位 / 小時", "Per slot / h"), compact(plan.hourly()) + "   ·   " + duration, BLUE);
            a += gap;
        } else if (order) {
            line(p, l, r, a, t("估計等候連操作", "Fill + handling"), duration, BLUE); a += gap;
        }
        String requirement = plan.recipe() == null ? t("先核對 NPC 收購價同剩餘每日限額", "Verify NPC price and remaining daily limit") :
                (plan.recipe().need().isBlank() ? t("先核對配方解鎖及可交易狀態", "Check unlocks and tradability") :
                        t("要求  ", "Requires  ") + plan.recipe().need());
        int bottomArea = bottom - 39;
        if (roomy) a += 8;
        lines = Math.max(1, (bottomArea - a - 15) / gap);
        offset = Math.clamp(offset, 0, Math.max(0, plan.inputs().size() - lines));
        String subtitle = type == Type.NPC ? t("買入明細","Purchase") : t("材料成本","Ingredient cost");
        p.text(subtitle, l, a, BLUE);
        if (plan.inputs().size() > lines) {
            p.right((offset + 1) + "–" + (offset + lines) + " / " + plan.inputs().size(), r - 45, a, MUTED);
            p.button("<", r - 40, a - 3, 18, 14, false, () -> offset -= lines, null);
            p.button(">", r - 19, a - 3, 18, 14, false, () -> offset += lines, null);
        }
        a += 14;
        for (int j = offset; j < Math.min(offset + lines, plan.inputs().size()); j++) {
            Part part = plan.inputs().get(j);
            String name = Guide.INSTANCE.name(part.id()), paid = money(part.cost());
            p.clipped("×" + part.units() + "  " + name, l, a, r - l - p.width(paid) - 6, WHITE);
            p.right(paid, r, a, WHITE);
            if (!part.id().equals(Guide.COIN)) {
                if (p.hover(l, a - 1, r - l, gap)) p.tip(name + "   ·   " + t("按此睇走勢","Open chart"));
                p.hit(l, a - 1, r - l, gap, () -> focusAsset(part.id(), false));
            }
            a += gap;
        }
        if (roomy && a + 18 <= bottomArea && (order || type == Type.FORGE)) {
            boolean slow = order && plan.exchangeMinutes() > prefs.minutes;
            p.clipped(slow ? t("掛單估計等候超出設定時間。","Estimated queue exceeds your time budget.") :
                    t("到期價格同可成交數量都可能改變。", "Prices and available depth can change."),
                    l, a + 4, r - l, slow ? GOLD : MUTED);
            if (type == Type.FORGE && a + 35 <= bottomArea)
                line(p, l, r, a + 20, t("基本鍛造時間","Base forge time"), age(plan.recipe().seconds() * 1000L), BLUE);
        }
        p.clipped(requirement, l, bottomArea + 2, r - l, GOLD);
        int size = (r - l - 8) / 3;
        p.button(t("價格走勢","Chart"), l, bottom - 23, size, 18, false, () -> focusAsset(plan.id(), false), null);
        p.button(t("複製名稱","Copy name"), l + size + 4, bottom - 23, size, 18, false, () -> {
            minecraft.keyboardHandler.setClipboard(plan.name());
            notifyText(t("已複製  ","Copied  ") + plan.name());
        }, null);
        p.button(t("記入成本","Log cost"), l + 2 * size + 8, bottom - 23, size, 18, true, () ->
                minecraft.gui.setScreen(EntryScreen.batch(session, root, this, plan.id(), plan.name(), plan.count(), plan.cost())),
                t("按實際成本記入一批成品，避免重複記入材料", "Record finished stock once at its actual total cost"));
    }
    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (expanded || wide() && mx >= x + split) {
            if (vertical != 0) offset += vertical > 0 ? -1 : 1;
            return true;
        }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }
    int resultCount() { return plans.size(); }
}
