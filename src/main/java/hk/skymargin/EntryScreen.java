package hk.skymargin;

import static hk.skymargin.Ledger.Action.*;
import static hk.skymargin.Panel.*;

import java.util.Locale;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

/** Local bookkeeping only. Inputs, amounts and fees are editable and require explicit confirmation. */
final class EntryScreen extends DeskScreen {
    private final Ledger.Action action;
    private final Ledger.Lot lot;
    private final String originalId, originalName;
    private boolean ah, total;
    private String id, quantity, price, fees = "";
    private int l, r, a, stride, middle;
    private EditBox idField, qtyField, priceField, feeField;
    private Ledger.Entry preview, pending;
    private Ledger.Line result;
    private Ledger.Error error = Ledger.Error.NONE;
    private long confirmAt;

    private EntryScreen(SkyMargin.Session s, MarketScreen root, Screen parent, Ledger.Action action,
                        Ledger.Lot lot, String id, String name, boolean ah, int count, long price, boolean total) {
        super(s, root, parent, MarketTabs.Tab.PORTFOLIO);
        this.action = action;
        this.lot = lot;
        this.id = this.originalId = id;
        this.originalName = name;
        this.ah = ah;
        this.total = total || ah;
        this.quantity = Integer.toString(count);
        this.price = price <= 0 ? "" : money(price).replace(",", "");
    }
    static EntryScreen funding(SkyMargin.Session s, MarketScreen root, Screen parent, boolean add) {
        return new EntryScreen(s, root, parent, add ? DEPOSIT : WITHDRAW, null, "", "", false, 1, 0, false);
    }
    static EntryScreen buy(SkyMargin.Session s, MarketScreen root, Screen parent, Idea row) {
        String name = row.name() + (!row.isOrder() && row.count() > 1 ? " ×" + row.count() : "");
        return buy(s, root, parent, row.id(), name, !row.isOrder(), row.isOrder() ? row.count() : 1,
                Math.round(row.buy() * 10));
    }
    static EntryScreen buy(SkyMargin.Session s, MarketScreen root, Screen parent, String id, String name,
                           boolean ah, int count, long price) {
        return new EntryScreen(s, root, parent, BUY, null, id, name, ah, count, price, false);
    }
    static EntryScreen batch(SkyMargin.Session s, MarketScreen root, Screen parent, String id, String name, int count, long cost) {
        return new EntryScreen(s, root, parent, BUY, null, id, name, false, count, cost, true);
    }
    static EntryScreen disposal(SkyMargin.Session s, MarketScreen root, Screen parent, Ledger.Lot lot, boolean mark, long price) {
        return new EntryScreen(s, root, parent, mark ? MARK : SELL, lot, lot.id(), lot.name(), lot.ah(),
                lot.count(), price, lot.ah());
    }

    private boolean cash() { return action == DEPOSIT || action == WITHDRAW; }
    private String label() {
        return switch (action) {
            case DEPOSIT -> t("記錄入金","Deposit");
            case WITHDRAW -> t("記錄出金","Withdrawal");
            case BUY -> t("記錄買入","Log purchase");
            case SELL -> t("記錄賣出","Log sale");
            case MARK -> t("手動估值","Mark BIN");
        };
    }
    static String problem(Ledger.Error reason, boolean en) {
        return switch (reason) {
            case NONE -> "";
            case INVALID -> en ? "Check ID, amount and fee" : "檢查物品 ID、金額同手續費";
            case UNITS -> en ? "Check quantity and total price" : "請檢查數量同總額";
            case BALANCE -> en ? "Insufficient ledger cash" : "帳面現金不足";
            case FULL -> en ? "Journal or amount limit reached" : "帳簿或金額已達上限";
            case DISK -> en ? "Could not save journal" : "無法儲存帳簿";
            case CHANGED -> en ? "Journal changed. Reopen Minecraft." : "帳簿已被修改，請重開遊戲";
            case PROTECTED -> en ? "Read only. Check the journal and backup." : "唯讀，請檢查帳簿同備份";
        };
    }
    @Override void setup() {
        int span = Math.min(420, w - 26);
        l = x + (w - span) / 2; r = l + span; middle = l + span / 2;
        a = top + (wide() ? Math.max(1, (bottom - top - 245) / 2) : 1);
        stride = bottom - top >= 238 ? 48 : 34;
        idField = qtyField = priceField = feeField = null;
        pending = null;
        if (action == BUY)
            idField = field(l, a + 11, span - 59, "ID   ·   ENCHANTED_DIAMOND", id, 128, v -> { id = v; edit(); });
        if (!cash() && !ah)
            qtyField = field(l, a + stride + 11, middle - l - 5, "1", quantity, 7, v -> { quantity = v; edit(); });
        priceField = field(cash() || ah ? l : middle + 4, a + stride + 11, cash() || ah ? span : r - middle - 4,
                "0.1    /    50k    /    2.5m", price, 26, v -> { price = v; edit(); });
        if (!cash() && action != MARK)
            feeField = field(l, a + 2 * stride + 11, middle - l - 5, action == BUY ? "0" : t("自動估算","Auto"),
                    fees, 26, v -> { fees = v; edit(); });
    }
    private void edit() { pending = null; refresh(true); }
    private String key() { return id.trim().toUpperCase(Locale.ROOT).replace(' ', '_'); }
    private String name(String key) {
        if (key.isEmpty()) return "";
        if (originalId.equals(key) && !originalName.isBlank()) return originalName;
        var entry = market.catalog().get(key);
        return entry == null ? Guide.INSTANCE.name(key) : entry.name();
    }
    private Ledger.Entry draft(long now) {
        long amount = Ledger.parse(price);
        if (amount <= 0 || ah && amount % 10 != 0) throw new Ledger.Invalid(Ledger.Error.INVALID);
        if (cash()) return Ledger.Entry.cash(action == DEPOSIT, now, amount);
        if (action == MARK) return Ledger.Entry.mark(now, lot, amount);
        int units = ah ? 1 : quantity.matches("[0-9]{1,7}") ? Integer.parseInt(quantity) : 0;
        if (units <= 0 || units > Ledger.MAX_COUNT || !total && amount > Ledger.LIMIT / units)
            throw new Ledger.Invalid(Ledger.Error.UNITS);
        long gross = total ? amount : amount * units;
        long fee = fees.isBlank() ? action == SELL ? Capital.fee(gross, ah, prefs, market.derpyNow(now)) : 0 : Ledger.parse(fees);
        if (action == BUY) return Ledger.Entry.buy(now, key(), name(key()), ah, units, gross, fee);
        return Ledger.Entry.sell(now, lot, units, gross, fee);
    }
    @Override void update(long now) {
        preview = null;
        result = null;
        error = Ledger.Error.NONE;
        if (ledger.protectedFile()) { error = Ledger.Error.PROTECTED; return; }
        try {
            var value = draft(now);
            var state = ledger.preview(value);
            preview = value;
            result = state.lines().getLast();
            if (pending != null && (preview.fee() != pending.fee() || preview.gross() != pending.gross())) pending = null;
        } catch (Ledger.Invalid invalid) {
            error = invalid.reason;
            pending = null;
        }
    }
    private void commit() {
        long now = System.currentTimeMillis();
        refresh(true);
        if (preview == null) return;
        if (pending == null || now - confirmAt > 30_000) {
            pending = preview;
            confirmAt = now;
            return;
        }
        if (now - confirmAt < 300) return;
        var failure = ledger.add(preview);
        pending = null;
        if (failure != Ledger.Error.NONE) { notifyText(problem(failure, prefs.english)); return; }
        if (parent instanceof EntryScreen editor) {
            minecraft.gui.setScreen(editor);
            editor.notifyText(t("已記錄入金，請核對原本交易。","Deposit logged. Review your draft."));
            return;
        }
        var book = parent instanceof PortfolioScreen screen ? screen : new PortfolioScreen(session, root, root);
        book.afterEntry(action);
        minecraft.gui.setScreen(book);
        book.notifyText(t("已記入本機帳簿  ·  ","Saved locally  ·  ") + label());
    }
    @Override void back() {
        if (getFocused() instanceof EditBox) clearFocus();
        else if (pending != null) pending = null;
        else super.back();
    }
    @Override String footer(long now) {
        return action == SELL ? super.footer(now) : t("只記錄本機數字，唔會操作遊戲或轉移金幣。", "Local records only. No coins moved or trades placed.");
    }

    @Override void draw(Panel p, long now) {
        if (pending != null && now - confirmAt > 30_000) pending = null;
        p.button(t("< 返回","< Back"), x + 7, y + 32, 53, 19, false, () -> minecraft.gui.setScreen(parent), null);
        p.text(label(), x + 68, y + 37, GREEN);
        p.right(t("現金  ","Cash  ") + shortMoney(ledger.state().cash()), right - 9, y + 37, WHITE);
        p.fill(l - 8, top, r - l + 16, bottom - top, RAIL);
        boolean large = stride == 48;
        if (cash()) {
            p.clipped(t("記錄你預留畀投資嘅遊戲金幣。","Enter the game coins set aside for trading."), l, a + 3, r - l, WHITE);
            p.clipped(t("可用 k、m、b、t，最細 0.1 coin。", "Use k, m, b or t. Minimum 0.1 coin."), l, a + 17, r - l, MUTED);
        } else if (action == BUY) {
            p.clipped("ID    " + name(key()), l, a, r - l, BLUE);
            fieldBg(p, idField);
            p.button(ah ? "BIN" : "Bazaar", r - 54, a + 11, 54, 19, true, () -> {
                ah = !ah; total = ah; quantity = "1"; price = ""; fees = ""; redraw();
            }, t("切換市場會清除數量、價錢同費用", "Switching venue clears quantity, price and fees"));
        } else {
            p.clipped("#" + lot.no() + "    " + lot.name() + "   ×" + lot.count(), l, a + 3, r - l, WHITE);
            p.clipped((lot.ah() ? "BIN" : "Bazaar") + t("    持倉成本  ","    Position cost  ") + money(lot.cost()),
                    l, a + 17, r - l, MUTED);
        }
        int b = a + stride;
        if (qtyField != null) { p.text(t("數量","Units"), l, b, MUTED); fieldBg(p, qtyField); }
        String title = cash() ? t("金額","Amount") : ah ? t("整批總價（整數）","Full lot price in whole coins") :
                total ? t("總額","Total") : t("單價","Unit price");
        int left = cash() || ah ? l : middle + 4;
        p.clipped(title, left, b, r - left - (qtyField == null ? 0 : 56), MUTED);
        if (qtyField != null) p.button(total ? t("轉單價","Unit") : t("轉總額","Total"),
                r - 49, b - 2, 49, 12, false, () -> { total = !total; price = ""; redraw(); },
                t("切換後重新輸入價錢", "Re-enter the price after switching"));
        fieldBg(p, priceField);
        int c = b + stride;
        if (feeField != null) {
            p.clipped(t("總費用","Total fees") + (action == SELL && fees.isBlank() && preview != null ? "  " + money(preview.fee()) : ""),
                    l, c, middle - l - 7, MUTED);
            fieldBg(p, feeField);
            p.clipped(action == SELL ? t("留空會估稅費","Blank estimates tax") : t("額外成本","Extra costs"),
                    middle + 4, c + 2, r - middle - 4, GOLD);
            p.clipped(action == SELL ? t("NPC 免稅請填 0","NPC sale? Enter 0") : t("按實際成交填寫","Use actual costs"),
                    middle + 4, c + 16, r - middle - 4, MUTED);
        } else {
            p.clipped(action == MARK ? t("只供估值，有效 24 小時，現金不變。","24 h estimate only. Cash stays unchanged.") :
                    t("入金同出金唔計作盈虧。", "Funding and withdrawals do not count as profit."), l, c + 6, r - l, BLUE);
        }
        int buttonY = Math.min(bottom - 23, c + stride + (large ? 50 : 26));
        int summaryY = buttonY - (large ? 44 : 24);
        if (error == Ledger.Error.NONE) {
            line(p, l, r, summaryY, action == MARK ? t("估值","Mark") : t("現金變動","Cash flow"),
                    action == MARK ? money(preview.gross()) : signedMoney(result.change()), tint(result.change()));
            line(p, l, r, summaryY + (large ? 14 : 11), t("記帳後現金","Cash after"), money(result.cash()), WHITE);
            if (action == SELL) {
                if (large) line(p, l, r, summaryY + 28, t("已實現盈虧","Realized"), signedMoney(result.profit()), tint(result.profit()));
                else p.right(signedMoney(result.profit()), r - 110, buttonY + 5, tint(result.profit()));
            }
        } else {
            String help = error == Ledger.Error.INVALID && price.isBlank() ? t("請填寫實際金額","Enter the actual price") : problem(error, prefs.english);
            p.clipped(help, l, summaryY + 4, r - l, GOLD);
        }
        p.button(t("取消","Cancel"), l, buttonY, 59, 19, false, () -> minecraft.gui.setScreen(parent), null);
        if (error == Ledger.Error.BALANCE && action != WITHDRAW) {
            p.button(t("先入金","Deposit first"), r - 103, buttonY, 103, 19, true,
                    () -> minecraft.gui.setScreen(funding(session, root, this, true)), null);
        } else if (preview != null) {
            p.button(pending == null ? t("核對記錄","Review") : t("確認記帳","Confirm log"),
                    r - 103, buttonY, 103, 19, pending != null, this::commit,
                    t("確認只會寫入本機記錄","Saves a local entry only"));
        }
    }
}
