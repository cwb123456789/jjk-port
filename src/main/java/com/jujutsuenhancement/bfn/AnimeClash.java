package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * mahoraga.js ds:anime_clash / ds:anime_clash_linear / ds:anime_clash_zigzag: the caster and another entity trade blows in the sky: they fly through
 * a series of clash points on curved light trails, a function is run at every point, a free camera watches the players, and at the end both land.
 */
final class AnimeClash {
    private AnimeClash() {}

    private static final class State {
        Entity e1, e2;
        ServerLevel lv;
        String pattern;
        int clashCount, ticksPerClash;
        String fn;
        boolean invisible;
        String trail, trail2;
        double spacing = 0.2;
        boolean doubleTrail;
        int delayMin, delayMax;
        String finalFn;
        boolean back;
        Vec3 origin;
        List<Player> players = new ArrayList<>();
        Player camPlayer;
        Vec3 camPos;
        int index;
        Vec3 last;
        double dirX, dirZ;
        double zig = 1;
    }

    static void run(McHost host, Entity src, String id, List<String> args) {
        if (src == null || args.size() < 4 || !(src.level() instanceof ServerLevel lv)) return;
        State s = new State();
        s.e1 = src;
        s.lv = lv;
        s.pattern = id.equals("ds:anime_clash_linear") ? "linear" : id.equals("ds:anime_clash_zigzag") ? "zigzag" : "random";
        String type2 = args.get(0);
        int clashCount, total;
        try {
            clashCount = Integer.parseInt(args.get(1));
            total = Integer.parseInt(args.get(2));
        } catch (NumberFormatException ex) {
            return;
        }
        s.clashCount = clashCount;
        s.fn = args.get(3);
        s.invisible = args.size() > 4 && args.get(4).equals("true");
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            if (a.startsWith("trail:")) {
                s.trail = a.substring(6);
                if (i + 1 < args.size()) {
                    try {
                        s.spacing = Double.parseDouble(args.get(i + 1));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (a.startsWith("diff_particle:")) {
                s.trail2 = a.substring(14);
                s.doubleTrail = true;
            }
            if (a.equals("double")) s.doubleTrail = true;
            if (a.startsWith("delay:")) {
                String v = a.substring(6);
                try {
                    if (v.contains(",")) {
                        s.delayMin = (int) Double.parseDouble(v.split(",")[0]);
                        s.delayMax = (int) Double.parseDouble(v.split(",")[1]);
                    } else {
                        s.delayMin = s.delayMax = (int) Double.parseDouble(v);
                    }
                } catch (NumberFormatException ex) {
                    s.delayMin = s.delayMax = 0;
                }
            }
            if (a.startsWith("final_function:")) s.finalFn = a.substring(15);
            if (a.equals("return")) s.back = true;
        }
        if (s.trail == null && s.trail2 != null) {
            s.trail = s.trail2;
            s.trail2 = null;
        }
        s.e2 = find(lv, src, type2);
        if (s.e2 == null) return;
        s.ticksPerClash = Math.max(1, total / Math.max(1, clashCount));
        s.origin = new Vec3((src.getX() + s.e2.getX()) / 2, Math.max(src.getY(), s.e2.getY()), (src.getZ() + s.e2.getZ()) / 2);
        if (src instanceof Player p) s.players.add(p);
        if (s.e2 instanceof Player p) s.players.add(p);
        if (!s.players.isEmpty()) s.camPlayer = s.players.get(0);
        s.camPos = new Vec3(s.origin.x, s.origin.y + 10, s.origin.z + 10);
        if (s.invisible) {
            BfnRuntime.runAs(s.e1, "effect @s invisibility 999 0 true");
            BfnRuntime.runAs(s.e2, "effect @s invisibility 999 0 true");
        }
        s.last = s.origin;
        if (s.pattern.equals("linear") || s.pattern.equals("zigzag")) {
            double a = Math.random() * Math.PI * 2;
            s.dirX = Math.cos(a);
            s.dirZ = Math.sin(a);
        }
        camera(s, s.origin);
        clash(host, s);
    }

    private static Entity find(ServerLevel lv, Entity src, String type) {
        if (type.equals("nearest")) {
            Entity best = null;
            double bd = Double.MAX_VALUE;
            for (Entity e : lv.getAllEntities()) {
                if (e == src || e.isRemoved()) continue;
                if (e instanceof net.minecraft.world.entity.item.ItemEntity || e instanceof net.minecraft.world.entity.ExperienceOrb
                        || e instanceof net.minecraft.world.entity.item.FallingBlockEntity) continue;
                double d = e.position().distanceTo(src.position());
                if (d > 50 || d <= 0.1) continue;
                if (d < bd) {
                    bd = d;
                    best = e;
                }
            }
            return best;
        }
        for (Entity e : lv.getAllEntities()) {
            if (e != src && !e.isRemoved() && typeId(e).equals(type)) return e;
        }
        return null;
    }

    private static String typeId(Entity e) {
        if (e instanceof BfnEntity b) return b.bid();
        var k = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return k == null ? "" : k.toString();
    }

    private static boolean valid(State s) {
        return !s.e1.isRemoved() && s.e1.isAlive() && !s.e2.isRemoved() && s.e2.isAlive();
    }

    private static void camera(State s, Vec3 at) {
        if (s.camPlayer == null) return;
        BfnRuntime.runAs(s.camPlayer, String.format(Locale.ROOT, "camera @s set minecraft:free ease 0.08 in_sine pos %.2f %.2f %.2f facing %.2f %.2f %.2f",
                s.camPos.x, s.camPos.y, s.camPos.z, at.x, at.y, at.z));
    }

    private static void cleanup(State s) {
        if (s.invisible) {
            if (!s.e1.isRemoved()) BfnRuntime.runAs(s.e1, "effect @s invisibility 0");
            if (!s.e2.isRemoved()) BfnRuntime.runAs(s.e2, "effect @s invisibility 0");
        }
        for (Player p : s.players) if (!p.isRemoved()) BfnRuntime.runAs(p, "camera @s clear");
    }

    private static int delay(State s) {
        if (s.delayMax <= 0) return 0;
        return s.delayMin + ThreadLocalRandom.current().nextInt(s.delayMax - s.delayMin + 1);
    }

    private static void at(State s, Vec3 p, String fn) {
        BfnRuntime.runAt(s.lv, p.x, p.y, p.z, String.format(Locale.ROOT, "function %s", fn));
    }

    private static void land(State s, Vec3 p) {
        s.e1.teleportTo(p.x + 2, p.y, p.z);
        s.e2.teleportTo(p.x - 2, p.y, p.z);
        BfnRuntime.afterTicks(10, () -> cleanup(s));
    }

    private static void clash(McHost host, State s) {
        if (!valid(s)) {
            cleanup(s);
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (s.index >= s.clashCount) {
            Vec3 fin = s.back ? s.origin : s.last;
            int dur = s.ticksPerClash + delay(s);
            String fn = s.finalFn != null ? s.finalFn : s.fn;
            if (s.back) {
                trail(host, s, s.last, fin, dur, () -> {
                    if (!valid(s)) {
                        cleanup(s);
                        return;
                    }
                    camera(s, fin);
                    at(s, fin, fn);
                    land(s, fin);
                });
            } else {
                camera(s, fin);
                at(s, fin, fn);
                land(s, fin);
            }
            return;
        }
        double base = s.origin.y;
        double upward = 5 + r.nextDouble() * 15;
        Vec3 point;
        if (s.pattern.equals("linear")) {
            double f = (s.index + 1) * (10 + r.nextDouble() * 10);
            point = new Vec3(s.origin.x + s.dirX * f, base + upward, s.origin.z + s.dirZ * f);
        } else if (s.pattern.equals("zigzag")) {
            double f = (s.index + 1) * (10 + r.nextDouble() * 10);
            double side = s.zig * (8 + r.nextDouble() * 12);
            point = new Vec3(s.origin.x + s.dirX * f + (-s.dirZ) * side, base + upward, s.origin.z + s.dirZ * f + s.dirX * side);
            s.zig *= -1;
        } else {
            double ang = r.nextDouble() * Math.PI * 2;
            double dist = 5 + r.nextDouble() * 35;
            point = new Vec3(s.origin.x + Math.cos(ang) * dist, base + upward, s.origin.z + Math.sin(ang) * dist);
        }
        int dur = s.ticksPerClash + delay(s);
        Vec3 target = point;
        trail(host, s, s.last, target, dur, () -> {
            if (!valid(s)) {
                cleanup(s);
                return;
            }
            camera(s, target);
            double angle = Math.atan2(target.z - s.origin.z, target.x - s.origin.x);
            double ox = Math.cos(angle + Math.PI / 2) * 3, oz = Math.sin(angle + Math.PI / 2) * 3;
            s.e1.teleportTo(target.x + ox, target.y, target.z + oz);
            s.e2.teleportTo(target.x - ox, target.y, target.z - oz);
            at(s, target, s.fn);
            s.last = target;
            s.index++;
            clash(host, s);
        });
    }

    // ---------------------------------------------------------------------------------------------------------------- trails

    private static Vec3[] controls(Vec3 from, Vec3 to) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double perp = Math.atan2(to.z - from.z, to.x - from.x) + Math.PI / 2;
        if (r.nextDouble() < 0.6) {
            double b1 = 15 + r.nextDouble() * 40, b2 = 15 + r.nextDouble() * 40;
            double dir = r.nextBoolean() ? 1 : -1;
            double v1 = (r.nextDouble() - 0.3) * 20, v2 = (r.nextDouble() - 0.3) * 20;
            double a1 = (r.nextDouble() - 0.5) * Math.PI / 2, a2 = (r.nextDouble() - 0.5) * Math.PI / 2;
            return new Vec3[] {
                    new Vec3(from.x + (to.x - from.x) * 0.33 + Math.cos(perp + a1) * b1 * dir, from.y + (to.y - from.y) * 0.33 + v1,
                            from.z + (to.z - from.z) * 0.33 + Math.sin(perp + a1) * b1 * dir),
                    new Vec3(from.x + (to.x - from.x) * 0.67 + Math.cos(perp + a2) * b2 * dir, from.y + (to.y - from.y) * 0.67 + v2,
                            from.z + (to.z - from.z) * 0.67 + Math.sin(perp + a2) * b2 * dir)};
        }
        double b = 10 + r.nextDouble() * 35;
        double dir = r.nextBoolean() ? 1 : -1;
        double v = (r.nextDouble() - 0.5) * 18;
        double av = (r.nextDouble() - 0.5) * Math.PI / 3;
        Vec3 c = new Vec3((from.x + to.x) / 2 + Math.cos(perp + av) * b * dir, (from.y + to.y) / 2 + v, (from.z + to.z) / 2 + Math.sin(perp + av) * b * dir);
        return new Vec3[] {c, c};
    }

    private static Vec3 bez(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, double t) {
        double u = 1 - t;
        double a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t;
        return new Vec3(a * p0.x + b * p1.x + c * p2.x + d * p3.x, a * p0.y + b * p1.y + c * p2.y + d * p3.y, a * p0.z + b * p1.z + c * p2.z + d * p3.z);
    }

    private static double length(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3) {
        double len = 0;
        Vec3 prev = p0;
        for (int i = 1; i <= 50; i++) {
            Vec3 p = bez(p0, p1, p2, p3, i / 50.0);
            len += p.distanceTo(prev);
            prev = p;
        }
        return len;
    }

    /** the particles of the trail spread over {@code duration} ticks, then {@code done} */
    private static void trail(McHost host, State s, Vec3 from, Vec3 to, int duration, Runnable done) {
        if (s.trail == null) {
            done.run();
            return;
        }
        Vec3[] c1 = controls(from, to);
        int total = (int) Math.ceil(length(from, c1[0], c1[1], to) / s.spacing);
        Vec3[] c2 = s.doubleTrail ? controls(from, to) : null;
        int[] tick = {0};
        int[] index = {0};
        host.addTask(() -> {
            if (!valid(s)) {
                cleanup(s);
                done.run();
                return true;
            }
            if (tick[0] >= duration) {
                done.run();
                return true;
            }
            int target = (int) Math.floor((double) tick[0] / duration * total);
            while (index[0] <= target && index[0] < total) {
                double t = (double) index[0] / total;
                Vec3 p = bez(from, c1[0], c1[1], to, t);
                BfnRuntime.runAt(s.lv, p.x, p.y, p.z, String.format(Locale.ROOT, "particle %s ~ ~ ~", s.trail));
                if (c2 != null) {
                    Vec3 q = bez(from, c2[0], c2[1], to, t);
                    BfnRuntime.runAt(s.lv, q.x, q.y, q.z, String.format(Locale.ROOT, "particle %s ~ ~ ~", s.trail2 != null ? s.trail2 : s.trail));
                }
                index[0]++;
            }
            tick[0]++;
            return false;
        });
    }
}
