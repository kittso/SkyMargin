package hk.skymargin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;

final class ResearchLive {
    private ResearchLive() {}
    private static ResearchService.State await(ResearchService service, ResearchService.Request job,
                                              Predicate<ResearchService.State> ready) throws Exception {
        long begin = System.currentTimeMillis();
        service.request(job);
        ResearchService.State state;
        String last = "";
        while (!ready.test(state = service.state())) {
            if (!last.equals(state.busy()) && !state.busy().isEmpty())
                System.out.println("Fetching " + state.busy());
            last = state.busy();
            if (!state.failures().isEmpty() || System.currentTimeMillis() - begin > 145_000)
                throw new AssertionError("Missing market data " + state.failures() + " " + job);
            Thread.sleep(100);
        }
        return state;
    }

    static void run(boolean week) throws Exception {
        Path cache = Path.of(".local/research-cache");
        Files.createDirectories(cache);
        try (var research = new ResearchService(cache)) {
            for (int days : week ? List.of(1, 7) : List.of(1)) {
                var job = new ResearchService.Request(false, Trends.Metric.BUY, days, "ENCHANTED_DIAMOND");
                var state = await(research, job, s -> s.chart(job.id(), false) != null && s.prices(days) != null);
                var moves = Trends.rank(state.bazaar(), state.prices(days), job.metric(),
                        days == 1 ? Trends.Period.DAY_AGO : Trends.Period.WEEK_AGO, true, true, "");
                if (moves.isEmpty()) throw new AssertionError("Expected rising BZ items");
                System.out.println(days + "d BZ " + state.bazaar().quotes().size() + " tracked, " + moves.size()
                        + " rising, " + state.chart(job.id(), false).samples().size() + " chart points");
                for (var m : moves.subList(0, Math.min(3, moves.size())))
                    System.out.println(m.quote().name() + " " + m.base() + " -> " + m.price() + " " + Numbers.percent(m.change()));
            }
            var ah = new ResearchService.Request(false, Trends.Metric.AH, 0, "ASPECT_OF_THE_END");
            var state = await(research, ah, s -> s.chart(ah.id(), true) != null && s.auctions() != null);
            System.out.println("AH " + state.auctions().quotes().size() + " items, "
                    + state.chart(ah.id(), true).samples().size() + " chart points");
            state = await(research, ResearchService.SOLD, s -> s.sales() != null);
            System.out.println(state.sales().day() + " matched " + state.sales().pairs().size());
            if (state.sales().pairs().isEmpty()) throw new AssertionError("No trades");
            research.request(ResearchService.OFF);
        }
        System.out.println("PASS live market research");
    }
}
