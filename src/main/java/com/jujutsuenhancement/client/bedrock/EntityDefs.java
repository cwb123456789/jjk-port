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
import com.jujutsuenhancement.client.anim.BedrockAnim;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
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

    /**
     * {left, up, forward} in blocks of the locator in the first geometry of the entity that has it, with the bones moved by {@code anim} at
     * {@code time} seconds (rest pose when {@code anim} is null), or null.
     */
    public static double[] locator(String id, String locator, BedrockAnim anim, float time) {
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
                Vector3f v = new Vector3f(p.get(0).getAsFloat(), p.get(1).getAsFloat(), p.get(2).getAsFloat());
                // the bone, then its parents: the model's own pose with the animation added on top
                String name = b.getKey();
                for (int guard = 0; name != null && guard < 64; guard++) {
                    JsonObject bn = bones.has(name) ? bones.getAsJsonObject(name) : null;
                    if (bn == null) break;
                    float[] pv = vec(bn.get("pv"));
                    float[] rot = vec(bn.get("r"));
                    BedrockAnim.Pose pose = anim == null ? null : anim.sample(name, time);
                    Matrix4f m = new Matrix4f();
                    if (pose != null && pose.pos != null) m.translate(pose.pos[0], pose.pos[1], pose.pos[2]);
                    m.translate(pv[0], pv[1], pv[2]);
                    float rx = rot[0], ry = rot[1], rz = rot[2];
                    if (pose != null && pose.rot != null) {
                        rx += pose.rot[0];
                        ry += pose.rot[1];
                        rz += pose.rot[2];
                    }
                    if (rx != 0 || ry != 0 || rz != 0) m.rotate(new Quaternionf().rotationZYX((float) Math.toRadians(-rz), (float) Math.toRadians(ry), (float) Math.toRadians(-rx)));
                    if (pose != null && pose.scale != null) m.scale(pose.scale[0], pose.scale[1], pose.scale[2]);
                    m.translate(-pv[0], -pv[1], -pv[2]);
                    m.transformPosition(v);
                    name = bn.has("p") ? bn.get("p").getAsString() : null;
                }
                return new double[] {v.x / 16.0, v.y / 16.0, -v.z / 16.0};
            }
        }
        return null;
    }

    private static float[] vec(JsonElement e) {
        float[] f = new float[3];
        if (e != null && e.isJsonArray()) for (int i = 0; i < 3 && i < e.getAsJsonArray().size(); i++) f[i] = e.getAsJsonArray().get(i).getAsFloat();
        return f;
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
