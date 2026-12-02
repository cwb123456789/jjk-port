package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

/** {@code ds:bezier_shoot}: a projectile flying a random Bezier curve, then homing (slowturn / fastturn / smart_track with A*); port of the bz* code of projectiles_particles.js. */
final class Bezier {
    private Bezier() {}

    private static final Random RND = new Random();
    private static final double PATH_RETARGET = 3.0;
    private static final int PATH_MAX_AGE = 60, ASTAR_BUDGET = 400, PATH_TTL = 40;

    private static final class V {
        double x, y, z;

        V(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        V(Vec3 v) {
            this(v.x, v.y, v.z);
        }

        V copy() {
            return new V(x, y, z);
        }

        double len() {
            return Math.sqrt(x * x + y * y + z * z);
        }

        V norm() {
            double m = len();
            return m < 0.0001 ? new V(0, 0, 0) : new V(x / m, y / m, z / m);
        }
    }

    private static final class Cache {
        List<V> wp;
        long tick;
        V origin;
    }

    private static final class P {
        Entity proj;
        int dim;
        V start, c1, c2, end, last, savedVel, gravVel = new V(0, 0, 0);
        double t, speed, trailSpacing, leftover;
        String trail, head, homingMode;
        boolean homingOn, noRepeat, homingActive;
        int homingDelay, tickCount;
        Entity target;
        String shooterKey, projType;
        boolean smInited;
        double perpX = 1, perpZ = 0, crvSign = 1;
        List<V> waypoints;
        int wpIndex;
        String pathTarget;
        long pathTick = -999;
        V pathOrigin;
        double driftPhase = RND.nextDouble() * Math.PI * 2, driftSpeed = 0.08 + RND.nextDouble() * 0.07, driftAmp = 0.18 + RND.nextDouble() * 0.14;
    }

    private static final Map<String, P> ACTIVE = new HashMap<>();
    private static final Set<String> CLAIMED = new HashSet<>();
    private static final Map<String, Cache> CACHE = new HashMap<>();
    private static long gtick;
    private static int budgetUsed;
    private static boolean looping;
    private static McHost host;

    // ------------------------------------------------------------------------------------------------ passability

    private static final Set<String> SOFT = Set.of("vine", "ladder", "cobweb", "torch", "wall_torch", "soul_torch", "soul_wall_torch", "lantern", "chain",
        "grass", "short_grass", "tall_grass", "fern", "large_fern", "dead_bush", "snow", "glass_pane", "iron_bars", "nether_brick_fence");

    private static int tier(ServerLevel lv, int x, int y, int z) {
        BlockPos bp = new BlockPos(x, y, z);
        if (!lv.hasChunkAt(bp) || lv.isOutsideBuildHeight(bp)) return 0;
        BlockState st = lv.getBlockState(bp);
        if (st.isAir()) return 0;
        if (!st.getFluidState().isEmpty() && st.getCollisionShape(lv, bp).isEmpty()) return 0;
        String id = String.valueOf(ForgeRegistries.BLOCKS.getKey(st.getBlock()));
        String p = id.substring(id.indexOf(':') + 1);
        if (SOFT.contains(p) || p.endsWith("_glass_pane")) return 0;
        if (st.getBlock() instanceof BushBlock || st.getBlock() instanceof CarpetBlock) return 0;
        if (st.getBlock() instanceof DoorBlock || st.getBlock() instanceof TrapDoorBlock || st.getBlock() instanceof FenceGateBlock) return 1;
        if (p.contains("leaves") || p.contains("glass") || p.contains("slime") || p.contains("honey")) return 0;
        return 2;
    }

    private static int fl(double v) {
        return (int) Math.floor(v);
    }

    private static boolean los(ServerLevel lv, V a, V b) {
        double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int steps = (int) Math.min(Math.ceil(len * 2), 64);
        for (int i = 1; i <= steps; i++) {
            double fr = i / (double) steps;
            if (tier(lv, fl(a.x + dx * fr), fl(a.y + dy * fr), fl(a.z + dz * fr)) >= 2) return false;
        }
        return true;
    }

    private static double probe(ServerLevel lv, V from, double dx, double dy, double dz, double max) {
        int steps = (int) Math.ceil(max * 2);
        double step = max / steps;
        for (int i = 1; i <= steps; i++) {
            double d = i * step;
            if (tier(lv, fl(from.x + dx * d), fl(from.y + dy * d), fl(from.z + dz * d)) >= 2) return d - step;
        }
        return max;
    }

    /** @return the resolved position, or null when blocked */
    private static V resolve(ServerLevel lv, V from, V to) {
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        double rx = to.x, ry = to.y, rz = to.z;
        if (tier(lv, fl(from.x + dx), fl(from.y), fl(from.z)) >= 2) rx = from.x;
        if (tier(lv, fl(from.x), fl(from.y + dy), fl(from.z)) >= 2) ry = from.y;
        if (tier(lv, fl(from.x), fl(from.y), fl(from.z + dz)) >= 2) rz = from.z;
        if (tier(lv, fl(rx), fl(ry), fl(rz)) >= 2) return null;
        return new V(rx, ry, rz);
    }

    // ------------------------------------------------------------------------------------------------ A*

    private record Node(int x, int y, int z, double g, double f) {}

    private static List<V> astar(ServerLevel lv, V s, V goal, int budget) {
        int sx = fl(s.x), sy = fl(s.y), sz = fl(s.z), gx = fl(goal.x), gy = fl(goal.y), gz = fl(goal.z);
        if (sx == gx && sy == gy && sz == gz) return new ArrayList<>(List.of(new V(goal.x, goal.y, goal.z)));
        PriorityQueue<Node> heap = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        Map<Long, Double> cost = new HashMap<>();
        Map<Long, Long> prev = new HashMap<>();
        heap.add(new Node(sx, sy, sz, 0, Math.abs(sx - gx) + Math.abs(sy - gy) + Math.abs(sz - gz)));
        cost.put(key(sx, sy, sz), 0.0);
        int expanded = 0;
        Long found = null;
        while (!heap.isEmpty() && expanded < budget) {
            Node cur = heap.poll();
            expanded++;
            if (cur.x == gx && cur.y == gy && cur.z == gz) {
                found = key(gx, gy, gz);
                break;
            }
            long ck = key(cur.x, cur.y, cur.z);
            if (cost.get(ck) < cur.g) continue;
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        double base = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        int nx = cur.x + dx, ny = cur.y + dy, nz = cur.z + dz;
                        int t = tier(lv, nx, ny, nz);
                        double ng = cur.g + (t == 0 ? base : t == 1 ? base * 3 : base * 25);
                        long nk = key(nx, ny, nz);
                        Double ex = cost.get(nk);
                        if (ex != null && ex <= ng) continue;
                        cost.put(nk, ng);
                        prev.put(nk, ck);
                        heap.add(new Node(nx, ny, nz, ng, ng + Math.abs(nx - gx) + Math.abs(ny - gy) + Math.abs(nz - gz)));
                    }
        }
        if (found == null) return null;
        List<V> raw = new ArrayList<>();
        Long k = found;
        while (k != null) {
            raw.add(new V(kx(k) + 0.5, ky(k) + 0.5, kz(k) + 0.5));
            k = prev.get(k);
        }
        java.util.Collections.reverse(raw);
        List<V> sm = new ArrayList<>();
        sm.add(raw.get(0));
        int si = 0;
        while (si < raw.size() - 1) {
            int far = si + 1;
            for (int j = raw.size() - 1; j > si + 1; j--)
                if (los(lv, raw.get(si), raw.get(j))) {
                    far = j;
                    break;
                }
            si = far;
            sm.add(raw.get(si));
        }
        sm.set(sm.size() - 1, new V(goal.x, goal.y + 1.0, goal.z));
        return sm;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 2000000) & 0x1FFFFF) << 42 | ((long) (y + 2048) & 0x1FFFFF) << 21 | ((long) (z + 2000000) & 0x1FFFFF);
    }

    private static int kx(long k) {
        return (int) ((k >> 42) & 0x1FFFFF) - 2000000;
    }

    private static int ky(long k) {
        return (int) ((k >> 21) & 0x1FFFFF) - 2048;
    }

    private static int kz(long k) {
        return (int) (k & 0x1FFFFF) - 2000000;
    }

    // ------------------------------------------------------------------------------------------------ shoot

    static void shoot(McHost h, Engine eng, Ctx c, Entity shooter, List<String> a) {
        if (a.size() < 2) return;
        host = h;
        String type = a.get(0), name = a.get(1);
        double spread = 0, speed = 3, trailSpace = 0.1;
        String trail = null, head = null, mode = "slowturn";
        boolean homing = false, noRepeat = false;
        int delay = 0;
        for (int i = 2; i < a.size(); i++) {
            String s = a.get(i);
            if (s.startsWith("spread:")) spread = num(s.split(":")[1], 0, true);
            else if (s.startsWith("speed:")) {
                double v = num(s.split(":")[1], 3, false);
                speed = v == 0 ? 3 : v;
            } else if (s.startsWith("headparticle:")) head = s.substring(s.indexOf(':') + 1);
        }
        boolean foundTrail = false;
        for (int i = 2; i < a.size(); i++) {
            String s = a.get(i);
            if (s.startsWith("spread:") || s.startsWith("speed:") || s.startsWith("headparticle:")) continue;
            if (s.equals("homing")) {
                homing = true;
                if (i + 1 < a.size() && isNum(a.get(i + 1))) delay = (int) Double.parseDouble(a.get(++i));
                if (i + 1 < a.size()) {
                    String nx = a.get(i + 1);
                    if (nx.equals("slowturn") || nx.equals("fastturn") || nx.equals("smart_track")) {
                        mode = nx;
                        i++;
                    }
                }
                continue;
            }
            if (s.equals("no_repeat")) {
                noRepeat = true;
                continue;
            }
            if (!foundTrail && !isNum(s)) {
                trail = s;
                foundTrail = true;
            } else if (foundTrail && isNum(s)) trailSpace = Double.parseDouble(s);
        }
        ServerLevel lv = h.level(c.dim());
        if (lv == null) return;
        Vec3 vd = shooter.getViewVector(1f);
        V spawn = new V(shooter.getX() + vd.x * 0.1, shooter.getY() + 1.2 + vd.y * 0.1, shooter.getZ() + vd.z * 0.1);
        Entity proj = BedrockEntities.create(lv, type);
        if (proj == null) return;
        proj.moveTo(spawn.x, spawn.y, spawn.z, 0, 0);
        if (!name.isEmpty() && !name.equals("null") && !name.equals("none")) proj.setCustomName(net.minecraft.network.chat.Component.literal(name));
        lv.addFreshEntity(proj);
        h.track(proj, c.dim());
        BedrockEntities.start(proj, null);

        double baseDist = 20 + RND.nextDouble() * 10;
        V end, c1, c2;
        if (spread <= 0) {
            end = new V(spawn.x + vd.x * baseDist, spawn.y + vd.y * baseDist, spawn.z + vd.z * baseDist);
            c1 = new V(spawn.x + vd.x * baseDist * 0.33, spawn.y + vd.y * baseDist * 0.33, spawn.z + vd.z * baseDist * 0.33);
            c2 = new V(spawn.x + vd.x * baseDist * 0.67, spawn.y + vd.y * baseDist * 0.67, spawn.z + vd.z * baseDist * 0.67);
        } else {
            double ang = RND.nextDouble() * Math.PI * 2, rd = RND.nextDouble() * spread, vs = (RND.nextDouble() - 0.5) * spread * 0.4;
            end = new V(spawn.x + vd.x * baseDist + Math.cos(ang) * rd, spawn.y + vd.y * baseDist + vs, spawn.z + vd.z * baseDist + Math.sin(ang) * rd);
            double dx = end.x - spawn.x, dy = end.y - spawn.y, dz = end.z - spawn.z;
            double px = -dz, pz = dx, pl = Math.sqrt(px * px + pz * pz);
            double pnx = pl > 0 ? px / pl : 1, pnz = pl > 0 ? pz / pl : 0;
            boolean ext = RND.nextDouble() < 0.3;
            double mag = ext ? spread * 1.2 : spread * 0.7;
            double dir = RND.nextDouble() < 0.5 ? 1 : -1;
            double vc1 = (RND.nextDouble() - 0.3) * spread * 0.5, vc2 = (RND.nextDouble() - 0.3) * spread * 0.4;
            c1 = new V(spawn.x + dx * 0.33 + pnx * mag * dir, spawn.y + dy * 0.33 + vc1, spawn.z + dz * 0.33 + pnz * mag * dir);
            c2 = new V(spawn.x + dx * 0.67 + pnx * mag * dir * 0.5, spawn.y + dy * 0.67 + vc2, spawn.z + dz * 0.67 + pnz * mag * dir * 0.5);
        }
        P p = new P();
        p.proj = proj;
        p.dim = c.dim();
        p.start = spawn.copy();
        p.c1 = c1;
        p.c2 = c2;
        p.end = end;
        p.last = spawn.copy();
        p.speed = speed;
        p.trail = trail;
        p.head = head;
        p.trailSpacing = trailSpace;
        p.homingOn = homing;
        p.homingDelay = delay;
        p.homingMode = mode;
        p.noRepeat = noRepeat;
        p.shooterKey = new McEnt(shooter, c.dim()).key();
        p.projType = new McEnt(proj, c.dim()).typeId();
        ACTIVE.put(proj.getUUID().toString(), p);
        if (!looping) {
            looping = true;
            h.addTask(() -> tick(eng));
        }
    }

    /** ds:bezier_shoot_pincer [up_down] <type> <name> [spread:] [speed:] [distance:] [headparticle:] [trail space] [homing ..] [no_repeat]: two arcs bowing out and meeting again */
    static void pincer(McHost h, Engine eng, Ctx c, Entity shooter, List<String> a) {
        if (a.size() < 2) return;
        int off = a.get(0).equals("up_down") ? 1 : 0;
        if (a.size() < 2 + off) return;
        host = h;
        String type = a.get(off), name = a.get(1 + off);
        double spread = 6, speed = 20, dist = 20, trailSpace = 0.1;
        String trail = null, head = null, mode = "slowturn";
        boolean homing = false, noRepeat = false;
        int delay = 0;
        for (int i = 2 + off; i < a.size(); i++) {
            String s = a.get(i);
            if (s.startsWith("spread:")) spread = num(s.split(":")[1], 6, false);
            else if (s.startsWith("speed:")) {
                double v = num(s.split(":")[1], 20, false);
                speed = v <= 0 ? 20 : v;
            } else if (s.startsWith("distance:")) {
                double v = num(s.split(":")[1], 20, false);
                dist = v <= 0 ? 20 : v;
            } else if (s.startsWith("headparticle:")) head = s.split(":")[1];
        }
        boolean foundTrail = false;
        for (int i = 2 + off; i < a.size(); i++) {
            String s = a.get(i);
            if (s.startsWith("spread:") || s.startsWith("speed:") || s.startsWith("distance:") || s.startsWith("headparticle:")) continue;
            if (s.equals("homing")) {
                homing = true;
                if (i + 1 < a.size() && isNum(a.get(i + 1))) delay = (int) Double.parseDouble(a.get(++i));
                if (i + 1 < a.size()) {
                    String nx = a.get(i + 1);
                    if (nx.equals("slowturn") || nx.equals("fastturn") || nx.equals("smart_track")) {
                        mode = nx;
                        i++;
                    }
                }
                continue;
            }
            if (s.equals("no_repeat")) {
                noRepeat = true;
                continue;
            }
            if (!foundTrail && !isNum(s)) {
                trail = s;
                foundTrail = true;
            } else if (foundTrail && isNum(s)) trailSpace = Double.parseDouble(s);
        }
        ServerLevel lv = h.level(c.dim());
        if (lv == null) return;
        Vec3 vd = shooter.getViewVector(1f);
        V origin = new V(shooter.getX(), shooter.getY() + 1.2, shooter.getZ());
        V endPt = new V(origin.x + vd.x * dist, origin.y + vd.y * dist, origin.z + vd.z * dist);
        double flat = Math.sqrt(vd.x * vd.x + vd.z * vd.z);
        if (flat == 0) flat = 1;
        double rx = vd.z / flat, rz = -vd.x / flat;
        double mx = (origin.x + endPt.x) * 0.5, my = (origin.y + endPt.y) * 0.5, mz = (origin.z + endPt.z) * 0.5;
        for (int sign : new int[] {1, -1}) {
            V spawn = new V(origin.x + rx * sign + vd.x * 0.1, origin.y + vd.y * 0.1, origin.z + rz * sign + vd.z * 0.1);
            V arcEnd = new V(endPt.x + rx * sign, endPt.y, endPt.z + rz * sign);
            V cp = new V(mx + rx * sign * spread, my + spread * 0.5, mz + rz * sign * spread);
            Entity proj = BedrockEntities.create(lv, type);
            if (proj == null) return;
            proj.moveTo(spawn.x, spawn.y, spawn.z, 0, 0);
            if (!name.isEmpty() && !name.equals("null") && !name.equals("none")) proj.setCustomName(net.minecraft.network.chat.Component.literal(name));
            lv.addFreshEntity(proj);
            h.track(proj, c.dim());
            BedrockEntities.start(proj, null);
            P p = new P();
            p.proj = proj;
            p.dim = c.dim();
            p.start = spawn.copy();
            p.c1 = cp;
            p.c2 = cp.copy();
            p.end = arcEnd;
            p.last = spawn.copy();
            p.speed = speed;
            p.trail = trail;
            p.head = head;
            p.trailSpacing = trailSpace;
            p.homingOn = homing;
            p.homingDelay = delay;
            p.homingMode = mode;
            p.noRepeat = noRepeat;
            p.shooterKey = new McEnt(shooter, c.dim()).key();
            p.projType = new McEnt(proj, c.dim()).typeId();
            ACTIVE.put(proj.getUUID().toString(), p);
        }
        if (!looping) {
            looping = true;
            h.addTask(() -> tick(eng));
        }
    }

    private static boolean isNum(String s) {
        try {
            Double.parseDouble(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static double num(String s, double d, boolean nanToZero) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return nanToZero ? 0 : d;
        }
    }

    // ------------------------------------------------------------------------------------------------ tick

    private static void release(String id) {
        P d = ACTIVE.get(id);
        if (d != null && d.noRepeat && d.target != null) CLAIMED.remove(d.target.getUUID().toString());
        ACTIVE.remove(id);
    }

    private static boolean valid(Entity e) {
        return e != null && e.isAlive() && !e.isRemoved();
    }

    private static V loc(Entity e) {
        return new V(e.getX(), e.getY(), e.getZ());
    }

    private static Entity findTarget(P d, boolean noRepeat) {
        V l = loc(d.proj);
        Entity any = null, un = null;
        double anyD = Double.MAX_VALUE, unD = Double.MAX_VALUE;
        for (Ent en : host.entities(d.dim)) {
            if (!en.isAlive()) continue;
            Entity e = (Entity) en.handle();
            double dx = e.getX() - l.x, dy = e.getY() - l.y, dz = e.getZ() - l.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist > 50 || e == d.proj) continue;
            if (en.key().equals(d.shooterKey)) continue;
            String ty = en.typeId();
            if (ty.equals("item") || ty.equals("xp_orb") || ty.equals("falling_block") || ty.equals("arrow")) continue;
            if (ty.equals(d.projType)) continue;
            boolean skip = false;
            for (String tag : en.tags()) {
                String lt = tag.toLowerCase(Locale.ROOT);
                if (lt.equals("spectator") || lt.equals("creative")) {
                    skip = true;
                    break;
                }
                if (!ty.equals("player") && (lt.contains("projectile") || lt.contains("damage") || lt.contains("motionless") || lt.contains("frames"))) {
                    skip = true;
                    break;
                }
            }
            if (skip || dist < 0.5) continue;
            if (dist < anyD) {
                anyD = dist;
                any = e;
            }
            if (!CLAIMED.contains(e.getUUID().toString()) && dist < unD) {
                unD = dist;
                un = e;
            }
        }
        if (!noRepeat) return any;
        return un != null ? un : any;
    }

    private static V blend(V cur, V tgt, double s) {
        return new V(cur.x * (1 - s) + tgt.x * s, cur.y * (1 - s) + tgt.y * s, cur.z * (1 - s) + tgt.z * s);
    }

    private static double angle(V a, V b) {
        return Math.acos(Math.max(-1, Math.min(1, a.x * b.x + a.y * b.y + a.z * b.z))) * (180 / Math.PI);
    }

    private static V steerSlow(V cur, V tgt) {
        double deg = angle(cur, tgt);
        double s = deg < 15 ? 0.03 : deg < 40 ? 0.07 : deg < 90 ? 0.12 : 0.18;
        return blend(cur, tgt, s);
    }

    private static V steerFast(V cur, V tgt) {
        double deg = angle(cur, tgt);
        double s = deg < 10 ? 0.10 : deg < 30 ? 0.35 : deg < 70 ? 0.55 : 0.75;
        return blend(cur, tgt, s);
    }

    private static boolean tick(Engine eng) {
        if (ACTIVE.isEmpty()) {
            looping = false;
            return true;
        }
        gtick++;
        budgetUsed = 0;
        if (gtick % 40 == 0) CACHE.values().removeIf(c -> gtick - c.tick > PATH_TTL * 2);
        List<String> remove = new ArrayList<>();
        for (Map.Entry<String, P> en : ACTIVE.entrySet()) {
            P d = en.getValue();
            try {
                if (!step(eng, d)) remove.add(en.getKey());
            } catch (RuntimeException ex) {
                remove.add(en.getKey());
            }
        }
        for (String id : remove) release(id);
        if (ACTIVE.isEmpty()) {
            looping = false;
            return true;
        }
        return false;
    }

    /** @return false when the projectile is finished */
    private static boolean step(Engine eng, P d) {
        Entity proj = d.proj;
        if (!valid(proj)) return false;
        if (proj.getTags().contains("bz_kill")) return false;
        ServerLevel lv = host.level(d.dim);
        if (lv == null) return false;
        d.tickCount++;
        if (d.homingOn && d.tickCount >= d.homingDelay && !d.homingActive) {
            Entity f = findTarget(d, d.noRepeat);
            if (f != null) {
                d.homingActive = true;
                d.target = f;
                if (d.noRepeat) CLAIMED.add(f.getUUID().toString());
                lockOn(d, f);
                d.waypoints = null;
                d.pathTarget = null;
                d.pathOrigin = null;
                d.smInited = false;
                if (budgetUsed < ASTAR_BUDGET) {
                    V lt = loc(f);
                    List<V> path = astar(lv, loc(proj), lt, ASTAR_BUDGET - budgetUsed);
                    budgetUsed = Math.min(ASTAR_BUDGET, budgetUsed + 200);
                    if (path != null && !path.isEmpty()) {
                        d.waypoints = path;
                        d.wpIndex = 0;
                        d.pathTarget = f.getUUID().toString();
                        d.pathTick = gtick;
                        d.pathOrigin = lt.copy();
                        Cache c = new Cache();
                        c.wp = path;
                        c.tick = gtick;
                        c.origin = lt.copy();
                        CACHE.put(d.pathTarget, c);
                    }
                }
            }
        }
        V newPos, vel;
        boolean skipResolve = false;
        if (d.homingActive) {
            boolean need = !valid(d.target);
            if (need || d.tickCount % 5 == 0) {
                if (need) {
                    if (d.noRepeat && d.target != null) CLAIMED.remove(d.target.getUUID().toString());
                    d.waypoints = null;
                    d.pathTarget = null;
                    Entity nt = findTarget(d, d.noRepeat);
                    if (nt == null && d.noRepeat) nt = findTarget(d, false);
                    if (nt != null) {
                        d.target = nt;
                        if (d.noRepeat && !CLAIMED.contains(nt.getUUID().toString())) CLAIMED.add(nt.getUUID().toString());
                        lockOn(d, nt);
                        d.smInited = false;
                    } else d.target = null;
                } else if (!d.noRepeat) {
                    Entity nt = findTarget(d, false);
                    if (nt != null && !nt.getUUID().equals(d.target.getUUID())) {
                        d.waypoints = null;
                        d.pathTarget = null;
                        d.target = nt;
                    }
                }
            }
            V cl = loc(proj);
            if (valid(d.target)) {
                V tl = loc(d.target);
                double hx = tl.x - cl.x, hy = tl.y + 1.0 - cl.y, hz = tl.z - cl.z;
                if (hx * hx + hy * hy + hz * hz < 1.44) return false;
                if (d.homingMode.equals("smart_track")) {
                    V[] r = smart(lv, d, tl);
                    newPos = r[0];
                    vel = r[1];
                    d.savedVel = vel;
                    V rs = resolve(lv, d.last, newPos);
                    if (rs == null) {
                        d.waypoints = null;
                        d.pathTarget = null;
                        newPos = cl.copy();
                    } else newPos = rs;
                    skipResolve = true;
                } else {
                    double tx = tl.x - cl.x, ty = tl.y + 1.0 - cl.y, tz = tl.z - cl.z, td = Math.sqrt(tx * tx + ty * ty + tz * tz);
                    if (td > 0.1) {
                        V tdir = new V(tx / td, ty / td, tz / td);
                        if (d.savedVel == null) d.savedVel = tdir.copy();
                        d.savedVel = (d.homingMode.equals("slowturn") ? steerSlow(d.savedVel, tdir) : steerFast(d.savedVel, tdir)).norm();
                    }
                    double mv = 0.04 * d.speed * 15;
                    newPos = new V(cl.x + d.savedVel.x * mv, cl.y + d.savedVel.y * mv, cl.z + d.savedVel.z * mv);
                    vel = d.savedVel;
                }
            } else {
                if (d.savedVel == null) d.savedVel = new V(d.end.x - d.c2.x, d.end.y - d.c2.y, d.end.z - d.c2.z).norm();
                double mv = 0.04 * d.speed * 15;
                newPos = new V(cl.x + d.savedVel.x * mv, cl.y + d.savedVel.y * mv, cl.z + d.savedVel.z * mv);
                vel = d.savedVel;
            }
            if (!skipResolve) {
                V rs = resolve(lv, d.last, newPos);
                if (rs == null) return false;
                newPos = rs;
            }
        } else {
            d.t += 0.03 * d.speed;
            if (d.t < 1.0) {
                double t = d.t, u = 1 - t, u2 = u * u, t2 = t * t;
                newPos = new V(cubic(d.start.x, d.c1.x, d.c2.x, d.end.x, t), cubic(d.start.y, d.c1.y, d.c2.y, d.end.y, t), cubic(d.start.z, d.c1.z, d.c2.z, d.end.z, t));
                vel = new V(deriv(d.start.x, d.c1.x, d.c2.x, d.end.x, u, t, u2, t2), deriv(d.start.y, d.c1.y, d.c2.y, d.end.y, u, t, u2, t2), deriv(d.start.z, d.c1.z, d.c2.z, d.end.z, u, t, u2, t2));
                double vl = vel.len();
                if (vl > 0.001) d.savedVel = new V(vel.x / vl, vel.y / vl, vel.z / vl);
            } else {
                if (d.savedVel == null) d.savedVel = new V(d.end.x - d.c2.x, d.end.y - d.c2.y, d.end.z - d.c2.z).norm();
                double mv = 0.03 * d.speed * 15;
                V cl = loc(proj);
                newPos = new V(cl.x + d.savedVel.x * mv, cl.y + d.savedVel.y * mv, cl.z + d.savedVel.z * mv);
                vel = d.savedVel;
            }
        }
        if (!valid(proj)) return false;
        Ctx world = new Ctx(null, 0, 0, 0, 0, 0, false, d.dim);
        if (d.trail != null) {
            double tx = newPos.x - d.last.x, ty = newPos.y - d.last.y, tz = newPos.z - d.last.z, td = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (td > 0.0001) {
                d.leftover += td;
                while (d.leftover >= d.trailSpacing) {
                    double along = td - (d.leftover - d.trailSpacing);
                    double ti = Math.min(along / td, 0.9999);
                    eng.runLine("particle " + d.trail + " " + f2(d.last.x + tx * ti) + " " + f2(d.last.y + ty * ti) + " " + f2(d.last.z + tz * ti), world);
                    d.leftover -= d.trailSpacing;
                }
                if (d.leftover < 0) d.leftover = 0;
            }
        }
        if (d.head != null) eng.runLine("particle " + d.head + " " + f2(newPos.x) + " " + f2(newPos.y) + " " + f2(newPos.z), world);
        d.last = newPos.copy();
        double vl = vel.len();
        if (vl > 0.001) {
            V nv = new V(vel.x / vl, vel.y / vl, vel.z / vl);
            float yaw = (float) (Math.atan2(-nv.x, nv.z) * (180 / Math.PI));
            float pitch = (float) (Math.asin(Math.max(-1, Math.min(1, -nv.y))) * (180 / Math.PI));
            proj.moveTo(newPos.x, newPos.y, newPos.z, yaw, pitch);
        } else proj.moveTo(newPos.x, newPos.y, newPos.z, proj.getYRot(), proj.getXRot());
        return true;
    }

    private static String f2(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static double cubic(double p0, double p1, double p2, double p3, double t) {
        double u = 1 - t;
        return u * u * u * p0 + 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t * p3;
    }

    private static double deriv(double p0, double p1, double p2, double p3, double u, double t, double u2, double t2) {
        return -3 * u2 * p0 + 3 * u2 * p1 - 6 * u * t * p1 + 6 * u * t * p2 - 3 * t2 * p2 + 3 * t2 * p3;
    }

    /** smooth lock-on: the current direction is blended 40% toward the target */
    private static void lockOn(P d, Entity f) {
        V l = loc(d.proj), t = loc(f);
        V dir = new V(t.x - l.x, t.y + 1.0 - l.y, t.z - l.z).norm();
        V cur = d.savedVel != null ? d.savedVel : dir;
        d.savedVel = new V(cur.x * 0.6 + dir.x * 0.4, cur.y * 0.6 + dir.y * 0.4, cur.z * 0.6 + dir.z * 0.4).norm();
    }

    // ------------------------------------------------------------------------------------------------ smart_track

    private static V[] smart(ServerLevel lv, P d, V tp) {
        V cl = loc(d.proj);
        V cv = d.savedVel != null ? d.savedVel : new V(0, 0, 1);
        double stepDist = 0.04 * d.speed * 15;
        if (!d.smInited) {
            d.smInited = true;
            d.crvSign = RND.nextDouble() < 0.5 ? 1 : -1;
            double pl = Math.sqrt(cv.z * cv.z + cv.x * cv.x);
            d.perpX = pl > 0.001 ? cv.z / pl : 1;
            d.perpZ = pl > 0.001 ? -cv.x / pl : 0;
        }
        String tid = d.target != null ? d.target.getUUID().toString() : null;
        boolean need = d.waypoints == null || !java.util.Objects.equals(d.pathTarget, tid);
        if (!need && d.pathOrigin != null) {
            double mx = tp.x - d.pathOrigin.x, mz = tp.z - d.pathOrigin.z;
            if (mx * mx + mz * mz > PATH_RETARGET * PATH_RETARGET) need = true;
        }
        if (!need && gtick - d.pathTick >= PATH_MAX_AGE) need = true;
        if (need) {
            Cache cached = tid != null ? CACHE.get(tid) : null;
            boolean reused = false;
            if (cached != null && cached.wp != null && !cached.wp.isEmpty()) {
                long age = gtick - cached.tick;
                double ox = cached.origin != null ? cached.origin.x - cl.x : 999, oz = cached.origin != null ? cached.origin.z - cl.z : 999;
                if (age == 0 || (age < 10 && ox * ox + oz * oz < 25)) {
                    d.waypoints = cached.wp;
                    d.pathTarget = tid;
                    d.pathTick = cached.tick;
                    d.pathOrigin = cached.origin;
                    int best = 0;
                    double bd = Double.MAX_VALUE;
                    for (int i = 0; i < d.waypoints.size(); i++) {
                        V w = d.waypoints.get(i);
                        double dist = Math.sqrt(Math.pow(w.x - cl.x, 2) + Math.pow(w.y - cl.y, 2) + Math.pow(w.z - cl.z, 2));
                        if (dist < bd) {
                            bd = dist;
                            best = i;
                        }
                    }
                    d.wpIndex = best;
                    reused = true;
                }
            }
            if (!reused && budgetUsed < ASTAR_BUDGET) {
                int before = budgetUsed;
                List<V> path = astar(lv, cl, tp, ASTAR_BUDGET - budgetUsed);
                budgetUsed = Math.min(ASTAR_BUDGET, before + 200);
                if (path != null && !path.isEmpty()) {
                    d.waypoints = path;
                    d.wpIndex = 0;
                    d.pathTarget = tid;
                    d.pathTick = gtick;
                    d.pathOrigin = tp.copy();
                    if (tid != null) {
                        Cache c = new Cache();
                        c.wp = path;
                        c.tick = gtick;
                        c.origin = tp.copy();
                        CACHE.put(tid, c);
                    }
                }
            }
        }
        double ax = 0, ay = 0, az = 0;
        boolean usingWp = false;
        if (d.waypoints != null && d.wpIndex < d.waypoints.size()) {
            while (d.wpIndex < d.waypoints.size() - 1) {
                V w = d.waypoints.get(d.wpIndex);
                double dx = w.x - cl.x, dy = w.y - cl.y, dz = w.z - cl.z;
                if (dx * dx + dy * dy + dz * dz < 6.25) d.wpIndex++;
                else break;
            }
            V w = d.waypoints.get(d.wpIndex);
            double dx = w.x - cl.x, dy = w.y - cl.y, dz = w.z - cl.z, wl = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (wl > 0.01) {
                ax = dx / wl;
                ay = dy / wl;
                az = dz / wl;
                usingWp = true;
            }
        }
        boolean losClear = true;
        if (!usingWp) {
            double tx = tp.x - cl.x, ty = tp.y + 1.0 - cl.y, tz = tp.z - cl.z, td = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (td < 0.3) return new V[] {cl, cv};
            double tdx = tx / td, tdy = ty / td, tdz = tz / td;
            double range = Math.min(td, 6);
            losClear = probe(lv, cl, tdx, tdy, tdz, range) >= range - 0.1;
            if (losClear) {
                ax = tdx;
                ay = tdy;
                az = tdz;
            } else {
                double rx = cv.z, rz = -cv.x, rl = Math.sqrt(rx * rx + rz * rz);
                double rnx = rl > 0.001 ? rx / rl : 1, rnz = rl > 0.001 ? rz / rl : 0;
                double[][] cands = {
                    {cv.x, cv.y + 0.3, cv.z}, {cv.x, cv.y - 0.3, cv.z},
                    {cv.x + rnx * 0.6, cv.y, cv.z + rnz * 0.6}, {cv.x - rnx * 0.6, cv.y, cv.z - rnz * 0.6},
                    {cv.x + rnx * 0.6, cv.y + 0.3, cv.z + rnz * 0.6}, {cv.x - rnx * 0.6, cv.y + 0.3, cv.z - rnz * 0.6},
                    {tdx, tdy, tdz}};
                double best = -Double.MAX_VALUE;
                ax = cv.x;
                ay = cv.y;
                az = cv.z;
                for (double[] cd : cands) {
                    double cl2 = Math.sqrt(cd[0] * cd[0] + cd[1] * cd[1] + cd[2] * cd[2]);
                    if (cl2 < 0.001) continue;
                    double nx = cd[0] / cl2, ny = cd[1] / cl2, nz = cd[2] / cl2;
                    double clear = probe(lv, cl, nx, ny, nz, 4), align = nx * tdx + ny * tdy + nz * tdz;
                    double sc = clear * 2 + align;
                    if (sc > best) {
                        best = sc;
                        ax = nx;
                        ay = ny;
                        az = nz;
                    }
                }
            }
        }
        double fx = tp.x - cl.x, fy = tp.y - cl.y, fz = tp.z - cl.z, dist2 = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (!usingWp && losClear) {
            d.driftPhase += d.driftSpeed;
            double fade = Math.max(0, Math.min(1, (dist2 - 3) / 7));
            double mag = Math.sin(d.driftPhase) * d.driftAmp * fade;
            if (Math.abs(mag) > 0.001) {
                double dpx = -az, dpz = ax, dpl = Math.sqrt(dpx * dpx + dpz * dpz);
                if (dpl > 0.001) {
                    V b = new V(ax + dpx / dpl * mag, ay, az + dpz / dpl * mag).norm();
                    ax = b.x;
                    ay = b.y;
                    az = b.z;
                }
            }
        }
        double dotV = Math.max(-1, Math.min(1, cv.x * ax + cv.y * ay + cv.z * az));
        double ang = Math.acos(dotV) * (180 / Math.PI);
        double distF = Math.max(0, Math.min(1, (dist2 - 2) / 8)), closeB = 1 - distF * 0.6;
        double str;
        if (ang < 10) str = 0.04 * closeB + 0.55 * (1 - distF);
        else if (ang < 30) str = 0.10 * closeB + 0.60 * (1 - distF);
        else if (ang < 60) str = 0.18 * closeB + 0.65 * (1 - distF);
        else if (ang < 110) str = 0.26 * closeB + 0.70 * (1 - distF);
        else str = 0.35 * closeB + 0.75 * (1 - distF);
        str = Math.min(str, 0.92);
        if (usingWp) str = Math.min(str * 1.25, 0.95);
        if (ang > 120) str = 0.99;
        V nv = new V(cv.x * (1 - str) + ax * str, cv.y * (1 - str) + ay * str, cv.z * (1 - str) + az * str).norm();
        d.savedVel = nv;
        return new V[] {new V(cl.x + nv.x * stepDist, cl.y + nv.y * stepDist, cl.z + nv.z * stepDist), nv};
    }
}
