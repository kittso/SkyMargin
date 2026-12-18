package hk.skymargin;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

/** Exact-lot key, shared between /auctions and /auctions_ended. Never group by display name alone. */
record ItemIdentity(String id, String name, int count, String signature) {
    record Decoded(ItemIdentity comparable, String instance) {}

    static ItemIdentity decode(String encoded) {
        Decoded value = decodeDetailed(encoded);
        return value == null ? null : value.comparable();
    }

    static Decoded decodeDetailed(String encoded) {
        if (encoded.isEmpty() || encoded.length() > 128 * 1024) return null;
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            CompoundTag root = NbtIo.readCompressed(new ByteArrayInputStream(bytes), new NbtAccounter(512 * 1024, 32));
            ListTag contents = root.getListOrEmpty("i");
            if (contents.size() != 1) return null;
            CompoundTag item = contents.getCompoundOrEmpty(0);
            int count = item.getIntOr("Count", 0);
            CompoundTag tag = item.getCompoundOrEmpty("tag");
            CompoundTag extra = tag.getCompoundOrEmpty("ExtraAttributes");
            String id = extra.getStringOr("id", "");
            if (count < 1 || count > 64 || !MarketJson.validId(id) || id.equals("PET") ||
                    extra.contains("petInfo") || extra.contains("backpack_data") || extra.contains("cake_bag_data"))
                return null;
            CompoundTag display = tag.getCompoundOrEmpty("display");
            String name = MarketJson.clean(display.getStringOr("Name", ""));
            if (name.isBlank() || name.length() > 128) return null;
            // Normalise only per-instance fields. Preserve lore, rarity, reforges, enchants,
            // quality, skins, upgrades, attributes, durability, stacks and custom components.
            String instance = MarketJson.uuid(extra.getStringOr("uuid", ""));
            extra.remove("uuid");
            extra.remove("timestamp");
            tag.getCompoundOrEmpty("SkullOwner").remove("Id");
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(item.toString().getBytes(StandardCharsets.UTF_8));
            return new Decoded(new ItemIdentity(id, name, count, HexFormat.of().formatHex(digest)), instance);
        } catch (IOException | RuntimeException malformed) {
            return null; // One malformed or oversized lot must not poison the whole snapshot.
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
