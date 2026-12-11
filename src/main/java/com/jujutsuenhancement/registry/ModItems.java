package com.jujutsuenhancement.registry;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.item.BedrockArmorItem;
import com.jujutsuenhancement.item.BedrockItem;
import com.jujutsuenhancement.item.BedrockSpawnEggItem;
import com.jujutsuenhancement.item.KatanaItem;
import com.jujutsuenhancement.item.RoughCrystalItem;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Every item of the Bedrock addon that has been ported. Items registered through {@link #reg} are listed, in this order,
 * in the "Jujutsu Awakening" creative tab (see {@link ModCreativeTabs}); the addon's own creative menu puts them in
 * the equipment / items categories.
 */
public final class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, JujutsuEnhancement.MODID);

    /** Items shown in the mod's creative tab, in registration order. */
    public static final List<RegistryObject<? extends Item>> TAB = new ArrayList<>();

    private static <T extends Item> RegistryObject<T> reg(String name, Supplier<T> item) {
        RegistryObject<T> object = ITEMS.register(name, item);
        TAB.add(object);
        return object;
    }

    // ---- spawn eggs (also in the vanilla spawn egg tab, see ModEvents). The Java mod's characters (Gojo, Mahito,
    // Sukuna, Yuji, Higuruma) are no creatures of this mod any more: their skills become techniques for players.

    // ---- items of the addon (items/*.json of the behavior pack)

    /** ds:unobtanium_ingot, "超导矿石块": a plain item (menu category "items"). */
    public static final RegistryObject<Item> UNOBTANIUM_INGOT =
            reg("unobtanium_ingot", () -> new BedrockItem(new Item.Properties().stacksTo(64)));

    /** ds:rough_crystal, "粗糙咒晶": a cursed object (咒物), foil, stack 64; relics/rough_crystal.mcfunction. */
    public static final RegistryObject<Item> ROUGH_CRYSTAL =
            reg("rough_crystal", () -> new RoughCrystalItem(new Item.Properties().stacksTo(64)));

    // ---- equipment: see the armour loop below (bedrock/armor.json from tools/build_armor_assets.py)

    /** ds:flyhead spawn egg; the addon's colours "#1144262" / "#000000" (the first has 7 digits, Bedrock keeps the low 24 bits). */
    public static final RegistryObject<Item> FLYHEAD_SPAWN_EGG =
            reg("flyhead_spawn_egg", () -> new BedrockSpawnEggItem(ModEntities.FLYHEAD, 0x144262, 0x000000, new Item.Properties()));

    private ModItems() {}

    // ---- weapons (咒具)

    /** ds:katana, "武士刀": the four-hit combo and three skills, see {@link com.jujutsuenhancement.combat.KatanaCombat}. */
    public static final RegistryObject<Item> KATANA =
            reg("katana", () -> new KatanaItem(new Item.Properties().stacksTo(1)));

    // ---- techniques (术式)

    /** ds:limitless_technique, "无下限术式" (天上天下，唯我独尊): gives Gojo's skill items. */
    public static final RegistryObject<Item> LIMITLESS_TECHNIQUE =
            reg("limitless_technique", () -> new com.jujutsuenhancement.item.LimitlessTechniqueItem(new Item.Properties().stacksTo(1)));

    /** ds:limitless1 (无限). */
    public static final RegistryObject<Item> LIMITLESS1 =
            reg("limitless1", () -> new com.jujutsuenhancement.item.TechniqueItem("limitless1", new Item.Properties().stacksTo(1)));

    /** ds:limitless2, "术式顺转 苍" (Gojo's Blue). */
    public static final RegistryObject<Item> LIMITLESS2 =
            reg("limitless2", () -> new com.jujutsuenhancement.item.TechniqueItem("limitless2", new Item.Properties().stacksTo(1)));

    /** ds:limitless3, "术式反转 赫" (Gojo's Red). */
    public static final RegistryObject<Item> LIMITLESS3 =
            reg("limitless3", () -> new com.jujutsuenhancement.item.TechniqueItem("limitless3", new Item.Properties().stacksTo(1)));

    /** ds:limitless4 (空间撕扯). */
    public static final RegistryObject<Item> LIMITLESS4 =
            reg("limitless4", () -> new com.jujutsuenhancement.item.TechniqueItem("limitless4", new Item.Properties().stacksTo(1)));

    /** ds:limitless5 (茈). */
    public static final RegistryObject<Item> LIMITLESS5 =
            reg("limitless5", () -> new com.jujutsuenhancement.item.TechniqueItem("limitless5", new Item.Properties().stacksTo(1)));

    /** ds:limitless6 (领域展开). */
    public static final RegistryObject<Item> LIMITLESS6 =
            reg("limitless6", () -> new com.jujutsuenhancement.item.TechniqueItem("limitless6", new Item.Properties().stacksTo(1)));

    /** ds:yuji_technique, "御厨子" (虎杖悠仁). */
    public static final RegistryObject<Item> YUJI_TECHNIQUE =
            reg("yuji_technique", () -> new com.jujutsuenhancement.item.YujiTechniqueItem(new Item.Properties().stacksTo(1)));
    /** ds:black_fists, "虎杖悠仁 - 黑闪战斗风格". */
    public static final RegistryObject<Item> BLACK_FISTS =
            reg("black_fists", () -> new com.jujutsuenhancement.item.TechniqueItem("black_fists", new Item.Properties().stacksTo(1)));
    /** ds:soul_shrine1, "解-灵魂". */
    public static final RegistryObject<Item> SOUL_SHRINE1 =
            reg("soul_shrine1", () -> new com.jujutsuenhancement.item.TechniqueItem("soul_shrine1", new Item.Properties().stacksTo(1)));
    /** ds:soul_shrine2, "领域展开 『伏魔御佛龛』". */
    public static final RegistryObject<Item> SOUL_SHRINE2 =
            reg("soul_shrine2", () -> new com.jujutsuenhancement.item.TechniqueItem("soul_shrine2", new Item.Properties().stacksTo(1)));
    /** ds:yuji_blood_manipulation, "百敛" (1.84.5: the placeholder became a real technique, only the item exists so far). */
    public static final RegistryObject<Item> BLOOD_MANIPULATION =
            reg("yuji_blood_manipulation", () -> new BedrockItem(new Item.Properties().stacksTo(1)));

    /** ds:sukuna_technique, "诅咒之王 · 两面宿傩". */
    public static final RegistryObject<Item> SUKUNA_TECHNIQUE =
            reg("sukuna_technique", () -> new com.jujutsuenhancement.item.SukunaTechniqueItem(new Item.Properties().stacksTo(1)));
    /** ds:sukuna1, "解" skills. */
    public static final RegistryObject<Item> SUKUNA1 =
            reg("sukuna1", () -> new com.jujutsuenhancement.item.TechniqueItem("sukuna1", new Item.Properties().stacksTo(1)));
    /** ds:sukuna2, "捌" skills. */
    public static final RegistryObject<Item> SUKUNA2 =
            reg("sukuna2", () -> new com.jujutsuenhancement.item.TechniqueItem("sukuna2", new Item.Properties().stacksTo(1)));
    /** ds:sukuna5, "咒词吟唱 / 空间斩". */
    public static final RegistryObject<Item> SUKUNA5 =
            reg("sukuna5", () -> new com.jujutsuenhancement.item.TechniqueItem("sukuna5", new Item.Properties().stacksTo(1)));
    /** ds:sukuna4, "「竈」 开". */
    public static final RegistryObject<Item> SUKUNA4 =
            reg("sukuna4", () -> new com.jujutsuenhancement.item.TechniqueItem("sukuna4", new Item.Properties().stacksTo(1)));
    /** ds:sukuna3, "领域展开 『伏魔御厨子』". */
    public static final RegistryObject<Item> SUKUNA3 =
            reg("sukuna3", () -> new com.jujutsuenhancement.item.TechniqueItem("sukuna3", new Item.Properties().stacksTo(1)));
    /** ds:sukuna_fists, "拳法风格". */
    public static final RegistryObject<Item> SUKUNA_FISTS =
            reg("sukuna_fists", () -> new com.jujutsuenhancement.item.TechniqueItem("sukuna_fists", new Item.Properties().stacksTo(1)));
    /** ds:cleave_fists, "斩击战斗风格". */
    public static final RegistryObject<Item> CLEAVE_FISTS =
            reg("cleave_fists", () -> new com.jujutsuenhancement.item.TechniqueItem("cleave_fists", new Item.Properties().stacksTo(1)));
    /** ds:four_fists, "四手战斗风格". */
    public static final RegistryObject<Item> FOUR_FISTS =
            reg("four_fists", () -> new com.jujutsuenhancement.item.TechniqueItem("four_fists", new Item.Properties().stacksTo(1)));
    /** jjkshortcut:quick_command, "咒术觉醒快捷指令": opens the quick-command menu. */
    public static final RegistryObject<Item> QUICK_COMMAND =
            reg("quick_command", () -> new com.jujutsuenhancement.item.QuickCommandItem(new Item.Properties().stacksTo(1)));

    // ---- equipment (items/armour/*.json + attachables/fits/*.json): every wearable item of the add-on, with its own protection,
    // durability, enchantability and damage chance (bedrock/armor.json); the model, texture and idle animation are looked up by id.
    static {
        try (java.io.InputStream in = ModItems.class.getResourceAsStream("/assets/" + JujutsuEnhancement.MODID + "/bedrock/armor.json")) {
            if (in != null) {
                com.google.gson.JsonArray rows = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
                for (com.google.gson.JsonElement e : rows) {
                    com.google.gson.JsonObject o = e.getAsJsonObject();
                    String id = o.get("id").getAsString();
                    ArmorItem.Type type = ArmorItem.Type.valueOf(o.get("slot").getAsString());
                    int protection = o.get("protection").getAsInt(), durability = o.get("durability").getAsInt(),
                            enchant = o.get("enchantability").getAsInt(), dmin = o.get("damageMin").getAsInt(), dmax = o.get("damageMax").getAsInt();
                    String idle = o.get("idle").isJsonNull() ? null : o.get("idle").getAsString();
                    boolean model = o.get("model").getAsBoolean();
                    reg(id, () -> new BedrockArmorItem(id, type, protection, durability, enchant, dmin, dmax, idle, model));
                }
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // ---- cursed tools (items/weps): bedrock/weapons.json from tools/build_armor_assets.py; the katana has its own class
    static {
        try (java.io.InputStream in = ModItems.class.getResourceAsStream("/assets/" + JujutsuEnhancement.MODID + "/bedrock/weapons.json")) {
            if (in != null) {
                java.util.Set<String> have = new java.util.HashSet<>();
                for (RegistryObject<? extends Item> o : TAB) have.add(o.getId().getPath());
                com.google.gson.JsonArray rows = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
                for (com.google.gson.JsonElement e : rows) {
                    com.google.gson.JsonObject o = e.getAsJsonObject();
                    String id = o.get("id").getAsString();
                    if (have.contains(id)) continue;
                    boolean model = o.get("model").getAsBoolean();
                    String idle = o.get("idle").isJsonNull() ? null : o.get("idle").getAsString();
                    reg(id, () -> new com.jujutsuenhancement.item.BedrockWeaponItem(id, model, idle));
                }
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // ---- the blocks of the add-on (see ModBlocks) and their items; the crowbar digs the crates faster
    static {
        reg("crowbar", com.jujutsuenhancement.item.CrowbarItem::new);
        for (var e : ModBlocks.REGISTERED.entrySet()) {
            var row = ModBlocks.ROWS.get(e.getKey());
            var block = e.getValue();
            if (row.geo() != null) reg(e.getKey(), () -> new com.jujutsuenhancement.item.ModelBlockItem(block.get(), new Item.Properties()));
            else reg(e.getKey(), () -> new com.jujutsuenhancement.item.BedrockBlockItem(block.get(), new Item.Properties()));
        }
    }

    // ---- the remaining technique / skill / utility items of the behaviour pack (bedrock/items_generic.json): plain items whose use is
    // handled by the Bedrock functions (itemUse:<id> tag); the ones above stay as they are.
    static {
        java.util.Set<String> have = new java.util.HashSet<>();
        for (RegistryObject<? extends Item> o : TAB) have.add(o.getId().getPath());
        // the plain items whose attachable draws a 3D model in the hand: bedrock/held_items.json (tools/build_armor_assets.py)
        java.util.Map<String, String> held = new java.util.HashMap<>();
        try (java.io.InputStream hin = ModItems.class.getResourceAsStream("/assets/" + JujutsuEnhancement.MODID + "/bedrock/held_items.json")) {
            if (hin != null) {
                for (com.google.gson.JsonElement e : com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(hin, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray()) {
                    com.google.gson.JsonObject o = e.getAsJsonObject();
                    held.put(o.get("id").getAsString(), o.get("idle").isJsonNull() ? "" : o.get("idle").getAsString());
                }
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        try (java.io.InputStream in = ModItems.class.getResourceAsStream("/assets/" + JujutsuEnhancement.MODID + "/bedrock/items_generic.json")) {
            if (in != null) {
                com.google.gson.JsonArray rows = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
                for (com.google.gson.JsonElement e : rows) {
                    com.google.gson.JsonObject o = e.getAsJsonObject();
                    String id = o.get("id").getAsString();
                    if (have.contains(id)) continue;
                    int stack = o.get("stack").getAsInt();
                    boolean foil = o.get("foil").getAsBoolean();
                    int size = Math.max(1, Math.min(64, stack));
                    if (held.containsKey(id)) {
                        String idle = held.get(id).isEmpty() ? null : held.get(id);
                        reg(id, () -> new com.jujutsuenhancement.item.BedrockWeaponItem(id, true, idle, size, foil));
                    } else reg(id, () -> new BedrockItem(new Item.Properties().stacksTo(size), foil));
                }
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // ---- layout cells of the creative tabs (not listed in TAB, see CreativeLayout)
    /** the groups of the add-on's creative menu, in the order of their rows */
    public static final String[] ROW_GROUPS = {"cursed_techniques", "relics", "cursed_tools", "combat_styles", "creative_items", "outfit",
            "other", "cursed_seals", "secret_quest", "ability_items", "spawn_eggs", "plushies"};
    public static final java.util.Map<String, RegistryObject<Item>> ROW_HEADERS = new java.util.LinkedHashMap<>();
    public static final RegistryObject<Item> BLANK = ITEMS.register("blank", () -> new com.jujutsuenhancement.item.RowMarkItem(true));
    static {
        for (String g : ROW_GROUPS) ROW_HEADERS.put(g, ITEMS.register("row_" + g, () -> new com.jujutsuenhancement.item.RowMarkItem(false)));
    }

    /** spawn eggs of the Bedrock creatures (bedrock/eggs.json from tools/build_bfn_eggs.py) */
    public static final List<RegistryObject<? extends Item>> BFN_EGGS = new ArrayList<>();
    static {
        try (java.io.InputStream in = ModItems.class.getResourceAsStream("/assets/" + JujutsuEnhancement.MODID + "/bedrock/eggs.json")) {
            if (in != null) {
                com.google.gson.JsonArray rows = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
                for (com.google.gson.JsonElement e : rows) {
                    com.google.gson.JsonObject o = e.getAsJsonObject();
                    String id = o.get("id").getAsString();
                    int base = o.get("base").getAsInt(), overlay = o.get("overlay").getAsInt();
                    BFN_EGGS.add(reg(o.get("slug").getAsString() + "_spawn_egg", () -> new com.jujutsuenhancement.item.BfnSpawnEggItem(id, base, overlay, new Item.Properties())));
                }
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
