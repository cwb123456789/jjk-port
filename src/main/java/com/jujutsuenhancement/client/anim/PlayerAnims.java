package com.jujutsuenhancement.client.anim;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.client.bedrock.FxShow;
import com.jujutsuenhancement.item.KatanaItem;
import java.io.Reader;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** Which Bedrock animation every player plays on this client, and the particle events of those animations. */
public final class PlayerAnims {
    private static final class Play {
        BedrockAnim anim;
        int start;
        int idleAt;
        int nextEvent;
        int loopUntil;
    }

    private static Map<String, BedrockAnim> library;
    /** animation id -> the file group of bedrock/anims/ that holds it (every animation of the addon). */
    private static Map<String, String> index;
    private static final Map<String, BedrockAnim> LAZY = new HashMap<>();
    private static final Map<Integer, Play> PLAYING = new HashMap<>();
    /** The tick after which the idle animation may show again, per player (the addon's Disabled / BasicM1s gating). */
    private static final Map<Integer, Integer> IDLE_AT = new HashMap<>();
    private static final Map<Integer, float[]> ITEM_ROT = new HashMap<>();

    private PlayerAnims() {}

    private static Map<String, BedrockAnim> library() {
        if (library != null) return library;
        Map<String, BedrockAnim> out = new HashMap<>();
        try {
            var res = Minecraft.getInstance().getResourceManager()
                    .getResource(new ResourceLocation(JujutsuEnhancement.MODID, "bedrock/player_anims.json"));
            if (res.isPresent()) {
                try (Reader r = res.get().openAsReader()) {
                    JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
                    for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                        try {
                            out.put(e.getKey(), new BedrockAnim(e.getKey(), e.getValue().getAsJsonObject()));
                        } catch (RuntimeException ex) {
                            com.mojang.logging.LogUtils.getLogger().warn("animation {} could not be read: {}", e.getKey(), ex.toString());
                        }
                    }
                }
            }
        } catch (Exception ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not read the player animations: {}", ex.toString());
        }
        library = out;
        return out;
    }

    public static void reload() {
        library = null;
        index = null;
        LAZY.clear();
    }

    private static JsonObject read(String path) {
        try {
            var res = Minecraft.getInstance().getResourceManager().getResource(new ResourceLocation(JujutsuEnhancement.MODID, path));
            if (res.isPresent()) {
                try (Reader r = res.get().openAsReader()) {
                    return JsonParser.parseReader(r).getAsJsonObject();
                }
            }
        } catch (Exception ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not read {}: {}", path, ex.toString());
        }
        return null;
    }

    /** Any animation of the addon by its full id (animation.xxx); a file group is read the first time one of its animations is asked. */
    public static BedrockAnim getFull(String id) {
        BedrockAnim hit = LAZY.get(id);
        if (hit != null) return hit;
        if (index == null) {
            index = new HashMap<>();
            JsonObject root = read("bedrock/anims/index.json");
            if (root != null) for (Map.Entry<String, JsonElement> e : root.entrySet()) index.put(e.getKey(), e.getValue().getAsString());
        }
        String group = index.get(id);
        if (group != null) {
            JsonObject g = read("bedrock/anims/" + group + ".json");
            if (g != null) {
                for (Map.Entry<String, JsonElement> e : g.entrySet()) {
                    if (index.get(e.getKey()) == null || !e.getValue().isJsonObject()) continue;
                    try {
                        LAZY.put(e.getKey(), new BedrockAnim(e.getKey(), e.getValue().getAsJsonObject()));
                    } catch (RuntimeException ex) {
                        com.mojang.logging.LogUtils.getLogger().warn("animation {} could not be read: {}", e.getKey(), ex.toString());
                    }
                }
            }
            return LAZY.get(id);
        }
        return library().get(id);
    }

    public static BedrockAnim get(String name) {
        return getFull("animation." + name);
    }

    public static void start(int entityId, String name, int idleBlock) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        // the vanilla Bedrock animation that holds no pose at all: playing it takes the entity out of whatever the add-on had it play
        if (name.isEmpty() || name.equals("armor_stand.no_pose")) {   // the CG was stopped (咒术替换): the player is free again
            PLAYING.remove(entityId);
            IDLE_AT.remove(entityId);
            return;
        }
        Entity e = mc.level.getEntity(entityId);
        BedrockAnim anim = get(name);
        if (e == null || anim == null) return;
        Play p = new Play();
        p.anim = anim;
        p.start = e.tickCount;
        p.idleAt = e.tickCount + Math.max(idleBlock, (int) Math.ceil(anim.length * 20));
        PLAYING.put(entityId, p);
        p.loopUntil = e.tickCount + Math.max(idleBlock, 0);
        IDLE_AT.put(entityId, p.idleAt);
    }

    /** The animation any entity (the engine's entities) plays now, with its time in seconds, or null. */
    public static BedrockAnim currentOf(Entity e, float partialTick, float[] timeOut) {
        Play p = PLAYING.get(e.getId());
        if (p == null) return null;
        float t = (e.tickCount + partialTick - p.start) / 20.0F;
        if (p.anim.loop && p.anim.length > 0 && t > p.anim.length && e.tickCount < p.loopUntil) t = t % p.anim.length;
        if (t > p.anim.length) return null;
        timeOut[0] = Math.max(t, 0);
        return p.anim;
    }

    /** The animation the player plays now, with its time in seconds, or null. */
    public static BedrockAnim current(Player player, float ageInTicks, float[] timeOut) {
        Play p = PLAYING.get(player.getId());
        if (p != null) {
            float t = (ageInTicks - p.start) / 20.0F;
            if (p.anim.loop && p.anim.length > 0 && t > p.anim.length && player.tickCount < p.loopUntil) t = t % p.anim.length;
            if (t <= p.anim.length) {
                timeOut[0] = Math.max(t, 0);
                return p.anim;
            }
        }
        // The idle grip is shown whenever the katana is held (also while sneaking and in the gaps between two
        // animations): without it the arm hangs and the blade, which lies across the hand, goes through the body.
        if (player.getMainHandItem().getItem() instanceof KatanaItem) {
            BedrockAnim idle = get("katana.idle");
            if (idle != null) {
                timeOut[0] = 0;
                return idle;
            }
        }
        return null;
    }

    private static final Map<Integer, Map<String, org.joml.Matrix4f>> POSES = new HashMap<>();

    /** The world matrices (vanilla model space, pixels) of the skeleton bones in the last animated pose of a player. */
    public static void setPose(int id, Map<String, org.joml.Matrix4f> bones) {
        if (bones == null) POSES.remove(id);
        else POSES.put(id, bones);
    }

    public static Map<String, org.joml.Matrix4f> pose(int id) {
        return POSES.get(id);
    }

    public static void setItemRot(int id, float[] rot) {
        if (rot == null) ITEM_ROT.remove(id);
        else ITEM_ROT.put(id, rot);
    }

    /** The rotation (degrees, Bedrock's) the current animation gives to the held item's bone, or null. */
    public static float[] itemRot(int id) {
        return ITEM_ROT.get(id);
    }

    /** Fires the particle events that the playing animations have reached. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            PLAYING.clear();
            IDLE_AT.clear();
            return;
        }
        Iterator<Map.Entry<Integer, Play>> it = PLAYING.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            Play p = en.getValue();
            Entity e = mc.level.getEntity(en.getKey());
            if (e == null) {
                it.remove();
                continue;
            }
            float t = (e.tickCount - p.start) / 20.0F;
            while (p.nextEvent < p.anim.events.size() && p.anim.events.get(p.nextEvent).time() <= t + 0.001F) {
                BedrockAnim.Event ev = p.anim.events.get(p.nextEvent++);
                if (ev.sound()) FxShow.animSound(ev.effect(), e);
                else FxShow.animParticle(ev.effect(), e, ev.locator());
            }
            if (t > p.anim.length) {
                if (p.anim.loop && p.anim.length > 0 && !e.isRemoved() && e.tickCount < p.loopUntil) {
                    p.start += Math.max(1, Math.round(p.anim.length * 20));
                    p.nextEvent = 0;
                } else it.remove();
            }
        }
    }
}
