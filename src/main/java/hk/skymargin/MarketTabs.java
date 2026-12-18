package hk.skymargin;

import static hk.skymargin.Panel.*;

final class MarketTabs {
    enum Tab { BAZAAR, BIN, FLIPS, TRENDS, EVENTS, WORKSHOP, PORTFOLIO }
    private MarketTabs() {}

    static void render(Panel p, int x, int y, int w, boolean en, Tab selected,
                       java.util.function.Consumer<Tab> jump, Runnable language, Runnable setup, Runnable close) {
        p.fill(x, y, w, 27, RAIL);
        p.fill(x, y + 26, w, 1, LINE);
        p.mark(x + 9, y + 7);
        boolean large = w >= 704, brand = w >= 536, tiny = w < 410;
        if (brand) p.text("§lSkyMargin", x + 29, y + 9, WHITE);
        int left = x + (large ? 103 : brand ? 91 : 28);
        int[] sizes = large ? new int[]{65, 79, 72, 72, 72, 57, 61} :
                brand ? new int[]{45, 34, 43, 46, 45, 45, 45} :
                tiny ? new int[]{20, 20, 25, 28, 25, 24, 24} : new int[]{25, 28, 35, 42, 43, 38, 39};
        String[] labels = {brand ? "Bazaar" : "BZ", large ? en ? "Auction BIN" : "拍賣 BIN" : "BIN",
                en ? "Flips" : large ? "玩家轉售" : "轉售", en ? "Charts" : large ? "價格走勢" : "走勢",
                en ? "Events" : large ? "活動日曆" : "活動",
                en ? "Craft" : large ? "製作工坊" : "工坊", en ? "Funds" : large ? "投資理財" : "理財"};
        if (tiny) labels = en ? new String[]{"BZ","AH","Flip","Plot","Cal","Lab","$"}
                : new String[]{"BZ","AH","轉售","走勢","活動","工坊","理財"};
        String[] hints = en ? new String[]{"Buy order, then sell offer", "Buy It Now listings only",
                "Matched purchases, resales and active relists", "Price history and market movers", "Event times, updates, item guide and trade windows",
                "Crafts, forge costs and NPC resales", "Local portfolio, allocation and trades"}
                : new String[]{"買單入貨，再掛賣單", "只比較一口價拍賣", "其他玩家嘅轉售成交同重新放盤", "歷史價格、升幅榜同跌幅榜",
                "活動時間、物品圖鑑同買賣時段", "合成、鍛造同 NPC 收購利潤", "資產、持倉、資金分配同本機帳簿"};
        for (var tab : Tab.values()) {
            int i = tab.ordinal();
            p.button(labels[i], left, y + 3, sizes[i], 23, selected == tab, () -> jump.accept(tab), hints[i]);
            left += sizes[i] + (tiny ? 2 : 3);
        }
        int right = x + w;
        p.button(en ? "繁" : "EN", right - 103, y + 5, 24, 17, false, language, en ? "繁體中文" : "English");
        p.button(en ? "Setup" : "設定", right - 75, y + 5, 43, 17, false, setup,
                en ? "Budget, time, tax, background refresh" : "本金、時間、稅率、背景更新");
        p.button("X", right - 28, y + 5, 20, 17, false, close, "Esc");
    }
}
