package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** bullets.js ds:bullet_hell <entity> [shape:circle|cross|line|grid|grid_alternate|spiral|scatter] [size:5] [time:20] [count|amount:16] [spacing:] [revolutions:3] [predict:] ... */
final class BulletHell {
    private BulletHell() {}

    private record Pos(double x, double y, double z, double tick) {}

    private static double[][] grid(double size, double step, double ox, double oz) {
        List<double[]> r = new ArrayList<>();
        for (double x = -size + ox; x <= size; x += step) for (double z = -size + oz; z <= size; z += step) if (Math.sqrt(x * x + z * z) <= size) r.add(new double[] {x, z});
        return r.toArray(new double[0][]);
    }

    private static List<Vec3> raw(String shape, double size, int count, Double spacing, double rev, Vec3 c) {
        List<Vec3> p = new ArrayList<>();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        switch (shape) {
            case "circle" -> {
                for (int i = 0; i < count; i++) {
                    double a = 2 * Math.PI * i / count;
                    p.add(new Vec3(c.x + size * Math.cos(a), c.y, c.z + size * Math.sin(a)));
                }
            }
            case "cross" -> {
                int per = Math.max(1, (int) Math.round(count / 4.0));
                int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] d : dirs) for (int i = 1; i <= per; i++) {
                    double dist = size * i / per;
                    p.add(new Vec3(c.x + d[0] * dist, c.y, c.z + d[1] * dist));
                }
            }
            case "line" -> {
                double a = rnd.nextDouble() * 2 * Math.PI, dx = Math.cos(a), dz = Math.sin(a);
                if (spacing != null && spacing > 0) {
                    p.add(c);
                    for (double d = spacing; d <= size; d += spacing) {
                        p.add(new Vec3(c.x + dx * d, c.y, c.z + dz * d));
                        p.add(new Vec3(c.x - dx * d, c.y, c.z - dz * d));
                    }
                } else {
                    for (int i = 0; i < count; i++) {
                        double t = count == 1 ? 0 : -1 + (2.0 * i) / (count - 1);
                        p.add(new Vec3(c.x + dx * size * t, c.y, c.z + dz * size * t));
                    }
                }
            }
            case "grid" -> {
                double step = spacing != null && spacing > 0 ? spacing : 2;
                for (double[] o : grid(size, step, 0, 0)) p.add(new Vec3(c.x + o[0], c.y, c.z + o[1]));
            }
            case "spiral" -> {
                for (int i = 0; i < count; i++) {
                    double t = count == 1 ? 0 : (double) i / (count - 1), r = t * size, a = t * rev * 2 * Math.PI;
                    p.add(new Vec3(c.x + r * Math.cos(a), c.y, c.z + r * Math.sin(a)));
                }
            }
            case "scatter" -> {
                for (int i = 0; i < count; i++) {
                    double a = rnd.nextDouble() * 2 * Math.PI, r = Math.sqrt(rnd.nextDouble()) * size;
                    p.add(new Vec3(c.x + r * Math.cos(a), c.y, c.z + r * Math.sin(a)));
                }
            }
            default -> { }
        }
        return p;
    }

    static void run(McHost host, Entity source, List<String> a) {
        if (!(source.level() instanceof ServerLevel lv)) return;
        String shape = "circle", entityId = null;
        double size = 5, time = 20, rev = 3;
        int count = 16;
        Double spacing = null, predictTime = null, maxPredict = null;
        boolean predict = false;
        for (String part : a) {
            if (part.isEmpty()) continue;
            int sep = part.indexOf(':');
            String key = sep != -1 ? part.substring(0, sep).toLowerCase() : "";
            if (key.equals("amount")) key = "count";
            if (key.equals("shape") || key.equals("predict") || List.of("size", "time", "count", "spacing", "revolutions", "predicttime", "maxpredict").contains(key)) {
                String v = part.substring(sep + 1);
                switch (key) {
                    case "shape" -> shape = v.toLowerCase();
                    case "predict" -> predict = v.equalsIgnoreCase("true");
                    default -> {
                        double d;
                        try {
                            d = Double.parseDouble(v);
                        } catch (NumberFormatException e) {
                            d = Double.NaN;
                        }
                        switch (key) {
                            case "size" -> size = Double.isNaN(d) ? 5 : d;
                            case "time" -> time = Double.isNaN(d) ? 0 : d;
                            case "count" -> count = Double.isNaN(d) ? 1 : (int) d;
                            case "spacing" -> spacing = Double.isNaN(d) ? null : d;
                            case "revolutions" -> rev = Double.isNaN(d) ? 3 : d;
                            case "predicttime" -> predictTime = Double.isNaN(d) ? null : d;
                            case "maxpredict" -> maxPredict = Double.isNaN(d) ? null : d;
                            default -> { }
                        }
                    }
                }
            } else entityId = part;
        }
        if (entityId == null) return;
        count = Math.max(1, count);
        double total = Math.max(0, time);
        Vec3 center = source.position();
        if (predict) {
            double pt = predictTime != null ? predictTime : total;
            Vec3 v = source.getDeltaMovement();
            double dx = v.x * pt, dy = v.y * pt, dz = v.z * pt;
            double mp = maxPredict != null ? maxPredict : size;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (mp > 0 && dist > mp) {
                double s = mp / dist;
                dx *= s;
                dy *= s;
                dz *= s;
            }
            center = center.add(dx, dy, dz);
        }
        List<Pos> sched = new ArrayList<>();
        if (shape.equals("grid_alternate")) {
            double step = spacing != null && spacing > 0 ? spacing : 2;
            double[][] ga = grid(size, step, 0, 0), gb = grid(size, step, step / 2, step / 2);
            double half = total / 2;
            for (int i = 0; i < ga.length; i++) sched.add(new Pos(center.x + ga[i][0], center.y, center.z + ga[i][1], i * (half / ga.length)));
            for (int i = 0; i < gb.length; i++) sched.add(new Pos(center.x + gb[i][0], center.y, center.z + gb[i][1], half + i * (half / gb.length)));
        } else {
            List<Vec3> r = raw(shape, size, count, spacing, rev, center);
            for (int i = 0; i < r.size(); i++) sched.add(new Pos(r.get(i).x, r.get(i).y, r.get(i).z, i * (total / r.size())));
        }
        if (sched.isEmpty()) return;
        final String type = entityId;
        if (total <= 0) {
            for (Pos p : sched) spawn(host, lv, type, p);
            return;
        }
        final int[] el = {0, 0};
        host.addTask(() -> {
            el[0]++;
            while (el[1] < sched.size() && el[0] >= Math.round(sched.get(el[1]).tick())) spawn(host, lv, type, sched.get(el[1]++));
            return el[1] >= sched.size();
        });
    }

    private static void spawn(McHost host, ServerLevel lv, String type, Pos p) {
        Entity e = BedrockEntities.create(lv, type);
        if (e == null) {
            host.unknown("summon " + type);
            return;
        }
        e.moveTo(p.x(), p.y(), p.z(), 0, 0);
        lv.addFreshEntity(e);
        host.track(e, McHost.dimOf(lv));
        BedrockEntities.start(e, null);
    }
}
