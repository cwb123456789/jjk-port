package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** {@code ds:brain_fry time:N radius:R} / {@code ds:remove_brain_fry}: the information-overload debuff of Gojo's Unlimited Void (burnout.js). */
final class BrainFry {
    private BrainFry() {}

    private static final String[] CD = {
        "ability1", "ability2", "ability3", "ability4", "ability5", "ability6", "ability7", "ability8", "ability9", "ability10", "ability11", "ability12",
        "domainCD", "reversecursedCD", "simpledomainCD", "hollowbasketCD", "fallingblossomCD", "domainampCD", "speech", "overdose",
        "wep1v2", "wep2v2", "wep3v2", "wep4v2", "wep5v2", "wep6v2",
        "altctCD1", "altctCD2", "altctCD3", "altctCD4", "altctCD5", "altctCD6", "altctCD7", "altctCD8", "altctCD9", "altctCD10", "altctCD11", "altctCD12",
        "sukuna_wep1", "sukuna_wep2", "sukuna_wep3", "sukuna_wep4", "sukuna_wep5", "sukuna_wep6",
        "sukuna_ab1", "sukuna_ab2", "sukuna_ab3", "sukuna_ab4", "sukuna_ab5", "sukuna_ab6", "sukuna_ab7", "sukuna_ab8", "sukuna_ab9", "sukuna_ab10", "sukuna_ab11", "sukuna_ab12"};
    /** non-players skip the ability scores (the first twelve and speech/overdose) */
    private static final String[] CD_MOB = {
        "domainCD", "reversecursedCD", "simpledomainCD", "hollowbasketCD", "fallingblossomCD", "domainampCD",
        "wep1v2", "wep2v2", "wep3v2", "wep4v2", "wep5v2", "wep6v2",
        "altctCD1", "altctCD2", "altctCD3", "altctCD4", "altctCD5", "altctCD6", "altctCD7", "altctCD8", "altctCD9", "altctCD10", "altctCD11", "altctCD12",
        "sukuna_wep1", "sukuna_wep2", "sukuna_wep3", "sukuna_wep4", "sukuna_wep5", "sukuna_wep6",
        "sukuna_ab1", "sukuna_ab2", "sukuna_ab3", "sukuna_ab4", "sukuna_ab5", "sukuna_ab6", "sukuna_ab7", "sukuna_ab8", "sukuna_ab9", "sukuna_ab10", "sukuna_ab11", "sukuna_ab12"};
    private static final List<String> EXC_FAMILY = List.of("projectile", "damage", "motionless", "heavenlyrestriction", "toji", "maki");
    private static final List<String> EXC_TAG = List.of("heavenly_restriction", "heavenlyrestriction", "Frames", "domainimmune", "spectator", "creative");
    private static final int STACK = 30;

    private static final class Af {
        long end, stunEnd;
        Ent ent;
    }

    private static final Map<String, Af> AF = new HashMap<>();
    private static boolean looping;
    private static long tick;

    private static boolean excluded(Engine eng, Ent e) {
        for (String f : EXC_FAMILY) if (e.families().contains(f)) return true;
        for (String t : EXC_TAG) if (e.tags().contains(t)) return true;
        for (String o : new String[] {"domainactive", "domain", "domainstart"}) {
            Integer v = eng.scores().get(o, e.key());
            if (v != null && v >= 1) return true;
        }
        return false;
    }

    private static int[] parse(List<String> args) {
        int time = 0, radius = 60;
        for (String a : args) {
            int i = a.indexOf(':');
            if (i < 0) continue;
            try {
                double v = Double.parseDouble(a.substring(i + 1));
                if (a.startsWith("time")) time = (int) v;
                if (a.startsWith("radius")) radius = v == 0 ? 60 : (int) v;
            } catch (NumberFormatException ignored) { }
        }
        return new int[] {time, radius};
    }

    private static List<Ent> near(McHost host, Ctx c, double r) {
        List<Ent> out = new ArrayList<>();
        for (Ent e : host.entities(c.dim())) {
            if (!e.isAlive()) continue;
            double dx = e.x() - c.x(), dy = e.y() - c.y(), dz = e.z() - c.z();
            if (dx * dx + dy * dy + dz * dz <= r * r) out.add(e);
        }
        return out;
    }

    static void apply(McHost host, Engine eng, Ctx c, List<String> args) {
        int[] p = parse(args);
        if (p[0] <= 0) return;
        for (Ent e : near(host, c, p[1])) {
            if (excluded(eng, e)) continue;
            Af ex = AF.get(e.key());
            if (ex != null) {
                ex.end += STACK;
                if (tick < ex.stunEnd) ex.stunEnd += STACK;
                ex.ent = e;
                continue;
            }
            int hp = e.handle() instanceof LivingEntity le ? (int) Math.floor(le.getHealth()) : 0;
            int total = Math.max(1, p[0] - hp);
            Af a = new Af();
            a.end = tick + total;
            a.stunEnd = tick + (long) Math.floor(total * 0.1);
            a.ent = e;
            AF.put(e.key(), a);
            if (e.handle() instanceof ServerPlayer sp) sp.sendSystemMessage(Component.translatable("text.brainfry_warning"));
        }
        if (!looping && !AF.isEmpty()) {
            looping = true;
            host.addTask(() -> loop(host, eng));
        }
    }

    static void remove(McHost host, Engine eng, Ctx c, List<String> args) {
        int[] p = parse(args);
        for (Ent e : near(host, c, p[1])) {
            Af a = AF.get(e.key());
            if (a == null) continue;
            if (p[0] == 0) AF.remove(e.key());
            else {
                a.end -= p[0];
                if (a.end <= tick) AF.remove(e.key());
                else if (a.stunEnd > a.end) a.stunEnd = a.end;
            }
        }
    }

    private static boolean looping;
    private static long tick;

    private static boolean excluded(Engine eng, Ent e) {
        for (String f : EXC_FAMILY) if (e.families().contains(f)) return true;
        for (String t : EXC_TAG) if (e.tags().contains(t)) return true;
        for (String o : new String[] {"domainactive", "domain", "domainstart"}) {
            Integer v = eng.scores().get(o, e.key());
            if (v != null && v >= 1) return true;
        }
        return false;
    }

    private static int[] parse(List<String> args) {
        int time = 0, radius = 60;
        for (String a : args) {
            int i = a.indexOf(':');
            if (i < 0) continue;
            try {
                double v = Double.parseDouble(a.substring(i + 1));
                if (a.startsWith("time")) time = (int) v;
                if (a.startsWith("radius")) radius = v == 0 ? 60 : (int) v;
            } catch (NumberFormatException ignored) { }
        }
        return new int[] {time, radius};
    }

    private static List<Ent> near(McHost host, Ctx c, double r) {
        List<Ent> out = new ArrayList<>();
        for (Ent e : host.entities(c.dim())) {
            if (!e.isAlive()) continue;
            double dx = e.x() - c.x(), dy = e.y() - c.y(), dz = e.z() - c.z();
            if (dx * dx + dy * dy + dz * dz <= r * r) out.add(e);
        }
        return out;
    }

    static void apply(McHost host, Engine eng, Ctx c, List<String> args) {
        int[] p = parse(args);
        if (p[0] <= 0) return;
        for (Ent e : near(host, c, p[1])) {
            if (excluded(eng, e)) continue;
            Af ex = AF.get(e.key());
            if (ex != null) {
                ex.end += STACK;
                if (tick < ex.stunEnd) ex.stunEnd += STACK;
                ex.ent = e;
                continue;
            }
            int hp = e.handle() instanceof LivingEntity le ? (int) Math.floor(le.getHealth()) : 0;
            int total = Math.max(1, p[0] - hp);
            Af a = new Af();
            a.end = tick + total;
            a.stunEnd = tick + (long) Math.floor(total * 0.1);
            a.ent = e;
            AF.put(e.key(), a);
            if (e.handle() instanceof ServerPlayer sp) sp.sendSystemMessage(Component.translatable("text.brainfry_warning"));
        }
        if (!looping && !AF.isEmpty()) {
            looping = true;
            host.addTask(() -> loop(host, eng));
        }
    }

    static void remove(McHost host, Engine eng, Ctx c, List<String> args) {
        int[] p = parse(args);
        for (Ent e : near(host, c, p[1])) {
            Af a = AF.get(e.key());
            if (a == null) continue;
            if (p[0] == 0) AF.remove(e.key());
            else {
                a.end -= p[0];
                if (a.end <= tick) AF.remove(e.key());
                else if (a.stunEnd > a.end) a.stunEnd = a.end;
            }
        }
    }

    /** the afflicted entity died: the debuff goes */
    static void died(String key) {
        AF.remove(key);
    }

    private static boolean loop(McHost host, Engine eng) {
        if (AF.isEmpty()) {
            looping = false;
            return true;
        }
        tick++;
        boolean cd = tick % 5 == 0;
        List<String> gone = new ArrayList<>();
        for (Map.Entry<String, Af> en : AF.entrySet()) {
            Af a = en.getValue();
            if (tick >= a.end) {
                gone.add(en.getKey());
                continue;
            }
            Ent e = a.ent;
            if (!e.isAlive()) {
                gone.add(en.getKey());
                continue;
            }
            String k = e.key();
            if (tick < a.stunEnd) {
                eng.scores().set("Stun", k, 20);
                eng.scores().set("Camera", k, 20);
                if (!e.isPlayer() && e.handle() instanceof Entity h) {
                    h.setDeltaMovement(Vec3.ZERO);
                    h.hurtMarked = true;
                }
            } else if (cd) {
                for (String o : e.isPlayer() ? CD : CD_MOB) {
                    Integer v = eng.scores().get(o, k);
                    if (v != null && v > 0) eng.scores().set(o, k, v + 4);
                }
                if (!e.isPlayer()) {
                    Integer d = eng.scores().get("Disabled", k);
                    eng.scores().set("Disabled", k, (d == null ? 0 : d) + 4);
                }
            }
            Integer ds = eng.scores().get("domainstart", k);
            if (ds != null && ds >= 1) eng.runFunction("low_hp_domain", new Ctx(e, e.x(), e.y(), e.z(), e.yaw(), e.pitch(), false, e.dim()));
        }
        for (String k : gone) AF.remove(k);
        return false;
    }
}
