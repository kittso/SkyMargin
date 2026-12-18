package hk.skymargin;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.PopupScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.lwjgl.glfw.GLFW;

/** Isolated UI test plug-in. Optional end-to-end mode opens a temporary local demo world. Not part of the release. */
public final class ScreenSmoke implements ClientModInitializer {
    private int ticks;
    private boolean testingWorld;
    private int worldStep;
    private int waits;
    private MarketScreen screen;
    private ResearchScreen research;
    private CalendarScreen calendar;
    private DeskScreen desk;
    private SkyMargin.Session session;
    private final long mockTime = System.currentTimeMillis();
    private int l, t, r;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!client.isGameLoadFinished() || client.gui.overlay() != null) return;
            if (++ticks % 12 == 0) {
                try {
                    if (testingWorld) world(client);
                    else step(client, ticks / 12);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            }
        });
    }

    private JsonObject sample(Hypixel.Feed feed, int page) throws IOException {
        String key = feed.name().toLowerCase(java.util.Locale.ROOT);
        Path local = Path.of(System.getProperty("skymargin.data", "fixtures"), key + ".json");
        if ((feed == Hypixel.Feed.BAZAAR || feed == Hypixel.Feed.ITEMS) && Files.isRegularFile(local)) {
            try (var reader = Files.newBufferedReader(local)) {
                JsonObject result = MarketJson.read(reader);
                result.addProperty("lastUpdated", mockTime);
                return result;
            }
        }
        return Fixtures.feed(feed, mockTime, page);
    }

    private void frame(Minecraft mc, String name) {
        if (mc.gui.screen() != (desk != null ? desk : calendar != null ? calendar : research == null ? screen : research))
            throw new AssertionError("UI unexpectedly changed at " + name + " to " + mc.gui.screen());
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.gameRenderer.mainRenderTarget(), 1,
                message -> System.out.println("ScreenSmoke " + name + " " + message.getString()));
    }

    private void key(int code) { screen.keyPressed(new KeyEvent(code, 0, 0)); }

    private void click(int x, int y) {
        var event = new MouseButtonEvent(x, y, new MouseButtonInfo(0, 0));
        var active = desk != null ? desk : calendar != null ? calendar : research == null ? screen : research;
        if (!active.mouseClicked(event, false)) throw new AssertionError("Click missed " + x + ", " + y);
        active.mouseReleased(event);
    }

    private void layout() {
        int w = Math.min(screen.width - 10, 736);
        int h = Math.min(screen.height - 10, 410);
        l = (screen.width - w) / 2;
        t = (screen.height - h) / 2;
        r = l + w;
        System.out.println("ScreenSmoke dimensions: " + screen.width + " x " + screen.height);
    }

    private void step(Minecraft mc, int index) throws Exception {
        switch (index) {
            case 1 -> {
                KeyMapping mapping = KeyMapping.get("key.skymargin.open");
                if (mapping == null || !mapping.saveString().equals("key.keyboard.j"))
                    throw new AssertionError("J mapping was not registered");
                var market = new MarketService(this::sample, System::currentTimeMillis);
                session = new SkyMargin.Session(market, mc.gameDirectory.toPath().resolve("preferences.json"), mapping);
                for (int i = 0; i < 3; i++) market.step(MarketService.Demand.BAZAAR);
                screen = new MarketScreen(session);
                mc.gui.setScreen(screen);
                layout();
            }
            case 2 -> frame(mc, "01-bazaar");
            case 3 -> {
                click(r - 54, t + 12);
                if (screen.getFocused() == null) throw new AssertionError("Budget field should have focus");
                for (char c : "2.5m".toCharArray()) screen.charTyped(new CharacterEvent(c));
            }
            case 4 -> frame(mc, "02-settings");
            case 5 -> {
                key(GLFW.GLFW_KEY_ENTER);
                if (session.prefs.budget != 2_500_000 || Settings.read(session.file).budget != 2_500_000)
                    throw new AssertionError("Budget did not persist");
            }
            case 6 -> {
                click(l + 24, t + 41);
                for (char c : "gold".toCharArray()) screen.charTyped(new CharacterEvent(c));
            }
            case 7 -> frame(mc, "03-filter");
            case 8 -> {
                key(GLFW.GLFW_KEY_ESCAPE);
                key(GLFW.GLFW_KEY_RIGHT);
                if (!session.auction) throw new AssertionError("Tab failed");
                session.market.step(MarketService.Demand.AUCTIONS);
                session.market.step(MarketService.Demand.AUCTIONS);
            }
            case 9 -> frame(mc, "04-bin");
            case 10 -> click(r - 91, t + 12);
            case 11 -> frame(mc, "05-english");
            case 12 -> {
                if (!session.prefs.english) throw new AssertionError("Language button failed");
                key(GLFW.GLFW_KEY_LEFT);
                screen.resize(320, 240);
                layout();
            }
            case 13 -> frame(mc, "06-small");
            case 14 -> click(l + 45, t + 82);
            case 15 -> frame(mc, "07-details");
            case 16 -> key(GLFW.GLFW_KEY_ESCAPE);
            case 17 -> click(r - 54, t + 12);
            case 18 -> frame(mc, "08-small-settings");
            case 19 -> {
                key(GLFW.GLFW_KEY_ESCAPE);
                key(GLFW.GLFW_KEY_J);
                if (mc.gui.screen() == screen) throw new AssertionError("J should close");
                session.market.close();
                session.research.close();
                if (Boolean.getBoolean("skymargin.world")) {
                    if (!mc.isDemo()) throw new AssertionError("Test needs the isolated demo client");
                    testingWorld = true;
                    mc.createWorldOpenFlows().createFreshLevel("Demo_World", MinecraftServer.DEMO_SETTINGS,
                            WorldOptions.DEMO_OPTIONS, WorldPresets::createNormalWorldDimensions, mc.gui.screen());
                } else pass(mc);
            }
            default -> throw new AssertionError("Unexpected stage " + index);
        }
    }

    private void world(Minecraft mc) throws Exception {
        if (mc.player == null || mc.level == null || !mc.hasSingleplayerServer()) return;
        if (!mc.isDemo() || mc.isMultiplayerServer()) throw new AssertionError("Expected a local demo world");
        if (worldStep == 0 && mc.gui.screen() != null) {
            if (mc.gui.screen() instanceof PopupScreen intro && intro.getTitle().getString()
                    .equals(Component.translatable("demo.help.title").getString())) {
                intro.onClose();
            }
            return;
        }
        // The demo tutorial can open several ticks after the player first appears.
        if (worldStep == 0 && mc.player.tickCount < 55) return;
        switch (++worldStep) {
            case 1 -> {
                var mapping = KeyMapping.get("key.skymargin.open");
                var bound = KeyMappingHelper.getBoundKeyOf(mapping);
                KeyMapping.set(bound, true);
                KeyMapping.click(bound);
                KeyMapping.set(bound, false);
            }
            case 2 -> {
                if (!(mc.gui.screen() instanceof MarketScreen active))
                    throw new AssertionError("J did not open SkyMargin in a local world: " + mc.gui.screen());
                screen = active;
                layout();
                System.out.println("ScreenSmoke in-world J passed");
            }
            case 12 -> {
                if (!screen.hasQuotes() && waits++ < 25) worldStep--;
                else if (!screen.hasQuotes()) throw new AssertionError("No usable live Bazaar quotes");
                else frame(mc, "09-world");
            }
            case 13 -> key(GLFW.GLFW_KEY_ESCAPE);
            case 14 -> {
                var dispatcher = ClientCommands.getActiveDispatcher();
                if (dispatcher == null || mc.getConnection() == null) throw new AssertionError("No client dispatcher");
                var command = dispatcher.getRoot().getChild("skymargin");
                if (command == null || !command.getChildren().isEmpty())
                    throw new AssertionError("Only the local dashboard command should be registered");
                int result = dispatcher.execute("skymargin",
                        (FabricClientCommandSource) (Object) mc.getConnection().getSuggestionsProvider());
                if (result != 1) throw new AssertionError("Client command error");
            }
            case 15 -> {
                if (!(mc.gui.screen() instanceof MarketScreen active))
                    throw new AssertionError("Command did not open SkyMargin");
                screen = active;
                System.out.println("ScreenSmoke local /skymargin passed");
            }
            case 16 -> frame(mc, "10-command");
            case 18 -> {
                if (Boolean.getBoolean("skymargin.portfolio") && !Boolean.getBoolean("skymargin.calendar")
                        && !Boolean.getBoolean("skymargin.research") && !Boolean.getBoolean("skymargin.fullscan")) {
                    worldStep = 97;
                    return;
                }
                if (Boolean.getBoolean("skymargin.calendar") && !Boolean.getBoolean("skymargin.research")
                        && !Boolean.getBoolean("skymargin.fullscan")) {
                    worldStep = 56;
                    return;
                }
                if (!Boolean.getBoolean("skymargin.fullscan")) {
                    if (Boolean.getBoolean("skymargin.research")) {
                        worldStep = 22;
                        return;
                    }
                    key(GLFW.GLFW_KEY_ESCAPE);
                    pass(mc);
                    return;
                }
                key(GLFW.GLFW_KEY_RIGHT);
                waits = 0;
            }
            case 19 -> {
                if (!screen.hasQuotes() && waits++ < 230) worldStep--;
                else if (!screen.hasQuotes()) throw new AssertionError("No live BIN results");
            }
            case 21 -> frame(mc, "11-world-bin");
            case 23 -> {
                if (Boolean.getBoolean("skymargin.research")) {
                    click(l + 275, t + 12);
                    research = (ResearchScreen) mc.gui.screen();
                    waits = 0;
                } else if (Boolean.getBoolean("skymargin.calendar")) {
                    worldStep = 56;
                } else if (Boolean.getBoolean("skymargin.portfolio")) {
                    worldStep = 97;
                } else {
                    key(GLFW.GLFW_KEY_ESCAPE);
                    pass(mc);
                }
            }
            case 24 -> {
                if (!research.hasFlips() && waits++ < 190) worldStep--;
                else if (!research.hasFlips()) throw new AssertionError("No matched trades");
            }
            case 25 -> frame(mc, "12-resales");
            case 26 -> {
                click(r - (r - l) / 3 + 28, t + Math.min(410, screen.height - 10) - 34);
                waits = 0;
            }
            case 27, 30, 35, 38 -> {
                if (!research.hasChart() && waits++ < 165) worldStep--;
                else if (!research.hasChart()) throw new AssertionError("No chart at stage " + worldStep);
                else if (worldStep == 27 && research.researchDemand().metric() != Trends.Metric.AH)
                    throw new AssertionError("Expected AH history");
                else if (worldStep == 35 && research.researchDemand().days() != 7)
                    throw new AssertionError("Expected 7d reference");
            }
            case 28 -> frame(mc, "13-ah-chart");
            case 29 -> {
                click(r - 330, t + 42);
                waits = 0;
            }
            case 31 -> frame(mc, "14-movers");
            case 32 -> {
                click(l + (r - l) * 43 / 100 + 76, t + 101);
                click(r - 33, t + 101);
            }
            case 33 -> frame(mc, "15-candles");
            case 34 -> {
                click(r - 191, t + 42);
                waits = 0;
            }
            case 36 -> frame(mc, "16-week");
            case 37 -> {
                click(l + 25, t + 41);
                for (char c : "booster cookie".toCharArray()) research.charTyped(new CharacterEvent(c));
                research.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0));
                click(r - 33, t + 101);
                waits = 0;
            }
            case 39 -> frame(mc, "17-search");
            case 40 -> {
                click(r - 91, t + 12);
                research.resize(320, 240);
            }
            case 41 -> frame(mc, "18-small-board");
            case 42 -> click(50, 87);
            case 43 -> frame(mc, "19-small-chart");
            case 44 -> research.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0));
            case 45 -> click(92, 17);
            case 46 -> frame(mc, "20-small-flips");
            case 47 -> click(55, 87);
            case 48 -> frame(mc, "21-small-pair");
            case 49 -> {
                research.resize(screen.width, screen.height);
                research.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0));
            }
            case 50 -> click(r - 320, t + 41);
            case 51 -> {
                if (research.marketDemand(MarketService.Demand.OFF) != MarketService.Demand.SALES)
                    throw new AssertionError("Recent sales demand missing");
                frame(mc, "22-observed");
            }
            case 52 -> click(r - 250, t + 41);
            case 53 -> {
                if (research.marketDemand(MarketService.Demand.OFF) != MarketService.Demand.AUCTIONS)
                    throw new AssertionError("Relist demand missing");
                frame(mc, "23-relists");
            }
            case 54 -> click(l + 128, t + 12);
            case 55 -> {
                if (!(mc.gui.screen() instanceof MarketScreen active)) throw new AssertionError("No Bazaar");
                screen = active;
                research = null;
                click(r - 112, t + Math.min(410, screen.height - 10) - 42);
                research = (ResearchScreen) mc.gui.screen();
                if (research.researchDemand().id().isEmpty() || research.researchDemand().metric() == Trends.Metric.AH)
                    throw new AssertionError("Selected item did not reach the chart");
            }
            case 56 -> {
                if (Boolean.getBoolean("skymargin.calendar")) {
                    click(r - 91, t + 12);
                    return;
                }
                if (Boolean.getBoolean("skymargin.portfolio")) {
                    click(r - 91, t + 12);
                    worldStep = 97;
                    return;
                }
                research.keyPressed(new KeyEvent(GLFW.GLFW_KEY_J, 0, 0));
                if (mc.gui.screen() != null) throw new AssertionError("Research should close on J");
                pass(mc);
            }
            case 57 -> {
                click(l + 423, t + 12);
                calendar = (CalendarScreen) mc.gui.screen();
                research = null;
                waits = 0;
            }
            case 58, 70, 76, 86 -> {
                // An always-available fixture for real-data runs outside Marina's term.
                if ((worldStep == 58 || worldStep == 86) && waits == 0 && calendar.selection().kind() != EventBook.Kind.FISH) {
                    click(l + 23, t + 41);
                    for (char c : "purple candy".toCharArray()) calendar.charTyped(new CharacterEvent(c));
                    calendar.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0));
                }
                if ((!calendar.ready() || worldStep == 70 && calendar.selection().kind() != EventBook.Kind.NEWS) && waits++ < 85)
                    worldStep--;
                else if (!calendar.ready()) throw new AssertionError("Missing calendar prices " + worldStep);
                else System.out.println("ScreenSmoke event " + calendar.selection().kind() + " " + calendar.researchDemand().id());
            }
            case 59 -> frame(mc, "24-events");
            case 60 -> click(r - 37, t + 69);
            case 61 -> {
                click(r - 36, t + 134);
                click(l + (r - l) * 41 / 100 + 38, t + 161);
            }
            case 62 -> frame(mc, "25-orders");
            case 63 -> {
                click(r - 37, t + 69);
                click(r - 36, t + 114);
                research = (ResearchScreen) mc.gui.screen();
                calendar = null;
                waits = 0;
            }
            case 64 -> {
                if (!research.hasChart() && waits++ < 60) worldStep--;
                else if (!research.hasChart()) throw new AssertionError("Calendar to chart failed");
            }
            case 65 -> frame(mc, "26-markers");
            case 66 -> {
                boolean hit = false;
                for (int i = r - 62; i > l + (r - l) * 43 / 100 + 10 && !hit; i--) {
                    var event = new MouseButtonEvent(i, t + 136, new MouseButtonInfo(0, 0));
                    hit = research.mouseClicked(event, false);
                }
                if (!hit) research.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0));
                System.out.println("ScreenSmoke clicked price marker " + hit);
                calendar = (CalendarScreen) mc.gui.screen();
                research = null;
            }
            case 67 -> frame(mc, "27-event-past");
            case 69 -> {
                click(l + 469, t + 41);
                waits = 0;
            }
            case 71 -> {
                if (calendar.selection().kind() != EventBook.Kind.NEWS) throw new AssertionError("No official news");
                frame(mc, "28-news");
            }
            case 72 -> click(l + 327, t + 41);
            case 73 -> frame(mc, "29-hourly");
            case 74 -> {
                click(l + 265, t + 41);
                waits = 0;
            }
            case 75 -> {
                click(l + 23, t + 41);
                if (calendar.selection() != null && calendar.selection().kind() == EventBook.Kind.FISH) {
                    String sameEvent = "shark fin";
                    for (char c : sameEvent.toCharArray()) calendar.charTyped(new CharacterEvent(c));
                    if (!calendar.researchDemand().id().equals("SHARK_FIN"))
                        throw new AssertionError("Search retained the previous item at the same festival");
                    for (int i = 0; i < sameEvent.length(); i++)
                        calendar.keyPressed(new KeyEvent(GLFW.GLFW_KEY_BACKSPACE, 0, 0));
                    System.out.println("ScreenSmoke same-event item selection passed");
                }
                for (char c : "purple candy".toCharArray()) calendar.charTyped(new CharacterEvent(c));
                calendar.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0));
            }
            case 77 -> {
                if (!calendar.researchDemand().id().equals("PURPLE_CANDY")) throw new AssertionError("Calendar search failed");
                frame(mc, "30-event-search");
            }
            case 78 -> {
                click(r - 91, t + 12);
                calendar.resize(320, 240);
            }
            case 79 -> frame(mc, "31-small-events");
            case 80 -> click(50, 88);
            case 81 -> frame(mc, "32-small-detail");
            case 82 -> calendar.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0));
            case 83 -> {
                calendar.resize(screen.width, screen.height);
                waits = 0;
            }
            case 84 -> click(r - 91, t + 12);
            case 85 -> click(l + 268, t + 40);
            case 87 -> {
                click(r - 31, t + 197);
                click(r - 31, t + 216);
                frame(mc, "33-windows");
            }
            case 88 -> {
                frame(mc, "34-price-alerts");
                var saved = Settings.read(mc.gameDirectory.toPath().resolve("config/skymargin.json"));
                if (saved.alerts.size() != 2 || saved.alerts.stream().anyMatch(a -> a.phase() == null))
                    throw new AssertionError("Both trade watch reminders must be saved");
            }
            case 89 -> {
                click(r - 31, t + 197);
                click(r - 31, t + 216);
                click(r - 90, t + 115);
                waits = 0;
            }
            case 90 -> {
                if (!calendar.compared() && waits++ < 120) worldStep--;
                else if (!calendar.compared()) throw new AssertionError("Related markets did not load");
            }
            case 91 -> frame(mc, "35-compare");
            case 92 -> click(l + (r - l) * 41 / 100 + 42, t + 179);
            case 93 -> {
                if (calendar.compared() || !calendar.ready()) throw new AssertionError("Compare row did not open");
                var saved = Settings.read(mc.gameDirectory.toPath().resolve("config/skymargin.json"));
                if (!saved.alerts.isEmpty()) throw new AssertionError("Reminders still enabled");
                frame(mc, "36-compare-result");
            }
            case 94 -> {
                var copy = new Settings();
                var selected = calendar.selection();
                var asset = selected.assets().getFirst();
                long simulated = selected.start() - 70 * EventBook.MIN;
                copy.alerts.add(new EventAlarms.Alarm(selected, asset, new EventStudy.Interval(
                        simulated + 10 * EventBook.MIN, simulated + 40 * EventBook.MIN), true));
                var reminder = new EventAlarms();
                reminder.tick(mc, copy, simulated);
                reminder.tick(mc, copy, simulated + 2000);
            }
            case 96 -> frame(mc, "37-reminder");
            case 97 -> {
                if (Boolean.getBoolean("skymargin.portfolio")) { worldStep = 179; return; }
                calendar.keyPressed(new KeyEvent(GLFW.GLFW_KEY_J, 0, 0));
                if (mc.gui.screen() != null) throw new AssertionError("Calendar should close on J");
                pass(mc);
            }
            default -> { if (worldStep >= 98) portfolio(mc); }
        }
    }

    private void draft(int column, int row, String value) {
        int a = desk.top + (desk.bottom - desk.top - 245) / 2;
        click((l + r) / 2 + (column == 0 ? -125 : 84), a + row * 48 + 19);
        var input = (net.minecraft.client.gui.components.EditBox) desk.getFocused();
        input.setValue(value);
    }
    private void saveEntry(Minecraft mc) {
        int a = desk.top + (desk.bottom - desk.top - 245) / 2;
        click((l + r) / 2 + 152, a + 202);
        desk = (DeskScreen) mc.gui.screen();
    }

    private void portfolio(Minecraft mc) throws IOException {
        switch (worldStep) {
            case 98 -> {
                click(l + 422, t + 12);
                calendar = (CalendarScreen) mc.gui.screen();
                research = null;
            }
            case 99 -> {
                click(l + 548, t + 41);
                desk = (AtlasScreen) mc.gui.screen();
                calendar = null;
            }
            case 100 -> { if (desk.search != null) click(l + 292, t + 41); }
            case 101 -> frame(mc, "38-guide-index");
            case 102 -> click(l + 51, t + 73);
            case 103 -> {
                if (((AtlasScreen)desk).selectedKind() != EventBook.Kind.FISH || desk.count() < 40)
                    throw new AssertionError("Fishing Festival guide incomplete");
                frame(mc, "39-fishing");
                long now = System.currentTimeMillis();
                if (AtlasScreen.closest(desk.session.schedule(now),EventBook.Kind.FISH,null,now)!=null) worldStep = 175;
            }
            case 104 -> {
                click(l + 50, t + 40);
                for (char ch : "great white shark tooth".toCharArray()) desk.charTyped(new CharacterEvent(ch));
            }
            case 105 -> {
                if (!((AtlasScreen)desk).selectedId().equals("GREAT_WHITE_SHARK_TOOTH"))
                    throw new AssertionError("Shark tooth search returned " + ((AtlasScreen)desk).selectedId());
                click(r - 70, t + 124);
            }
            case 106 -> frame(mc, "40-uses");
            case 107 -> click(r - 237, t + 145);
            case 108 -> {
                if (!((AtlasScreen)desk).selectedId().equals("GREAT_WHITE_TOOTH_MEAL"))
                    throw new AssertionError("Recipe drill-down failed");
                frame(mc, "41-recipe");
            }
            case 109 -> {
                desk.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE, 0, 0));
                desk.resize(320,240);
            }
            case 110 -> click(50, 93);
            case 111 -> frame(mc, "42-small-guide");
            case 112 -> desk.resize(screen.width,screen.height);
            case 113 -> {
                click(l + 498, t + 11);
                desk = (WorkshopScreen) mc.gui.screen();
            }
            case 114 -> {
                if (((WorkshopScreen)desk).resultCount() < 1) throw new AssertionError("Missing live recipes");
                frame(mc, "43-workshop");
            }
            case 115 -> click(l + 292, t + 41);
            case 116 -> frame(mc, "44-forge");
            case 117 -> click(l + 343, t + 41);
            case 118 -> click(l + 405, t + 41);
            case 119 -> frame(mc, "45-npc");
            case 120 -> {
                click(l + 560, t + 11);
                desk = (PortfolioScreen) mc.gui.screen();
                if (!desk.ledger.state().empty()) throw new AssertionError("Expected empty demo ledger");
            }
            case 121 -> frame(mc, "46-empty");
            case 122 -> {
                click(r - 195, t + 40);
                desk = (EntryScreen) mc.gui.screen();
            }
            case 123 -> draft(0, 1, "20m");
            case 124, 125, 130, 131, 136, 137, 162, 163, 167, 168 -> saveEntry(mc);
            case 126 -> {
                if (desk.ledger.state().cash() != 200_000_000L) throw new AssertionError("Deposit failed");
                click(r - 44, t + 42);
                desk = (EntryScreen) mc.gui.screen();
            }
            case 127 -> draft(0, 0, "ENCHANTED_SHARK_FIN");
            case 128 -> draft(0, 1, "64");
            case 129 -> draft(1, 1, "37k");
            case 132 -> {
                if (desk.ledger.state().lots().size() != 1) throw new AssertionError("Manual entry failed");
                frame(mc, "47-holdings");
            }
            case 133 -> {
                click(r - 48, desk.bottom - 15);
                desk = (EntryScreen) mc.gui.screen();
            }
            case 134 -> draft(0, 1, "24");
            case 135 -> draft(1, 1, "41k");
            case 138 -> {
                if (desk.ledger.state().lots().getFirst().count() != 40 || desk.ledger.state().realized() <= 0)
                    throw new AssertionError("Partial sale failed");
                frame(mc, "48-journal");
                worldStep = 172;
            }
            case 139 -> click(l + 32, t + 41);
            case 140 -> frame(mc, "49-portfolio");
            case 141 -> click(l + 165, t + 41);
            case 142 -> frame(mc, "50-allocation");
            case 143 -> click(r - 92, t + 11);
            case 144 -> frame(mc, "51-plan-en");
            case 145 -> desk.resize(320,240);
            case 146 -> frame(mc, "52-small-plan");
            case 147 -> click(59, 117);
            case 148 -> frame(mc, "53-small-proposal");
            case 149 -> click(29, 46);
            case 150 -> frame(mc, "54-small-home");
            case 151 -> desk.resize(screen.width, screen.height);
            case 152 -> click(l + 234, t + 42);
            case 153 -> click(r - 52, t + 67);
            case 154 -> frame(mc, "55-undo");
            case 155 -> click(r - 52, t + 67);
            case 156 -> {
                var original = desk.ledger.state();
                var reopened = new Ledger(mc.gameDirectory.toPath().resolve("config/skymargin-capital.json"));
                if (!reopened.state().equals(original) || original.lots().getFirst().count() != 64 || original.realized() != 0)
                    throw new AssertionError("Undo or durable storage failed");
                System.out.println("ScreenSmoke local ledger purchase, partial sale, undo and reopen passed");
                click(r - 37, t + 41);
                desk = (EntryScreen) mc.gui.screen();
            }
            case 157 -> {
                int a = desk.top + (desk.bottom - desk.top - 245) / 2;
                click((l + r) / 2 + 182, a + 20);
            }
            case 158 -> draft(0,0,"PET_MEGALODON");
            case 159 -> draft(0,1,"850k");
            case 160 -> desk.resize(320,240);
            case 161 -> {
                frame(mc,"56-small-entry");
                desk.resize(screen.width,screen.height);
            }
            case 164 -> {
                if (!desk.ledger.state().lots().getLast().ah() || desk.ledger.state().lots().getLast().count() != 1)
                    throw new AssertionError("BIN must be a full lot");
                frame(mc, "57-unpriced");
            }
            case 165 -> {
                click(r - 190, desk.bottom - 14);
                desk = (EntryScreen) mc.gui.screen();
            }
            case 166 -> draft(0,1,"1.1m");
            case 169 -> {
                if (desk.ledger.state().lots().getLast().mark() != 11000000 || desk.ledger.state().realized() != 0)
                    throw new AssertionError("BIN mark was realized");
                click(r - 46, desk.top + 10);
            }
            case 170 -> {
                if (!desk.prefs.positionAlerts || desk.session.watching) throw new AssertionError("Watch must stay opt-in");
                click(l + 65, desk.top + 84);
            }
            case 171 -> frame(mc,"58-marked");
            case 172 -> {
                click(r - 46, desk.top + 10);
                if (desk.prefs.positionAlerts) throw new AssertionError("Alerts should be off again");
                desk.keyPressed(new KeyEvent(GLFW.GLFW_KEY_J, 0, 0));
                if (mc.gui.screen() != null) throw new AssertionError("J failed in portfolio");
                System.out.println("ScreenSmoke BIN draft, valuation and opt-in checks passed");
                pass(mc);
            }
            case 173 -> click(l + 296, t + 41);
            case 174 -> {
                if (desk.count()!=1) throw new AssertionError("Expected one realized market");
                frame(mc,"59-results");
                click(r - 36, desk.top + 11);
            }
            case 175 -> {
                if (desk.count()!=1) throw new AssertionError("ROI ranking failed");
                worldStep=138;
            }
            case 176 -> {
                click(r - 355, desk.bottom - 34);
                calendar=(CalendarScreen)mc.gui.screen();
                desk=null;
            }
            case 177 -> {
                if (calendar.selection().kind()!=EventBook.Kind.FISH ||
                        !calendar.researchDemand().id().equals("GREAT_WHITE_SHARK_TOOTH"))
                    throw new AssertionError("Guide lost anchor on jump to event analysis");
                calendar.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE,0,0));
                desk=(AtlasScreen)mc.gui.screen();
                calendar=null;
                worldStep=103;
                System.out.println("ScreenSmoke round trip from guide to event study passed");
            }
            case 187 -> worldStep=97; // allow the demonstration notification to clear
            default -> {}
        }
    }

    private void pass(Minecraft mc) throws IOException {
        Files.writeString(mc.gameDirectory.toPath().resolve("passed.txt"), "PASS");
        System.out.println("ScreenSmoke PASS");
        mc.stop();
    }
}
