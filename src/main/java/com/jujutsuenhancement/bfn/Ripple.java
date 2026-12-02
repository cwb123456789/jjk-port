package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * fill_blocks.js "Ripple Effect": ds:ripple_start / ds:ripple_start_blanket [height: width: speed: range: amount: impulse: angle:] / ds:ripple_stop.
 * A wave of raised ground runs out from the caster ring by ring (height * sin(pi*age/width) * exp(-0.12*age), upward only), pushes and hurts the
 * entities standing on it (5 damage, not the caster) and the ground is put back afterwards. The blanket version only covers a cone in front.
 */
final class Ripple {
    private Ripple() {}

    private static final double DECAY = 0.12, MIN_AMP = 0.05;
    private static final int SCAN_UP = 8, SCAN_DOWN = 80, RESTORE_BATCH = 64, MAX_RISE = 5;
    private static final float DAMAGE = 5;

    /** the ground as it was, shared by all sessions */
    private static final Map<Long, BlockState> GROUND = new HashMap<>();
    private static final Set<Session> SESSIONS = new HashSet<>();

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    private static long col(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static boolean liquidOrAir(BlockState b) {
        return b.isAir() || !b.getFluidState().isEmpty();
    }

    private static void record(ServerLevel lv, int x, int y, int z) {
        GROUND.putIfAbsent(BlockPos.asLong(x, y, z), lv.getBlockState(new BlockPos(x, y, z)));
    }

    private static Integer findSurface(ServerLevel lv, int x, int z, int scanTop) {
        int top = (int) clamp(scanTop, lv.getMinBuildHeight(), lv.getMaxBuildHeight() - 1);
        int bottom = (int) clamp(top - SCAN_DOWN, lv.getMinBuildHeight(), lv.getMaxBuildHeight() - 1);
        for (int y = top; y >= bottom; y--) {
            if (!liquidOrAir(lv.getBlockState(new BlockPos(x, y, z)))) return y;
        }
        return null;
    }

    private static void set(ServerLevel lv, int x, int y, int z, BlockState s) {
        BlockPos p = new BlockPos(x, y, z);
        if (lv.getBlockState(p) != s) lv.setBlock(p, s, 2);
    }

    private static BlockState fillFor(BlockState top) {
        var b = top.getBlock();
        if (b == Blocks.GRASS_BLOCK || b == Blocks.MYCELIUM || b == Blocks.PODZOL || b == Blocks.FARMLAND || b == Blocks.ROOTED_DIRT || b == Blocks.SNOW)
            return Blocks.DIRT.defaultBlockState();
        if (b == Blocks.CRIMSON_NYLIUM || b == Blocks.WARPED_NYLIUM || b == Blocks.NETHER_WART_BLOCK || b == Blocks.SHROOMLIGHT)
            return Blocks.NETHERRACK.defaultBlockState();
        return top;
    }

    static void stopAll() {
        for (Session s : new ArrayList<>(SESSIONS)) s.stop();
    }

    static void start(McHost host, Entity src, List<String> a, boolean blanket) {
        if (!(src.level() instanceof ServerLevel lv)) return;
        double height = 3, width = 3, speed = 2, range = 20, amount = 1, impulse = 1.8, angle = 50;
        for (String t : a) {
            int sep = t.indexOf(':');
            if (sep < 1) continue;
            try {
                double v = Double.parseDouble(t.substring(sep + 1));
                switch (t.substring(0, sep)) {
                    case "height" -> height = v;
                    case "width" -> width = v;
                    case "speed" -> speed = v;
                    case "range" -> range = v;
                    case "amount" -> amount = v;
                    case "impulse" -> impulse = v;
                    case "angle" -> angle = v;
                    default -> { }
                }
            } catch (NumberFormatException ignored) {
            }
        }
        Session s = new Session(host, lv, src, blanket, clamp(height, 1, MAX_RISE), clamp(width, 1, 10), (int) clamp(Math.round(speed), 1, 20),
                (int) clamp(Math.round(range), 2, 60), (int) clamp(Math.round(amount), 1, 20), clamp(impulse, 0, 10), clamp(angle, 10, 90));
        if (s.ok) {
            SESSIONS.add(s);
            host.addTask(s::tick);
        }
    }

    private static final class Session {
        final McHost host;
        final ServerLevel lv;
        final Entity src;
        final double height, width, impulse;
        final int speed, range, amount, cx, cz, baseSY;
        boolean ok, finished, restoring, stopped;
        final Map<Long, Integer> colDisp = new HashMap<>();
        final Set<Long> dirty = new HashSet<>();
        final Map<Long, Integer> surf = new HashMap<>();
        final Map<Long, BlockState[]> fills = new HashMap<>();
        final Map<Long, Integer> clear = new HashMap<>();
        final List<int[]>[] rings;
        final float[] lut;
        final List<Integer> births = new ArrayList<>();
        final int halfLife;
        int launched = 1, step = 0, counter = 0;
        List<int[]> restoreQ;
        int restoreIdx;

        @SuppressWarnings("unchecked")
        Session(McHost host, ServerLevel lv, Entity src, boolean blanket, double height, double width, int speed, int range, int amount, double impulse, double angle) {
            this.host = host;
            this.lv = lv;
            this.src = src;
            this.height = height;
            this.width = width;
            this.speed = speed;
            this.range = range;
            this.amount = amount;
            this.impulse = impulse;
            cx = (int) Math.floor(src.getX());
            cz = (int) Math.floor(src.getZ());
            Integer base = findSurface(lv, cx, cz, Math.min((int) Math.floor(src.getY()) + SCAN_UP, lv.getMaxBuildHeight() - 1));
            if (base == null) {
                baseSY = 0;
                rings = null;
                lut = null;
                halfLife = 1;
                return;
            }
            baseSY = base;
            ok = true;
            double fx = 0, fz = 0, cosLimit = -2;
            boolean cone = false;
            if (blanket) {
                Vec3 v = src.getLookAngle();
                double len = Math.sqrt(v.x * v.x + v.z * v.z);
                if (len >= 0.001) {
                    fx = v.x / len;
                    fz = v.z / len;
                    cosLimit = Math.cos(Math.toRadians(angle));
                    cone = true;
                }
            }
            rings = new List[range + 1];
            for (int r = 0; r <= range; r++) rings[r] = new ArrayList<>();
            for (int dx = -range; dx <= range; dx++) {
                for (int dz = -range; dz <= range; dz++) {
                    if (cone && !(dx == 0 && dz == 0)) {
                        double l = Math.sqrt(dx * dx + dz * dz);
                        if ((dx / l) * fx + (dz / l) * fz < cosLimit) continue;
                    }
                    int r = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
                    if (r > range) continue;
                    rings[r].add(new int[] {cx + dx, cz + dz});
                }
            }
            int maxAge = (int) Math.ceil(Math.log(height / MIN_AMP) / DECAY) + 4;
            lut = new float[maxAge + 1];
            for (int age = 0; age <= maxAge; age++) lut[age] = (float) Math.max(0, height * Math.sin(Math.PI * age / width) * Math.exp(-DECAY * age));
            halfLife = (int) Math.ceil(Math.log(height / MIN_AMP) / (2 * DECAY));
            births.add(0);
            record(lv, cx, baseSY, cz);
            surf.put(col(cx, cz), baseSY);
        }

        int surface(int x, int z, long k) {
            Integer c = surf.get(k);
            if (c != null) return c;
            Integer sy = findSurface(lv, x, z, baseSY + SCAN_UP);
            if (sy == null) {
                surf.put(k, Integer.MIN_VALUE);
                return Integer.MIN_VALUE;
            }
            surf.put(k, sy);
            record(lv, x, sy, z);
            return sy;
        }

        int clearance(long k, int sy, int x, int z) {
            Integer c = clear.get(k);
            if (c != null) return c;
            int n = 0, maxY = Math.min(sy + MAX_RISE, lv.getMaxBuildHeight() - 1);
            for (int y = sy + 1; y <= maxY; y++) {
                if (!lv.getBlockState(new BlockPos(x, y, z)).isAir()) break;
                n++;
            }
            n = Math.min(n, MAX_RISE);
            clear.put(k, n);
            return n;
        }

        BlockState[] fill(long k, int sy, int x, int z) {
            BlockState[] f = fills.get(k);
            if (f != null) return f;
            BlockState base = GROUND.get(BlockPos.asLong(x, sy, z));
            f = new BlockState[] {base, base == null ? null : fillFor(base)};
            fills.put(k, f);
            return f;
        }

        Map<Long, List<Entity>> entities() {
            Map<Long, List<Entity>> m = new HashMap<>();
            double ex = cx + 0.5, ey = baseSY + height * 0.5, ez = cz + 0.5, r = range + 4;
            for (Entity e : lv.getEntities((Entity) null, new AABB(ex - r, ey - r, ez - r, ex + r, ey + r, ez + r), x -> true)) {
                if (e.position().distanceTo(new Vec3(ex, ey, ez)) > r) continue;
                m.computeIfAbsent(col((int) Math.floor(e.getX()), (int) Math.floor(e.getZ())), q -> new ArrayList<>()).add(e);
            }
            return m;
        }

        void entityEffects(Map<Long, List<Entity>> by, int x, int z, long k, int newTop, int prev, int now) {
            if (Math.abs(x - cx) <= 1 && Math.abs(z - cz) <= 1) return;
            if (by == null || now <= prev) return;
            List<Entity> es = by.get(k);
            if (es == null) return;
            double nudge = impulse * 0.15;
            for (Entity e : es) {
                if (e.getY() < newTop + 1) e.teleportTo(e.getX(), newTop + 1.05, e.getZ());
                if (impulse > 0 && e.getY() >= newTop + 0.5 && e.getY() <= newTop + 2.5) {
                    e.setDeltaMovement(e.getDeltaMovement().add(0, nudge, 0));
                    e.hurtMarked = true;
                }
                if (e == src) continue;
                if (e instanceof LivingEntity || e instanceof BfnEntity) {
                    BfnEntity.commandDamage = true;
                    try {
                        e.hurt(lv.damageSources().generic(), DAMAGE);
                    } finally {
                        BfnEntity.commandDamage = false;
                    }
                }
            }
        }

        void applyDisp(int x, int z, long k, int sy, int disp, Map<Long, List<Entity>> by) {
            disp = Math.min(disp, clearance(k, sy, x, z));
            int prev = colDisp.getOrDefault(k, 0);
            if (prev == disp) return;
            if (!GROUND.containsKey(BlockPos.asLong(x, sy, z))) return;
            if (prev > disp) {
                for (int dy = prev; dy > disp; dy--) {
                    BlockState o = GROUND.get(BlockPos.asLong(x, sy + dy, z));
                    set(lv, x, sy + dy, z, o == null ? Blocks.AIR.defaultBlockState() : o);
                }
            }
            if (disp > 0) {
                BlockState[] f = fill(k, sy, x, z);
                for (int dy = 1; dy <= disp; dy++) {
                    if (dy > prev) record(lv, x, sy + dy, z);
                    if (f[0] == null) continue;
                    if (dy > prev) set(lv, x, sy + dy, z, dy == disp ? f[0] : f[1]);
                    else if (dy == disp) set(lv, x, sy + dy, z, f[0]);
                }
            } else {
                for (int dy = prev; dy >= 1; dy--) {
                    BlockState o = GROUND.get(BlockPos.asLong(x, sy + dy, z));
                    set(lv, x, sy + dy, z, o == null ? Blocks.AIR.defaultBlockState() : o);
                }
            }
            entityEffects(by, x, z, k, sy + disp, prev, disp);
            colDisp.put(k, disp);
            if (disp > 0) dirty.add(k);
            else dirty.remove(k);
        }

        void stop() {
            if (stopped) return;
            stopped = true;
            beginRestore();
        }

        void beginRestore() {
            restoring = true;
            restoreQ = new ArrayList<>();
            for (var en : colDisp.entrySet()) {
                int d = en.getValue();
                if (d == 0) continue;
                Integer sy = surf.get(en.getKey());
                if (sy == null || sy == Integer.MIN_VALUE) continue;
                int x = (int) (en.getKey() >> 32), z = (int) (long) (en.getKey() & 0xffffffffL);
                for (int dy = d; dy >= 1; dy--) restoreQ.add(new int[] {x, sy + dy, z});
            }
            if (restoreQ.isEmpty()) finish();
        }

        void finish() {
            finished = true;
            SESSIONS.remove(this);
            if (SESSIONS.isEmpty()) GROUND.clear();
        }

        /** one engine tick; true = the session is over */
        boolean tick() {
            if (finished) return true;
            if (restoring) {
                int end = Math.min(restoreIdx + RESTORE_BATCH, restoreQ.size());
                for (int i = restoreIdx; i < end; i++) {
                    int[] q = restoreQ.get(i);
                    BlockState o = GROUND.get(BlockPos.asLong(q[0], q[1], q[2]));
                    if (o != null) set(lv, q[0], q[1], q[2], o);
                }
                restoreIdx = end;
                if (restoreIdx >= restoreQ.size()) finish();
                return finished;
            }
            if (++counter % speed != 0) return false;
            if (launched < amount && step >= launched * halfLife) {
                births.add(step);
                launched++;
            }
            int lutMax = lut.length - 1;
            Map<Long, Float> desired = new HashMap<>();
            for (int birth : births) {
                int waveAge = step - birth;
                if (waveAge < 0) continue;
                int edgeR = Math.min(waveAge, range), trailR = Math.max(0, waveAge - lutMax);
                for (int r = trailR; r <= edgeR; r++) {
                    int ringAge = waveAge - r;
                    if (ringAge < 0 || ringAge > lutMax) continue;
                    float raw = lut[ringAge];
                    for (int[] p : rings[r]) {
                        if (Math.abs(p[0] - cx) <= 1 && Math.abs(p[1] - cz) <= 1) continue;
                        long k = col(p[0], p[1]);
                        Float cur = desired.get(k);
                        if (cur == null || raw > cur) desired.put(k, raw);
                    }
                }
            }
            Map<Long, List<Entity>> by = !dirty.isEmpty() || !desired.isEmpty() ? entities() : null;
            for (var en : desired.entrySet()) {
                long k = en.getKey();
                int x = (int) (k >> 32), z = (int) (long) (k & 0xffffffffL);
                int sy = surface(x, z, k);
                if (sy != Integer.MIN_VALUE) applyDisp(x, z, k, sy, Math.round(en.getValue()), by);
            }
            for (long k : new ArrayList<>(dirty)) {
                if (desired.containsKey(k)) continue;
                int x = (int) (k >> 32), z = (int) (long) (k & 0xffffffffL);
                int sy = surface(x, z, k);
                if (sy != Integer.MIN_VALUE) applyDisp(x, z, k, sy, 0, null);
            }
            step++;
            if (launched >= amount) {
                boolean allDead = true;
                for (int b : births) if (height * Math.exp(-DECAY * (step - b)) >= MIN_AMP) allDead = false;
                if (allDead && dirty.isEmpty()) beginRestore();
            }
            return false;
        }
    }
}
