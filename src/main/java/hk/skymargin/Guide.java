package hk.skymargin;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static hk.skymargin.EventBook.*;

/** Small offline index of verified market ids and production relationships. No downloaded executable code. */
final class Guide {
    enum Market { BZ, AH, LOCK, NA }
    enum Role {
        DROP("掉落", "Drop"), REWARD("獎勵", "Reward"), USE("活動用品", "Gear"),
        SHOP("兌換", "Shop"), MAKE("製成品", "Made"), INPUT("材料", "Input"), RELATED("相關", "Other");
        final String zh, en;
        Role(String zh, String en) { this.zh = zh; this.en = en; }
        String text(boolean english) { return english ? en : zh; }
    }
    record Ref(String name, Market market) {}
    record Link(String id, Map<Role, List<String>> reasons) {
        Role primary() {
            for (Role r : Role.values()) if (reasons.containsKey(r)) return r;
            return Role.RELATED;
        }
    }
    record Recipe(String out, int count, Map<String, Integer> parts, String method, String who, int seconds, String need) {
        boolean craft() { return method.equals("crafting"); }
        boolean forge() { return method.equals("forge"); }
        String title(boolean english) {
            return craft() ? (english ? "Craft" : "合成") : forge() ? (english ? "Forge" : "鍛造") :
                    who + (method.equals("katgrade") ? (english ? " · upgrade" : " · 升級") : "");
        }
    }
    record Catalog(String commit, Map<String, Ref> items, Map<Kind,List<Link>> events, List<Recipe> recipes) {}
    static final String COIN = "SKYBLOCK_COIN";
    private static final Ref UNKNOWN = new Ref("", Market.NA);
    private final Map<String, Ref> items;
    private final Map<String, List<Recipe>> outputs = new HashMap<>(), uses = new HashMap<>();
    private final Map<Kind, Map<String, Link>> byKind = new EnumMap<>(Kind.class);
    final List<Recipe> recipes;
    final List<Kind> groups;
    static final Guide INSTANCE = load();

    private Guide(Catalog raw) {
        items = Map.copyOf(raw.items);
        recipes = List.copyOf(raw.recipes);
        for (var rec : recipes) {
            outputs.computeIfAbsent(rec.out, x -> new ArrayList<>()).add(rec);
            for (var key : rec.parts.keySet()) uses.computeIfAbsent(key, x -> new ArrayList<>()).add(rec);
        }
        for (var entry : raw.events.entrySet()) {
            Map<String, Link> mapped = new LinkedHashMap<>();
            entry.getValue().stream().sorted(Comparator.comparing(Link::primary).thenComparing(r -> name(r.id)))
                    .forEach(r -> mapped.put(r.id, r));
            byKind.put(entry.getKey(), mapped);
        }
        groups = List.copyOf(byKind.keySet());
    }

    private static Guide load() {
        try (var stream = Guide.class.getResourceAsStream("/skymargin/guide.json")) {
            if (stream == null) throw new IllegalStateException("Missing guide.json");
            return new Guide(new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Catalog.class));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    Ref ref(String id) { return items.getOrDefault(id, UNKNOWN); }
    String name(String id) {
        String value = ref(id).name;
        return value.isBlank() ? MarketJson.fallbackName(id) : value;
    }
    Market market(String id) { return ref(id).market; }
    List<Recipe> produces(String id) { return outputs.getOrDefault(id, List.of()); }
    List<Recipe> consumes(String id) { return uses.getOrDefault(id, List.of()); }
    Map<String, Link> entries(Kind type) { return byKind.getOrDefault(type, Map.of()); }
    boolean supports(Kind type) { return byKind.containsKey(type); }
    boolean related(Kind kind, Asset item) {
        Link link = entries(kind).get(item.id());
        if (link == null || market(item.id()) != (item.ah() ? Market.AH : Market.BZ)) return false;
        // Avoid adding a marker to every generic ingredient, shop currency or indirect use.
        return link.primary() != Role.INPUT && link.primary() != Role.RELATED;
    }
}
