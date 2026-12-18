package hk.skymargin;

import static hk.skymargin.EventBook.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** Opt-in, one chosen occurrence. No background network I/O and no server messages. */
final class EventAlarms {
    enum Phase { BUY, SELL }
    record Alarm(Kind kind, long start, long end, String item, Phase phase) {
        Alarm(Kind kind, long start, long end) { this(kind, start, end, "", null); }
        Alarm(Event event) { this(event.kind(), event.start(), event.end()); }
        Alarm(Event event, Asset asset, EventStudy.Interval time, boolean buying) {
            this(event.kind(), time.from(), time.to(), asset.id(), buying ? Phase.BUY : Phase.SELL);
        }
        boolean valid() {
            if (kind == null || kind.special() || start < EPOCH || end <= start
                    || end >= 4_102_444_800_000L || end - start > YEAR) return false;
            if (phase == null) return item == null || item.isEmpty();
            return item != null && !kind.point() && end - start <= 30 * MIN
                    && (kind.assets.contains(new Asset(item, false)) ||
                        Guide.INSTANCE.entries(kind).containsKey(item) && Guide.INSTANCE.market(item) == Guide.Market.BZ);
        }
        long expires() { return phase != null || kind.point() ? start : end; }
    }
    record Notice(Alarm alarm, boolean ending) {
        long at() { return ending ? alarm.end : alarm.start; }
    }
    private final Set<Notice> sent = new HashSet<>();
    private long lastCheck;

    List<Notice> due(Set<Alarm> alerts, long now) {
        sent.removeIf(item -> item.at() < now || !alerts.contains(item.alarm));
        var result = new ArrayList<Notice>();
        for (Alarm alarm : alerts) {
            if (alarm == null || !alarm.valid() || alarm.expires() <= now) continue;
            boolean ending = alarm.start <= now;
            if (ending && alarm.kind.point()) continue;
            Notice notice = new Notice(alarm, ending);
            if (notice.at() - now <= 10 * MIN && sent.add(notice)) result.add(notice);
        }
        return result;
    }

    void tick(Minecraft mc, Settings prefs, long now) {
        if (prefs.alerts.isEmpty() || mc.level == null || mc.player == null || now / 1000 == lastCheck) return;
        lastCheck = now / 1000;
        prefs.alerts.removeIf(a -> a.expires() <= now);
        for (Notice n : due(prefs.alerts, now)) {
            var event = n.alarm.kind;
            boolean en = prefs.english;
            String title = en ? event.en : event.zh;
            String body = (n.ending ? (en ? "Ends " : "完場 ") : (en ? "Starts " : "開場 "))
                    + PriceChart.clock(n.at()) + " · " + Numbers.age(n.at() - now);
            if (n.alarm.phase != null) {
                title = (n.alarm.phase == Phase.BUY ? (en ? "Entry watch " : "買入觀察 ") : (en ? "Exit watch " : "賣出觀察 "))
                        + PriceChart.clock(n.at());
                body = MarketJson.fallbackName(n.alarm.item);
            }
            SystemToast.add(mc.gui.toastManager(), new SystemToast.SystemToastId(7000),
                    Component.literal(title), Component.literal(body));
        }
    }
}
