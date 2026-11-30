package com.jujutsuenhancement.client.bedrock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.JujutsuEnhancement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

/**
 * The resource pack's client entities (tools/build_client_entities.py): which animations an entity plays by itself, the sounds of its animations and the
 * locators of its geometries ({@code bedrock/client_entities.json}, {@code bedrock/rigs.json}).
 */
public final class EntityDefs {
    public record Def(List<String> geos, Map<String, String> sounds, List<String> animate, Map<String, String> anims, Map<String, String> tex,
            Map<String, String> mat, Map<String, String> geomap, List<String> rc) {}

    private record Loc(String bone, float x, float y, float z) {}

    private static Map<String, Def> defs;
    private static JsonObject rigs;
    private static Map<String, String> soundMap;

    private EntityDefs() {}

    private static JsonObject read(String path) {
        try {
            Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(new ResourceLocation(JujutsuEnhancement.MODID, path));
            if (res.isEmpty()) return new JsonObject();
            try (java.io.Reader r = res.get().openAsReader()) {
                return JsonParser.parseReader(r).getAsJsonObject();
            }
        } catch (Exception e) {
            return new JsonObject();
        }
    }

    private static List<String> strings(JsonElement e) {
        List<String> l = new ArrayList<>();
        if (e != null && e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) l.add(x.getAsString());
        return l;
    }

    private static Map<String, String> map(JsonElement e) {
        Map<String, String> m = new HashMap<>();
        if (e != null && e.isJsonObject()) for (var en : e.getAsJsonObject().entrySet()) if (en.getValue().isJsonPrimitive()) m.put(en.getKey(), en.getValue().getAsString());
        return m;
    }

    /** The client entity {@code id} ("ds:blood_blast_vfx"), or null. */
    public static Def get(String id) {
        if (defs == null) {
            defs = new HashMap<>();
            for (var en : read("bedrock/client_entities.json").entrySet()) {
                JsonObject o = en.getValue().getAsJsonObject();
                defs.put(en.getKey(), new Def(strings(o.get("geos")), map(o.get("sounds")), strings(o.get("animate")), map(o.get("anims")), map(o.get("tex")), map(o.get("mat")), map(o.get("geomap")), strings(o.get("rc"))));
            }
        }
        return defs.get(id);
    }

    /** {left, up, forward} in blocks of the locator in the first geometry of the entity that has it (rest pose), or null. */
    public static double[] locator(String id, String locator) {
        Def d = get(id);
        if (d == null || locator == null) return null;
        if (rigs == null) rigs = read("bedrock/rigs.json");
        for (String g : d.geos()) {
            JsonElement rig = rigs.get(g);
            if (rig == null) continue;
            JsonObject bones = rig.getAsJsonObject();
            for (var b : bones.entrySet()) {
                JsonObject bo = b.getValue().getAsJsonObject();
                if (!bo.has("l") || !bo.getAsJsonObject("l").has(locator)) continue;
                JsonArray p = bo.getAsJsonObject("l").getAsJsonArray(locator);
                return new double[] {p.get(0).getAsDouble() / 16.0, p.get(1).getAsDouble() / 16.0, -p.get(2).getAsDouble() / 16.0};
            }
        }
        return null;
    }

    /** The sound event a short sound-effect name of the entity stands for, mapped to a resource location string ("" when unknown). */
    public static String sound(String id, String effect) {
        Def d = get(id);
        String ev = d != null && d.sounds().containsKey(effect) ? d.sounds().get(effect) : effect;
        if (soundMap == null) {
            soundMap = new HashMap<>();
            for (var en : read("bedrock/sounds_map.json").entrySet()) if (en.getValue().isJsonPrimitive()) soundMap.put(en.getKey(), en.getValue().getAsString());
        }
        String m = soundMap.get(ev);
        return m != null ? m : ev;
    }
}
