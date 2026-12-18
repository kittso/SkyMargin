package hk.skymargin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class Ranking {
    private Ranking() {}

    static List<Idea> opportunities(MarketService.Snapshot data, Settings prefs, boolean ah, long now) {
        if (!data.usable(ah, now)) return List.of();
        boolean derpy = data.derpyNow(now);
        List<Idea> rows = ah ? Auctions.ideas(data.auctions(), data.tape(), prefs, derpy, now)
                : Bazaar.ideas(data.bazaar(), data.catalog(), prefs, derpy);
        sort(rows, prefs.sort, ah);
        return rows;
    }

    // A one-minute sales sample does not support an hourly revenue forecast for a BIN.
    static void sort(List<Idea> rows, Settings.Sort by, boolean ah) {
        Comparator<Idea> rank = switch (by) {
            case RETURN -> Comparator.comparingDouble(Idea::roi);
            case PROFIT -> Comparator.comparingDouble(Idea::profit);
            case SPEED -> ah ? Comparator.comparingInt(i -> ((Idea.Lot) i.details()).sales())
                    : Comparator.comparingDouble(Idea::hourly);
        };
        rows.sort(rank.thenComparingDouble(Idea::profit).reversed().thenComparing(Idea::key));
    }

    static List<Idea> filter(List<Idea> all, String query, boolean starred, Settings prefs) {
        List<Idea> result = new ArrayList<>();
        for (Idea row : all) {
            if (starred && !prefs.stars.contains(row.key())) continue;
            if (query.isBlank() || row.matches(query)) result.add(row);
        }
        return result;
    }
}
