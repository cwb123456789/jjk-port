package com.jujutsuenhancement.registry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.JujutsuEnhancement;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.RegistryObject;

/**
 * Lays the ported items out like the add-on's creative menu: one tab per category (equipment / items / nature), and in
 * each tab one block of rows per group, every group starting on a new row behind a header cell (bedrock/creative_groups.json
 * from tools/build_creative_groups.py holds the category and group of each item).
 */
public final class CreativeLayout {
    private static final int ROW = 9;

    /** category -> groups in the order of the add-on's item catalog */
    private static final Map<String, List<String>> GROUPS = new LinkedHashMap<>();
    static {
        GROUPS.put("equipment", List.of("cursed_techniques", "relics", "cursed_tools", "combat_styles", "creative_items", "outfit", "other"));
        GROUPS.put("items", List.of("cursed_seals", "secret_quest", "other"));
        GROUPS.put("construction", List.of("plushies", "other"));
        GROUPS.put("nature", List.of("ability_items", "spawn_eggs"));
    }

    private record Place(String category, String group, int sub) {}

    private static Map<String, Place> places;

    private static Map<String, Place> places() {
        if (places != null) return places;
        Map<String, Place> m = new LinkedHashMap<>();
        try (var in = CreativeLayout.class.getResourceAsStream("/assets/" + JujutsuEnhancement.MODID + "/bedrock/creative_groups.json")) {
            if (in != null) {
                JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                for (var e : o.entrySet()) {
                    var a = e.getValue().getAsJsonArray();
                    m.put(e.getKey(), new Place(a.get(0).getAsString(), a.get(1).getAsString(), a.get(2).getAsInt()));
                }
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        return places = m;
    }

    private static Place placeOf(String slug) {
        Place p = places().get(slug);
        if (p != null) return p;
        // the spawn eggs of the creatures; everything else the add-on does not list sits with the loose equipment
        if (slug.endsWith("_spawn_egg")) return new Place("nature", "spawn_eggs", 0);
        return new Place("equipment", "other", 0);
    }

    /** the ids of the outfit pieces of one part (0 helmets, 1 chestplates, 2 leggings), in the order of the creative tab */
    public static List<String> outfit(int part) {
        List<String> out = new ArrayList<>();
        for (RegistryObject<? extends Item> o : ModItems.TAB) {
            Place p = placeOf(o.getId().getPath());
            if (p.group().equals("outfit") && p.sub() == part) out.add(o.getId().getPath());
        }
        return out;
    }

    /** true when the category has anything to show */
    public static boolean has(String category) {
        for (RegistryObject<? extends Item> o : ModItems.TAB) if (placeOf(o.getId().getPath()).category().equals(category)) return true;
        return false;
    }

    public static void fill(String category, CreativeModeTab.Output out) {
        Map<String, List<RegistryObject<? extends Item>>> byGroup = new LinkedHashMap<>();
        for (RegistryObject<? extends Item> o : ModItems.TAB) {
            Place p = placeOf(o.getId().getPath());
            if (p.category().equals(category)) byGroup.computeIfAbsent(p.group(), k -> new ArrayList<>()).add(o);
        }
        int cell = 0, filler = 0;
        for (String group : GROUPS.getOrDefault(category, List.of())) {
            List<RegistryObject<? extends Item>> items = byGroup.remove(group);
            if (items == null || items.isEmpty()) continue;
            // the pieces of an outfit: helmets, then chestplates, then leggings (stable inside each part)
            items.sort(Comparator.comparingInt(o -> placeOf(o.getId().getPath()).sub()));
            cell = pad(out, cell, filler);
            filler += 1000;
            out.accept(new ItemStack(ModItems.ROW_HEADERS.get(group).get()), CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
            cell++;
            for (RegistryObject<? extends Item> o : items) {
                out.accept(o.get());
                cell++;
            }
        }
        // groups of the category that the layout does not know: still shown, behind the others
        for (List<RegistryObject<? extends Item>> rest : byGroup.values()) {
            cell = pad(out, cell, filler);
            filler += 1000;
            for (RegistryObject<? extends Item> o : rest) {
                out.accept(o.get());
                cell++;
            }
        }
    }

    /** blank cells up to the next row start; each carries its own number so that the tab does not merge equal stacks */
    private static int pad(CreativeModeTab.Output out, int cell, int filler) {
        while (cell % ROW != 0) {
            ItemStack s = new ItemStack(ModItems.BLANK.get());
            s.getOrCreateTag().putInt("n", filler + cell);
            out.accept(s, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
            cell++;
        }
        return cell;
    }

    private CreativeLayout() {}
}
