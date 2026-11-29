package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** {@code ds:ricochet_knockback bounces:N particle[,particle] function [spacing:S] [speed:N]}: the target is thrown up and bounced off the walls (projectiles_particles.js). */
final class Ricochet {
    private Ricochet() {}

    private static final Random RND = new Random();

    private static final class Seg {
        Vec3 from, to, normal;
        boolean isFinal, lost;
    }

    private record Ray(boolean hit, Vec3 loc, Vec3 normal, boolean lost, Vec3 last) {}

    static void run(McHost host, Engine eng, Ctx c, Entity src, List<String> args) {
        if (args.size() < 3) {
            eng.runLine("tellraw @s {\"rawtext\":[{\"translate\":\"text.ricochet_usage\"}]}", c);
            return;
        }
        String[] b = args.get(0).split(":");
        int maxBounces = b.length > 1 ? parseInt(b[1], 5) : 5;
        String[] particles = args.get(1).split(",");
        String fn = args.get(2);
        double spacing = 0.2;
        int speed = 1;
        for (int i = 3; i < args.size(); i++) {
            String[] p = args.get(i).split(":");
            if (p[0].equals("spacing") && p.length > 1) spacing = Double.parseDouble(p[1]);
            else if (p[0].equals("speed") && p.length > 1) speed = parseInt(p[1], 1);
        }
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        Entity target = null;
        double min = Double.MAX_VALUE;
        for (Ent e : host.entities(c.dim())) {
            if (!e.isAlive() || e.handle() == src) continue;
            String ty = e.typeId();
            if (ty.equals("item") || ty.equals("xp_orb") || e.tags().contains("Frames")) continue;
            List<String> f = e.families();
            if (f.contains("projectile") || f.contains("damage") || f.contains("motionless")) continue;
            double d = Math.sqrt(Math.pow(e.x() - src.getX(), 2) + Math.pow(e.y() - src.getY(), 2) + Math.pow(e.z() - src.getZ(), 2));
            if (d > 3) continue;
            if (d < min) {
                min = d;
                target = (Entity) e.handle();
            }
        }
        if (target == null) {
            eng.runLine("tellraw @s {\"rawtext\":[{\"translate\":\"text.ricochet_invalidtrg\"}]}", c);
            return;
        }
        List<Seg> path = trace(src, maxBounces, lv);
        animate(host, eng, c, path, target, particles, fn, spacing, speed);
    }

    private static int parseInt(String s, int d) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return d;
        }
    }

    private static List<Seg> trace(Entity src, int maxBounces, ServerLevel lv) {
        List<Seg> path = new ArrayList<>();
        Vec3 pos = new Vec3(src.getX(), src.getY() + (src.getEyeY() - src.getY()), src.getZ());
        Vec3 d = src.getViewVector(1f);
        double dy = d.y;
        if (dy < 0) dy = 0.1 + RND.nextDouble() * 0.2;
        else dy += 0.2 + RND.nextDouble() * 0.3;
        Vec3 dir = new Vec3(d.x, dy, d.z);
        dir = dir.scale(1 / dir.length());
        for (int bounce = 0; bounce < maxBounces; bounce++) {
            Ray r = ray(pos, dir, lv, 100);
            if (!r.hit()) {
                Seg s = new Seg();
                s.from = pos;
                s.isFinal = true;
                if (r.lost() && r.last() != null) {
                    s.to = r.last();
                    s.lost = true;
                } else s.to = pos.add(dir.scale(100));
                path.add(s);
                break;
            }
            Seg s = new Seg();
            s.from = pos;
            s.to = r.loc();
            s.normal = r.normal();
            s.isFinal = bounce == maxBounces - 1;
            path.add(s);
            if (bounce == maxBounces - 1) break;
            if (r.normal().y > 0.5) {
                Ray up = ray(r.loc().add(r.normal().scale(0.2)), new Vec3(0, 1, 0), lv, 5);
                if (!up.hit()) {
                    s.isFinal = true;
                    break;
                }
            }
            double dot = dir.dot(r.normal());
            dir = dir.subtract(r.normal().scale(2 * dot));
            pos = r.loc().add(r.normal().scale(0.2));
        }
        return path;
    }

    private static boolean solid(ServerLevel lv, BlockPos bp) {
        return !lv.getBlockState(bp).isAir();
    }

    private static boolean readable(ServerLevel lv, BlockPos bp) {
        return lv.hasChunkAt(bp) && !lv.isOutsideBuildHeight(bp);
    }

    private static Ray ray(Vec3 start, Vec3 dir, ServerLevel lv, double maxDist) {
        double step = 0.1, traveled = 0;
        Vec3 pos = start, cd = dir;
        for (double dist = 0; dist < maxDist; dist += step) {
            if (traveled > 40) {
                double g = 0.004 * (traveled - 40);
                cd = new Vec3(cd.x, cd.y - g, cd.z);
                cd = cd.scale(1 / cd.length());
            }
            pos = pos.add(cd.scale(step));
            traveled += step;
            BlockPos bp = new BlockPos((int) Math.floor(pos.x), (int) Math.floor(pos.y), (int) Math.floor(pos.z));
            if (!readable(lv, bp)) {
                Vec3 g = ground(pos, lv);
                return new Ray(false, null, null, true, g != null ? g : pos);
            }
            if (solid(lv, bp)) {
                Vec3 from = pos.subtract(cd.scale(step));
                return new Ray(true, pos.subtract(cd.scale(step * 0.5)), normal(from, bp), false, null);
            }
        }
        Vec3 g = ground(pos, lv);
        return new Ray(false, null, null, true, g != null ? g : pos);
    }

    private static Vec3 ground(Vec3 p, ServerLevel lv) {
        for (int y = (int) Math.floor(p.y); y >= -64; y--) {
            BlockPos bp = new BlockPos((int) Math.floor(p.x), y, (int) Math.floor(p.z));
            if (!readable(lv, bp)) continue;
            if (solid(lv, bp)) return new Vec3(p.x, y + 1.1, p.z);
        }
        return null;
    }

    private static Vec3 normal(Vec3 f, BlockPos b) {
        double dx = f.x - (b.getX() + 0.5), dy = f.y - (b.getY() + 0.5), dz = f.z - (b.getZ() + 0.5);
        double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
        if (ax > ay && ax > az) return new Vec3(dx > 0 ? 1 : -1, 0, 0);
        if (ay > az) return new Vec3(0, dy > 0 ? 1 : -1, 0);
        return new Vec3(0, 0, dz > 0 ? 1 : -1);
    }

    private static String f2(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static String f1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static void animate(McHost host, Engine eng, Ctx c, List<Seg> path, Entity target, String[] particles, String fn, double spacing, int speed) {
        Ctx world = new Ctx(null, 0, 0, 0, 0, 0, false, c.dim());
        int cur = 0;
        for (Seg s : path) {
            int start = cur;
            double dist = s.from.distanceTo(s.to);
            int total = (int) Math.ceil(dist / spacing);
            int perTick = Math.max(1, (int) Math.ceil(total / 10.0) * speed);
            int ticks = (int) Math.ceil(total / (double) perTick);
            int[] drawn = {0};
            for (int tick = 0; tick <= ticks; tick++) {
                final int t = tick;
                BfnRuntime.afterTicks(start + tick, () -> {
                    int tgt = Math.min(total, drawn[0] + perTick);
                    for (int p = drawn[0]; p < tgt; p++) {
                        Vec3 pp = s.from.add(s.to.subtract(s.from).scale(p / (double) total));
                        for (String n : particles) eng.runLine("particle " + n + " " + f2(pp.x) + " " + f2(pp.y) + " " + f2(pp.z), world);
                    }
                    drawn[0] = tgt;
                    if (t == ticks) {
                        Vec3 tp = s.to;
                        if (s.normal != null) tp = tp.add(s.normal.scale(0.3));
                        if (target.isAlive()) target.teleportTo(tp.x, tp.y, tp.z);
                        String at = f1(s.to.x) + " " + f1(s.to.y) + " " + f1(s.to.z);
                        String at2 = f2(s.to.x) + " " + f2(s.to.y) + " " + f2(s.to.z);
                        if (!s.lost) {
                            eng.runLine("playsound mob.rubble1 @a " + at + " 9999 1.25 99999", world);
                            eng.runLine("playsound mob.shock1 @a " + at + " 9999 2.25 99999", world);
                            eng.runLine("playsound random.explode @a[r=100] " + at + " 99999 0.8 99999", world);
                            eng.runLine("particle ds:burst_impact " + at2, world);
                            eng.runLine("particle ds:rubble3 " + at2, world);
                            eng.runLine("execute positioned " + at2 + " run camerashake add @a[r=100] 1 0.15", world);
                            eng.runLine("execute if entity @p[tag=griefable] run summon ds:lapse_explode " + at2, world);
                        }
                        if (s.isFinal) BfnRuntime.afterTicks(1, () -> eng.runLine("execute positioned " + at2 + " run function " + fn, world));
                    }
                });
            }
            cur += ticks;
        }
    }
}
