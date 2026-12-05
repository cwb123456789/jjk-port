package com.jujutsuenhancement.client.render;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.client.anim.BedrockAnim;
import com.jujutsuenhancement.client.anim.PlayerAnims;
import com.jujutsuenhancement.client.bedrock.Cond;
import com.jujutsuenhancement.client.bedrock.EntityDefs;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.client.player.AbstractClientPlayer;

/**
 * The animation controllers of the Bedrock player (scripts.animate of player_entity.json: Mahito's blades and heavy body, Heian Sukuna, the
 * instant body, Hiten, the blood orbs ...) that animate the extra models: one state machine per player and controller, the states switch by the
 * transitions' conditions (movement queries and the player's properties), the animations of the state's weights are sampled onto the extra
 * models' bones.
 */
final class PlayerCtl {
    private record State(List<String[]> anims, List<String[]> to) {}

    private record Ctl(String initial, Map<String, State> states) {}

    private static final class Run {
        String state;
        float enter;
    }

    private static Map<String, Ctl> controllers;
    private static final Map<Integer, Map<String, Run>> RUNS = new HashMap<>();

    private PlayerCtl() {}

    private static Map<String, Ctl> load() {
        if (controllers != null) return controllers;
        Map<String, Ctl> out = new LinkedHashMap<>();
        try (var in = PlayerCtl.class.getResourceAsStream("/assets/jujutsuenhancement/bedrock/player_controllers.json")) {
            if (in != null) {
                JsonObject all = JsonParser.parseReader(new InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                for (var e : all.entrySet()) {
                    JsonObject c = e.getValue().getAsJsonObject();
                    Map<String, State> states = new LinkedHashMap<>();
                    for (var se : c.getAsJsonObject("states").entrySet()) {
                        JsonObject st = se.getValue().getAsJsonObject();
                        List<String[]> anims = new ArrayList<>(), to = new ArrayList<>();
                        for (JsonElement a : st.getAsJsonArray("anims")) {
                            JsonArray p = a.getAsJsonArray();
                            anims.add(new String[] {p.get(0).getAsString(), p.get(1).isJsonNull() ? null : p.get(1).getAsString()});
                        }
                        for (JsonElement t : st.getAsJsonArray("to")) {
                            JsonArray p = t.getAsJsonArray();
                            to.add(new String[] {p.get(0).getAsString(), p.get(1).getAsString()});
                        }
                        states.put(se.getKey(), new State(anims, to));
                    }
                    out.put(e.getKey(), new Ctl(c.get("initial").getAsString(), states));
                }
            }
        } catch (Exception ignored) {
            // no controllers then
        }
        controllers = out;
        return out;
    }

    private static Cond.Env env(AbstractClientPlayer p) {
        double dx = p.getX() - p.xo, dz = p.getZ() - p.zo, dy = p.getY() - p.yo;
        boolean moving = dx * dx + dz * dz > 1.0E-4;
        return new Cond.Env() {
            @Override
            public double query(String name) {
                return switch (name) {
                    case "is_on_ground" -> p.onGround() ? 1 : 0;
                    case "is_sprinting" -> p.isSprinting() ? 1 : 0;
                    case "is_moving" -> moving ? 1 : 0;
                    case "is_jumping" -> !p.onGround() && dy > 0 ? 1 : 0;
                    case "is_in_water" -> p.isInWater() ? 1 : 0;
                    case "is_sneaking" -> p.isCrouching() ? 1 : 0;
                    default -> 0;
                };
            }

            @Override
            public double property(String name) {
                return PlayerExtras.prop(p.getId(), name);
            }
        };
    }

    /** the animations the player's controllers play now, summed per bone (with the one the engine's playanimation plays); null when none */
    static Function<String, BedrockAnim.Pose> poser(AbstractClientPlayer p, BedrockAnim playing, float playTime, float partialTick) {
        Map<String, Ctl> all = load();
        EntityDefs.Def d = EntityDefs.get("minecraft:player");
        if (all.isEmpty() || d == null) return playing == null ? null : n -> playing.sample(n, playTime);
        float now = (p.tickCount + partialTick) / 20F;
        Cond.Env env = env(p);
        Map<String, Run> runs = RUNS.computeIfAbsent(p.getId(), k -> new HashMap<>());
        List<BedrockAnim> anims = new ArrayList<>();
        List<Float> times = new ArrayList<>();
        for (var ce : all.entrySet()) {
            Ctl c = ce.getValue();
            Run r = runs.computeIfAbsent(ce.getKey(), k -> {
                Run x = new Run();
                x.state = c.initial();
                x.enter = now;
                return x;
            });
            if (r.enter > now) r.enter = now;
            for (int hop = 0; hop < 2; hop++) {
                State st = c.states().get(r.state);
                String next = null;
                if (st != null) for (String[] t : st.to()) if (Cond.compile(t[1]).eval(env) != 0) {
                    next = t[0];
                    break;
                }
                if (next == null || !c.states().containsKey(next)) break;
                r.state = next;
                r.enter = now;
            }
            State st = c.states().get(r.state);
            if (st == null) continue;
            for (String[] a : st.anims()) {
                if (a[1] != null && Cond.compile(a[1]).eval(env) == 0) continue;
                String full = d.anims().get(a[0]);
                if (full == null) continue;
                BedrockAnim an = PlayerAnims.getFull(full.startsWith("animation.") ? full : "animation." + full);
                if (an == null) continue;
                float t = now - r.enter;
                if (an.loop && an.length > 0) t = t % an.length;
                anims.add(an);
                times.add(t);
            }
        }
        if (anims.isEmpty()) return playing == null ? null : n -> playing.sample(n, playTime);
        return bone -> {
            BedrockAnim.Pose sum = null;
            if (playing != null) sum = playing.sample(bone, playTime);
            for (int i = 0; i < anims.size(); i++) {
                BedrockAnim.Pose q = anims.get(i).sample(bone, times.get(i));
                if (q == null) continue;
                if (sum == null) {
                    sum = q;
                    continue;
                }
                BedrockAnim.Pose o = new BedrockAnim.Pose();
                o.rot = add(sum.rot, q.rot);
                o.pos = add(sum.pos, q.pos);
                o.scale = sum.scale == null ? q.scale : q.scale == null ? sum.scale
                        : new float[] {sum.scale[0] * q.scale[0], sum.scale[1] * q.scale[1], sum.scale[2] * q.scale[2]};
                sum = o;
            }
            return sum;
        };
    }

    private static float[] add(float[] a, float[] b) {
        if (a == null) return b;
        if (b == null) return a;
        return new float[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static void forget(int id) {
        RUNS.remove(id);
    }
}
