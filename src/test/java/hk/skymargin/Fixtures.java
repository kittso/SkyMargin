package hk.skymargin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;

/** Synthetic market data. Never packaged with the mod. */
final class Fixtures {
    static JsonObject doc(long timestamp) {
        JsonObject doc = new JsonObject();
        doc.addProperty("success", true);
        doc.addProperty("lastUpdated", timestamp);
        return doc;
    }

    static JsonObject quote(double price, long amount, long orders) {
        JsonObject level = new JsonObject();
        level.addProperty("pricePerUnit", price);
        level.addProperty("amount", amount);
        level.addProperty("orders", orders);
        return level;
    }

    static JsonObject product(double bid, double ask, long sells, long buys) {
        JsonObject data = new JsonObject(), qs = new JsonObject();
        JsonArray bids = new JsonArray(), asks = new JsonArray();
        bids.add(quote(bid - 0.1, 2000, 3));
        bids.add(quote(bid, 12, 3));
        asks.add(quote(ask + 0.1, 1800, 2));
        asks.add(quote(ask, 64, 4));
        data.add("sell_summary", bids);
        data.add("buy_summary", asks);
        qs.addProperty("sellMovingWeek", sells);
        qs.addProperty("buyMovingWeek", buys);
        qs.addProperty("buyPrice", 999_999_999);
        qs.addProperty("sellPrice", 0.001);
        data.add("quick_status", qs);
        return data;
    }

    static JsonObject bazaar(long now) {
        JsonObject response = doc(now), products = new JsonObject();
        String[] names = {"ENCHANTED_TROPICAL_FISH", "SUMMONING_EYE", "GOLDEN_TOOTH", "FIGSTONE",
                "ENCHANTED_QUARTZ_BLOCK", "ENCHANTED_COPPER_BLOCK", "FINE_AMBER_GEMSTONE",
                "ENCHANTED_SPONGE", "MANGCORE", "ESSENCE_CRIMSON", "GLOSSY_GEMSTONE",
                "SHARD_CHILL", "ENCHANTMENT_ULTIMATE_WISE_5", "ENCHANTED_DIAMOND"};
        for (int i = 0; i < names.length; i++) {
            double price = (i + 1) * 1250.5;
            products.add(names[i], product(price, price + 2020 - i * 130, 2_800_000L, 2_300_000L + i * 71_000L));
        }
        response.add("products", products);
        return response;
    }

    static JsonObject election(long now, String name) {
        JsonObject response = doc(now), mayor = new JsonObject();
        mayor.addProperty("name", name);
        response.add("mayor", mayor);
        return response;
    }

    static JsonObject items(long now) {
        JsonObject response = doc(now), item = new JsonObject();
        JsonArray items = new JsonArray();
        item.addProperty("name", "Golden Tooth");
        item.addProperty("id", "GOLDEN_TOOTH");
        items.add(item);
        response.add("items", items);
        return response;
    }

    static String uuid(int n) { return String.format(Locale.ROOT, "%032x", n); }

    static String nbt(String id, String name, int count, int stars, int instance) {
        var root = new CompoundTag();
        var list = new ListTag();
        var item = new CompoundTag();
        var tag = new CompoundTag();
        var extra = new CompoundTag();
        var display = new CompoundTag();
        display.putString("Name", "§5" + name);
        extra.putString("id", id);
        extra.putString("uuid", uuid(instance));
        extra.putLong("timestamp", 1700000000000L + instance);
        extra.putInt("upgrade_level", stars);
        tag.put("display", display);
        tag.put("ExtraAttributes", extra);
        item.putByte("Count", (byte) count);
        item.put("tag", tag);
        list.add(item);
        root.put("i", list);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NbtIo.writeCompressed(root, out);
            return Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    static JsonObject listing(int id, int seller, long price, long now, String encoded) {
        var row = new JsonObject();
        row.addProperty("uuid", uuid(id));
        row.addProperty("auctioneer", uuid(seller));
        row.addProperty("tier", "EPIC");
        row.addProperty("bin", true);
        row.addProperty("claimed", false);
        row.addProperty("highest_bid_amount", 0);
        row.addProperty("starting_bid", price);
        row.addProperty("end", now + 3_610_000L);
        row.addProperty("item_bytes", encoded);
        return row;
    }

    static JsonObject sale(int auction, long price, long now, String encoded) {
        JsonObject sale = new JsonObject();
        sale.addProperty("bin", true);
        sale.addProperty("auction_id", uuid(auction));
        sale.addProperty("buyer", uuid(55));
        sale.addProperty("seller", uuid(1));
        sale.addProperty("price", price);
        sale.addProperty("timestamp", now - 1000);
        sale.addProperty("item_bytes", encoded);
        return sale;
    }

    static JsonObject page(long time, int page, int pages, int groups) {
        JsonObject response = doc(time);
        response.addProperty("page", page);
        response.addProperty("totalPages", pages);
        JsonArray entries = new JsonArray();
        String[] items = {"Treecapitator", "Personal Compactor", "Lava Talisman", "Red Claw Ring",
                "Wolf Talisman", "Sea Creature Ring", "Fire Spiral Rune", "Bejeweled Collar", "Golden Claws"};
        for (int i = 0; i < groups; i++) {
            int start = i * 10 + 1 + 100 * page;
            for (int k = 0; k < 5; k++) {
                int price = 2_000_000 - i * 100_000 + (k == 0 ? 0 : 270_000 + k * 30_000);
                entries.add(listing(start + k, 10 + k, price, time, nbt("ITEM_" + i, items[i], 1, 0, start + k)));
            }
        }
        response.add("auctions", entries);
        return response;
    }

    static JsonObject ended(long now) {
        JsonObject response = doc(now);
        JsonArray entries = new JsonArray();
        entries.add(sale(99, 2_265_000L, now, nbt("ITEM_0", "Treecapitator", 1, 0, 99)));
        response.add("auctions", entries);
        return response;
    }

    static JsonObject feed(Hypixel.Feed feed, long time, int page) {
        return switch (feed) {
            case ELECTION -> election(time, "Marina");
            case NEWS, FIRE_SALES -> {
                var body = doc(time);
                body.add(feed == Hypixel.Feed.NEWS ? "items" : "sales", new JsonArray());
                yield body;
            }
            case ITEMS -> items(time);
            case BAZAAR -> bazaar(time);
            case AUCTIONS -> page(time, page, 1, 9);
            case ENDED -> ended(time);
        };
    }
}
