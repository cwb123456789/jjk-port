package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** projectiles_particles.js: ds:granite_beam[_colour][_spread], ds:burst_out_proj, ds:spiral_shoot, ds:move_projectile_target. */
final class ProjScripts {
    private ProjScripts() {}

    // ------------------------------------------------------------------------------------------------------------ granite beam

    static void graniteBeam(McHost host, Entity player, String id) {
        if (!(player.level() instanceof ServerLevel lv)) return;
        String raw = id.substring("ds:granite_beam".length());
        if (raw.isEmpty()) raw = "_blue";
        boolean spread = raw.endsWith("_spread");
        String suffix = spread ? raw.substring(0, raw.length() - "_spread".length()) : raw;
        String name = suffix.replace("_", "");
        if (name.isEmpty()) name = "blue";
        String colourEvent = switch (suffix) {
            case "_green" -> "ds:colour_green";
            case "_purple" -> "ds:colour_purple";
            case "_red" -> "ds:colour_red";
            case "_pink" -> "ds:colour_pink";
            default -> "ds:colour_blue";
        };
        String particle = switch (name) {
            case "green" -> "ds:granite_beam_g";
            case "purple" -> "ds:granite_beam_p";
            case "red" -> "ds:granite_beam_r";
            case "pink" -> "ds:granite_beam_pink";
            default -> "ds:granite_beam_b";
        };
        Vec3 view = player.getLookAngle();
        Vec3 spawn = new Vec3(player.getX() + view.x * 3, player.getY() + 1.62 + view.y * 3, player.getZ() + view.z * 3);
        Vec3 dir = view;
        if (spread) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            double s = 0.125;
            dir = new Vec3(dir.x + (r.nextDouble() * 2 - 1) * s, dir.y + (r.nextDouble() * 2 - 1) * s, dir.z + (r.nextDouble() * 2 - 1) * s).normalize();
        }
        Entity proj = Shots.fire(host, player, "ds:granite_beam", spawn, dir.scale(5));
        if (proj == null) return;
        BedrockEntities.fire(proj, colourEvent, null);
        final Vec3 fdir = dir;
        final List<Vec3> hist = new ArrayList<>();
        final double[] left = {0};
        host.addTask(() -> {
            if (proj.isRemoved() || !proj.isAlive()) return true;
            hist.add(proj.position());
            int delay = 4;
            if (hist.size() <= delay) return false;
            Vec3 cur = hist.get(hist.size() - 1 - delay);
            Vec3 last = hist.size() - 2 - delay >= 0 ? hist.get(hist.size() - 2 - delay) : null;
            if (last == null) return false;
            double dx = cur.x - last.x, dy = cur.y - last.y, dz = cur.z - last.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist + left[0] >= 0.75) {
                int steps = (int) Math.floor((dist + left[0]) / 0.75);
                for (int j = 1; j <= steps; j++) {
                    double t = (j * 0.75 - left[0]) / dist;
                    BfnRuntime.runAt(lv, last.x + dx * t - fdir.x, last.y + dy * t - fdir.y, last.z + dz * t - fdir.z, "particle " + particle + " ~ ~ ~");
                }
                left[0] = (dist + left[0]) % 0.75;
            } else {
                left[0] += dist;
            }
            if (hist.size() > 25) hist.remove(0);
            return false;
        });
    }

    // ------------------------------------------------------------------------------------------------------------ burst out

    static void burstOut(McHost host, Entity player, List<String> a) {
        if (a.isEmpty() || a.get(0).isEmpty()) return;
        String type = a.get(0);
        double speed = num(a, 1, 5), radius = num(a, 2, 1);
        int count = (int) num(a, 3, 32);
        if (!(speed > 0)) speed = 5;
        if (!(radius > 0)) radius = 1;
        if (count <= 0) count = 32;
        double ox = 0, oy = 0, oz = 0;
        for (String s : a) {
            if (s.startsWith("pos:")) {
                String[] p = s.substring(4).split(",");
                if (p.length == 3) {
                    try {
                        ox = Double.parseDouble(p[0]);
                        oy = Double.parseDouble(p[1]);
                        oz = Double.parseDouble(p[2]);
                    } catch (NumberFormatException ex) {
                        ox = oy = oz = 0;
                    }
                }
                break;
            }
        }
        Vec3 fwd = player.getLookAngle().normalize();
        Vec3 right = new Vec3(fwd.y * 0 - fwd.z * 1, fwd.z * 0 - fwd.x * 0, fwd.x * 1 - fwd.y * 0);
        double rl = right.length();
        right = rl == 0 ? new Vec3(1, 0, 0) : right.scale(1 / rl);
        Vec3 up = new Vec3(right.y * fwd.z - right.z * fwd.y, right.z * fwd.x - right.x * fwd.z, right.x * fwd.y - right.y * fwd.x);
        Vec3 origin = new Vec3(player.getX() + right.x * ox + up.x * oy + fwd.x * oz, player.getY() + right.y * ox + up.y * oy + fwd.y * oz,
                player.getZ() + right.z * ox + up.z * oy + fwd.z * oz);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            double x, y, s;
            do {
                x = r.nextDouble() * 2 - 1;
                y = r.nextDouble() * 2 - 1;
                s = x * x + y * y;
            } while (s >= 1);
            double t = 2 * Math.sqrt(1 - s);
            Vec3 dir = new Vec3(x * t, y * t, 1 - 2 * s);
            Shots.fire(host, player, type, origin.add(dir.scale(radius)), dir.scale(speed));
        }
    }

    // ------------------------------------------------------------------------------------------------------------ spiral

    static void spiral(McHost host, Entity shooter, List<String> a) {
        if (a.size() < 2 || !(shooter.level() instanceof ServerLevel lv)) return;
        String type = a.get(0), name = a.get(1);
        int ticks = 40;
        double radius = 33, turns = 2.5;
        for (int i = 2; i < a.size(); i++) {
            String s = a.get(i);
            try {
                if (s.startsWith("ticks:")) {
                    int v = Integer.parseInt(s.split(":")[1]);
                    if (v > 0) ticks = v;
                } else if (s.startsWith("radius:")) {
                    double v = Double.parseDouble(s.split(":")[1]);
                    if (v > 0) radius = v;
                } else if (s.startsWith("turns:")) {
                    double v = Double.parseDouble(s.split(":")[1]);
                    if (v > 0) turns = v;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        final Vec3 center = new Vec3(shooter.getX(), shooter.getY() + 1.2, shooter.getZ());
        for (double startAngle : new double[] {0, Math.PI}) {
            Entity proj = BedrockEntities.create(lv, type);
            if (proj == null) return;
            proj.moveTo(center.x + Math.cos(startAngle) * radius, center.y, center.z + Math.sin(startAngle) * radius, 0, 0);
            if (!name.isEmpty() && !name.equals("null") && !name.equals("none")) proj.setCustomName(net.minecraft.network.chat.Component.literal(name));
            lv.addFreshEntity(proj);
            host.track(proj, McHost.dimOf(lv));
            BedrockEntities.start(proj, null);
            final int total = ticks;
            final double rad = radius, trn = turns, sa = startAngle;
            final int[] cur = {0};
            host.addTask(() -> {
                if (proj.isRemoved() || !proj.isAlive()) return true;
                cur[0]++;
                double t = (double) cur[0] / total;
                double r = rad * (1 - t), ang = sa + t * trn * Math.PI * 2;
                double nx = center.x + Math.cos(ang) * r, nz = center.z + Math.sin(ang) * r;
                double tn = Math.min((double) (cur[0] + 1) / total, 1.0), rn = rad * (1 - tn), an = sa + tn * trn * Math.PI * 2;
                float yaw = (float) (Math.atan2(-(center.x + Math.cos(an) * rn - nx), center.z + Math.sin(an) * rn - nz) * (180 / Math.PI));
                proj.teleportTo(nx, center.y, nz);
                proj.setYRot(yaw);
                proj.setXRot(0);
                if (cur[0] >= total) {
                    proj.discard();
                    return true;
                }
                return false;
            });
        }
    }

    // ------------------------------------------------------------------------------------------------------------ move projectile target

    static void moveProjectileTarget(Entity player, List<String> a) {
        double radius = 16;
        String off = null;
        for (String p : a) {
            if (p.startsWith("radius:")) {
                try {
                    radius = Double.parseDouble(p.split(":")[1]);
                } catch (NumberFormatException ignored) {
                }
            } else if (p.contains(",")) off = p;
        }
        if (off == null) return;
        String[] o = off.split(",");
        if (o.length < 3) return;
        double ox, oy, oz;
        try {
            ox = Double.parseDouble(o[0]);
            oy = Double.parseDouble(o[1]);
            oz = Double.parseDouble(o[2]);
        } catch (NumberFormatException ex) {
            return;
        }
        Vec3 dir = player.getLookAngle();
        double m = Math.hypot(dir.x, dir.z);
        Vec3 right = new Vec3(dir.z, 0, -dir.x);
        Vec3 up = new Vec3(dir.x / m * -dir.y, m, dir.z / m * -dir.y);
        Vec3 r = scaleTo(right, ox), u = scaleTo(up, oy), f = scaleTo(dir, oz);
        Vec3 target = new Vec3(player.getX() + r.x + u.x + f.x, player.getY() + r.y + u.y + f.y, player.getZ() + r.z + u.z + f.z);
        AABB box = player.getBoundingBox().inflate(radius);
        for (Entity e : player.level().getEntities(player, box)) {
            if (e.distanceTo(player) > radius) continue;
            String name = e.hasCustomName() ? e.getCustomName().getString() : McEnt.bedrockId(e);
            if (name != null && name.toLowerCase().contains("trg")) e.teleportTo(target.x, target.y, target.z);
        }
    }

    private static Vec3 scaleTo(Vec3 v, double s) {
        double len = v.length();
        return len == 0 || Double.isNaN(len) ? Vec3.ZERO : new Vec3(v.x / len * s, v.y / len * s, v.z / len * s);
    }

    private static double num(List<String> a, int i, double d) {
        if (i >= a.size()) return d;
        try {
            double v = Double.parseDouble(a.get(i));
            return Double.isFinite(v) ? v : d;
        } catch (NumberFormatException e) {
            return d;
        }
    }
}
