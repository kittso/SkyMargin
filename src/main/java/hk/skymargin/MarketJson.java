package hk.skymargin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Keep only the market fields the client displays. */
final class MarketJson {
    private static final Pattern FORMAT = Pattern.compile("§.|[\\p{Cntrl}]");
    private static final Pattern ID = Pattern.compile("[A-Z0-9_:;.\\-]{1,128}");
    private static final Pattern UUID = Pattern.compile("[a-fA-F0-9]{32}");
    private static final String[] ROMAN = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};

    private MarketJson() {}

    static JsonObject read(Reader input) throws IOException {
        return read(input, true);
    }

    static JsonObject read(Reader input, boolean timestamp) throws IOException {
        JsonElement root = JsonParser.parseReader(input);
        if (!root.isJsonObject() || !flag(root.getAsJsonObject(), "success"))
            throw new IOException("Hypixel returned an unsuccessful response");
        JsonObject doc = root.getAsJsonObject();
        if (timestamp && number(doc, "lastUpdated") <= 0) throw new IOException("Missing data timestamp");
        return doc;
    }

    static JsonObject object(JsonObject parent, String name) {
        JsonElement e = parent.get(name);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    static JsonArray array(JsonObject parent, String name) {
        JsonElement e = parent.get(name);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    static boolean flag(JsonObject parent, String name) {
        JsonElement e = parent.get(name);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    static String string(JsonObject parent, String name) {
        JsonElement e = parent.get(name);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : "";
    }

    static long number(JsonObject parent, String name) {
        JsonElement e = parent.get(name);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return -1L;
        try {
            return Long.parseLong(e.getAsString());
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    static boolean validId(String id) { return ID.matcher(id).matches(); }

    static boolean matches(String query, String id, String name) {
        if (query.isBlank()) return true;
        String normalized = query.toLowerCase(Locale.ROOT).trim().replace('_', ' ');
        String label = (name + " " + id).toLowerCase(Locale.ROOT).replace('_', ' ');
        for (String token : normalized.split("\\s+")) if (!label.contains(token)) return false;
        return true;
    }

    static String uuid(JsonObject doc, String key) { return uuid(string(doc, key)); }

    static String uuid(String raw) {
        if (raw.length() == 36 && raw.charAt(8) == '-' && raw.charAt(13) == '-'
                && raw.charAt(18) == '-' && raw.charAt(23) == '-') raw = raw.replace("-", "");
        return UUID.matcher(raw).matches() && !raw.equals("00000000000000000000000000000000")
                ? raw.toLowerCase(Locale.ROOT) : "";
    }

    static String clean(String name) {
        return FORMAT.matcher(name).replaceAll("").strip();
    }

    record Item(String name, boolean single, long npc) {
        Item(String name, boolean single) { this(name, single, 0); }
    }

    static Map<String, Item> catalog(JsonObject doc) throws IOException {
        Map<String, Item> items = new HashMap<>();
        for (JsonElement entry : array(doc, "items")) {
            if (!entry.isJsonObject()) continue;
            JsonObject item = entry.getAsJsonObject();
            String id = string(item, "id");
            String name = clean(string(item, "name"));
            if (validId(id) && !name.isEmpty() && name.length() <= 128) {
                double price = Trends.price(item.get("npc_sell_price"));
                long npc = string(item, "soulbound").isEmpty() ? (long) Math.floor(price * 10 + 1e-7) : 0;
                items.put(id, new Item(name, flag(item, "unstackable"), npc));
            }
        }
        if (items.isEmpty()) throw new IOException("No item metadata");
        return Map.copyOf(items);
    }

    static boolean derpy(JsonObject doc) throws IOException {
        JsonObject mayor = object(doc, "mayor");
        String name = string(mayor, "name");
        if (name.isBlank()) throw new IOException("No mayor in election data");
        if ("Derpy".equalsIgnoreCase(name)) return true;
        for (JsonElement perk : array(mayor, "perks")) {
            if (perk.isJsonObject() && string(perk.getAsJsonObject(), "name")
                    .toUpperCase(Locale.ROOT).contains("QUAD TAX")) return true;
        }
        return false;
    }

    static String fallbackName(String id) {
        String suffix = "";
        if (id.startsWith("SHARD_")) {
            id = id.substring(6);
            suffix = " Shard";
        } else if (id.startsWith("ESSENCE_")) {
            id = id.substring(8);
            suffix = " Essence";
        } else if (id.startsWith("ENCHANTMENT_")) {
            id = id.substring(12);
            int p = id.lastIndexOf('_');
            if (p > 0) {
                String rank = id.substring(p + 1);
                for (int i = 1; i < ROMAN.length; i++) {
                    if (rank.equals(Integer.toString(i))) {
                        id = id.substring(0, p);
                        suffix = " " + ROMAN[i];
                        break;
                    }
                }
            }
        }
        StringBuilder name = new StringBuilder();
        for (String word : id.split("_")) {
            if (word.isEmpty()) continue;
            if (!name.isEmpty()) name.append(' ');
            name.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        return name + suffix;
    }
}
