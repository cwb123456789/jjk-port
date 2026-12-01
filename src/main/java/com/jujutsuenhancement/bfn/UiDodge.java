package com.jujutsuenhancement.bfn;

import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * index.js "Ultra Instinct" dodge (entities of the family ultra_instinct: ds:modulo_yuji): hurt before it lands is cancelled (the dodge),
 * the tick loop dodges incoming projectiles and melee attackers (atk score), the hit that lands in iframes is healed back,
 * after 50 dodges the entity is exhausted (150 damage, dodging off for good).
 */
final class UiDodge {
    private UiDodge() {}

    private static final int DODGE_THRESHOLD = 150;
    private static final int EXHAUSTION = 50;
    private static final double LOW_HEALTH_CHANCE = 0.3;
    private static final int FLASHSTEP_DAMAGE_MIN = 100;

    static boolean applies(BfnEntity e) {
        return McHost.families(m(e)).contains("ultra_instinct");
    }

    private static McEnt m(Entity e) {
        return new McEnt(e, McHost.dimOf(e.level()));
    }

    private static int sc(String obj, Entity e) {
        Scores s = BfnRuntime.scoresOrNull();
        Integer v = s == null ? null : s.get(obj, m(e).key());
        return v == null ? 0 : v;
    }

    private static void set(String obj, Entity e, int v) {
        Scores s = BfnRuntime.scoresOrNull();
        if (s == null) return;
        if (s.objective(obj) == null) s.addObjective(obj);
        s.set(obj, m(e).key(), v);
    }

    private static boolean exhausted(Entity e) {
        return sc("ui_exhausted", e) >= 1;
    }

    private static boolean canDodgeNow(Entity e) {
        return sc("Stun", e) < 20 && sc("move", e) < 1 && sc("Move", e) < 1 && sc("cutscene", e) < 1
                && sc("domainstart", e) < 1 && sc("domain", e) < 1;
    }

    /** true = the damage is cancelled (the dodge) */
    static boolean beforeHurt(BfnEntity e, float dmg) {
        if (!applies(e) || exhausted(e)) return false;
        if (dmg >= DODGE_THRESHOLD) return false;
        if (sc("Frames", e) > 0) return false;
        if (!canDodgeNow(e)) return false;
        if (e.hp() <= 0) return false;
        double pct = e.hp() / e.maxHp() * 100;
        if (pct <= 90 && Math.random() > LOW_HEALTH_CHANCE) return false;
        doDodge(e, pct, dmg, dmg >= 101);
        return true;
    }

    /** a hit that landed during iframes is given back */
    static void afterHurt(BfnEntity e, float dmg) {
        if (!applies(e) || sc("Frames", e) <= 0 || dmg >= DODGE_THRESHOLD || exhausted(e)) return;
        e.setHp(e.hp() + dmg);
    }

    private static void doDodge(BfnEntity e, double pct, double dmg, boolean fast) {
        set("Frames", e, sc("Frames", e) + 7);
        if (pct > 90) {
            if (dmg >= FLASHSTEP_DAMAGE_MIN) {
                set("flashstep", e, 4);
                double r = Math.random();
                BfnRuntime.runAs(e, r < 0.25 ? "tp @s ^ ^ ^-5" : r < 0.5 ? "tp @s ^5 ^ ^" : r < 0.75 ? "tp @s ^-5 ^ ^" : "tp @s ^ ^ ^5");
            } else if (fast || dmg >= 101) {
                BfnRuntime.runAs(e, "scoreboard players set @s flashstep 5");
            } else {
                BfnRuntime.runAs(e, "function mobs/dodges/weave_dodge");
            }
        } else {
            double r = Math.random();
            BfnRuntime.runAs(e, r < 0.33 ? "function dashleft" : r < 0.66 ? "function dashback" : "function dashright");
        }
        increment(e);
    }

    private static void increment(BfnEntity e) {
        int n = sc("ui_dodges", e) + 1;
        set("ui_dodges", e, n);
        if (n >= EXHAUSTION && !exhausted(e)) {
            set("ui_exhausted", e, 1);
            e.setHp(Math.max(1, e.hp() - 150));
        }
    }

    /** the per-tick loop: projectiles coming at it, then melee attackers */
    static void tick(BfnEntity e) {
        if (e.level().isClientSide || !applies(e)) return;
        if (e.hp() <= 0 || exhausted(e) || sc("Frames", e) > 0 || !canDodgeNow(e)) return;
        double pct = e.hp() / e.maxHp() * 100;
        if (pct <= 90 && Math.random() > LOW_HEALTH_CHANCE) return;
        Vec3 loc = e.position();
        AABB box = new AABB(loc, loc).inflate(20);
        for (Entity p : e.level().getEntities(e, box, x -> x instanceof BfnEntity && x.isAlive())) {
            if (!McHost.families(m(p)).contains("projectile")) continue;
            Vec3 vel = p.getDeltaMovement();
            double speedSq = vel.lengthSqr();
            if (speedSq < 0.01) continue;
            Vec3 d = loc.subtract(p.position());
            double distSq = d.lengthSqr();
            if (distSq == 0 || distSq > 400) continue;
            double dot = vel.dot(d) / (Math.sqrt(speedSq) * Math.sqrt(distSq));
            if (dot > 0.7) {
                if (speedSq > 0.5) {
                    set("Frames", e, sc("Frames", e) + 7);
                    set("flashstep", e, 4);
                    BfnRuntime.runAs(e, Math.random() < 0.5 ? "tp @s ^5 ^ ^" : "tp @s ^-5 ^ ^");
                    increment(e);
                }
                return;
            }
        }
        Scores all = BfnRuntime.scoresOrNull();
        if (all == null || all.objective("atk") == null) return;
        for (Entity o : e.level().getEntities(e, new AABB(loc, loc).inflate(5), x -> x instanceof LivingEntity && x.isAlive())) {
            if (sc("atk", o) < 1) continue;
            Vec3 toTarget = new Vec3(loc.x - o.getX(), 0, loc.z - o.getZ());
            double dist = toTarget.length();
            if (dist == 0 || dist > 5) continue;
            Vec3 vd = o.getViewVector(1f);
            if ((vd.x * toTarget.x + vd.z * toTarget.z) / dist <= 0.5) continue;
            doDodge(e, pct, 50, false);
            break;
        }
    }
}
