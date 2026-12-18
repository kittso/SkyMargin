package hk.skymargin;

import static hk.skymargin.Ledger.*;
import static hk.skymargin.Production.*;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

final class CapitalTests {
    private static int checks;
    private static final long NOW = 1_790_000_000_000L;
    private static final String FIN = "SHARK_FIN", EFIN = "ENCHANTED_SHARK_FIN";
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    private static void invalid(Ledger.Error code, Runnable r) {
        try { r.run(); throw new AssertionError("Should have rejected " + code); }
        catch (Ledger.Invalid ex) { check(code == ex.reason, "Wrong rejection " + ex.reason); }
    }
    private static Bazaar.Side levels(long best, int depth) {
        return new Bazaar.Side(best, depth, 4, List.of(new Bazaar.Level(best,depth)));
    }
    private static Bazaar.Product pair(String id, long bid, long ask, int depth) {
        return new Bazaar.Product(id,levels(bid,depth),levels(ask,depth),100_000_000,100_000_000);
    }
    private static MarketService.Snapshot snap(Bazaar.Product... products) {
        return new MarketService.Snapshot(new Bazaar.Book(NOW,products.length,List.of(products)),null,
                new Auctions.Tape(),Map.of(FIN,new MarketJson.Item("Shark Fin",false,121)),false,NOW,Map.of(),
                0,0,0,new EventBook.Data());
    }
    private static Entry deposit(long n) { return Entry.cash(true,NOW,n); }
    private static Entry buy(String id, int units, long cost) { return Entry.buy(NOW,id,id,false,units,cost,0); }
    private static void guide() throws Exception {
        Guide guide = Guide.INSTANCE;
        var fish = guide.entries(EventBook.Kind.FISH);
        check(guide.groups.size() >= 17 && guide.recipes.size() >= 2900,"catalog included");
        check(fish.size() >= 44,"fishing associations");
        check(fish.get("GREAT_WHITE_SHARK_TOOTH").reasons().get(Guide.Role.DROP).contains("Great White Shark"),"shark drop");
        check(fish.get("SHARK_BAIT").reasons().containsKey(Guide.Role.USE),"festival gear");
        check(fish.get("PET_MEGALODON").reasons().get(Guide.Role.DROP).size() == 2,"two shark sources");
        check(fish.get("SHARK_SCALE_CHESTPLATE").reasons().containsKey(Guide.Role.MAKE),"recipe closure");
        check(guide.produces(EFIN).stream().anyMatch(x -> x.parts().equals(Map.of(FIN,160))),"fin cost");
        check(guide.consumes(FIN).stream().anyMatch(x -> x.out().equals(EFIN)), "reverse recipe");
        check(!guide.related(EventBook.Kind.FISH,new EventBook.Asset("BLUE_RING",true)), "unrelated secondary input");
        check(guide.related(EventBook.Kind.FISH,new EventBook.Asset(FIN,false)), "fishing marker");
        check(!guide.related(EventBook.Kind.FISH,new EventBook.Asset(FIN,true)), "venue isolation");
        var k = EventBook.Kind.FISH;
        var earlier = new EventBook.Event(k,NOW-7200000,NOW-3600000,"");
        var later = new EventBook.Event(k,NOW+3600000,NOW+7200000,"");
        var agenda = new EventBook.Schedule(List.of(earlier,later),null,NOW);
        check(AtlasScreen.closest(agenda,k,null,NOW) == later,"open next scheduled event");
        check(AtlasScreen.closest(agenda,k,earlier,NOW) == earlier,"preserve selected session");
        check(AtlasScreen.closest(agenda,k,null,NOW+3*EventBook.HOUR) == later,"latest past event");
        check(AtlasScreen.closest(agenda,k,null,NOW+31*EventBook.DAY) == null,"old item study hidden");
        check(!guide.entries(EventBook.Kind.DARK).containsKey("SPIRIT_MASK"), "dungeon item not dark auction");
        check(guide.recipes.stream().allMatch(r -> r.count() > 0 && !r.parts().isEmpty() &&
                r.parts().entrySet().stream().allMatch(e -> e.getValue() > 0 && !guide.ref(e.getKey()).name().isBlank())
                && !guide.ref(r.out()).name().isBlank()), "catalog foreign keys");
        for (var kind : guide.groups) check(guide.entries(kind).values().stream().allMatch(link ->
                !guide.ref(link.id()).name().isBlank() && !link.reasons().isEmpty() && link.reasons().values()
                .stream().allMatch(v -> !v.isEmpty() && v.stream().noneMatch(String::isBlank))),"evidence " + kind);
        var info = MarketJson.catalog(JsonParser.parseString("""
                {"items":[{"id":"A","name":"Fine","npc_sell_price":9.59},
                {"id":"B","name":"Bound","npc_sell_price":9,"soulbound":"COOP"},
                {"id":"C","name":"Unknown"},{"id":"D","name":"Negative","npc_sell_price":-6}]}
                """).getAsJsonObject());
        check(info.get("A").npc() == 95 && info.get("B").npc() == 0 && info.get("C").npc() == 0
                && info.get("D").npc() == 0,"conservative tenths and missing NPC price");
    }
    private static void workshop() {
        var prefs = new Settings();
        var raw = pair(FIN,90,100,160);
        var out = pair(EFIN,20000,21200,20);
        var asks = new Bazaar.Side(100,160,5,List.of(new Bazaar.Level(100,100),new Bazaar.Level(102,60)));
        check(fill(asks,160) == 16120 && fill(asks,161) == -1 && fill(asks,0) == -1,"visible depth");
        raw = new Bazaar.Product(FIN,raw.bids(),asks,8000,5000);
        var snap = snap(raw,out);
        var quotes = products(snap.bazaar());
        var recipe = Guide.INSTANCE.produces(EFIN).getFirst();
        var deal = craft(recipe,1,quotes,prefs,false,false,16120);
        check(deal != null && deal.cost() == 16120 && deal.gross() == 20000,"instant depth");
        check(deal.net() == 3630 && deal.fees() == 250 && deal.shock() == 2912,"after tax shock");
        check(craft(recipe,1,quotes,prefs,true,false,16120).net() == 2880,"quad tax");
        var order = craft(recipe,1,quotes,prefs,false,true,16120);
        check(order.gross() == 21199 && order.instantNet() == 3630 && order.minutes() > deal.minutes(),"sell offer");
        check(craft(recipe,2,quotes,prefs,false,false,1000000) == null,"over depth");
        check(craft(recipe,1,quotes,prefs,false,false,16119) == null,"over budget");
        check(craft(recipe,1,Map.of(EFIN,out),prefs,false,false,20000) == null,"missing component");
        check(craft(recipe,1,Map.of(FIN,raw),prefs,false,false,20000) == null,"missing output");
        var forge = Guide.INSTANCE.produces("REFINED_MITHRIL").stream().filter(Guide.Recipe::forge).findFirst().orElseThrow();
        var mithril = products(snap(pair("ENCHANTED_MITHRIL",90,100,500),pair("REFINED_MITHRIL",20000,21200,8)).bazaar());
        var forged = craft(forge,1,mithril,prefs,false,false,16000);
        check(forged.minutes() > 360 && forged.minutes() < 361 && forged.hourly() > 62 && forged.hourly() < 63,"forge / slot");
        check(craft(forge,2,mithril,prefs,false,false,60000) == null,"single slot");
        var npc = npc(raw,snap.catalog().get(FIN),160,prefs,false,20000);
        check(npc.gross() == 19360 && npc.net() == 3240 && npc.fees() == 0 && npc.shock() == 2917,"NPC no exchange tax");
        check(npc(raw,snap.catalog().get(FIN),160,prefs,true,20000).cost() == 14560,"post bid");
        check(rank(Type.NPC,1,true,false,false,"",snap,prefs,NOW,20000).isEmpty() &&
                rank(Type.NPC,1,true,true,false,"",snap,prefs,NOW,20000).size()==1,"hide orders outside the time budget");
        check(rank(Type.NPC,1,true,false,false,"",snap(pair(FIN,90,100,80)),prefs,NOW,20000).size()==1,"quick NPC order");
        check(rank(Type.NPC,1,true,false,false,"",snap(pair(FIN,90,160,80)),prefs,NOW,20000).isEmpty(),"avoid inflated NPC gap");
        check(npc(raw,null,1,prefs,false,20000) == null,"no NPC fallback");
        check(npc(raw,new MarketJson.Item("Fin",true,5_000_000_001L),1,prefs,false,20000) == null,"NPC cap");
        check(rank(Type.CRAFT,1,false,false,false,"shark fin",snap,prefs,NOW,22000).size() == 1,"search production");
        check(rank(Type.CRAFT,1,false,false,false,"",snap,prefs,NOW+500000,22000).isEmpty(),"stale production");
        var decline = snap(raw,pair(EFIN,14000,15500,10));
        check(rank(Type.CRAFT,1,false,false,false,"",decline,prefs,NOW,20000).isEmpty(),"exclude loss");
        check(rank(Type.CRAFT,1,false,true,false,"",decline,prefs,NOW,20000).getFirst().net() < 0,"include loss");
    }

    private static void accounting() {
        check(parse("5T") == LIMIT && parse("12.5k") == 125000 && parse("0.1") == 1 &&
                parse("1,000,000.1") == 10_000_001 && parse("0.00012m") == 1200,"exact amount parsing");
        for (String bad : List.of("0.01","1e5","NaN","5.1t","-10","1.23","1,2","",",","8,888,881,000,123,456"))
            check(parse(bad) == -1,"invalid amount " + bad);
        var open = Entry.buy(NOW,FIN,"Shark Fin",false,3,100,1);
        var start = replay(List.of(deposit(300),open));
        var lot = start.lots().getFirst();
        check(start.base() == 300 && start.cost() == 101 && start.cash() == 199 && lot.no() == 2,"basis includes purchase fee");
        check(lot.costFor(1) == 33 && portion(LIMIT,999999,1000000) == LIMIT - LIMIT/1000000,"pro rata without overflow");
        var first = Entry.sell(NOW+1,lot,1,41,2);
        var partial = replay(List.of(deposit(300),open,first));
        check(partial.cost() == 68 && partial.realized() == 6 && partial.cash() == 238 &&
                partial.lots().getFirst().count() == 2,"partial sale");
        var finalSale = Entry.sell(NOW+2,lot,2,52,1);
        var closed = replay(List.of(deposit(300),open,first,finalSale,Entry.cash(false,NOW+3,51)));
        check(closed.realized() == -11 && closed.cost() == 0 && closed.lots().isEmpty() && closed.cash() == 238
                && closed.funded() == 249 && closed.realizedSince(NOW+2) == -17,"rounding remainder plus withdrawal");
        check(closed.funded()+closed.realized() == closed.base(),"accounting identity");
        invalid(Ledger.Error.UNITS,() -> replay(List.of(deposit(300),open,first,finalSale,first)));
        invalid(Ledger.Error.UNITS,() -> replay(List.of(deposit(300),open,Entry.sell(NOW,lot,4,25,0))));
        invalid(Ledger.Error.INVALID,() -> replay(List.of(deposit(300),open,Entry.mark(NOW,lot,1))));
        invalid(Ledger.Error.BALANCE,() -> replay(List.of(deposit(100),open)));
        invalid(Ledger.Error.BALANCE,() -> replay(List.of(Entry.cash(false,NOW,2))));
        invalid(Ledger.Error.INVALID,() -> replay(List.of(deposit(0))));
        invalid(Ledger.Error.FULL,() -> replay(List.of(deposit(LIMIT),deposit(1))));
        invalid(Ledger.Error.INVALID,() -> replay(List.of(deposit(300),buy("BOGUS ID",1,1))));
        invalid(Ledger.Error.UNITS,() -> replay(List.of(deposit(300),Entry.buy(NOW,FIN,FIN,true,2,100,0))));
        invalid(Ledger.Error.INVALID,() -> replay(List.of(deposit(300),Entry.buy(NOW,FIN,"§aName",false,1,100,0))));
    }

    private static void storage(Path dir) throws Exception {
        Path file = dir.resolve("demo.json");
        Ledger book = new Ledger(file);
        check(book.state().empty() && !Files.exists(file),"read only until commit");
        check(book.preview(deposit(125)).cash() == 125 && !Files.exists(file),"preview isolated");
        check(book.add(deposit(300)) == Ledger.Error.NONE,"deposit persisted");
        check(book.add(buy(FIN,1,301)) == Ledger.Error.BALANCE && new Ledger(file).state().cash() == 300,"reject overspend");
        Ledger old = new Ledger(file);
        check(book.add(buy(FIN,2,90)) == Ledger.Error.NONE,"save position");
        check(old.add(deposit(50)) == Ledger.Error.CHANGED,"detect changed file");
        check(new Ledger(file).state().equals(book.state()),"replay from disk");
        check(book.undo() == Ledger.Error.NONE && book.state().lots().isEmpty() && book.state().cash() == 300,"undo latest");
        check(new Ledger(file).state().equals(book.state()),"undo persisted");
        Files.writeString(file,"{broken");
        var repair = new Ledger(file);
        check(repair.protectedFile() && repair.usingBackup() && repair.state().cash() == 210,"read fallback");
        check(repair.add(deposit(5)) == Ledger.Error.PROTECTED && repair.undo() == Ledger.Error.PROTECTED &&
                Files.readString(file).equals("{broken"),"do not overwrite broken journal");
        Files.writeString(dir.resolve("demo.json.bak"),"{}");
        repair = new Ledger(file);
        check(repair.protectedFile() && !repair.usingBackup() && repair.state().empty(),"fail closed");
        var settings = dir.resolve("prefs.json");
        Files.writeString(settings,"{\"itemLimit\":110,\"cashReserve\":-1,\"stopLoss\":40,\"slots\":7,\"budget\":5859}");
        var s = Settings.read(settings);
        check(s.itemLimit == 20 && s.cashReserve == 20 && s.stopLoss == 5 && s.slots == 5 && s.budget == 5859,"old preferences preserved");
        s.itemLimit=33; s.slots=3; s.takeProfit=20;
        check(s.write(settings) && Settings.read(settings).itemLimit == 33 && Settings.read(settings).slots == 3 &&
                Settings.read(settings).takeProfit == 20,"save preferences");
    }
    private static void valuation() {
        var s = new Settings();
        var bids = new Bazaar.Side(100,4,4,List.of(new Bazaar.Level(100,2),new Bazaar.Level(98,2)));
        var m = snap(new Bazaar.Product(FIN,bids,levels(103,5),10,10));
        var two = replay(List.of(deposit(1000),buy(FIN,1,88),buy(FIN,3,270)));
        var v = Capital.value(two,m,s,NOW);
        check(v.proceeds() == 391 && v.pricedCost() == 358 && v.missing() == 0 && v.floating() == 33,"no repeated best bid");
        check(v.rows().getFirst().exit() == 98 && v.rows().getLast().exit() == 293,"combined depth split");
        check(Capital.value(two,m,s,NOW+500000).missing() == 2,"stale mark");
        var excess = replay(List.of(deposit(1000),buy(FIN,2,88),buy(FIN,3,270)));
        check(Capital.value(excess,m,s,NOW).missing() == 2,"insufficient depth across lots");
        var bin = Entry.buy(NOW,"PET_MEGALODON","Megalodon",true,1,30000000,0);
        var list = List.of(deposit(100000000),bin);
        var sold = replay(list);
        check(Capital.value(sold,m,s,NOW).missing() == 1,"never infer comparable BIN");
        var lot = sold.lots().getFirst();
        var marked = replay(List.of(list.getFirst(),bin,Entry.mark(NOW,lot,40000000)));
        check(marked.cash() == sold.cash() && marked.realized() == 0,"non-cash valuation");
        var val = Capital.value(marked,m,s,NOW);
        check(val.proceeds() == 39188000 && val.floating() == 9188000,"net BIN estimate");
        check(Capital.value(marked,m,s,NOW+EventBook.DAY).missing() == 1 &&
                Capital.value(marked,m,s,NOW-1).missing() == 1,"mark expiration");
        var low = replay(List.of(list.getFirst(),bin,Entry.mark(NOW,lot,100)));
        check(Capital.value(low,m,s,NOW).proceeds() == -11910 && Capital.value(low,m,s,NOW).missing() == 0,
                "show negative cashflow if fees exceed resale price");
        for (boolean ah : new boolean[]{false,true}) for (boolean quad : new boolean[]{false,true}) {
            for (int target : new int[]{0,10,30}) {
                boolean valid = true;
                for (long cost : new long[]{1,10,1234567,9888000,9900000,9900001,10000000,10101000,
                        10416660,96000000,97000000,99999999,100000000,999999999,1_000_000_000L,Ledger.LIMIT}) {
                    var test = new Lot(1,FIN,FIN,ah,ah?1:7,cost,NOW,0,0);
                    long quote = Capital.target(test,target,s,quad);
                    long goal = Math.ceilDiv(cost*(100L+target),100L);
                    long gross = quote*test.count(), prev = gross - (ah ? 10 : test.count());
                    valid &= gross - Capital.fee(gross,ah,s,quad) >= goal &&
                            prev - Capital.fee(prev,ah,s,quad) < goal && (!ah || quote%10==0);
                }
                check(valid, "minimal break-even / target at tax boundaries " + ah + " " + quad + " " + target);
            }
        }
    }

    private static void allocation() {
        Settings prefs = new Settings();
        prefs.budget = 10000;
        var m = snap(pair(FIN,100,111,5000),pair("BAR",500,567,3000),pair("TEST",100,103,2500),
                pair("WIDE",100,128,4000),pair("X",240,260,5000),pair("Y",300,326,5000),
                pair("Z",120,128,5000));
        var sim = Capital.allocate(replay(List.of()),m,prefs,NOW,true);
        check(sim.simulated() && sim.available() == 80000 && sim.retained() == 20000 && sim.limit() == 20000,"simulated capital");
        check(sim.used() <= 80000 && sim.used() > 60000 && sim.stress() > 0 && sim.net() > sim.stress(),"concurrent allocation");
        check(sim.picks().stream().allMatch(i -> i.cost() <= 2000 && !i.id().equals("TEST") && !i.id().equals("WIDE") &&
                ((Idea.Order)i.details()).priceDropNet() > 0),"per-item cap and strict filter");
        check(sim.picks().stream().mapToLong(i -> Math.round(i.profit()*10)).sum() == sim.net(),"aggregate profit");
        var held = replay(List.of(deposit(100000),buy(FIN,60,20000)));
        var p = Capital.allocate(held,m,prefs,NOW,true);
        check(!p.simulated() && p.available() == 60000 && p.picks().stream().noneMatch(i -> i.id().equals(FIN)) &&
                p.used() <= p.available(),"existing lot exposure");
        var thin = snap(pair("TEST",1000,1030,2500));
        check(Capital.allocate(held,thin,prefs,NOW,true).picks().isEmpty() &&
                Capital.allocate(held,thin,prefs,NOW,false).picks().size() == 1,"toggle downside rule");
        prefs.slots = 1;
        check(Capital.allocate(held,m,prefs,NOW,true).picks().size() == 1,"slot count");
        check(Capital.allocate(held,m,prefs,NOW+500000,true).picks().isEmpty(),"stale bids");
        check(Capital.available(replay(List.of(deposit(100000),buy(FIN,50,85000))),prefs) == 0,"reserve protected");
        check(Capital.available(replay(List.of(deposit(1000000))),prefs) == 100000,"manual budget cap");
    }
    private static void performance() {
        long early = NOW - 9 * EventBook.DAY;
        var funds = Entry.cash(true,early,50000);
        var lot1 = Entry.buy(early,FIN,"Shark Fin",false,4,396,4);
        var lot2 = Entry.buy(early+1,FIN,"Shark Fin ×5",true,1,1000,0);
        var stock = replay(List.of(funds,lot1,lot2)).lots();
        var state = replay(List.of(funds,lot1,lot2,Entry.sell(early+200,stock.getFirst(),1,160,10),
                Entry.sell(NOW,stock.getFirst(),2,180,5),
                Entry.sell(NOW,stock.getLast(),1,1080,20)));
        var all = Performance.rank(state,NOW,30,false);
        check(all.size()==2 && all.getFirst().ah() && all.getFirst().name().equals("Shark Fin"),"venue isolation and profit order");
        var bz = all.getLast();
        check(bz.trades()==2 && bz.units()==3 && bz.cost()==300 && bz.proceeds()==340 && bz.fees()==15 &&
                bz.profit()==25 && bz.winRate()==50,"partial sales weighted cost and realized amounts");
        check(bz.meanHold()==(NOW-early+200)/2,"hold duration by sale");
        check(Performance.rank(state,NOW,0,true).getFirst().equals(bz),"ROI ordering");
        check(Performance.rank(state,NOW,7,false).getLast().profit()==-25,"exclude older sale");
        check(Performance.rank(state,early+1,0,false).isEmpty(),"exclude future record");
        check(Performance.rank(state,NOW,0,false).stream().mapToLong(Performance.Result::profit).sum()==state.realized(),
                "reconcile to journal");
    }
    private static void notifications() {
        var prefs = new Settings();
        var alerts = new PositionAlarms();
        var stock = replay(List.of(deposit(10000),buy(FIN,10,1000)));
        var up = snap(pair(FIN,120,130,20));
        check(alerts.due(stock,up,prefs,NOW).isEmpty(),"alerts off by default");
        prefs.positionAlerts = true;
        check(alerts.due(stock,up,prefs,NOW+9*EventBook.MIN).isEmpty(),"no stale alert");
        var notice = alerts.due(stock,up,prefs,NOW);
        check(notice.size()==1 && !notice.getFirst().loss() && notice.getFirst().rate()==18.5,"after-tax target alert");
        check(alerts.due(stock,up,prefs,NOW+1).isEmpty() && alerts.due(stock,snap(pair(FIN,125,129,20)),prefs,NOW+2).isEmpty(),
                "deduplicate persistent gain");
        check(alerts.due(stock,snap(pair(FIN,90,100,9)),prefs,NOW+3).isEmpty(),"no partial liquidity alert");
        check(alerts.due(stock,snap(pair(FIN,90,100,11)),prefs,NOW+4).getFirst().loss(),"switch to risk");
        check(alerts.due(stock,up,prefs,NOW+5).isEmpty(),"same-side cooldown");
        alerts.clear();
        var priced = Entry.buy(NOW,"PET_MEGALODON","Meg",true,1,100,0);
        var ah = replay(List.of(deposit(200),priced,Entry.mark(NOW,replay(List.of(deposit(200),priced)).lots().getFirst(),200000)));
        check(alerts.due(ah,up,prefs,NOW).isEmpty(),"no signals from manual BIN marks");
        var unverified = new MarketService.Snapshot(up.bazaar(),null,up.tape(),up.catalog(),false,0,
                Map.of(),0,0,0,new EventBook.Data());
        check(alerts.due(stock,unverified,prefs,NOW).isEmpty(),"require known automatic tax");
    }
    static void run() throws Exception {
        guide();
        workshop();
        accounting();
        var dir = Files.createTempDirectory("skymargin-ledger-test");
        try { storage(dir); }
        finally {
            try (var stream = Files.list(dir)) {
                for (var file : stream.toList()) Files.deleteIfExists(file);
            }
            Files.deleteIfExists(dir);
        }
        valuation();
        allocation();
        notifications();
        performance();
        System.out.println("PASS " + checks + " checks across 8 guide, workshop and ledger test groups.");
    }
}
