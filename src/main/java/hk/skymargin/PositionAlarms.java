package hk.skymargin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** Optional notifications based solely on already-received quotes. No network requests or player actions. */
final class PositionAlarms {
    record Notice(int no, String name, boolean loss, double rate) {}
    private record Key(int no, String id, long bought) {}
    private record Last(int zone, long gainAt, long riskAt) {}
    private final Map<Key, Last> last = new HashMap<>();
    private Bazaar.Book book;
    private Ledger.State state;
    private int gain, risk, tax;
    private static final long COOLDOWN = 30L * EventBook.MIN;

    void clear() { last.clear(); book = null; state = null; }
    List<Notice> due(Ledger.State current, MarketService.Snapshot snapshot, Settings prefs, long now) {
        if (!prefs.positionAlerts || current.lots().isEmpty()) {
            if (state != null) clear();
            return List.of();
        }
        if (!snapshot.usable(false, now) || prefs.taxMode == Settings.TaxMode.AUTO && !snapshot.taxKnown(now))
            return List.of();
        int rate = prefs.tax(snapshot.derpyNow(now));
        if (snapshot.bazaar() == book && state == current && gain == prefs.takeProfit
                && risk == prefs.stopLoss && tax == rate) return List.of();
        book = snapshot.bazaar();
        state = current;
        gain = prefs.takeProfit;
        risk = prefs.stopLoss;
        tax = rate;
        var result = new ArrayList<Notice>();
        var open = new java.util.HashSet<Key>();
        for (var pos : Capital.value(current, snapshot, prefs, now).rows()) {
            var lot = pos.lot();
            if (lot.ah()) continue;
            var key = new Key(lot.no(), lot.id(), lot.time());
            open.add(key);
            if (!pos.known()) continue;
            int zone = pos.roi() >= gain ? 1 : pos.roi() <= -risk ? -1 : 0;
            Last old = last.getOrDefault(key, new Last(0,0,0));
            long up = old.gainAt(), down = old.riskAt();
            if (zone != 0 && zone != old.zone() && now - (zone > 0 ? up : down) >= COOLDOWN) {
                result.add(new Notice(lot.no(),lot.name(),zone < 0,pos.roi()));
                if (zone > 0) up = now;
                else down = now;
            }
            last.put(key,new Last(zone,up,down));
        }
        last.keySet().retainAll(open);
        return List.copyOf(result);
    }
    void tick(Minecraft mc, Ledger ledger, MarketService.Snapshot snapshot, Settings prefs, long now) {
        if (mc.level == null || mc.player == null) { if (state != null) clear(); return; }
        var notices = due(ledger.state(),snapshot,prefs,now);
        if (notices.isEmpty()) return;
        boolean en = prefs.english;
        var focus = notices.stream().filter(Notice::loss).findFirst().orElse(notices.getFirst());
        String title = focus.loss() ? (en ? "BZ loss flag" : "BZ 虧損提示") : (en ? "BZ target" : "BZ 達標提示");
        title += "   " + PriceChart.signed(focus.rate());
        String body = "#" + focus.no() + "  " + focus.name();
        if (notices.size() > 1) body += "  +" + (notices.size() - 1);
        SystemToast.add(mc.gui.toastManager(),new SystemToast.SystemToastId(7000),
                Component.literal(title),Component.literal(body));
    }
}
