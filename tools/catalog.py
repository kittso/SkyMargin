#!/usr/bin/env python3
"""Rebuild the optional, offline event index. Normal builds use the reviewed JSON in resources.
Usage: python3 tools/catalog.py <snapshot-directory>
Inputs: NEU master archive 'neu.zip' at the pinned revision, Hypixel 'items.json',
SkyAH 'bz.json' and 'ah.json'. This importer never executes third-party code or extracts the archive.
Only market identifiers, item names and numerical production relationships are retained.
"""
from collections import Counter, defaultdict
import json
from pathlib import Path
import re
import sys
from zipfile import ZipFile

REV = "c004fd64c70529e87e2fd8d2a1724fe4f765f2be"
RES = Path(__file__).resolve().parents[1] / "src/main/resources"
source = Path(sys.argv[1])
load = lambda filename: json.loads((source / filename).read_text())
official = {row["id"]: row for row in load("items.json")["items"]}
bz = load("bz.json")["products"]
ah = load("ah.json")["items"]
items = {}
with ZipFile(source / "neu.zip") as z:
    if z.comment.decode() != REV:
        raise ValueError("Review the NEU revision and license before updating")
    for name in z.namelist():
        if "/items/" in name and name.endswith(".json") and z.getinfo(name).file_size <= 1_000_000:
            items[Path(name).stem] = json.loads(z.read(name))
    (RES / "META-INF/licenses/neu-repo.txt").write_bytes(z.read(z.namelist()[0] + "LICENSE"))

def clean(text):
    return re.sub(r"§.|\[Lvl [^]]+\] |[\x00-\x1f]", "", text or "").strip()

def canon(key):
    if ";" in key:
        base, grade = key.rsplit(";", 1)
        ench = "ENCHANTMENT_" + base + "_" + grade
        if ench in bz:
            return ench
        if "PET_" + base in ah or "{LVL}" in items.get(key, {}).get("displayname", ""):
            return "PET_" + base
    alt = re.sub(r"-(\d+)$", r":\1", key)
    return alt if alt in bz or alt in official else key

def part(text):
    key, _, raw = text.partition(":")
    return canon(key), int(float(raw or "1"))

def label(key):
    raw = official.get(key, {}).get("name") or bz.get(key, {}).get("name") or ah.get(key, {}).get("name")
    return clean(raw or items.get(key, {}).get("displayname")) or key.replace("_", " ").title()

def market(key):
    data = official.get(key, {})
    if key.startswith("SKYBLOCK_") or data.get("soulbound") in ("SOLO", "COOP"):
        return "LOCK"
    if key in bz:
        return "BZ"
    if key in ah:
        return "AH"
    return "NA"

def recipes(row):
    return row.get("recipes", []) + ([row["recipe"]] if "recipe" in row else [])

formulas, seen = [], set()
for key, row in sorted(items.items()):
    for rec in recipes(row):
        typ = rec.get("type", "crafting")
        out, count = canon(rec.get("overrideOutputId", key)), int(rec.get("count", 1))
        who, wait = "", 0
        req = clean(row.get("crafttext", "")).removeprefix("Requires: ")
        if typ == "crafting":
            inputs = [rec.get(a + b, "") for a in "ABC" for b in "123"]
        elif typ == "forge":
            inputs = rec.get("inputs", [])
            wait = int(rec.get("duration", 0))
        elif typ == "npc_shop":
            out, count = part(rec["result"])
            who = key.removesuffix("_NPC").replace("_", " ").title()
            inputs = rec.get("cost", [])
            req = ""
        elif typ == "katgrade":
            # Rarity is not part of the AH price key. Display this as a use, never as a market conversion.
            if not rec.get("items"):
                continue
            inputs = rec["items"] + (["SKYBLOCK_COIN:" + str(int(rec["coins"]))] if rec.get("coins") else [])
            out = canon(rec["output"])
            who = "Kat"
            wait = int(rec.get("time", 0))
            req = "Pet upgrade"
        else:
            continue
        pairs = Counter()
        for v in inputs:
            if v:
                id_, amount = part(v)
                pairs[id_] += amount
        if out in pairs or not pairs or count <= 0 or any(k <= 0 for k in pairs.values()):
            continue
        if typ == "crafting" and (out.startswith("PET_") or ";" in key):
            continue
        signature = (out, count, tuple(sorted(pairs.items())), typ, who)
        if signature in seen:
            continue
        seen.add(signature)
        formulas.append(dict(out=out, count=count, parts=dict(pairs), method=typ, who=who,
                             seconds=wait, need=req[:100] if not req.startswith("CLICK") else ""))

by_input, by_out = defaultdict(list), defaultdict(list)
for index, recipe in enumerate(formulas):
    by_out[recipe["out"]].append(index)
    for k in recipe["parts"]:
        by_input[k].append(index)
events = defaultdict(lambda: defaultdict(lambda: defaultdict(set)))

def add(event, role, reason, ids):
    if isinstance(ids, str):
        ids = ids.split()
    for key in ids:
        key = canon(key)
        if key == "SKYBLOCK_COIN":
            continue
        if key not in official and key not in bz and key not in ah and key not in items and not key.startswith(("PET_", "SKYBLOCK_")):
            print("unrecognised seed", event, key)
            continue
        events[event][key][role].add(reason)

def drops(event, mobs):
    for mob in mobs.split():
        for r in recipes(items[mob]):
            for loot in r.get("drops", []):
                add(event, "DROP", clean(r.get("name", "")) or label(mob), [part(loot["id"])[0]])

def shop(event, *people):
    for key in people:
        for r in recipes(items[key + "_NPC"]):
            if r.get("type") != "npc_shop":
                continue
            out = part(r["result"])[0]
            add(event, "SHOP", key.replace("_", " ").title(), [out])
            for cost in r["cost"]:
                add(event, "INPUT", label(out), [part(cost)[0]])

def derive(event, primary, steps=1):
    # Follow only event-specific materials. Never treat every use of a generic drop as event-specific.
    keys = set(primary.split()) if isinstance(primary, str) else set(primary)
    visited = set(keys)
    for _ in range(steps):
        upcoming = set()
        for key in sorted(keys):
            for j in by_input[key]:
                r = formulas[j]
                if r["method"] == "npc_shop":
                    continue
                product = r["out"]
                add(event, "MAKE", label(key), [product])
                if product not in visited and "_GENERATOR_" not in product and product not in bz:
                    upcoming.add(product)
        keys = upcoming
        visited.update(upcoming)

drops("FISH", "NURSE_SHARK_SC BLUE_SHARK_SC TIGER_SHARK_SC GREAT_WHITE_SHARK_SC")
add("FISH", "USE", "Festival Fisher", "SHARK_SCALE_BOOTS SHARK_SCALE_LEGGINGS SHARK_SCALE_CHESTPLATE SHARK_SCALE_HELMET")
add("FISH", "USE", "Shark chance", "SHARK_BAIT PET_MEGALODON")
add("FISH", "USE", "Fishing", "ROD_OF_THE_SEA")
derive("FISH", "NURSE_SHARK_TOOTH BLUE_SHARK_TOOTH TIGER_SHARK_TOOTH GREAT_WHITE_SHARK_TOOTH SHARK_FIN ENCHANTED_SHARK_FIN", 3)

drops("SPOOKY", "BAT_PINATA_CREATURE CRAZY_WITCH_MONSTER HEADLESS_HORSEMAN_BOSS PHANTOM_SPIRIT_MONSTER SCARY_JERRY_MONSTER TRICK_OR_TREATER_MONSTER WITHER_GOURD_MONSTER WRAITH_MONSTER")
shop("SPOOKY", "FEAR_MONGERER")
add("SPOOKY", "REWARD", "Spooky Festival", "GOLD_CANDY CARNIVAL_TICKET PET_SKELETON_HORSE WITCH_MASK ENCHANTMENT_VAMPIRISM_6 SPOOKY_DISC SPOOKY_PIE")
add("SPOOKY", "USE", "Candy", "TRICK_OR_TREAT_BAG CANDY_TALISMAN CANDY_RING CANDY_ARTIFACT CANDY_RELIC PET_BLACK_CAT CANDY_CORN")
add("SPOOKY", "USE", "Candy", [base + "_" + part_ for base in ("BAT_PERSON", "SPOOKY") for part_ in ("HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS")])
add("SPOOKY", "USE", "Trick or Treat", "LUCKY_HOOF ETERNAL_HOOF HORSEMAN_CANDLE BAT_FIREWORK")
derive("SPOOKY", "GREEN_CANDY PURPLE_CANDY SPOOKY_SHARD ECTOPLASM GOLD_CANDY SPOOKY_BOOTS SPOOKY_LEGGINGS SPOOKY_CHESTPLATE SPOOKY_HELMET WITCH_MASK", 2)
drops("SPOOKY_FISH", "JUMPIN_JACK_SC SCARECROW_SC NIGHTMARE_SC WEREWOLF_SC PHANTOM_FISHER_SC GRIM_REAPER_SC")
add("SPOOKY_FISH","USE","Spooky Sea Creatures","SPOOKY_BAIT PHANTOM_HOOK PET_BAT")
derive("SPOOKY_FISH", "WEREWOLF_SKIN SOUL_FRAGMENT DEEP_SEA_ORB LUCKY_HOOF SHREDDED_LINE ECTOPLASM PHANTOM_HOOK", 2)
shop("NEW_YEAR", "BAKER")
add("NEW_YEAR", "REWARD", "Baker", "NEW_YEAR_CAKE")
add("NEW_YEAR", "USE", "New Year Cake", "NEW_YEAR_CAKE_BAG")
shop("ZOO", "ORINGO")
add("HUNT", "USE", "Chocolate Eggs", "EGGLOCATOR")
add("HUNT", "RELATED", "Chocolate Factory", "SUPREME_CHOCOLATE_BAR SMOOTH_CHOCOLATE_BAR RICH_CHOCOLATE_CHUNK GANACHE_CHOCOLATE_SLAB NIBBLE_CHOCOLATE_STICK DARK_CACAO_TRUFFLE REFINED_DARK_CACAO_TRUFFLE PET_ITEM_CHOCOLATE_SYRINGE RABBIT_THE_FISH")
add("HUNT", "REWARD", "Chocolate Eggs", "SKYBLOCK_CHOCOLATE SKYBLOCK_CHOCOLATE_RABBIT")
add("MINING", "DROP", "Ores", "REFINED_MINERAL")
add("MINING", "DROP", "Gemstones", "GLOSSY_GEMSTONE")
add("MINING", "USE", "Mining Fiesta", "FIESTA_FLASK SHARD_STONEWORM SHARD_SCATHA")
derive("MINING", "GLOSSY_GEMSTONE REFINED_MINERAL", 2)
drops("MYTH", "CRETAN_BULL_MONSTER GAIA_CONSTRUCT_MONSTER HARPY_MONSTER KING_MINOS_MONSTER MANTICORE_MONSTER MINOS_CHAMPION_MONSTER MINOS_HUNTER_MONSTER MINOS_INQUISITOR_MONSTER MINOTAUR_MONSTER SIAMESE_LYNXES_MONSTER SPHINX_MONSTER")
add("MYTH", "USE", "Griffin Burrows", "PET_GRIFFIN ANCESTRAL_SPADE ARCHAIC_SPADE DEIFIC_SPADE")
add("MYTH", "DROP", "Griffin Burrows", "ANCIENT_CLAW GRIFFIN_FEATHER MYTH_THE_FISH MYTHOS_FRAGMENT DAEDALUS_NOTES")
add("MYTH", "RELATED", "Mythological Ritual", "ENCHANTMENT_ULTIMATE_CHIMERA_1 SHARD_KING_MINOS DAEDALUS_STICK BRAIDED_GRIFFIN_FEATHER MINOS_RELIC CROWN_OF_GREED HILT_OF_REVELATIONS")
derive("MYTH", "ANCIENT_CLAW ENCHANTED_ANCIENT_CLAW GRIFFIN_FEATHER BRAIDED_GRIFFIN_FEATHER DAEDALUS_STICK MYTHOS_FRAGMENT MANTICORE_CLAW MINOS_RELIC CROWN_OF_GREED HILT_OF_REVELATIONS SHIMMERING_WOOL", 2)
shop("STOCK", "LIZ")
add("STOCK", "REWARD", "Stonks Auction", "STOCK_OF_STONKS")
derive("STOCK", "STOCK_OF_STONKS GOLDEN_FRAGMENT")
shop("CARNIVAL", "DOUG")
add("CARNIVAL", "USE", "Carnival", "CARNIVAL_TICKET CARNIVAL_DART_TUBE CARNIVAL_FISHING_ROD CARNIVAL_SHOVEL")
add("CARNIVAL", "REWARD", "Carnival", "SKYBLOCK_CARNIVAL_POINT")

add("GIFTS", "REWARD", "A Time for Giving", "PARTY_GIFT")
add("GIFTS", "RELATED", "Party Gift", "PARTY_HAT PARTY_GLOVES PARTY_CLOAK PARTY_THE_FISH SNOWMAN_MASK")
gift_pool = """ICE_RUNE;1 BATTLE_DISC WINTER_DISC SNOW_GENERATOR_1 GINGERBREAD_PERSONALITY GRINCH_PERSONALITY
 SANTA_PERSONALITY NUTCRACKER PRESENTS BIG_XTREE SNOW_SUIT_HELMET SNOW_SUIT_CHESTPLATE SNOW_SUIT_LEGGINGS
 SNOW_SUIT_BOOTS GIFT_THE_FISH GOLD_GIFT NEW_BOTTLE_OF_JYRRE KRAMPUS_HELMET CRYOPOWDER_SHARD PET_SNOWMAN
 DYE_HOLLY SKYBLOCK_NORTH_STAR"""
add("JERRY", "USE", "Defend Jerry's Workshop", "SNOW_CANNON SNOW_BLASTER FROSTY_SNOW_BALL SNOW_SUIT_HELMET SNOW_SUIT_CHESTPLATE SNOW_SUIT_LEGGINGS SNOW_SUIT_BOOTS")
add("JERRY", "REWARD", "Defend Jerry's Workshop", "WHITE_GIFT GREEN_GIFT RED_GIFT VOLCANIC_ROCK")
drops("WINTER", "FROSTY_SC FROZEN_STEVE_SC GRINCH_SC NUTCRACKER_SC REINDRAKE_SC YETI_SC")
shop("WINTER", "EINARY", "TERRY", "FROZEN_ALEX")
add("WINTER","USE","Winter fishing","ICE_BAIT FROZEN_BAIT WINTER_ROD WINTER_WATER_ORB PET_REINDEER")
add("WINTER","RELATED","Jerry's Workshop","ICE ENCHANTED_ICE ENCHANTED_PACKED_ICE FROZEN_CHICKEN JINGLE_BELLS")
for ev in ["WINTER", "JERRY"]:
    add(ev, "RELATED", "Gift pool", gift_pool)
    add(ev, "RELATED", "Foxy", "PARTY_GIFT")
    derive(ev, "RED_GIFT GREEN_GIFT WHITE_GIFT WINTER_FRAGMENT HILT_OF_TRUE_ICE BLUE_ICE_HUNK CRYOPOWDER_SHARD", 2)

crops = "WHEAT CARROT_ITEM POTATO_ITEM PUMPKIN MELON CACTUS SUGAR_CANE INK_SACK-3 RED_MUSHROOM BROWN_MUSHROOM NETHER_STALK DOUBLE_PLANT MOONFLOWER WILD_ROSE"
rare = "CORNUCOPIA CARROT_ZEST DEEPFRIES AGGOURDIAN CANE_KNOT MELON_JUICE CACTUS_FLOWER DESIGNER_COFFEE_BEANS FEASTFUNGUS BOTROOT SALTED_SUNFLOWER_SEEDS CRYSTALIZED_MOONLIGHT FLORAL_GELATIN"
for ev in ("FEAST", "GRAND"):
    add(ev, "REWARD", "Feast milestones", "FEAST_FLASK CARNIVAL_TICKET COMMEMORATIVE_MASON_JAR")
    add(ev, "DROP", "In-season crops", rare)
    add(ev, "RELATED", "Season rotation", crops)
    derive(ev, "FEAST_FLASK " + rare, 2)
add("GRAND", "REWARD", "Grand Feast milestones", "SKYBLOCK_KERNEL")
shop("GRAND", "FEAST_BAKER_SCOTT")
add("JACOB", "REWARD", "Jacob", "JACOBS_TICKET CARNIVAL_TICKET SKYBLOCK_BRONZE_MEDAL SKYBLOCK_SILVER_MEDAL SKYBLOCK_GOLD_MEDAL")
add("JACOB", "REWARD", "Jacob", sorted(k for k in bz if k.startswith("ENCHANTMENT_TURBO_") and k.endswith("_1")))
add("JACOB","RELATED","Contest pool",crops)
add("JACOB","RELATED","Jacob's Farming Contest","JACOBS_PARTICIPATION_MEDAL")
shop("JACOB","ANITA")
derive("JACOB", "JACOBS_TICKET JACOBS_PARTICIPATION_MEDAL", 1)
add("DARK", "SHOP", "Sirius", """DYE_DARK_PURPLE ENDER_ARTIFACT WITHER_ARTIFACT NETHER_ARTIFACT MIDAS_SWORD MAGIC_8_BALL
 SIRIUS_PERSONAL_PHONE_NUMBER HOCUS_POCUS_CIPHER HUB_DA_TRAVEL_SCROLL ECCENTRIC_PAINTING_BUNDLE PET_TURTLE PET_PARROT
 PET_JELLYFISH ENCHANTMENT_PROSECUTE_6 ENCHANTMENT_GIANT_KILLER_6 ENCHANTMENT_EXECUTE_6 ENCHANTMENT_GROWTH_6
 ENCHANTMENT_POWER_6 ENCHANTMENT_VICIOUS_5 FLOWER_GENERATOR_1""")
add("DARK","RELATED","Scorpius","HEGEMONY_ARTIFACT MIDAS_STAFF")
add("DARK","USE","Sirius","HUB_DA_TRAVEL_SCROLL DARK_AUCTION_PORTAL")
shop("DARK", "LUCIUS")
derive("DARK","MIDAS_SWORD MIDAS_STAFF ENDER_ARTIFACT WITHER_ARTIFACT NETHER_ARTIFACT ECCENTRIC_PAINTING_BUNDLE")
for event, keys in events.items():
    for key in list(keys):
        # Include every direct ingredient of an event-specific craft or upgrade, without inventing a source for it.
        for j in by_out[key]:
            rec = formulas[j]
            if rec["method"] not in ("crafting", "forge", "katgrade") or not ({"USE", "MAKE"} & set(keys[key])):
                continue
            for ingredient in rec["parts"]:
                add(event, "INPUT", label(key), [ingredient])

# Save all craft/forge outputs plus exchanges involving the event groups. Keep no textures, lore or NBT.
keys = set(k for group in events.values() for k in group)
formulas = [r for r in formulas if r["method"] in ("crafting", "forge") or r["out"] in keys and
            (r["method"] == "katgrade" or r["who"] in {"Anita", "Liz", "Fear Mongerer", "Einary", "Terry", "Frozen Alex",
             "Feast Baker Scott", "Doug", "Baker", "Oringo", "Lucius"})]
keys.update(bz.keys())
for recipe in formulas:
    keys.update(recipe["parts"])
    keys.add(recipe["out"])
records = {}
for key in sorted(keys):
    name = label(key)
    if key == "SKYBLOCK_COIN":
        name = "Coins"
    if key.startswith("ENCHANTMENT_") and (not name or "Enchanted Book" in name):
        name = key[12:].replace("_", " ").title()
    if key in {"SKYBLOCK_CHOCOLATE","SKYBLOCK_CHOCOLATE_RABBIT"}:
        name = key[9:].replace("_"," ").title()
    if not re.fullmatch(r"[A-Z0-9_:;.\-]{1,128}",key):
        raise ValueError(key)
    records[key] = dict(name=name[:128], market=market(key))
entries = {group: [dict(id=key, reasons={role:sorted(parts) for role, parts in links.items()})
                  for key, links in sorted(rows.items())] for group, rows in events.items()}
data = {"commit": REV, "items": records, "events": entries, "recipes": formulas}
file = RES / "skymargin/guide.json"
file.parent.mkdir(exist_ok=True,parents=True)
file.write_text(json.dumps(data, sort_keys=True, ensure_ascii=False, separators=(",",":")) + "\n")
print(len(keys),"item references",len(formulas),"formulas",sum(map(len,entries.values())),"event links")
print({k:len(v) for k,v in entries.items()})
