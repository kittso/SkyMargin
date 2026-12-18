package hk.skymargin;

import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

public final class SkyMargin implements ClientModInitializer {
    static final class Session {
        final MarketService market;
        final ResearchService research;
        final Ledger ledger;
        final EventBook calendar = new EventBook();
        final EventAlarms alarms = new EventAlarms();
        final PositionAlarms positionAlarms = new PositionAlarms();
        Settings prefs;
        final Path file;
        final KeyMapping key;
        boolean watching;
        boolean auction;
        boolean saved = true;

        Session(MarketService market, Path file, KeyMapping key) {
            this.market = market;
            this.file = file;
            this.key = key;
            research = new ResearchService(file.resolveSibling("skymargin-history"));
            ledger = new Ledger(file.resolveSibling("skymargin-capital.json"));
            prefs = Settings.read(file);
        }

        void save() { saved = prefs.write(file); }
        EventBook.Schedule schedule(long now) {
            return calendar.get(market.snapshot().events(), research.terms(), now);
        }
    }

    private Session session;
    private boolean openNextTick;

    @Override public void onInitializeClient() {
        var key = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.skymargin.open", GLFW.GLFW_KEY_J, KeyMapping.Category.MISC));
        var file = FabricLoader.getInstance().getConfigDir().resolve("skymargin.json");
        session = new Session(new MarketService(), file, key);
        ClientLifecycleEvents.CLIENT_STARTED.register(client ->
                session.prefs.firstRunLanguage(file, client.getLanguageManager().getSelected()));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) ->
                dispatcher.register(ClientCommands.literal("skymargin").executes(ctx -> {
                    openNextTick = true;
                    return 1;
                })));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            session.market.close();
            session.research.close();
        });
    }

    private void tick(Minecraft mc) {
        while (session.key.consumeClick()) {
            if (mc.gui.screen() == null && mc.player != null) openNextTick = true;
        }
        if (openNextTick) {
            openNextTick = false;
            if (mc.player != null && mc.gui.screen() == null) mc.gui.setScreen(new MarketScreen(session));
        }
        if (mc.level == null) session.watching = false;
        session.alarms.tick(mc, session.prefs, System.currentTimeMillis());
        session.positionAlarms.tick(mc, session.ledger, session.market.snapshot(), session.prefs, System.currentTimeMillis());
        MarketService.Demand market = session.watching ? MarketService.Demand.BACKGROUND : MarketService.Demand.OFF;
        ResearchService.Request research = ResearchService.OFF;
        if (mc.level != null && mc.gui.screen() instanceof MarketScreen) {
            market = session.auction ? MarketService.Demand.AUCTIONS : MarketService.Demand.BAZAAR;
        } else if (mc.level != null && mc.gui.screen() instanceof ResearchScreen page) {
            market = page.marketDemand(market);
            research = page.researchDemand();
        } else if (mc.level != null && mc.gui.screen() instanceof CalendarScreen page) {
            market = session.watching ? MarketService.Demand.TRACK_EVENTS : MarketService.Demand.EVENTS;
            research = page.researchDemand();
        } else if (mc.level != null && mc.gui.screen() instanceof DeskScreen page) {
            market = page.marketDemand(market);
            research = page.researchDemand();
        }
        session.market.request(market);
        session.research.request(research);
    }
}
