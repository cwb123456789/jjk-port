package com.jujutsuenhancement.bfn;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

/**
 * The loot tables of the behaviour pack (bedrock/loot/*.json, Bedrock format) for the command {@code loot spawn}: pools with rolls, weighted entries
 * (item / loot_table / empty), and the functions the pack uses (set_count, set_damage, enchant_randomly, enchant_with_levels, exploration_map).
 * Items the mod does not have are skipped, like Bedrock skips unknown ones.
 */
final class LootTables {
    private static final Map<String, JsonObject> CACHE = new HashMap<>();
    /** Bedrock item names that Java spells differently */
    private static final Map<String, String> ALIAS = Map.ofEntries(
            Map.entry("appleEnchanted", "enchanted_golden_apple"), Map.entry("speckled_melon", "glistering_melon_slice"),
            Map.entry("waterlily", "lily_pad"), Map.entry("sapling", "oak_sapling"), Map.entry("fireball", "fire_charge"),
            Map.entry("horsearmordiamond", "diamond_horse_armor"), Map.entry("horsearmorgold", "golden_horse_armor"),
            Map.entry("horsearmoriron", "iron_horse_armor"), Map.entry("horsearmorleather", "leather_horse_armor"),
            Map.entry("map", "map"), Map.entry("emptymap", "map"), Map.entry("reeds", "sugar_cane"),
            Map.entry("fish", "cod"), Map.entry("salmon", "salmon"), Map.entry("clownfish", "tropical_fish"),
            Map.entry("netherbrick", "nether_brick"), Map.entry("quartz", "quartz"), Map.entry("record_13", "music_disc_13"));

    private LootTables() {}

    private static JsonObject table(String name) {
        String n = name.replace("loot_tables/", "").replace(".json", "");
        if (n.startsWith("chests/")) n = n.substring(7);
        final String key = n;
        return CACHE.computeIfAbsent(key, k -> {
            try (InputStream in = LootTables.class.getResourceAsStream("/assets/jujutsuenhancement/bedrock/loot/" + k + ".json")) {
                if (in == null) return new JsonObject();
                return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (Exception e) {
                return new JsonObject();
            }
        });
    }

    /** true when the pack has a table of this name */
    static boolean has(String name) {
        return table(name).has("pools");
    }

    static List<ItemStack> roll(ServerLevel level, BlockPos origin, String name) {
        List<ItemStack> out = new ArrayList<>();
        roll(level, origin, name, level.getRandom(), out, 0);
        return out;
    }

    private static void roll(ServerLevel level, BlockPos origin, String name, RandomSource rnd, List<ItemStack> out, int depth) {
        JsonObject t = table(name);
        if (!t.has("pools") || depth > 8) return;
        for (JsonElement pe : t.getAsJsonArray("pools")) {
            JsonObject pool = pe.getAsJsonObject();
            int rolls = number(pool.get("rolls"), rnd, 1);
            JsonArray entries = pool.has("entries") ? pool.getAsJsonArray("entries") : new JsonArray();
            int total = 0;
            for (JsonElement ee : entries) total += weight(ee.getAsJsonObject());
            if (total <= 0) continue;
            for (int r = 0; r < rolls; r++) {
                int pick = rnd.nextInt(total);
                for (JsonElement ee : entries) {
                    JsonObject e = ee.getAsJsonObject();
                    pick -= weight(e);
                    if (pick >= 0) continue;
                    entry(level, origin, e, rnd, out, depth);
                    break;
                }
            }
        }
    }

    private static int weight(JsonObject e) {
        return e.has("weight") ? e.get("weight").getAsInt() : 1;
    }

    private static int number(JsonElement el, RandomSource rnd, int def) {
        if (el == null) return def;
        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();
            int lo = o.get("min").getAsInt(), hi = o.get("max").getAsInt();
            return hi <= lo ? lo : lo + rnd.nextInt(hi - lo + 1);
        }
        return el.getAsInt();
    }

    private static double fraction(JsonElement el, RandomSource rnd) {
        if (el.isJsonObject()) {
            double lo = el.getAsJsonObject().get("min").getAsDouble(), hi = el.getAsJsonObject().get("max").getAsDouble();
            return lo + rnd.nextDouble() * (hi - lo);
        }
        return el.getAsDouble();
    }

    private static void entry(ServerLevel level, BlockPos origin, JsonObject e, RandomSource rnd, List<ItemStack> out, int depth) {
        String type = e.has("type") ? e.get("type").getAsString() : "item";
        if (type.equals("empty")) return;
        String name = e.get("name").getAsString();
        if (type.equals("loot_table")) {
            roll(level, origin, name, rnd, out, depth + 1);
            return;
        }
        Item item = item(name);
        if (item == null) return;
        ItemStack st = new ItemStack(item);
        if (e.has("count")) st.setCount(Math.max(1, number(e.get("count"), rnd, 1)));
        if (e.has("functions")) {
            for (JsonElement fe : e.getAsJsonArray("functions")) {
                JsonObject f = fe.getAsJsonObject();
                String fn = f.get("function").getAsString().replace("minecraft:", "");
                switch (fn) {
                    case "set_count" -> st.setCount(Math.max(1, number(f.get("count"), rnd, 1)));
                    case "set_damage" -> {
                        if (st.isDamageableItem()) st.setDamageValue(Math.round(st.getMaxDamage() * (1.0F - (float) fraction(f.get("damage"), rnd))));
                    }
                    case "enchant_randomly" -> st = enchantRandomly(st, rnd, f.has("treasure") && f.get("treasure").getAsBoolean());
                    case "enchant_with_levels" -> st = EnchantmentHelper.enchantItem(rnd, st, number(f.get("levels"), rnd, 1),
                            f.has("treasure") && f.get("treasure").getAsBoolean());
                    case "exploration_map" -> st = map(level, origin, st);
                    default -> { }   // set_data, set_potion... : not used by the tables that are reachable
                }
            }
        }
        if (!st.isEmpty()) out.add(st);
    }

    private static Item item(String bedrock) {
        String n = bedrock.startsWith("minecraft:") ? bedrock.substring(10) : bedrock;
        ResourceLocation id;
        if (n.startsWith("ds:")) id = new ResourceLocation(com.jujutsuenhancement.JujutsuEnhancement.MODID, n.substring(3));
        else id = new ResourceLocation("minecraft", ALIAS.getOrDefault(n, n));
        return BuiltInRegistries.ITEM.containsKey(id) ? BuiltInRegistries.ITEM.get(id) : null;
    }

    private static ItemStack enchantRandomly(ItemStack st, RandomSource rnd, boolean treasure) {
        boolean book = st.is(Items.BOOK);
        List<Enchantment> ok = new ArrayList<>();
        for (Enchantment en : BuiltInRegistries.ENCHANTMENT) {
            if (en.isCurse() || (en.isTreasureOnly() && !treasure)) continue;
            if (book || en.canEnchant(st)) ok.add(en);
        }
        if (ok.isEmpty()) return st;
        Enchantment en = ok.get(rnd.nextInt(ok.size()));
        int lvl = en.getMinLevel() + rnd.nextInt(en.getMaxLevel() - en.getMinLevel() + 1);
        if (book) {
            ItemStack b = new ItemStack(Items.ENCHANTED_BOOK);
            EnchantedBookItem.addEnchantment(b, new EnchantmentInstance(en, lvl));
            return b;
        }
        st.enchant(en, lvl);
        return st;
    }

    /** the buried-treasure map of the shipwreck: points at the nearest buried treasure (a plain map when none is near) */
    private static ItemStack map(ServerLevel level, BlockPos origin, ItemStack plain) {
        try {
            BlockPos p = level.findNearestMapStructure(StructureTags.ON_TREASURE_MAPS, origin, 100, false);
            if (p == null) return plain;
            ItemStack m = MapItem.create(level, p.getX(), p.getZ(), (byte) 2, true, true);
            MapItem.renderBiomePreviewMap(level, m);
            MapItemSavedData.addTargetDecoration(m, p, "+", MapDecoration.Type.RED_X);
            m.setHoverName(net.minecraft.network.chat.Component.translatable("filled_map.buried_treasure"));
            return m;
        } catch (RuntimeException ex) {
            return plain;
        }
    }
}
