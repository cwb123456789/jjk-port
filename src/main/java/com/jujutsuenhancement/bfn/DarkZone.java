package com.jujutsuenhancement.bfn;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** index.js DarkZone: ds:dark_zone_start_entity / _start_point / _end. An 80 block pull towards the centre with a spinning vortex in the middle 10 blocks. */
final class DarkZone {
    private static final double DARKRADIUS = 80;
    private static final double RADIUS_SQ = DARKRADIUS * DARKRADIUS;
    private static final double RESIST_MULTIPLIER = 0.5;
    private static final double PULL_MIN = 0.03;
    private static final double PULL_MAX = 0.18;
    private static final double VORTEX_RADIUS = 10;
    private static final double VORTEX_PUSH_STRENGTH = 0.10;
    private static final double VORTEX_Y_STRENGTH = 0.05;
    private static final double VORTEX_CANCEL_STRENGTH = 0.97;
    private static final double VORTEX_MAX_SPEED = 1.2;
    private static final double VORTEX_EXTERNAL_LEEWAY = 0.3;
    private static final double SPIN_DIRECTION = 1;
    private static final double SPIN_BASE = 0.55;
    private static final double SPIN_CAP = 1.4;
    private static final double SPIN_ACCEL = 0.02;
    private static final double SPIN_SCALE_THRESHOLD = 1.1;
    private static final double GRAVITY_PER_TICK = 0.08;
    private static final double Y_PULL_RADIUS = 30;

    private static boolean active;
    private static Entity centerEntity;
    private static Vec3 centerPoint;
    private static int dim;
    private static int remaining;
    private static boolean running;
    private static final Map<UUID, Double> SPIN = new HashMap<>();

    private DarkZone() {}

    static void start(McHost host, Entity src, List<String> args, boolean entityMode) {
        int duration;
        try {
            duration = Integer.parseInt(args.isEmpty() ? "" : args.get(0).trim());
        } catch (NumberFormatException ex) {
            return;
        }
        if (duration <= 0) return;
        stop();
        centerEntity = entityMode ? src : null;
        centerPoint = entityMode ? null : src.position();
        dim = McHost.dimOf(src.level());
        active = true;
        remaining = duration;
        if (!running) {
            running = true;
            host.addTask(() -> tick(host));
        }
    }

    static void stop() {
        active = false;
        centerEntity = null;
        centerPoint = null;
        remaining = 0;
        SPIN.clear();
    }

    private static boolean tick(McHost host) {
        if (!active) {
            running = false;
            return true;
        }
        if (--remaining <= 0) {
            stop();
            running = false;
            return true;
        }
        Vec3 center = centerEntity != null ? (centerEntity.isRemoved() ? null : centerEntity.position()) : centerPoint;
        ServerLevel lv = host.level(dim);
        if (center == null || lv == null) {
            stop();
            running = false;
            return true;
        }
        for (Entity e : lv.getAllEntities()) {
            if (skip(e)) continue;
            apply(host, e, center, e instanceof Player);
        }
        return false;
    }

    private static boolean skip(Entity e) {
        if (e == centerEntity || e.isRemoved() || e.isSpectator()) return true;
        if (e instanceof net.minecraft.world.entity.item.ItemEntity || e instanceof net.minecraft.world.entity.decoration.ArmorStand
                || e instanceof net.minecraft.world.entity.ExperienceOrb) return true;
        if (e.getTags().contains("Frames")) return true;
        if (e instanceof BfnEntity b && b.def() != null) {
            List<String> fam = BedrockEntities.families(b, b.def());
            return fam.contains("projectile") || fam.contains("damage") || fam.contains("motionless");
        }
        return false;
    }

    private static void apply(McHost host, Entity e, Vec3 c, boolean isPlayer) {
        double dx = e.getX() - c.x, dy = e.getY() - c.y, dz = e.getZ() - c.z;
        double distSq = dx * dx + dz * dz;
        double distSq3D = distSq + dy * dy;
        if (distSq > RADIUS_SQ) return;
        double dist = Math.sqrt(distSq);
        double dist3D = Math.sqrt(distSq3D);
        if (dist3D == 0) return;
        double nx = dist > 0 ? dx / dist : 0, nz = dist > 0 ? dz / dist : 0;
        double tx = -nz * SPIN_DIRECTION, tz = nx * SPIN_DIRECTION;
        Vec3 v = e.getDeltaMovement();
        if (Math.abs(v.x) > 20 || Math.abs(v.y) > 20 || Math.abs(v.z) > 20) {
            SPIN.remove(e.getUUID());
            impulse(e, -v.x, -v.y, -v.z);
            return;
        }
        if (dist <= VORTEX_RADIUS) {
            if (isPlayer && e instanceof ServerPlayer sp) host.scores().set("Stun", new McEnt(sp, McHost.dimOf(sp.level())).key(), 30);
            double spin = SPIN.getOrDefault(e.getUUID(), SPIN_BASE);
            double velDotTangent = v.x * tx + v.z * tz;
            if (Math.abs(velDotTangent) < SPIN_SCALE_THRESHOLD) spin = Math.min(SPIN_CAP, spin + SPIN_ACCEL);
            SPIN.put(e.getUUID(), spin);
            double cancelX = (v.x - velDotTangent * tx) * -VORTEX_CANCEL_STRENGTH;
            double cancelZ = (v.z - velDotTangent * tz) * -VORTEX_CANCEL_STRENGTH;
            double spinScale = Math.abs(velDotTangent) < SPIN_SCALE_THRESHOLD ? 1.0 : Math.max(0, 1.0 - (Math.abs(velDotTangent) - SPIN_SCALE_THRESHOLD) / 0.3);
            double yDrift = (Math.random() - 0.5) * VORTEX_Y_STRENGTH;
            double totalCap = VORTEX_MAX_SPEED + VORTEX_EXTERNAL_LEEWAY;
            double pvx = v.x + cancelX + tx * spin * spinScale + nx * VORTEX_PUSH_STRENGTH;
            double pvz = v.z + cancelZ + tz * spin * spinScale + nz * VORTEX_PUSH_STRENGTH;
            double projected = Math.sqrt(pvx * pvx + pvz * pvz);
            double fx = cancelX + tx * spin * spinScale + nx * VORTEX_PUSH_STRENGTH;
            double fz = cancelZ + tz * spin * spinScale + nz * VORTEX_PUSH_STRENGTH;
            if (projected > totalCap) {
                double k = totalCap / projected;
                fx = pvx * k - v.x;
                fz = pvz * k - v.z;
            }
            impulse(e, fx, yDrift, fz);
        } else {
            SPIN.remove(e.getUUID());
            double dot = v.x * nx + v.z * nz;
            if (dot > 0) impulse(e, v.x * (RESIST_MULTIPLIER - 1), 0, v.z * (RESIST_MULTIPLIER - 1));
            double t = 1 - ((dist - VORTEX_RADIUS) / (DARKRADIUS - VORTEX_RADIUS));
            double pull = PULL_MIN + (PULL_MAX - PULL_MIN) * (t * t);
            double yPull = dist <= Y_PULL_RADIUS ? GRAVITY_PER_TICK + (-(dy / dist3D) * pull) : 0;
            impulse(e, -nx * pull, yPull, -nz * pull);
        }
    }

    private static void impulse(Entity e, double x, double y, double z) {
        e.setDeltaMovement(e.getDeltaMovement().add(x, y, z));
        e.hurtMarked = true;
    }
}
