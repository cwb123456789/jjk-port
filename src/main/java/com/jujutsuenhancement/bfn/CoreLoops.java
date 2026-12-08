package com.jujutsuenhancement.bfn;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;

/**
 * The world rules of the add-on's scripts (index.js) that run beside the mcfunctions: energy regeneration, output/health statistics,
 * endurance hearts, sprint effects, satiation, fuga/overheat drains, the ct_particle smoke state. They run only while the engine is on.
 */
final class CoreLoops {
    private static final int BASIC_HEALTH = 80;
    private static final int ENDURANCE_PERADD = 8;
    private static final int ENDURANCE_CAP = 100;
    /** the vanilla attribute limit; a higher Bedrock maximum (1500 at endurance 666) is applied as damage scaling (see {@link #healthScale}) */
    private static final double ATTRIBUTE_MAX = 1024;

    private static int tick;
    private static int regenTick;
    /** traits.js: the Energy of every player with the sixeyes tag at the previous tick */
    private static final java.util.Map<String, Integer> SIX_EYES = new java.util.HashMap<>();

    private CoreLoops() {}

    static void tick(McHost host, Engine eng, MinecraftServer server) {
        tick++;
        Scores sc = host.scores();
        if (tick % 200 == 0) DamageRules.grantLoop(host, sc);
        if (tick % 80 == 0) BarrierRules.tick(host, server);
        if (tick % 40 == 0) BloodDilution.tick(server);
        PrisonIsolation.tick(server);
        NaturalSpawns.tick(server);
        Mahoraga.tick(server);
        // The add-on's "abilities activation" gate: while no entity has abilities=92174 its functions (mobstun, menu_main_menu_cancel ...) pin
        // Stun / Disabled / Camera / nocts at 100, apply slowness 99 and fade the screen to black, so nothing can be cast.  The add-on
        // opens the gate itself (hidden in its scripts / world: "abilities abilities" = "one endurance" = 1, then _self_cmds gives every player
        // abilities=92174); nothing does that here, so the fake holder is kept at 1 and the add-on's own chain does the rest.
        if (sc.objective("abilities") != null) {
            sc.set("abilities", "abilities", 1);
            if (sc.objective("endurance") != null) sc.set("endurance", "one", 1);
        }
        // The add-on's opening menu (tag "menu": black camera fade, invisibility, looking down, HUD hidden) is not ported, so a
        // player must never stay in it: the add-on's own "menu off" mode (_scores: menuoff Mode = one Mode -> menu_end) is kept on.
        if (tick % 20 == 0 && sc.objective("Mode") != null) {
            sc.set("Mode", "one", 1);
            sc.set("Mode", "menuoff", 1);
        }
        // belt and braces: the opening menu has no screen here, so end it directly for anyone still in it (do not wait for the
        // Mode score rule above; a player stuck in it sees only black with the menu's title glyphs and cannot act)
        java.util.List<ServerPlayer> inMenu = null;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getTags().contains("menu")) {
                if (inMenu == null) inMenu = new java.util.ArrayList<>();
                inMenu.add(p);
            }
        }
        if (inMenu != null) for (ServerPlayer p : inMenu) BfnRuntime.runAs(p, "function menu_end");
        if (tick % 10 == 0) Poles.tick(host, server);
        boolean regen = ++regenTick >= 60;
        if (regen) regenTick = 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.isAlive()) continue;
            String key = new McEnt(p, McHost.dimOf(p.level())).key();
            Set<String> tags = p.getTags();
            boolean spectator = p.gameMode.getGameModeForPlayer() == GameType.SPECTATOR;
            if (!spectator) sprint(p, sc, key, tags);
            if (tick % 40 == 0 && tags.contains("satiated")) satiety(p);
            if (tick % 10 == 0) {
                int fuga = get(sc, "fuga", key);
                if (fuga > 500) sc.set("fuga", key, 500);
                else if (fuga > 0 && fuga < 500) sc.add("fuga", key, -1);
            }
            if (tick % 15 == 0) {
                int oh = get(sc, "overheat", key);
                if (oh >= 1 && oh <= 89) sc.add("overheat", key, -1);
            }
            sixEyes(sc, key, tags);
            if (tick % 2 == 0) smoke(p, sc, key);
            if (regen) energy(sc, key, tags);
            if (!tags.contains("spectator")) stats(p, sc, key);
            if (tick % 20 == 0 && !tags.contains("spectator")) endurance(p, sc, key);
        }
    }

    /** traits.js: only 5% (truncated) of an Energy drop is really paid, the rest is given back */
    private static void sixEyes(Scores sc, String key, Set<String> tags) {
        if (!tags.contains("sixeyes")) {
            SIX_EYES.remove(key);
            return;
        }
        Integer cur = sc.get("Energy", key);
        if (cur == null) return;
        Integer prev = SIX_EYES.get(key);
        if (prev == null || cur >= prev) {
            SIX_EYES.put(key, cur);
            return;
        }
        int cost = (int) ((prev - cur) * 0.05);
        int now = prev - cost;
        sc.set("Energy", key, now);
        SIX_EYES.put(key, now);
    }

    private static int get(Scores sc, String obj, String key) {
        Integer v = sc.get(obj, key);
        return v == null ? 0 : v;
    }

    private static void sprint(ServerPlayer p, Scores sc, String key, Set<String> tags) {
        int agility = get(sc, "agility", key);
        if (get(sc, "detect_sprint", key) >= 1) {
            int speed = -1;
            int jump = -1;
            if (tags.contains("heian_era")) {
                speed = 15;
                jump = 4;
            } else if (agility >= 50) {
                speed = 4;
                jump = 4;
            } else if (agility >= 40) {
                speed = 3;
                jump = 3;
            } else if (agility >= 30) {
                speed = 2;
                jump = 2;
            } else if (agility >= 20) {
                speed = 1;
                jump = 1;
            } else if (agility >= 10) {
                speed = 0;
                jump = 0;
            }
            if (speed >= 0) {
                p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 40, speed, false, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.JUMP, 40, jump, false, false, false));
            }
        }
        if (tags.contains("exoskeleton") && get(sc, "Stun", key) >= 1) {
            p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 40, 0, false, false, false));
        }
    }

    private static void satiety(ServerPlayer p) {
        MobEffectInstance e = p.getEffect(MobEffects.SATURATION);
        if (e == null || e.getDuration() < 60 * 20) {
            p.addEffect(new MobEffectInstance(MobEffects.SATURATION, 20_000_000, 3, false, false, false));
        }
    }

    /** ct_particle 0/1 follow the overheat/frenzy state; 2..4 (blood orbs) are left alone */
    private static void smoke(ServerPlayer p, Scores sc, String key) {
        boolean should = get(sc, "overheat", key) >= 100 || get(sc, "overheated", key) >= 1 || get(sc, "frenzy", key) >= 1;
        var pd = p.getPersistentData();
        int cur = pd.contains("bfn_ct_particle") ? (int) pd.getDouble("bfn_ct_particle") : 0;
        if (cur == 0 || cur == 1) {
            int target = should ? 1 : 0;
            if (cur != target) BedrockEntities.setProperty(p, "ct_particle", target);
        } else if (should) {
            BedrockEntities.setProperty(p, "ct_particle", 1);
        }
    }

    /** every 60 ticks: +max(1, ceil(cap/240)) (cap <= 10000) or +100 */
    private static void energy(Scores sc, String key, Set<String> tags) {
        if (tags.contains("heavenlyrestriction") || tags.contains("domainclashing") || tags.contains("outta_ce")) return;
        for (String o : new String[] {"move", "cutscene", "domain", "nocts", "overheated", "frenzy"}) if (get(sc, o, key) >= 1) return;
        Integer e = sc.get("Energy", key);
        Integer cap = sc.get("EnergyCap", key);
        if (e == null || cap == null || cap <= 0 || e >= cap) return;
        int amount = cap <= 10000 ? Math.max(1, (int) Math.ceil(cap / 240.0)) : 100;
        sc.set("Energy", key, Math.min(e + amount, cap));
    }

    /** ceoutput, ceoutput_int, health_max, health_percent (statsCalculation) */
    private static void stats(ServerPlayer p, Scores sc, String key) {
        if (sc.objective("Energy") == null || sc.objective("EnergyCap") == null || sc.objective("ceoutput") == null || sc.objective("ceoutput_int") == null
                || sc.objective("detect_health") == null || sc.objective("health_max") == null || sc.objective("health_percent") == null) return;
        int energy = get(sc, "Energy", key);
        int cap = get(sc, "EnergyCap", key);
        int maxOut = (int) Math.ceil(cap / 10.0);
        int maxInt = (int) Math.ceil(cap / 1000.0);
        int out;
        int outInt;
        if (energy < (int) Math.ceil(cap / 2.0)) {
            out = (int) Math.ceil(energy * 2 / 10.0);
            outInt = (int) Math.ceil(energy * 2 / 1000.0);
        } else {
            out = maxOut;
            outInt = maxInt;
        }
        if (outInt < (int) Math.ceil(maxInt * 0.3)) {
            out = (int) Math.ceil(maxOut * 0.3);
            outInt = (int) Math.ceil(maxInt * 0.3);
        }
        double max = p.getMaxHealth() * healthScale(p);
        int health = get(sc, "detect_health", key);
        int pct = 0;
        if (max > 0) pct = Math.min(100, Math.max(0, (int) Math.ceil(health / max * 100)));
        int hm = (int) Math.round(max);
        if (get(sc, "health_max", key) != hm) sc.set("health_max", key, hm);
        if (get(sc, "health_percent", key) != pct) sc.set("health_percent", key, pct);
        if (get(sc, "ceoutput", key) != out) sc.set("ceoutput", key, out);
        if (get(sc, "ceoutput_int", key) != outInt) sc.set("ceoutput_int", key, outInt);
    }

    /** >1 when the Bedrock maximum health is above the vanilla attribute limit: damage is divided by it */
    static double healthScale(ServerPlayer p) {
        var pd = p.getPersistentData();
        return pd.contains("bfn_hp_scale") ? Math.max(1.0, pd.getDouble("bfn_hp_scale")) : 1.0;
    }

    /** enduranceCalculation: the maximum health follows the endurance score (events ds:set_hearts_N of the player entity) */
    private static void endurance(ServerPlayer p, Scores sc, String key) {
        if (sc.objective("endurance") == null || sc.objective("health_max") == null || sc.objective("Mode") == null) return;
        Integer ec = sc.get("Mode", "endurance_cap");
        int cap = ec == null || ec == 0 ? ENDURANCE_CAP : ec * 10;
        int endurance = get(sc, "endurance", key);
        boolean pct120 = p.getTags().contains("120percent");
        if (!pct120 && endurance > cap && endurance < 666) sc.set("endurance", key, endurance = cap);
        else if (pct120 && endurance > (int) Math.floor(cap * 1.2) && endurance < 666) sc.set("endurance", key, endurance = (int) Math.floor(cap * 1.2));
        int max = get(sc, "health_max", key);
        MobEffectInstance hb = p.getEffect(MobEffects.HEALTH_BOOST);
        int boost = hb == null ? 0 : hb.getAmplifier() + 1;
        double actual = max - boost * 4;
        int expected = BASIC_HEALTH + endurance * ENDURANCE_PERADD;
        int top = (int) Math.floor(ENDURANCE_CAP * 1.2);
        if (endurance > top) expected = 1500;
        if (actual == expected) return;
        applyHearts(p, endurance > top ? "ds:set_hearts_666" : "ds:set_hearts_" + endurance);
    }

    /** fires the player event; its component group (minecraft:health value/max) decides the maximum health */
    static void applyHearts(ServerPlayer p, String event) {
        JsonObject def = BedrockEntities.def("player");
        if (def == null || !def.has("e") || !def.getAsJsonObject("e").has(event)) return;
        Set<String> g = BedrockEntities.groups(p);
        g.removeIf(x -> x.startsWith("ds:hearts_"));
        BedrockEntities.setGroups(p, g);
        BedrockEntities.fire(p, event, null);
        JsonElement h = BedrockEntities.component(p, def, "minecraft:health");
        if (h == null || !h.isJsonObject() || !h.getAsJsonObject().has("max")) return;
        double max = h.getAsJsonObject().get("max").getAsDouble();
        double value = h.getAsJsonObject().has("value") ? h.getAsJsonObject().get("value").getAsDouble() : max;
        AttributeInstance a = p.getAttribute(Attributes.MAX_HEALTH);
        if (a == null) return;
        a.setBaseValue(Math.min(max, ATTRIBUTE_MAX));
        double scale = max > ATTRIBUTE_MAX ? max / ATTRIBUTE_MAX : 1.0;
        p.getPersistentData().putDouble("bfn_hp_scale", scale);
        // a changed health component resets the health to its value
        p.setHealth((float) Math.min(value / scale, p.getMaxHealth()));
    }
}
