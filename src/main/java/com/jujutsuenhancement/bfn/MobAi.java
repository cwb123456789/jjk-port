package com.jujutsuenhancement.bfn;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The creature behaviours of a Bedrock entity (minecraft:behavior.nearest_attackable_target / hurt_by_target / melee_attack / random_stroll /
 * look_at_player / random_look_around / float, minecraft:movement, minecraft:attack): pick a target, walk to it (jumping over one-block steps),
 * hit it when in reach, wander and look around when idle. {@link #step} returns the horizontal velocity (blocks per tick) the entity wants.
 * Priorities: a lower number wins, as in Bedrock; here the order is target, melee, stroll, look.
 */
final class MobAi {
    private final BfnEntity e;
    private UUID target;
    private int attackCd;
    private int scan;
    private int idle;
    private Vec3 stroll;
    private int strollTicks;
    private int lostSight;
    private float lookYaw = Float.NaN;
    private int lookTicks;
    /** the vertical velocity wanted (blocks per tick) by a flying charge, NaN when gravity decides */
    private double wantY = Double.NaN;

    MobAi(BfnEntity e) {
        this.e = e;
    }

    /** true when the entity has any creature behaviour at all */
    static boolean has(BfnEntity e, JsonObject d) {
        return BedrockEntities.component(e, d, "minecraft:behavior.melee_attack") != null
                || BedrockEntities.component(e, d, "minecraft:behavior.nearest_attackable_target") != null
                || BedrockEntities.component(e, d, "minecraft:behavior.random_stroll") != null
                || BedrockEntities.component(e, d, "minecraft:behavior.hurt_by_target") != null
                || BedrockEntities.component(e, d, "minecraft:behavior.charge_attack") != null
                || BedrockEntities.component(e, d, "minecraft:behavior.look_at_player") != null;
    }

    private static JsonObject obj(JsonElement x) {
        return x != null && x.isJsonObject() ? x.getAsJsonObject() : null;
    }

    private static double num(JsonObject o, String k, double dflt) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : dflt;
    }

    double wantY() {
        return wantY;
    }

    Entity target() {
        if (target == null || !(e.level() instanceof ServerLevel lv)) return null;
        Entity t = lv.getEntity(target);
        return t != null && valid(t) ? t : null;
    }

    void setTarget(Entity t) {
        target = t == null ? null : t.getUUID();
        lostSight = 0;
    }

    /** a thing a creature may fight: living entities, players in survival, Bedrock entities with health that are not helpers */
    private boolean valid(Entity t) {
        if (t == e || !t.isAlive() || t.isRemoved() || t.isSpectator()) return false;
        if (t instanceof Player p) return !p.isCreative();
        if (t instanceof LivingEntity) return true;
        if (t instanceof BfnEntity b) {
            JsonObject bd = b.def();
            if (bd == null || !b.hasHp()) return false;
            List<String> fam = BedrockEntities.families(b, bd);
            return !(fam.contains("projectile") || fam.contains("despawncito") || fam.contains("damage") || fam.contains("disappear") || fam.contains("motionless"));
        }
        return false;
    }

    private boolean canSee(Entity t) {
        Vec3 a = e.position().add(0, e.getBbHeight() * 0.8, 0);
        Vec3 b = t.position().add(0, t.getBbHeight() * 0.5, 0);
        return e.level().clip(new net.minecraft.world.level.ClipContext(a, b, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, e)).getType() == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    /** nearest_attackable_target */
    private Entity pickTarget(JsonObject d, JsonObject nat) {
        double radius = num(nat, "within_radius", 16);
        JsonArray types = nat.has("entity_types") && nat.get("entity_types").isJsonArray() ? nat.getAsJsonArray("entity_types") : new JsonArray();
        if (nat.has("entity_types") && nat.get("entity_types").isJsonObject()) types.add(nat.get("entity_types"));
        boolean mustSee = nat.has("must_see") && nat.get("must_see").getAsBoolean();
        Entity best = null;
        double bd = Double.MAX_VALUE;
        for (Entity c : e.level().getEntities(e, e.getBoundingBox().inflate(radius), this::valid)) {
            double dist = e.distanceTo(c);
            boolean ok = false;
            for (JsonElement te : types) {
                JsonObject t = obj(te);
                if (t == null) continue;
                if (dist > num(t, "max_dist", radius)) continue;
                if (!t.has("filters") || BedrockEntities.Filters.test(t.get("filters"), e, c, d)) {
                    ok = true;
                    break;
                }
            }
            if (!ok || dist >= bd) continue;
            if (mustSee && !canSee(c)) continue;
            best = c;
            bd = dist;
        }
        return best;
    }

    /** the creature was hurt by something: hurt_by_target */
    void onHurt(JsonObject d, Entity by) {
        if (by == null || !valid(by)) return;
        JsonObject h = obj(BedrockEntities.component(e, d, "minecraft:behavior.hurt_by_target"));
        if (h == null) return;
        if (h.has("entity_types")) {
            boolean ok = false;
            JsonElement et = h.get("entity_types");
            List<JsonElement> list = et.isJsonArray() ? et.getAsJsonArray().asList() : List.of(et);
            for (JsonElement te : list) {
                JsonObject t = obj(te);
                if (t != null && (!t.has("filters") || BedrockEntities.Filters.test(t.get("filters"), e, by, d))) ok = true;
            }
            if (!ok) return;
        }
        setTarget(by);
    }

    /** one tick of behaviour; returns the horizontal velocity wanted (blocks per tick), zero when idle */
    Vec3 step(JsonObject d, double speedMod) {
        if (attackCd > 0) attackCd--;
        wantY = Double.NaN;
        JsonObject mv = obj(BedrockEntities.component(e, d, "minecraft:movement"));
        double speed = num(mv, "value", 0.25) * speedMod;
        JsonObject nat = obj(BedrockEntities.component(e, d, "minecraft:behavior.nearest_attackable_target"));
        JsonObject melee = obj(BedrockEntities.component(e, d, "minecraft:behavior.melee_attack"));
        Entity t = target();
        if (t != null && nat != null) {
            double radius = num(nat, "within_radius", 16);
            if (e.distanceTo(t) > Math.max(radius, num(obj(BedrockEntities.component(e, d, "minecraft:follow_range")), "value", radius)) + 8) t = null;
        }
        if (nat != null && (t == null || (nat.has("reselect_targets") && nat.get("reselect_targets").getAsBoolean())) && ++scan >= 10) {
            scan = 0;
            Entity n = pickTarget(d, nat);
            if (n != null) t = n;
        } else if (nat == null) {
            scan = 0;
        }
        if (t != null) {
            target = t.getUUID();
            idle = 0;
            if (nat != null && nat.has("must_see") && nat.get("must_see").getAsBoolean() && !canSee(t)) {
                if (++lostSight > 60) {
                    target = null;
                    return Vec3.ZERO;
                }
            } else {
                lostSight = 0;
            }
            JsonObject leap = obj(BedrockEntities.component(e, d, "minecraft:behavior.leap_at_target"));
            if (leap != null) leapAt(leap, t);
            if (melee != null) return chase(d, melee, t, speed);
            JsonObject charge = obj(BedrockEntities.component(e, d, "minecraft:behavior.charge_attack"));
            if (charge != null) return charge(d, charge, t, speed);
            return face(t);
        }
        target = null;
        return idleStep(d, speed);
    }

    /**
     * minecraft:behavior.leap_at_target: when the target is two to four blocks away a mob that stands on the ground (or in the air when
     * must_be_on_ground is false) jumps at it, now and then (one tick in five): the push is 0.4 blocks per tick towards the target and
     * a rise of {@code yd} blocks.
     */
    private void leapAt(JsonObject leap, Entity t) {
        boolean ground = !leap.has("must_be_on_ground") || leap.get("must_be_on_ground").getAsBoolean();
        if (ground && !e.onGround()) return;
        double dx = t.getX() - e.getX(), dz = t.getZ() - e.getZ(), dy = t.getY() - e.getY();
        double dist = dx * dx + dz * dz + dy * dy;
        if (dist < 4.0 || dist > 16.0 || ThreadLocalRandom.current().nextInt(5) != 0) return;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz < 1.0E-4) return;
        double yd = num(leap, "yd", 0.0);
        double vy = 0.42 * Math.sqrt(Math.max(0.0, yd) / 1.252);   // the take-off speed that rises yd blocks under the gravity of the entity
        Vec3 m = e.getDeltaMovement();
        e.setDeltaMovement(m.x + dx / horiz * 0.4, Math.max(m.y, vy), m.z + dz / horiz * 0.4);
        e.hasImpulse = true;
    }

    /**
     * minecraft:behavior.charge_attack: the mob runs (or flies, when it has no gravity) straight at its target and hurts it on contact.
     * A flier is limited to half a block per tick.
     */
    private Vec3 charge(JsonObject d, JsonObject charge, Entity t, double speed) {
        double sm = num(charge, "speed_multiplier", 1);
        Vec3 to = new Vec3(t.getX() - e.getX(), (t.getY() + t.getBbHeight() * 0.5) - (e.getY() + e.getBbHeight() * 0.5), t.getZ() - e.getZ());
        double len = to.length();
        turn(yawTo(to.x, to.z));
        if (e.getBoundingBox().inflate(0.3).intersects(t.getBoundingBox())) {
            if (attackCd <= 0) {
                attackCd = 20;
                attack(d, t);
            }
            if (e.isNoGravity()) wantY = 0;
            return Vec3.ZERO;
        }
        if (len < 1.0E-4) return Vec3.ZERO;
        double s = speed * sm;
        if (e.isNoGravity()) {
            s = Math.min(s, 0.5);
            wantY = to.y / len * s;
        }
        double h = Math.sqrt(to.x * to.x + to.z * to.z);
        if (h < 1.0E-4) return Vec3.ZERO;
        double hs = e.isNoGravity() ? s * h / len : s;
        return new Vec3(to.x / h * hs, 0, to.z / h * hs);
    }

    private Vec3 face(Entity t) {
        turn(yawTo(t.getX() - e.getX(), t.getZ() - e.getZ()));
        return Vec3.ZERO;
    }

    private static float yawTo(double dx, double dz) {
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }

    private void turn(float yaw) {
        float cur = e.getYRot();
        float diff = Mth.wrapDegrees(yaw - cur);
        float next = cur + Mth.clamp(diff, -30, 30);
        e.setYRot(next);
        e.setYHeadRot(next);
        e.yRotO = cur;
    }

    private Vec3 chase(JsonObject d, JsonObject melee, Entity t, double speed) {
        double sm = num(melee, "speed_multiplier", 1);
        double dx = t.getX() - e.getX(), dz = t.getZ() - e.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        double width = e.getBbWidth();
        double reach = (width * 2.0) * (width * 2.0) * num(melee, "reach_multiplier", 1) * num(melee, "reach_multiplier", 1) + t.getBbWidth();
        double dy = Math.abs(t.getY() - e.getY());
        double distSq = dx * dx + dz * dz + dy * dy;
        turn(yawTo(dx, dz));
        if (distSq <= reach && dy < e.getBbHeight() + 0.5) {
            if (attackCd <= 0) {
                attackCd = 20;
                attack(d, t);
            }
            return Vec3.ZERO;
        }
        if (horiz < 1.0E-4) return Vec3.ZERO;
        double s = speed * sm;
        return new Vec3(dx / horiz * s, 0, dz / horiz * s);
    }

    private void attack(JsonObject d, Entity t) {
        JsonElement at = BedrockEntities.component(e, d, "minecraft:attack");
        double dmg = 0;
        if (at != null && at.isJsonObject()) {
            JsonElement dm = at.getAsJsonObject().get("damage");
            if (dm != null && dm.isJsonPrimitive()) dmg = dm.getAsDouble();
            else if (dm != null && dm.isJsonObject()) {
                double lo = num(dm.getAsJsonObject(), "range_min", 0), hi = num(dm.getAsJsonObject(), "range_max", lo);
                dmg = lo + ThreadLocalRandom.current().nextDouble() * (hi - lo);
            } else if (dm != null && dm.isJsonArray() && dm.getAsJsonArray().size() > 1) {
                double lo = dm.getAsJsonArray().get(0).getAsDouble(), hi = dm.getAsJsonArray().get(1).getAsDouble();
                dmg = lo + ThreadLocalRandom.current().nextDouble() * (hi - lo);
            }
        }
        dmg *= e.attackFactor();
        if (dmg <= 0) return;
        var src = e.damageSources().generic();
        boolean hit = t.hurt(src, (float) dmg);
        if (hit && t instanceof LivingEntity le) le.knockback(0.4, e.getX() - t.getX(), e.getZ() - t.getZ());
        else if (hit && t instanceof BfnEntity b) b.knockFrom(e.position(), 0.4);
    }

    private Vec3 idleStep(JsonObject d, double speed) {
        JsonObject rs = obj(BedrockEntities.component(e, d, "minecraft:behavior.random_stroll"));
        idle++;
        if (rs != null) {
            if (stroll == null && idle > 20 && ThreadLocalRandom.current().nextInt(120) == 0) {
                double xz = num(rs, "xz_dist", 10);
                double a = ThreadLocalRandom.current().nextDouble() * Math.PI * 2, r = 2 + ThreadLocalRandom.current().nextDouble() * (xz - 2);
                stroll = new Vec3(e.getX() + Math.cos(a) * r, e.getY(), e.getZ() + Math.sin(a) * r);
                strollTicks = 0;
            }
            if (stroll != null) {
                double dx = stroll.x - e.getX(), dz = stroll.z - e.getZ();
                double horiz = Math.sqrt(dx * dx + dz * dz);
                if (horiz < 0.8 || ++strollTicks > 120) {
                    stroll = null;
                } else {
                    turn(yawTo(dx, dz));
                    double s = speed * num(rs, "speed_multiplier", 1) * 0.5;
                    return new Vec3(dx / horiz * s, 0, dz / horiz * s);
                }
            }
        }
        JsonObject lap = obj(BedrockEntities.component(e, d, "minecraft:behavior.look_at_player"));
        if (lap != null) {
            double dist = num(lap, "look_distance", 8);
            Player p = e.level().getNearestPlayer(e, dist);
            if (p != null && !p.isCreative() && !p.isSpectator() && ThreadLocalRandom.current().nextDouble() < Math.max(0.02, num(lap, "probability", 0.02)) * 10) {
                lookYaw = yawTo(p.getX() - e.getX(), p.getZ() - e.getZ());
                lookTicks = 40;
            }
        }
        if (lookTicks > 0) {
            lookTicks--;
            if (!Float.isNaN(lookYaw)) turn(lookYaw);
        } else if (BedrockEntities.component(e, d, "minecraft:behavior.random_look_around") != null && ThreadLocalRandom.current().nextInt(80) == 0) {
            lookYaw = e.getYRot() + (ThreadLocalRandom.current().nextFloat() - 0.5f) * 120f;
            lookTicks = 20;
        }
        return Vec3.ZERO;
    }
}
