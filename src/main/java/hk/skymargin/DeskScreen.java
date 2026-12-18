package hk.skymargin;

import static hk.skymargin.Panel.*;
import static hk.skymargin.Numbers.*;
import static org.lwjgl.glfw.GLFW.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Shared navigation and quote snapshots for the item guide, workshop and manual ledger. */
abstract class DeskScreen extends Screen {
    final SkyMargin.Session session;
    final MarketScreen root;
    final Screen parent;
    final Settings prefs;
    final Ledger ledger;
    final MarketTabs.Tab tab;
    private final List<Area> hits = new ArrayList<>();
    MarketService.Snapshot market;
    Map<String,Bazaar.Product> quotes = Map.of();
    private Bazaar.Book book;
    private long next;
    private long toastUntil;
    private String toast = "";
    int x, y, w, h, right, bottom, top;
    int scroll, visible;
    boolean expanded;
    EditBox search;
    String query = "";

    DeskScreen(SkyMargin.Session session, MarketScreen root, Screen parent, MarketTabs.Tab tab) {
        super(Component.literal("SkyMargin"));
        this.session = session;
        this.root = root;
        this.parent = parent;
        prefs = session.prefs;
        ledger = session.ledger;
        this.tab = tab;
    }

    static void open(SkyMargin.Session s, MarketScreen root, MarketTabs.Tab tab) {
        var gui = net.minecraft.client.Minecraft.getInstance().gui;
        switch (tab) {
            case BAZAAR, BIN -> root.openList(tab == MarketTabs.Tab.BIN, "");
            case FLIPS, TRENDS -> gui.setScreen(new ResearchScreen(s, root, tab, null));
            case EVENTS -> gui.setScreen(new CalendarScreen(s, root, root, null, null));
            case WORKSHOP -> gui.setScreen(new WorkshopScreen(s, root, root, ""));
            case PORTFOLIO -> gui.setScreen(new PortfolioScreen(s, root, root));
        }
    }
    final String t(String zh, String en) { return prefs.english ? en : zh; }
    static String money(long ticks) { return coins(ticks / 10.0); }
    static String shortMoney(long ticks) { return compact(ticks / 10.0); }
    static String signedMoney(long ticks) { return (ticks > 0 ? "+" : "") + money(ticks); }
    static int tint(double n) { return n > 0 ? GREEN : n < 0 ? RED : MUTED; }
    static int cycle(int current, int... values) {
        for (int i = 0; i < values.length; i++) if (current == values[i]) return values[(i + 1) % values.length];
        return values[0];
    }
    boolean wide() { return w >= 555 && h >= 290; }
    final void redraw() { hits.clear(); rebuildWidgets(); }
    final void notifyText(String text) { toast = text; toastUntil = System.currentTimeMillis() + 3700; }
    final void focusAsset(String id, boolean ah) {
        var item = new EventBook.Asset(id, ah);
        minecraft.gui.setScreen(ResearchScreen.forEvent(session, root, this, item, 7));
    }
    final void record(String id, String name, boolean ah, int count, long price) {
        minecraft.gui.setScreen(EntryScreen.buy(session, root, this, id, name, ah, count, price));
    }
    final void line(Panel p, int l, int r, int a, String key, String value, int color) {
        int limit = Math.max(48, r - l - 62);
        String shown = p.fit(value, limit);
        p.clipped(key, l, a, r - l - p.width(shown) - 4, MUTED);
        p.right(shown, r, a, color);
        if (!shown.equals(value) && p.hover(l, a - 1, r - l, 11)) p.tip(value);
    }

    MarketService.Demand marketDemand(MarketService.Demand fallback) {
        return fallback == MarketService.Demand.BACKGROUND ? fallback : MarketService.Demand.BAZAAR;
    }
    ResearchService.Request researchDemand() { return ResearchService.OFF; }
    int count() { return 0; }
    int current() { return 0; }
    void choose(int index, boolean enter) {}
    void setup() {}
    void update(long now) {}
    abstract void draw(Panel p, long now);
    void jump(MarketTabs.Tab destination) { open(session, root, destination); }
    String footer(long now) {
        return quotes.isEmpty() ? t("等候有效 Bazaar 報價", "Waiting for fresh Bazaar data") :
                "Bazaar  " + PriceChart.clock(book.updated()) + "   ·   " + t("賣出稅 ", "Tax ") +
                        tax(prefs.tax(market.derpyNow(now))) +
                        (prefs.taxMode == Settings.TaxMode.AUTO && !market.taxKnown(now) ? " ?" : "");
    }
    final void clamp() { scroll = Math.clamp(scroll, 0, Math.max(0, count() - visible)); }
    final void reveal(int i) {
        if (i < scroll) scroll = i;
        if (i >= scroll + visible) scroll = i - visible + 1;
        clamp();
    }
    void back() {
        if (search != null && search.isFocused()) clearFocus();
        else if (expanded) { expanded = false; redraw(); }
        else minecraft.gui.setScreen(parent);
    }

    @Override protected final void init() {
        w = Math.min(736, width - 10);
        h = Math.min(410, height - 10);
        x = (width - w) / 2;
        y = (height - h) / 2;
        right = x + w;
        top = y + 56;
        bottom = y + h - 21;
        if (wide()) expanded = false;
        search = null;
        setup();
        refresh(true);
    }
    @Override public final boolean isPauseScreen() { return false; }
    @Override protected void setInitialFocus() {}
    @Override public final void tick() { refresh(false); }
    final void refresh(boolean force) {
        long now = System.currentTimeMillis();
        var snapshot = session.market.snapshot();
        var b = snapshot.usable(false, now) ? snapshot.bazaar() : null;
        boolean changed = book != b || market == null || market.catalog() != snapshot.catalog() ||
                market.derpyNow(now) != snapshot.derpyNow(now);
        market = snapshot;
        if (b != book) {
            book = b;
            quotes = Production.products(book);
        }
        if (!force && !changed && now < next) return;
        next = now + 10_000;
        update(now);
        clamp();
    }
    final EditBox field(int l, int a, int width, String hint, String value, int max,
                        java.util.function.Consumer<String> action) {
        var box = new EditBox(font, l + 5, a + 5, width - 10, 12, Component.literal(hint));
        box.setBordered(false);
        box.setTextColor(WHITE);
        box.setTextShadow(false);
        box.setMaxLength(max);
        box.setHint(Component.literal(hint));
        box.setValue(value);
        box.setResponder(action);
        return addRenderableWidget(box);
    }
    final void findBox(int size) {
        if (expanded) return;
        search = field(x + 7, y + 32, size, t("搜尋物品或 ID", "Find item or ID"), query, 64, value -> {
            query = value;
            scroll = 0;
            resetSearch();
            refresh(true);
        });
    }
    void resetSearch() {}
    final void fieldBg(Panel p, EditBox box) {
        if (box == null) return;
        int left = box.getX() - 5, a = box.getY() - 5, size = box.getWidth() + 10;
        p.fill(left, a, size, 19, INPUT);
        p.fill(left, a + 18, size, 1, box.isFocused() ? GREEN : LINE);
    }
    final void bar(Panel p, int r, int start, int height) {
        if (count() <= visible) return;
        int thumb = Math.max(9, height * visible / count());
        p.fill(r - 3, start, 2, height, LINE);
        p.fill(r - 3, start + (height - thumb) * scroll / (count() - visible), 2, thumb, GREEN);
    }
    final void split(Panel p, int left, int a) {
        p.fill(left, a, right - left, bottom - a, RAIL);
        p.fill(left, a, 1, bottom - a, LINE);
    }
    final void row(Panel p, int left, int a, int size, int stride, int index) {
        boolean selected = index == current();
        p.fill(left, a, size - 3, stride, p.hover(left, a, size, stride) ? HOVER :
                selected ? ACTIVE : index % 2 == 0 ? BG : EVEN);
        if (selected) p.fill(left, a, 2, stride, GREEN);
        p.hit(left, a, size - 3, stride, () -> choose(index, !wide()));
    }
    int source(Panel p, int r, String name, String url) {
        int size = p.width(name) + 10;
        boolean over = p.hover(r - size, bottom + 2, size, 17);
        p.right(name, r - 5, bottom + 7, over ? GREEN : BLUE);
        if (over) p.tip(url);
        p.hit(r - size, bottom + 2, size, 17, () -> ConfirmLinkScreen.confirmLinkNow(this, url));
        return r - size - 1;
    }
    int sources(Panel p, int r) { return r; }
    @Override public final void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0x9a040910);
    }
    @Override public final void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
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
            minecraft.gui.setScreen(root);
            root.configure();
        }, this::onClose);
        fieldBg(p, search);
        draw(p, now);
        p.fill(x, bottom, w, 21, RAIL);
        p.fill(x, bottom, w, 1, LINE);
        int edge = sources(p, right - 3);
        boolean note = now < toastUntil || !session.saved;
        String status = !session.saved ? t("設定未能儲存", "Settings not saved") : now < toastUntil ? toast : footer(now);
        p.clipped(status, x + 8, bottom + 7, edge - x - 11, note ? GOLD : MUTED);
        super.extractRenderState(g, mx, my, delta);
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == GLFW_MOUSE_BUTTON_LEFT) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                var hit = hits.get(i);
                if (!hit.contains(event.x(), event.y())) continue;
                clearFocus();
                hit.action().run();
                return true;
            }
        }
        if (super.mouseClicked(event, doubleClick)) return true;
        for (var child : children()) if (child instanceof EditBox box &&
                event.x() >= box.getX() - 5 && event.x() < box.getX() + box.getWidth() + 5 &&
                event.y() >= box.getY() - 5 && event.y() < box.getY() + 14) {
            setFocused(box);
            return true;
        }
        clearFocus();
        return false;
    }
    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (vertical == 0) return super.mouseScrolled(mx, my, horizontal, vertical);
        if (!expanded) {
            scroll -= (int) Math.copySign(Math.ceil(Math.abs(vertical)), vertical);
            clamp();
        }
        return true;
    }
    @Override public boolean keyPressed(KeyEvent event) {
        int code = event.key();
        if (code == GLFW_KEY_ESCAPE) { back(); return true; }
        if (code == GLFW_KEY_ENTER || code == GLFW_KEY_KP_ENTER) {
            clearFocus();
            if (expanded) back();
            else if (count() > 0) choose(Math.max(0, current()), true);
            return true;
        }
        if (getFocused() instanceof EditBox) return super.keyPressed(event);
        if (session.key.matches(event)) { onClose(); return true; }
        if (code == GLFW_KEY_F && event.hasControlDownWithQuirk() && search != null) {
            setFocused(search);
            return true;
        }
        if ((code == GLFW_KEY_DOWN || code == GLFW_KEY_UP) && count() > 0) {
            choose(Math.clamp(current() + (code == GLFW_KEY_DOWN ? 1 : -1), 0, count() - 1), false);
            return true;
        }
        if (code == GLFW_KEY_LEFT || code == GLFW_KEY_RIGHT) {
            var tabs = MarketTabs.Tab.values();
            jump(tabs[Math.floorMod(tab.ordinal() + (code == GLFW_KEY_RIGHT ? 1 : -1), tabs.length)]);
            return true;
        }
        return super.keyPressed(event);
    }
}
