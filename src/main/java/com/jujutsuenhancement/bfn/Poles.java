package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The light technique's poles (index.js ds:light_pole_gates / ds:light_pole_inward and the pole tracking loop): spears of light shot at the ground
 * that leave a light block and a cylinder of barrier blocks while they stand.
 */
final class Poles {
    private static final double PARTICLE_INTERVAL = 0.75;
    private static final int RADIUS = 2;
    private static final String POLE = "ds:light_pole";

    private record Tracked(int dim, BlockPos light, List<BlockPos> barriers, long created) {}

    private static final Map<UUID, Tracked> TRACKED = new HashMap<>();

    private Poles() {}

    // ---------------------------------------------------------------------------------------------------------------- scriptevents

    /** ds:light_pole_gates: 25 poles fall from 20 blocks up behind the caster onto random spots 17.5..60 blocks ahead */
    static void gates(McHost host, Entity src) {
        if (!(src.level() instanceof ServerLevel lv)) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Vec3 f = src.getLookAngle();
        final int max = 25;
        List<Vec3> landing = new ArrayList<>();
        int guard = 0;
        while (landing.size() < max && guard++ < 5000) {
            double dist = 17.5 + r.nextDouble() * (60 - 17.5);
            Vec3 pos = new Vec3(src.getX() + f.x * dist + (r.nextDouble() - 0.5) * 24, src.getY() + (r.nextDouble() - 0.3) * 2, src.getZ() + f.z * dist + (r.nextDouble() - 0.5) * 24);
            boolean close = false;
            for (Vec3 p : landing) {
                double dx = p.x - pos.x, dz = p.z - pos.z;
                if (dx * dx + dz * dz < 9) {
                    close = true;
                    break;
                }
            }
            if (!close) landing.add(pos);
        }
        int[] spawned = {0};
        int[] wait = {0};
        host.addTask(() -> {
            if (src.isRemoved() || spawned[0] >= max) return true;
            if (--wait[0] > 0) return false;
            wait[0] = 2;
            int n = r.nextInt(3) + 1;
            for (int i = 0; i < n && spawned[0] < max; i++) {
                if (landing.isEmpty()) break;
                Vec3 land = landing.remove(r.nextInt(landing.size()));
                Vec3 spawn = new Vec3(src.getX() - f.x * 15 + (r.nextDouble() - 0.5) * 12, src.getY() + 20 + r.nextDouble() * 2, src.getZ() - f.z * 15 + (r.nextDouble() - 0.5) * 12);
                Vec3 d = land.subtract(spawn);
                double dist = d.length();
                double speed = 6 + r.nextDouble() * 4;
                shootPole(host, src, lv, spawn, d.scale(speed / dist));
                spawned[0]++;
            }
            return false;
        });
    }

    /** ds:light_pole_inward: 5 poles from a 10 block shell around the caster fly at the caster */
    static void inward(McHost host, Entity src) {
        if (!(src.level() instanceof ServerLevel lv)) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < 5; i++) {
            Vec3 spawn = null;
            for (int a = 0; a < 12 && spawn == null; a++) {
                double theta = r.nextDouble() * Math.PI * 2;
                double phi = Math.acos(2 * r.nextDouble() - 1);
                double x = src.getX() + 10 * Math.sin(phi) * Math.cos(theta);
                double y = src.getY() + 10 * Math.sin(phi) * Math.sin(theta);
                double z = src.getZ() + 10 * Math.cos(phi);
                if (lv.getBlockState(BlockPos.containing(x, y, z)).isAir()) spawn = new Vec3(x, y, z);
            }
            if (spawn == null) continue;
            Vec3 target = new Vec3(src.getX(), src.getY() + 1, src.getZ());
            Vec3 d = target.subtract(spawn);
            double dist = d.length();
            boolean blocked = false;
            int steps = (int) Math.ceil(dist);
            for (int s = 0; s <= steps && !blocked; s++) {
                double t = steps == 0 ? 0 : (double) s / steps;
                if (!lv.getBlockState(BlockPos.containing(spawn.x + d.x * t, spawn.y + d.y * t, spawn.z + d.z * t)).isAir()) blocked = true;
            }
            if (blocked) continue;
            double speed = 8 + r.nextDouble() * 4;
            shootPole(host, src, lv, spawn, d.scale(speed / dist));
        }
    }

    private static void shootPole(McHost host, Entity src, ServerLevel lv, Vec3 spawn, Vec3 vel) {
        BfnRuntime.runAt(lv, spawn.x, spawn.y, spawn.z, "particle ds:light_charge_small_shoot ~ ~ ~");
        BfnRuntime.runAt(lv, spawn.x, spawn.y, spawn.z, "playsound mob.blitz2 @a ~~~ 99999 2.5 99999");
        Entity pole = Shots.fire(host, src, POLE, spawn, vel);
        if (!(pole instanceof BfnEntity b)) return;
        Vec3[] last = {spawn};
        double[] carry = {0};
        host.addTask(() -> {
            if (b.isRemoved()) return true;
            if (!b.flying()) {
                BfnRuntime.runAt(lv, b.getX(), b.getY(), b.getZ(), "function light/spear_impact");
                return true;
            }
            Vec3 cur = b.position();
            Vec3 d = cur.subtract(last[0]);
            double dist = d.length();
            if (dist + carry[0] >= PARTICLE_INTERVAL) {
                int count = (int) Math.floor((dist + carry[0]) / PARTICLE_INTERVAL);
                for (int j = 1; j <= count; j++) {
                    double t = (j * PARTICLE_INTERVAL - carry[0]) / dist;
                    BfnRuntime.runAt(lv, last[0].x + d.x * t, last[0].y + d.y * t, last[0].z + d.z * t, "particle ds:light_spear ~ ~ ~");
                }
                carry[0] = (dist + carry[0]) % PARTICLE_INTERVAL;
            } else {
                carry[0] += dist;
            }
            last[0] = cur;
            return false;
        });
    }

    // ---------------------------------------------------------------------------------------------------------------- pole tracking

    /** every 10 ticks (index.js: a standing pole gets a light block and barrier blocks around it, removed when the pole is gone) */
    static void tick(McHost host, MinecraftServer server) {
        java.util.Set<UUID> alive = new java.util.HashSet<>();
        for (ServerLevel lv : server.getAllLevels()) {
            int dim = McHost.dimOf(lv);
            for (Entity e : lv.getAllEntities()) {
                if (!(e instanceof BfnEntity b) || !POLE.equals(b.bid()) || b.isRemoved()) continue;
                alive.add(b.getUUID());
                if (b.flying() || TRACKED.containsKey(b.getUUID())) continue;
                BlockPos base = b.blockPosition();
                if (!canReplace(lv.getBlockState(base))) continue;
                lv.setBlock(base, Blocks.LIGHT.defaultBlockState(), 3);
                List<BlockPos> barriers = new ArrayList<>();
                for (int y = 0; y <= 2; y++)
                    for (int x = -RADIUS; x <= RADIUS; x++)
                        for (int z = -RADIUS; z <= RADIUS; z++) {
                            if (x * x + z * z > RADIUS * RADIUS || (x == 0 && z == 0 && y == 0)) continue;
                            BlockPos p = base.offset(x, y, z);
                            if (canReplace(lv.getBlockState(p))) {
                                lv.setBlock(p, Blocks.BARRIER.defaultBlockState(), 3);
                                barriers.add(p);
                            }
                        }
                TRACKED.put(b.getUUID(), new Tracked(dim, base, barriers, lv.getGameTime()));
            }
        }
        var it = TRACKED.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            if (alive.contains(en.getKey())) continue;
            cleanup(host, en.getValue());
            it.remove();
        }
    }

    private static void cleanup(McHost host, Tracked t) {
        ServerLevel lv = host.level(t.dim());
        if (lv == null) return;
        List<BlockPos> all = new ArrayList<>(t.barriers());
        all.add(t.light());
        for (BlockPos p : all) {
            BlockState st = lv.getBlockState(p);
            if (st.is(Blocks.BARRIER) || st.is(Blocks.LIGHT)) lv.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    /** blocks a pole may overwrite: air and plants / small things (index.js canReplaceBlock) */
    private static boolean canReplace(BlockState st) {
        if (st.isAir()) return true;
        String id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(st.getBlock()).getPath();
        for (String k : new String[] {"grass", "flower", "sapling", "carpet", "mushroom", "vine", "snow", "rail", "torch", "button", "pressure_plate", "web"})
            if (id.contains(k)) return true;
        return false;
    }
}
