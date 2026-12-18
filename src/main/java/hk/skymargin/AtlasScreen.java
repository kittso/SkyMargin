package hk.skymargin;

import static hk.skymargin.EventBook.*;
import static hk.skymargin.Guide.*;
import static hk.skymargin.Panel.*;
import static hk.skymargin.Numbers.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.screens.Screen;

/** Origin, purpose and production links for an event. Works even when the mayor perk is inactive. */
final class AtlasScreen extends DeskScreen {
    private enum Filter {
        ALL("全部", "All"), LOOT("產出", "Loot"), USE("用品", "Gear"), SHOP("兌換", "Shop"),
        MADE("成品", "Made"), INPUT("材料", "Input"), MORE("相關", "Other");
        final String zh, en;
        Filter(String zh, String en) { this.zh = zh; this.en = en; }
        boolean matches(Link link) {
            var r = link.reasons();
            return switch (this) {
                case ALL -> true;
                case LOOT -> r.containsKey(Role.DROP) || r.containsKey(Role.REWARD);
                case USE -> r.containsKey(Role.USE);
                case SHOP -> r.containsKey(Role.SHOP);
                case MADE -> r.containsKey(Role.MAKE);
                case INPUT -> r.containsKey(Role.INPUT);
                case MORE -> r.containsKey(Role.RELATED);
            };
        }
    }
    private record Info(String text, String value, int color, String jump) {}
    private final ArrayDeque<String> trail = new ArrayDeque<>();
    private final Event initial;
    private Event nearby;
    private final List<Kind> kinds;
    private Kind kind;
    private Filter filter = Filter.ALL;
    private List<Link> rows = List.of();
    private String selected = "";
    private boolean menu;
    private int exchange, section, page, list, step, searchWidth, index;
    private List<Info> facts = List.of();
    private int perPage = 1;

    AtlasScreen(SkyMargin.Session session, MarketScreen root, Screen back, Event event, Asset anchor) {
        super(session, root, back, MarketTabs.Tab.EVENTS);
        initial = event;
        kinds = new ArrayList<>(INSTANCE.groups);
        if (event != null && event.kind() == Kind.FIRE) kinds.add(Kind.FIRE);
        kind = event != null && kinds.contains(event.kind()) ? event.kind() : Kind.FISH;
        if (anchor != null) selected = anchor.id();
        menu = event == null || !kinds.contains(event.kind());
    }
    private String name(String id) { return INSTANCE.name(id); }
    private String title(Kind k) { return prefs.english ? k.en : k.zh + " · " + k.en; }
    private Map<String,Link> links() {
        if (kind != Kind.FIRE) return INSTANCE.entries(kind);
        var id = initial.assets().getFirst().id();
        return Map.of(id, new Link(id, Map.of(Role.SHOP, List.of("Fire Sale"))));
    }
    private Market venue(String id) {
        if (INSTANCE.market(id) == Market.LOCK) return Market.LOCK;
        if (quotes.containsKey(id)) return Market.BZ;
        if (kind == Kind.FIRE && initial != null && id.equals(initial.detail())) return Market.AH;
        return INSTANCE.market(id);
    }
    private String marketName(Market m) {
        return switch (m) {
            case BZ -> "BZ";
            case AH -> "AH";
            case LOCK -> t("綁定", "Lock");
            case NA -> t("未確認", "N/A");
        };
    }
    @Override ResearchService.Request researchDemand() {
        return menu ? ResearchService.OFF : new ResearchService.Request(false, Trends.Metric.AH, 0, "");
    }
    @Override int sources(Panel p, int r) {
        int a = source(p, r, "Data by SkyAH", "https://skyah.net/");
        return source(p, a, "NEU", "https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO");
    }
    @Override String footer(long now) {
        if (menu) return t("活動物品圖鑑  ·  包括未啟用嘅活動", "Event item guide  ·  Includes inactive events");
        return w >= 510 ? t("BZ 即買價  ·  AH 24h 成交中位價，含不同強化", "BZ ask  ·  AH 24h median incl. upgrades")
                : t("BZ 即買  ·  AH 日中位", "BZ ask · AH 24h med.");
    }
    @Override void setup() {
        list = wide() ? w * 43 / 100 : w;
        step = h > 310 ? 27 : 23;
        visible = Math.max(1, (bottom - top - 20) / step);
        searchWidth = Math.min(197, w - (w >= 490 ? 340 : 221));
        if (!menu) findBox(searchWidth);
    }
    @Override int count() { return menu ? 0 : rows.size(); }
    @Override int current() { return index; }
    @Override void resetSearch() {
        selected = "";
        trail.clear();
        section = page = 0;
    }
    @Override void update(long now) {
        if (menu) return;
        nearby = closest(session.schedule(now), kind, initial, now);
        var output = new ArrayList<Link>();
        for (var row : links().values()) {
            var m = venue(row.id());
            if (exchange == 1 && m != Market.BZ || exchange == 2 && m != Market.AH ||
                    exchange == 3 && (m == Market.BZ || m == Market.AH) || !filter.matches(row)) continue;
            if (!MarketJson.matches(query, row.id(), name(row.id()) + " " + row.reasons().values())) continue;
            output.add(row);
        }
        rows = List.copyOf(output);
        index = -1;
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).id().equals(selected)) index = i;
        if (index < 0 && trail.isEmpty()) {
            selected = rows.isEmpty() ? "" : rows.getFirst().id();
            index = rows.isEmpty() ? -1 : 0;
        }
        if (index >= 0 && scroll == 0 && !selected.isBlank() && !expanded && !anchorShown) {
            reveal(index);
            anchorShown = true;
        }
        facts = info();
    }
    static Event closest(Schedule schedule, Kind kind, Event origin, long now) {
        Event previous = null, upcoming = null;
        for (var e : schedule.events()) {
            if (e.kind() != kind || e.end() < now - 30 * DAY || e.start() >= now + (kind.hourly() ? DAY : 7 * DAY)) continue;
            if (e.equals(origin)) return e;
            if (e.end() > now && (upcoming == null || e.start() < upcoming.start())) upcoming = e;
            if (e.end() <= now && (previous == null || e.end() > previous.end())) previous = e;
        }
        return upcoming != null ? upcoming : previous;
    }
    private boolean anchorShown;
    @Override void choose(int i, boolean expand) {
        if (i < 0 || i >= rows.size()) return;
        selected = rows.get(i).id();
        index = i;
        section = page = 0;
        trail.clear();
        reveal(i);
        if (expand && !wide()) { expanded = true; redraw(); }
        else facts = info();
    }
    private void group(Kind next) {
        kind = next;
        menu = expanded = false;
        query = "";
        filter = Filter.ALL;
        scroll = exchange = 0;
        resetSearch();
        anchorShown = false;
        if (!kind.assets.isEmpty()) selected = kind.assets.getFirst().id();
        redraw();
    }
    private void visit(String id) {
        if (selected.equals(id)) return;
        if (trail.size() >= 48) trail.removeLast();
        trail.push(selected);
        selected = id;
        section = INSTANCE.produces(id).isEmpty() ? 0 : 1;
        page = 0;
        refresh(true);
        if (index >= 0) reveal(index);
    }
    @Override void back() {
        if (menu) { menu = false; redraw(); }
        else if (search != null && search.isFocused()) clearFocus();
        else if (!trail.isEmpty()) {
            selected = trail.pop();
            section = page = 0;
            refresh(true);
            if (index >= 0) reveal(index);
        } else super.back();
    }
    private void section(int value) { section = value; page = 0; facts = info(); }
    private List<Info> info() {
        if (selected.isEmpty()) return List.of();
        var data = new ArrayList<Info>();
        var row = links().get(selected);
        if (section == 0) {
            if (row != null) for (Role role : Role.values()) {
                for (String reason : row.reasons().getOrDefault(role, List.of()))
                    data.add(new Info(role.text(prefs.english), reason, role == Role.DROP ? GREEN : WHITE, ""));
            }
            if (row == null) data.add(new Info(t("延伸配方", "Recipe link"), t("其他物品", "Outside this event"), MUTED, ""));
            var meta = market.catalog().get(selected);
            if (meta != null && meta.npc() > 0) data.add(new Info(t("NPC 單件收購", "NPC price / unit"), money(meta.npc()), GOLD, ""));
            if (selected.startsWith("PET_")) data.add(new Info(t("寵物價格", "Pet prices"),
                    t("混合稀有度同等級", "Mixed rarities and levels"), GOLD, ""));
            if (venue(selected) == Market.LOCK) data.add(new Info(t("交易限制", "Market"), t("綁定或活動點數", "Bound or currency"), GOLD, ""));
        } else if (section == 1) {
            for (var recipe : INSTANCE.produces(selected)) {
                data.add(new Info(recipe.title(prefs.english) + "  ×" + recipe.count(),
                        recipe.seconds() > 0 ? age(recipe.seconds() * 1000L) : recipe.need(), BLUE, ""));
                long total = 0;
                boolean known = !recipe.method().equals("katgrade");
                for (var piece : recipe.parts().entrySet()) {
                    String id = piece.getKey();
                    int amount = piece.getValue();
                    var book = quotes.get(id);
                    long value = id.equals(COIN) ? amount * 10L : book != null && amount <= 71680
                            ? Production.fill(book.asks(), amount) : -1;
                    if (value < 0) known = false;
                    else total += value;
                    data.add(new Info(amount + " × " + name(id), value >= 0 ? money(value) : marketName(venue(id)),
                            WHITE, id.equals(COIN) ? "" : id));
                }
                if (known) data.add(new Info(t("材料即買合計", "Input asks"), money(total), GREEN, ""));
                if (recipe.method().equals("katgrade")) data.add(new Info("Kat", t("另需原寵物", "Also requires base pet"), GOLD, ""));
            }
        } else {
            for (var rec : INSTANCE.consumes(selected)) {
                String qty = rec.parts().get(selected) + " → " + rec.count();
                data.add(new Info(name(rec.out()), rec.title(prefs.english) + "  " + qty, BLUE, rec.out()));
            }
        }
        if (data.isEmpty()) data.add(new Info(t("暫無已核對配方", "No verified recipe"), "", MUTED, ""));
        return List.copyOf(data);
    }

    private void menu(Panel p) {
        int columns = w >= 540 ? 3 : 2;
        int size = (w - 10) / columns;
        int stride = Math.min(43, (bottom - top - 2) / Math.ceilDiv(kinds.size(), columns));
        p.text(t("§l物品圖鑑", "§lItem guide"), x + 9, y + 38, WHITE);
        p.button(t("返回", "Back"), right - 65, y + 32, 58, 18, false, this::back, "Esc");
        int n = 0;
        for (var k : kinds) {
            int a = x + 7 + n % columns * size, b = top + n / columns * stride;
            int count = k == Kind.FIRE ? 1 : INSTANCE.entries(k).size();
            boolean over = p.hover(a, b, size - 4, stride - 3);
            p.fill(a, b, size - 4, stride - 3, over ? HOVER : k == kind ? ACTIVE : RAIL);
            p.clipped(t(k.zh,k.en), a + 5, b + (stride > 29 ? 6 : (stride - 11) / 2), size - 44, k == kind ? GREEN : WHITE);
            p.right("" + count, a + size - 10, b + (stride > 29 ? 6 : (stride - 11) / 2), GOLD);
            if (stride > 29) p.clipped(t(k.en, k.zh), a + 5, b + 19, size - 14, MUTED);
            p.hit(a, b, size - 4, stride - 3, () -> group(k));
            n++;
        }
    }

    @Override void draw(Panel p, long now) {
        if (menu) { menu(p); return; }
        int l = x + 7, r = right - 7, a = y + 32;
        if (expanded) {
            p.button("< " + t("返回", "Back"), l, a, 57, 19, false, this::back, "Esc");
            p.clipped(title(kind), l + 66, a + 5, w - 83, GREEN);
        } else {
            l += searchWidth + 4;
            int filterW = w >= 490 ? 68 : 47;
            int backW = w >= 490 ? 45 : 19;
            int picker = r - filterW - backW - 8 - l;
            p.button(title(kind), l, a, picker, 19, true, () -> { menu = true; redraw(); },
                    t("選擇活動，包括暫時未開放嘅活動", "Choose any event, including inactive ones"));
            l += picker + 4;
            p.button(t(filter.zh,filter.en) + " >", l, a, filterW, 19, filter != Filter.ALL, () -> {
                filter = Filter.values()[(filter.ordinal()+1) % Filter.values().length];
                resetSearch(); scroll = 0; refresh(true);
            }, t("全部、產出、用品、兌換、成品、材料、其他", "All, loot, gear, shop, made, inputs, other"));
            p.button(backW < 30 ? "<" : t("返回","Back"), r - backW, a, backW, 19, false, this::back, "Esc");
            drawRows(p, now);
        }
        if (wide() || expanded) {
            int edge = expanded ? x : x + list;
            split(p, edge, top);
            if (!selected.isEmpty()) detail(p, edge + 9, right - 9, now);
        }
    }

    private Trends.Quote auction(String id, long now) {
        var state = session.research.state();
        return state.stale(true, now) ? null : state.auctions().quotes().get(id);
    }
    private void drawRows(Panel p, long now) {
        int r = x + list - 8;
        p.fill(x, top, list, 19, TOP);
        String[] labels = {t("所有市場", "Markets"), "BZ", "AH", t("其他", "Other")};
        p.button(labels[exchange] + " >", x + 4, top + 1, 70, 16, exchange != 0, () -> {
            exchange = (exchange + 1) % 4;
            resetSearch(); scroll = 0; refresh(true);
        }, t("按市場篩選", "Cycle market filter"));
        p.text(count() + " / " + links().size(), x + 80, top + 5, MUTED);
        p.right(t("參考價", "Quote"), r, top + 5, MUTED);
        if (rows.isEmpty()) {
            p.center(t("未有符合條件嘅物品", "No matching items"), x + list / 2, top + 48, GOLD);
            p.button(t("清除篩選", "Clear filters"), x + list / 2 - 50, top + 68, 100, 17, false, () -> group(kind), null);
        }
        for (int i = scroll; i < count() && i - scroll < visible; i++) {
            var link = rows.get(i);
            String id = link.id();
            int yy = top + 20 + (i - scroll) * step;
            row(p, x, yy, list, step, i);
            int b = yy + (step - 20) / 2;
            var m = venue(id);
            var bz = quotes.get(id);
            var ah = m == Market.AH ? auction(id,now) : null;
            String price = bz != null && m == Market.BZ ? shortMoney(bz.asks().best()) : ah != null ? compact(ah.day()) : "--";
            p.clipped(name(id), x + 7, b, list - p.width(price) - 20, i == index ? GREEN : WHITE);
            p.right(price, r, b, m == Market.BZ ? BLUE : m == Market.AH ? GOLD : MUTED);
            String roles = String.join(" / ", link.reasons().keySet().stream().sorted().map(role -> role.text(prefs.english)).toList());
            p.clipped(marketName(m) + "  ·  " + roles, x + 7, b + 11, list - 17, MUTED);
        }
        bar(p, x + list, top + 20, visible * step);
    }

    private void detail(Panel p, int l, int r, long now) {
        int space = bottom - top;
        boolean small = space < 213;
        int first = top + (small ? 5 : 10), size = r - l;
        Market m = venue(selected);
        String type = marketName(m);
        p.clipped("§l" + name(selected), l, first, size - p.width(type) - 5, WHITE);
        p.right(type, r, first, GREEN);
        var bz = quotes.get(selected);
        var ah = m == Market.AH ? auction(selected,now) : null;
        String quote = bz != null && m == Market.BZ ? t("即買 ", "Ask ") + money(bz.asks().best()) + t("   即賣 ", "   Bid ") + money(bz.bids().best())
                : ah != null ? t("24h 成交中位 ", "24h sales median ") + coins(ah.day()) + "  ·  " + ah.volume() + t(" 宗", " sales")
                : m == Market.LOCK ? t("綁定物品或點數", "Bound item or currency") : t("未有可靠報價", "No verified quote");
        p.clipped(quote, l, first + (small ? 13 : 17), size, BLUE);
        if (!small) p.clipped(selected, l, first + 33, size, MUTED);
        int control = first + (small ? 27 : 50), part = (size - 6) / 3;
        String[] names = {t("活動關係", "Event links"), t("點樣取得", "Recipes") + " " + INSTANCE.produces(selected).size(),
                t("用嚟製作", "Used in") + " " + INSTANCE.consumes(selected).size()};
        for (int n = 0; n < 3; n++) {
            int idx = n;
            p.button(names[n], l + n * (part + 3), control, part, 17, section == n, () -> section(idx), null);
        }
        int a = control + (small ? 21 : 24), actions = bottom - 22, gap = small ? 13 : 17;
        perPage = Math.max(1, (actions - a - 21) / gap);
        int pages = Math.max(1, Math.ceilDiv(facts.size(), perPage));
        page = Math.clamp(page, 0, pages - 1);
        for (int k = page * perPage; k < facts.size() && k < (page + 1) * perPage; k++) {
            Info f = facts.get(k);
            if (!f.jump.isEmpty()) {
                if (p.hover(l, a - 2, size, gap)) p.fill(l, a - 2, size, gap, HOVER);
                p.hit(l, a - 2, size, gap, () -> visit(f.jump));
            }
            String key = f.jump.isEmpty() ? f.text : "> " + f.text;
            if (f.value.isEmpty()) p.clipped(key, l, a, size, f.color);
            else line(p, l, r, a, key, f.value, f.color);
            a += gap;
        }
        if (pages > 1) {
            p.button("<", r - 74, actions - 19, 18, 15, false, () -> page = Math.floorMod(page - 1, pages), null);
            p.center((page + 1) + "/" + pages, r - 37, actions - 15, WHITE);
            p.button(">", r - 18, actions - 19, 18, 15, false, () -> page = (page + 1) % pages, null);
        }
        String hint = !trail.isEmpty() ? t("返回上一件物品", "Previous item") : section == 0 ?
                t("按圖鑑頂部活動名切換活動", "Click the event name to switch") :
                section == 1 ? t("> 查看材料，缺價唔當免費", "> Inspect inputs. Missing costs excluded.") :
                t("> 查看成品  ·  用量 → 產量", "> Inspect outputs  ·  In → Out");
        if (trail.isEmpty() && nearby != null && (m == Market.BZ || m == Market.AH) && links().containsKey(selected)) {
            String label = nearby.active(now) ? t("進行中", "Active") : nearby.end() <= now ? t("上次", "Past") : t("預定", "Next");
            int area = size - (pages > 1 ? 78 : 0);
            p.button(t("活動分析", "Event study"), l, actions - 19, 79, 15, false, () -> {
                Asset anchor = new Asset(selected, m == Market.AH);
                minecraft.gui.setScreen(new CalendarScreen(session, root, this, nearby, anchor));
            }, t("查呢件物品喺活動前後嘅表現", "Inspect this market around the event"));
            p.clipped(label + "  " + PriceChart.stamp(nearby.start()), l + 86, actions - 15, area - 87, MUTED);
        } else if (trail.isEmpty()) p.clipped(hint, l, actions - 15, size - (pages > 1 ? 78 : 0), MUTED);
        else p.button("< " + hint, l, actions - 19, Math.min(146, size - 78), 15, false, this::back, "Esc");
        int third = (size - 6) / 3;
        if (m == Market.BZ || m == Market.AH) {
            p.button(t("價格走勢","Chart"), l, actions, third, 17, true, () -> focusAsset(selected, m == Market.AH), null);
            p.button(t("記買入","Log buy"), l + third + 3, actions, third, 17, false, () ->
                    record(selected, name(selected), m == Market.AH, 1, bz == null ? 0 : bz.asks().best()), null);
        } else p.button(t("複製名", "Copy name"), l, actions, third * 2 + 3, 17, false, () -> {
            minecraft.keyboardHandler.setClipboard(name(selected));
            notifyText(t("已複製", "Copied"));
        }, selected);
        p.button(t("查工坊","Craft"), r - third, actions, third, 17, false,
                () -> minecraft.gui.setScreen(new WorkshopScreen(session, root, this, selected)),
                t("搜尋有完整 Bazaar 盤口嘅相關配方", "Search related recipes with usable Bazaar depth"));
    }
    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (expanded || wide() && mx >= x + list) {
            if (vertical != 0) page += vertical > 0 ? -1 : 1;
            return true;
        }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }
    String selectedId() { return selected; }
    Kind selectedKind() { return kind; }
}
