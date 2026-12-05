package com.jujutsuenhancement.bfn;

import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** index.js scriptevents that spawn an entity in front of the player and projectileComponent.shoot() it (pebble, transfigured bullet/worm, body repel). */
final class Shots {
    private Shots() {}

    /** spawns {@code type} at the position and shoots it with the velocity; the owner is the shooter */
    static Entity fire(McHost host, Entity shooter, String type, Vec3 pos, Vec3 vel) {
        if (!(shooter.level() instanceof ServerLevel lv)) return null;
        Entity p = BedrockEntities.create(lv, type);
        if (p == null) {
            host.unknown("shoot " + type);
            return null;
        }
        p.moveTo(pos.x, pos.y, pos.z, shooter.getYRot(), shooter.getXRot());
        lv.addFreshEntity(p);
        host.track(p, McHost.dimOf(lv));
        BedrockEntities.start(p, null);
        if (p instanceof BfnEntity b) b.shoot(vel, shooter);
        return p;
    }

    /** the common "in front" shot: spawn at eye-ish position + view * 2, velocity view * multiplier */
    static void front(McHost host, Entity e, String type, double mult) {
        Vec3 v = e.getLookAngle();
        fire(host, e, type, new Vec3(e.getX() + v.x * 2, e.getY() + 1.5 + v.y * 2, e.getZ() + v.z * 2), v.scale(mult));
    }

    /** index.js ds:light_pole: one pole in front, 3 degrees of spread, speed 7 */
    static void lightPole(McHost host, Entity e) {
        Vec3 v = e.getLookAngle();
        double spread = Math.toRadians(3);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double yaw = Math.atan2(v.z, v.x) + (r.nextDouble() - 0.5) * spread;
        double pitch = Math.asin(v.y) + (r.nextDouble() - 0.5) * spread;
        Vec3 dir = new Vec3(Math.cos(pitch) * Math.cos(yaw), Math.sin(pitch), Math.cos(pitch) * Math.sin(yaw));
        fire(host, e, "ds:light_pole", new Vec3(e.getX() + v.x * 2, e.getY() + 1.5 + v.y * 2, e.getZ() + v.z * 2), dir.scale(7));
    }

    static void worm2(McHost host, Entity e) {
        Vec3 v = e.getLookAngle();
        Vec3 right = norm(new Vec3(v.y * 0 - v.z * 1, v.z * 0 - v.x * 0, v.x * 1 - v.y * 0));   // cross(view, up)
        double spread = 0.2;
        spawnWorm(host, e, v);
        spawnWorm(host, e, norm(new Vec3(v.x - right.x * spread, v.y, v.z - right.z * spread)));
        spawnWorm(host, e, norm(new Vec3(v.x + right.x * spread, v.y, v.z + right.z * spread)));
    }

    private static void spawnWorm(McHost host, Entity e, Vec3 d) {
        fire(host, e, "ds:transfigured_human_worm", new Vec3(e.getX() + d.x * 2, e.getY() + 1.5 + d.y * 2, e.getZ() + d.z * 2), d.scale(2));
    }

    static void bodyRepelMax(McHost host, Entity e) {
        Vec3 di = e.getLookAngle();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (String id : new String[] {"ds:body_repel_max1", "ds:body_repel_max2", "ds:transfigured_human_worm"}) {
            Vec3 rv = new Vec3(di.x + (r.nextDouble() - 0.5) * 0.5, di.y + (r.nextDouble() - 0.5) * 0.5, di.z + (r.nextDouble() - 0.5) * 0.5);
            fire(host, e, id, new Vec3(e.getX() + di.x * 2, e.getY() + 1.5, e.getZ() + di.z * 2), norm(rv).scale(2.5));
        }
    }

    static void bodyRepelFountain(McHost host, Entity e) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (String id : new String[] {"ds:body_repel_max1", "ds:transfigured_human_worm"}) {
            Vec3 v = new Vec3((r.nextDouble() - 0.5) * 1.0, r.nextDouble() + 2, (r.nextDouble() - 0.5) * 1.0);
            fire(host, e, id, new Vec3(e.getX(), e.getY() + 1, e.getZ()), v);
        }
    }

    private static Vec3 norm(Vec3 v) {
        double l = v.length();
        return l < 1e-9 ? v : v.scale(1 / l);
    }
}
