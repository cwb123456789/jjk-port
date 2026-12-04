package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;

/**
 * scripts/fill_blocks.js: the terrain-destroying scriptevents ds:sphere_fill (half / rough / slowfill / slowfill_random / raycast),
 * ds:crater (edge_only / rim / thick), ds:air_sphere, ds:blockplacer and ds:grid_fill. The radius and the time are scaled by the
 * "destructionlevel" setting (Mode scoreboard, 1..4 = 25 / 50 / 75 / 100 %, 50 % if unset). The work is spread over ticks.
 */
final class BlockFill {
    private static final Random RND = new Random();
    /** blocks written per tick by one job (the add-on's jobs yield on a time budget; this is the same idea) */
    private static final int BUDGET = 40000;
    private static final int MAX_SAFE_RADIUS = 120, MAX_SLOWFILL_RADIUS = 96;
    private static final long MAX_SAFE_VOLUME = 7000000L, MAX_SLOWFILL_VOLUME = 3500000L;

    private BlockFill() {}

    // ---------------------------------------------------------------------------------------------------------------- settings

    static double scale(McHost host) {
        Integer v = host.scores().get("Mode", "destructionlevel");
        if (v == null) return 0.5;
        return switch (v) {
            case 1 -> 0.25;
            case 2 -> 0.5;
            case 3 -> 0.75;
            case 4 -> 1.0;
            default -> 0.5;
        };
    }

    private static double timeMultiplier(McHost host) {
        double s = scale(host);
        return s > 0 ? 1 / s : 1;
    }

    private static int scaleRadius(McHost host, int r) {
        if (r <= 0) return r;
        return Math.max(1, (int) Math.round(r * scale(host)));
    }

    private static int parseInt(String s, int def) {
        try {
            return (int) Double.parseDouble(s);
        } catch (RuntimeException e) {
            return def;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------- shared

    private static boolean unbreakable(BlockState st) {
        return st.is(Blocks.BEDROCK) || st.is(Blocks.BARRIER);
    }

    private static BlockState blockOf(McHost host, String name) {
        String n = name.startsWith("minecraft:") ? name.substring(10) : name;
        if (n.equals("air")) return Blocks.AIR.defaultBlockState();
        return host.state(n);
    }

    /** setBlock without neighbour updates and drops (the add-on's setPermutation / setType) */
    private static void set(ServerLevel lv, BlockPos p, BlockState st) {
        if (lv.isOutsideBuildHeight(p) || !lv.hasChunkAt(p)) return;
        lv.setBlock(p, st, 2 | 16);
    }

    private static void killDrops(ServerLevel lv, double x, double y, double z, double r) {
        AABB box = new AABB(x - r, y - r, z - r, x + r, y + r, z + r);
        for (Entity e : lv.getEntitiesOfClass(Entity.class, box, en -> en instanceof ItemEntity || en instanceof FallingBlockEntity)) e.discard();
    }

    /** a job that works through {@code items} in steps of up to {@link #BUDGET} per tick */
    private interface Step {
        /** @return true when finished */
        boolean step(int budget);
    }

    private static void job(McHost host, Step s) {
        host.addTask(() -> s.step(BUDGET));
    }

    private static boolean griefable(McHost host) {
        for (ServerPlayer p : host.server.getPlayerList().getPlayers()) if (p.getTags().contains("griefable")) return true;
        return false;
    }

    private static void broadcast(McHost host, String key) {
        host.server.getPlayerList().broadcastSystemMessage(Component.translatable(key), false);
    }

    // ---------------------------------------------------------------------------------------------------------------- sphere_fill

    static void sphere(McHost host, Ctx c, Entity src, List<String> args) {
        if (!griefable(host)) return;
        if (args.size() < 2) return;
        int radius = parseInt(args.get(0), 0);
        if (radius <= 0) return;
        radius = scaleRadius(host, radius);
        String blockType = "";
        String half = null;
        boolean rough = false, slow = false, slowRandom = false;
        int rayLength = 0, rayInterval = 0;
        for (int i = 1; i < args.size(); i++) {
            String a = args.get(i).toLowerCase();
            if (a.startsWith("half:")) half = a.substring(5);
            else if (a.equals("rough")) rough = true;
            else if (a.equals("slowfill")) slow = true;
            else if (a.equals("slowfill_random")) slowRandom = true;
            else if (a.equals("raycast") && i + 2 < args.size()) {
                rayLength = parseInt(args.get(++i), 0);
                rayInterval = scaleRadius(host, parseInt(args.get(++i), 0));
            } else blockType += (blockType.isEmpty() ? "" : " ") + args.get(i);
        }
        if (blockType.isEmpty()) return;
        int maxR = slow || slowRandom ? MAX_SLOWFILL_RADIUS : MAX_SAFE_RADIUS;
        long maxV = slow || slowRandom ? MAX_SLOWFILL_VOLUME : MAX_SAFE_VOLUME;
        if (radius > maxR) {
            host.server.getPlayerList().broadcastSystemMessage(Component.translatable("text.exceeded_maxradius").append(Component.literal(String.valueOf(maxR))), false);
            return;
        }
        if ((long) (4.0 / 3 * Math.PI * Math.pow(radius, 3)) > maxV) {
            broadcast(host, "text.exceeded_maxvolume");
            return;
        }
        ServerLevel lv = host.level(c.dim());
        BlockState st = blockOf(host, blockType);
        if (lv == null || st == null) return;
        if (rayLength > 0 && rayInterval > 0 && src instanceof net.minecraft.world.entity.LivingEntity) {
            raycast(host, lv, src, radius, st, half, rough, rayLength, rayInterval, slow, slowRandom);
        } else {
            fillSphere(host, lv, (int) Math.floor(c.x()), (int) Math.floor(c.y()), (int) Math.floor(c.z()), radius, st, half, rough, slow, slowRandom);
        }
    }

    private static void raycast(McHost host, ServerLevel lv, Entity src, int radius, BlockState st, String half, boolean rough, int length, int interval,
                                boolean slow, boolean slowRandom) {
        var dir = src.getLookAngle();
        int count = length / interval;
        List<int[]> centers = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double d = (i + 1) * interval;
            centers.add(new int[] {(int) Math.floor(src.getX() + dir.x * d), (int) Math.floor(src.getY() + dir.y * d + 1.6), (int) Math.floor(src.getZ() + dir.z * d)});
        }
        BfnRuntime.afterTicks(10, () -> {
            for (int[] c : centers) fillSphere(host, lv, c[0], c[1], c[2], radius, st, half, rough, slow, slowRandom);
        });
    }

    private static void fillSphere(McHost host, ServerLevel lv, int cx, int cy, int cz, int radius, BlockState st, String half, boolean rough, boolean slow, boolean slowRandom) {
        int r2 = radius * radius;
        int minY = Math.max(lv.getMinBuildHeight(), cy - radius), maxY = Math.min(lv.getMaxBuildHeight() - 1, cy + radius);
        // collect the block positions (packed relative offsets) with their squared distance
        int cap = 1 << 16, n = 0;
        int[] pos = new int[cap];
        int[] dist = new int[cap];
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                int dxz2 = x * x + z * z;
                for (int y = minY - cy; y <= maxY - cy; y++) {
                    int d2 = dxz2 + y * y;
                    if (d2 > r2) continue;
                    if (half != null) {
                        if (half.equals("up") && y < 0) continue;
                        if (half.equals("down") && y > 0) continue;
                        if (half.equals("north") && z > 0) continue;
                        if (half.equals("south") && z < 0) continue;
                        if (half.equals("east") && x < 0) continue;
                        if (half.equals("west") && x > 0) continue;
                    }
                    if (rough) {
                        double nd = Math.sqrt(d2) / radius;
                        if (nd > 0.75) {
                            double edge = (nd - 0.75) / 0.25;
                            if (RND.nextDouble() > 1 - edge * edge) continue;
                        }
                    }
                    if (n == cap) {
                        cap *= 2;
                        pos = Arrays.copyOf(pos, cap);
                        dist = Arrays.copyOf(dist, cap);
                    }
                    pos[n] = ((x + 128) << 20) | ((y + 128) << 10) | (z + 128);
                    dist[n] = d2;
                    n++;
                }
            }
        }
        int total = n;
        int[] order = null;
        if (slow || slowRandom) order = sortedOrder(dist, total, slowRandom, radius);
        final int[] fp = pos, fo = order;
        double tm = timeMultiplier(host);
        int maxTicks = Math.max(1, (int) Math.round(60 * tm));
        int perTick = Math.max((int) Math.ceil(total / (double) maxTicks), 50);
        int[] idx = {0}, ticks = {0};
        boolean slowMode = fo != null;
        job(host, budget -> {
            int per = slowMode ? perTick : budget;
            ticks[0]++;
            if (slowMode || idx[0] == 0) killDrops(lv, cx, cy, cz, radius * 1.5);
            int end = Math.min(idx[0] + per, total);
            if (slowMode && ticks[0] >= maxTicks) end = total;
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            for (int i = idx[0]; i < end; i++) {
                int k = fo == null ? i : fo[i];
                int v = fp[k];
                mp.set(cx + ((v >> 20) & 1023) - 128, cy + ((v >> 10) & 1023) - 128, cz + (v & 1023) - 128);
                if (lv.isOutsideBuildHeight(mp) || !lv.hasChunkAt(mp)) continue;
                if (unbreakable(lv.getBlockState(mp))) continue;
                set(lv, mp, st);
            }
            idx[0] = end;
            return end >= total;
        });
    }

    /** nearest first; slowfill_random shuffles inside shells 1.5 blocks thick */
    private static int[] sortedOrder(int[] dist, int n, boolean random, int radius) {
        Integer[] idx = null;
        int maxD = radius * radius;
        int[] count = new int[maxD + 2];
        for (int i = 0; i < n; i++) count[Math.min(dist[i], maxD) + 1]++;
        for (int i = 1; i < count.length; i++) count[i] += count[i - 1];
        int[] out = new int[n];
        int[] fill = Arrays.copyOf(count, count.length);
        for (int i = 0; i < n; i++) out[fill[Math.min(dist[i], maxD)]++] = i;
        if (random) {
            // shells by floor(distance / 1.5)
            int start = 0;
            while (start < n) {
                int shell = (int) Math.floor(Math.sqrt(dist[out[start]]) / 1.5);
                int end = start;
                while (end < n && (int) Math.floor(Math.sqrt(dist[out[end]]) / 1.5) == shell) end++;
                for (int j = end - 1; j > start; j--) {
                    int k = start + RND.nextInt(j - start + 1);
                    int t = out[j];
                    out[j] = out[k];
                    out[k] = t;
                }
                start = end;
            }
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------------------------- air_sphere / blockplacer

    /** the add-on's validation pass: nothing happens when a barrier is nearby or there is nothing but air (sampled every 3 blocks) */
    private static boolean worthIt(ServerLevel lv, int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        boolean has = false;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x += 3) for (int y = minY; y <= maxY; y += 3) for (int z = minZ; z <= maxZ; z += 3) {
            mp.set(x, y, z);
            if (lv.isOutsideBuildHeight(mp) || !lv.hasChunkAt(mp)) continue;
            BlockState b = lv.getBlockState(mp);
            if (b.is(Blocks.BARRIER)) return false;
            if (!b.isAir()) has = true;
        }
        return has;
    }

    static void airSphere(McHost host, Ctx c, List<String> args) {
        int radius = args.isEmpty() ? 0 : parseInt(args.get(0), 0);
        if (radius <= 0) return;
        radius = scaleRadius(host, radius);
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        sphereJob(host, lv, c, radius, (mp, b) -> unbreakable(b) ? null : Blocks.AIR.defaultBlockState(), false);
    }

    static void blockPlacer(McHost host, Ctx c, List<String> args) {
        int radius = args.isEmpty() ? 0 : parseInt(args.get(0), 0);
        if (radius <= 0 || args.size() < 2) return;
        radius = scaleRadius(host, radius);
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        List<BlockState> types = new ArrayList<>();
        List<Double> pct = new ArrayList<>();
        for (String a : args.subList(1, args.size())) {
            String[] p = a.split(",");
            if (p.length != 2) return;
            BlockState st = blockOf(host, p[0].trim());
            types.add(st == null ? Blocks.AIR.defaultBlockState() : st);
            pct.add(Double.parseDouble(p[1].trim()));
        }
        sphereJob(host, lv, c, radius, (mp, b) -> b.isAir() || unbreakable(b) ? null : choose(types, pct), true);
    }

    private static BlockState choose(List<BlockState> types, List<Double> pct) {
        double total = 0;
        for (double d : pct) total += d;
        if (total <= 0) return null;
        double r = RND.nextDouble() * total, acc = 0;
        for (int i = 0; i < types.size(); i++) {
            acc += pct.get(i);
            if (r < acc) return types.get(i);
        }
        return types.get(types.size() - 1);
    }

    private interface Replace {
        BlockState apply(BlockPos p, BlockState current);
    }

    private static void sphereJob(McHost host, ServerLevel lv, Ctx c, int radius, Replace fn, boolean unused) {
        int ox = (int) Math.floor(c.x()), oy = (int) Math.floor(c.y()), oz = (int) Math.floor(c.z());
        int r2 = radius * radius;
        int minX = ox - radius, maxX = ox + radius, minZ = oz - radius, maxZ = oz + radius;
        int minY = Math.max(lv.getMinBuildHeight(), oy - radius), maxY = Math.min(lv.getMaxBuildHeight() - 1, oy + radius);
        if (!worthIt(lv, minX, maxX, minY, maxY, minZ, maxZ)) return;
        int[] cur = {minX, minY, minZ};
        job(host, budget -> {
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            int used = 0;
            while (cur[0] <= maxX) {
                int dx = cur[0] - ox, dy = cur[1] - oy, dz = cur[2] - oz;
                if (dx * dx + dy * dy + dz * dz <= r2) {
                    mp.set(cur[0], cur[1], cur[2]);
                    if (!lv.isOutsideBuildHeight(mp) && lv.hasChunkAt(mp)) {
                        BlockState b = lv.getBlockState(mp);
                        BlockState nw = fn.apply(mp, b);
                        if (nw != null) set(lv, mp, nw);
                    }
                }
                if (++cur[2] > maxZ) {
                    cur[2] = minZ;
                    if (++cur[1] > maxY) {
                        cur[1] = minY;
                        cur[0]++;
                    }
                }
                if (++used >= budget) return false;
            }
            return true;
        });
    }

    // ---------------------------------------------------------------------------------------------------------------- removearea

    /** PROTECTED_BLOCKS of fill_blocks.js */
    private static final java.util.Set<String> PROTECTED = new java.util.HashSet<>(java.util.List.of("air", "bedrock", "chest", "trapped_chest",
            "ender_chest", "barrel", "shulker_box", "white_shulker_box", "orange_shulker_box", "magenta_shulker_box", "light_blue_shulker_box",
            "yellow_shulker_box", "lime_shulker_box", "pink_shulker_box", "gray_shulker_box", "light_gray_shulker_box", "cyan_shulker_box",
            "purple_shulker_box", "blue_shulker_box", "brown_shulker_box", "green_shulker_box", "red_shulker_box", "black_shulker_box", "hopper",
            "dropper", "dispenser", "furnace", "blast_furnace", "smoker", "brewing_stand", "cauldron", "composter", "lectern", "jukebox",
            "chiseled_bookshelf", "command_block", "chain_command_block", "repeating_command_block", "structure_block", "jigsaw", "barrier"));

    private static boolean protectedBlock(BlockState st) {
        var key = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(st.getBlock());
        return key != null && key.getNamespace().equals("minecraft") && PROTECTED.contains(key.getPath());
    }

    private record Saved(int x, int y, int z, BlockState st) {}

    /**
     * scriptevent ds:removearea radius:R time:T blockType: the blocks of the dome above the source are replaced (default air) one horizontal layer
     * per tick: each layer is a 4-neighbour flood fill from the source column through non-protected blocks, the removal stops at the first layer
     * that holds none. After T ticks the blocks come back top-down, 100 per tick. (No destruction-level scaling and no griefable check there.)
     */
    static void removeArea(McHost host, Ctx c, List<String> args) {
        java.util.Map<String, String> params = new java.util.HashMap<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\w+):(\\S+)|'([^']+)'|\"([^\"]+)\"").matcher(String.join(" ", args));
        while (m.find()) {
            if (m.group(1) != null && m.group(2) != null) params.put(m.group(1), m.group(2));
            else if (m.group(3) != null || m.group(4) != null) params.put("blockType", m.group(3) != null ? m.group(3) : m.group(4));
        }
        int radius = parseInt(params.getOrDefault("radius", ""), 10);
        if (radius == 0) radius = 10;
        int time = parseInt(params.getOrDefault("time", ""), 600);
        if (time == 0) time = 600;
        BlockState replace = blockOf(host, params.getOrDefault("blockType", "minecraft:air"));
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        double cx = c.x(), cy = c.y(), cz = c.z();
        int bx = (int) Math.floor(cx), bz = (int) Math.floor(cz);
        int startY = (int) Math.floor(cy);
        int maxY = Math.min(319, startY + radius);
        double r2 = (double) radius * radius;
        List<Saved> saved = new ArrayList<>();
        int[] curY = {startY};
        boolean[] found = {false};
        final int rad = radius, delay = time;
        java.util.function.BooleanSupplier step = () -> {
            if (curY[0] > maxY || (curY[0] > startY && !found[0])) {
                killDrops(lv, cx, cy, cz, rad + 5);
                return true;
            }
            int y = curY[0];
            java.util.HashSet<Long> seen = new java.util.HashSet<>();
            java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
            List<Saved> layer = new ArrayList<>();
            q.add(new int[]{bx, bz});
            seen.add(((long) bx << 32) ^ (bz & 0xffffffffL));
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            while (!q.isEmpty()) {
                int[] cur = q.poll();
                double dx = cur[0] - cx, dz = cur[1] - cz;
                if (dx * dx + dz * dz > r2) continue;
                mp.set(cur[0], y, cur[1]);
                if (lv.isOutsideBuildHeight(mp) || !lv.hasChunkAt(mp)) continue;
                BlockState b = lv.getBlockState(mp);
                if (protectedBlock(b)) continue;
                layer.add(new Saved(cur[0], y, cur[1], b));
                for (int[] d : dirs) {
                    int nx = cur[0] + d[0], nz = cur[1] + d[1];
                    if (seen.add(((long) nx << 32) ^ (nz & 0xffffffffL))) q.add(new int[]{nx, nz});
                }
            }
            found[0] = !layer.isEmpty();
            if (found[0]) {
                for (Saved s : layer) {
                    saved.add(s);
                    if (replace != null) set(lv, new BlockPos(s.x(), s.y(), s.z()), replace);
                }
                killDrops(lv, cx, cy, cz, rad + 5);
            }
            curY[0]++;
            return false;
        };
        // the script runs the first layer at once, then one layer per tick; the restore timer starts with the event
        if (!step.getAsBoolean()) host.addTask(step);
        if (!saved.isEmpty()) scheduleRestore(host, lv, saved, delay);
    }

    private static void scheduleRestore(McHost host, ServerLevel lv, List<Saved> saved, int delay) {
        BfnRuntime.afterTicks(Math.max(delay, 1), () -> {
            java.util.TreeMap<Integer, List<Saved>> byY = new java.util.TreeMap<>(java.util.Comparator.reverseOrder());
            for (Saved s : saved) byY.computeIfAbsent(s.y(), k -> new ArrayList<>()).add(s);
            java.util.Iterator<List<Saved>> it = byY.values().iterator();
            List<List<Saved>> layer = new ArrayList<>();
            int[] idx = {0};
            host.addTask(() -> {
                if (layer.isEmpty()) {
                    if (!it.hasNext()) return true;
                    layer.add(it.next());
                    idx[0] = 0;
                }
                List<Saved> l = layer.get(0);
                int end = Math.min(idx[0] + 100, l.size());
                for (int i = idx[0]; i < end; i++) {
                    Saved s = l.get(i);
                    set(lv, new BlockPos(s.x(), s.y(), s.z()), s.st());
                }
                idx[0] = end;
                if (idx[0] >= l.size()) layer.clear();
                return false;
            });
        });
    }

    // ---------------------------------------------------------------------------------------------------------------- crater

    private static boolean indestructible(BlockState b) {
        return b.is(Blocks.BEDROCK) || b.is(Blocks.BARRIER) || b.is(Blocks.COMMAND_BLOCK) || b.is(Blocks.CHAIN_COMMAND_BLOCK)
                || b.is(Blocks.REPEATING_COMMAND_BLOCK) || b.is(Blocks.STRUCTURE_BLOCK) || b.is(Blocks.STRUCTURE_VOID) || b.is(Blocks.JIGSAW)
                || b.is(Blocks.LIGHT) || b.is(Blocks.END_PORTAL) || b.is(Blocks.END_GATEWAY) || b.is(Blocks.REINFORCED_DEEPSLATE);
    }

    private static boolean replaceable(BlockState b) {
        return !b.isAir() && !indestructible(b);
    }

    static void crater(McHost host, Ctx c, List<String> args) {
        int radius0 = args.isEmpty() ? 0 : parseInt(args.get(0), 0);
        if (radius0 <= 0 || args.size() < 2) return;
        int radius = scaleRadius(host, radius0);
        boolean edgeOnly = false;
        int cap = 2, thick = 2;
        List<BlockState> types = new ArrayList<>();
        List<Double> pct = new ArrayList<>();
        for (String a : args.subList(1, args.size())) {
            String l = a.toLowerCase();
            if (l.equals("edge_only")) edgeOnly = true;
            else if (l.startsWith("rim:")) {
                int v = parseInt(l.substring(4), -1);
                if (v >= 0) cap = v;
            } else if (l.startsWith("thick:")) {
                int v = parseInt(l.substring(6), 0);
                if (v >= 1) thick = v;
            } else {
                String[] p = a.split(",");
                if (p.length != 2) return;
                BlockState st = blockOf(host, p[0].trim());
                types.add(st == null ? Blocks.AIR.defaultBlockState() : st);
                pct.add(Double.parseDouble(p[1].trim()));
            }
        }
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        int ox = (int) Math.floor(c.x()), oy = (int) Math.floor(c.y()), oz = (int) Math.floor(c.z());
        int r2 = radius * radius;
        int outerR = radius + 3, outerR2 = outerR * outerR;
        int edgeT = Math.max(1, Math.min(thick, radius));
        int innerR = Math.max(0, radius - edgeT), innerR2 = innerR * innerR;
        int boundR = edgeOnly ? radius : outerR;
        int capY = Math.max(0, Math.min(cap, boundR));
        int minX = ox - boundR, maxX = ox + boundR, minZ = oz - boundR, maxZ = oz + boundR;
        int minY = Math.max(lv.getMinBuildHeight(), oy - boundR), maxY = Math.min(lv.getMaxBuildHeight() - 1, oy + capY);
        if (!worthIt(lv, minX, maxX, minY, maxY, minZ, maxZ)) return;
        final boolean edge = edgeOnly;
        int[] cur = {minX, minY, minZ};
        job(host, budget -> {
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            int used = 0;
            while (cur[0] <= maxX) {
                int x = cur[0], y = cur[1], z = cur[2];
                int dx = x - ox, dy = y - oy, dz = z - oz;
                int d2 = dx * dx + dy * dy + dz * dz;
                mp.set(x, y, z);
                if (!lv.isOutsideBuildHeight(mp) && lv.hasChunkAt(mp)) {
                    if (edge) {
                        if (d2 <= r2 && d2 >= innerR2) {
                            double edgeDepth = radius - Math.sqrt(d2);
                            double chance = Math.min(0.9, Math.max(0.25, 1 - edgeDepth / 2));
                            if (RND.nextDouble() < chance) {
                                BlockState b = lv.getBlockState(mp);
                                if (replaceable(b)) {
                                    BlockState t = choose(types, pct);
                                    if (t != null) set(lv, mp, t);
                                }
                            }
                        }
                    } else {
                        BlockState b = lv.getBlockState(mp);
                        if (!indestructible(b)) {
                            if (d2 <= r2) {
                                set(lv, mp, Blocks.AIR.defaultBlockState());
                                double edgeDepth = radius - Math.sqrt(d2);
                                double chance = Math.min(0.9, Math.max(0.25, 1 - edgeDepth / 2));
                                if (edgeDepth <= edgeT && RND.nextDouble() < chance) {
                                    int[][] nb = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
                                    BlockPos.MutableBlockPos np = new BlockPos.MutableBlockPos();
                                    for (int[] n : nb) {
                                        np.set(x + n[0], y + n[1], z + n[2]);
                                        if (lv.isOutsideBuildHeight(np) || !lv.hasChunkAt(np)) continue;
                                        BlockState nbs = lv.getBlockState(np);
                                        if (replaceable(nbs) && RND.nextDouble() < 0.6) {
                                            BlockState t = choose(types, pct);
                                            if (t != null) set(lv, np, t);
                                        }
                                    }
                                }
                            } else if (d2 <= outerR2) {
                                double edgeF = Math.max(0, 1 - Math.abs((Math.sqrt(d2) - radius) / 3));
                                if (RND.nextDouble() < edgeF * 0.6 && replaceable(b)) {
                                    BlockState below = lv.getBlockState(mp.below());
                                    if (replaceable(below) && RND.nextDouble() < 0.5) {
                                        BlockState t = choose(types, pct);
                                        if (t != null) set(lv, mp, t);
                                    }
                                }
                            }
                        }
                    }
                }
                if (++cur[2] > maxZ) {
                    cur[2] = minZ;
                    if (++cur[1] > maxY) {
                        cur[1] = minY;
                        cur[0]++;
                    }
                }
                if (++used >= budget) return false;
            }
            return true;
        });
    }

    // ---------------------------------------------------------------------------------------------------------------- grid_fill

    /** ds:grid_fill R spacing: everything outside a safe core is cleared except a lattice of blocks (nearest first) */
    static void gridFill(McHost host, Ctx c, List<String> args) {
        int R = Math.max(1, Math.min(args.isEmpty() ? 30 : parseInt(args.get(0), 30), 150));
        int spacing = Math.max(1, Math.min(args.size() < 2 ? 1 : parseInt(args.get(1), 1), 10));
        int step = spacing + 1, safeSq = 49, rsq = R * R;
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        int ox = (int) Math.floor(c.x()), oy = (int) Math.floor(c.y()), oz = (int) Math.floor(c.z());
        // counting sort by squared distance
        int[] count = new int[rsq + 2];
        int n = 0;
        for (int dx = -R; dx <= R; dx++) for (int dy = -R; dy <= R; dy++) {
            int dxy = dx * dx + dy * dy;
            if (dxy > rsq) continue;
            for (int dz = -R; dz <= R; dz++) {
                int d = dxy + dz * dz;
                if (d > rsq) continue;
                count[d + 1]++;
                n++;
            }
        }
        for (int i = 1; i < count.length; i++) count[i] += count[i - 1];
        int[] packed = new int[n];
        int[] fill = Arrays.copyOf(count, count.length);
        for (int dx = -R; dx <= R; dx++) for (int dy = -R; dy <= R; dy++) {
            int dxy = dx * dx + dy * dy;
            if (dxy > rsq) continue;
            for (int dz = -R; dz <= R; dz++) {
                int d = dxy + dz * dz;
                if (d > rsq) continue;
                packed[fill[d]++] = ((dx + 256) << 20) | ((dy + 256) << 10) | (dz + 256);
            }
        }
        int perTick = Math.max(2000, (int) (BUDGET * Math.max(4, Math.round(48 / timeMultiplier(host))) / 48.0));
        int[] idx = {0};
        int total = n;
        int[] lastKill = {-1};
        job(host, budget -> {
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            killDrops(lv, ox, oy, oz, R);
            int end = Math.min(idx[0] + perTick, total);
            for (int i = idx[0]; i < end; i++) {
                int v = packed[i];
                int dx = ((v >> 20) & 1023) - 256, dy = ((v >> 10) & 1023) - 256, dz = (v & 1023) - 256;
                int d = dx * dx + dy * dy + dz * dz;
                int x = ox + dx, y = oy + dy, z = oz + dz;
                if (d <= safeSq) {
                    if (dy <= 0) continue;
                } else if (Math.floorMod(x, step) < spacing && Math.floorMod(y, step) < spacing && Math.floorMod(z, step) < spacing) continue;
                mp.set(x, y, z);
                if (lv.isOutsideBuildHeight(mp) || !lv.hasChunkAt(mp)) continue;
                BlockState b = lv.getBlockState(mp);
                if (b.isAir() || b.is(Blocks.BEDROCK) || !b.getFluidState().isEmpty() && b.getFluidState().getType() != Fluids.EMPTY) continue;
                set(lv, mp, Blocks.AIR.defaultBlockState());
            }
            idx[0] = end;
            return end >= total;
        });
    }

    // ---------------------------------------------------------------------------------------------------------------- shockwave

    private static final int SW_RADIUS = 200, SW_CHUNK_MIN = 4, SW_CHUNK_MAX = 10, SW_FILL_UP = 80, SW_TICKS_PER_WAVE = 10, SW_CHUNKS_PER_WAVE = 3;
    private static boolean swActive;
    private static int swRadiusCap, swCurrent, swTick;
    private static int swX, swY, swZ, swDim;
    private static final java.util.Set<Long> SW_CLAIMED = new java.util.HashSet<>();
    private static final java.util.ArrayDeque<int[]> SW_QUEUE = new java.util.ArrayDeque<>();

    private static boolean swProtected(BlockState b) {
        return b.is(Blocks.BEDROCK) || b.is(Blocks.COMMAND_BLOCK) || b.is(Blocks.CHAIN_COMMAND_BLOCK) || b.is(Blocks.REPEATING_COMMAND_BLOCK)
                || b.is(Blocks.STRUCTURE_BLOCK) || b.is(Blocks.JIGSAW) || b.is(Blocks.END_PORTAL_FRAME) || b.is(Blocks.END_GATEWAY)
                || b.is(Blocks.NETHER_PORTAL) || b.is(Blocks.END_PORTAL) || b.is(Blocks.BARRIER) || b.is(Blocks.LIGHT);
    }

    /** ds:shockwave: a wave front that grows 2 blocks every 10 ticks and clears columns of air along it (needs the sender's "griefable" tag) */
    static void shockwave(McHost host, Ctx c, Entity src) {
        if (swActive) {
            if (src instanceof ServerPlayer p) p.sendSystemMessage(Component.translatable("text.shockwave.running"));
            return;
        }
        if (!src.getTags().contains("griefable")) return;
        swX = (int) Math.round(c.x());
        swY = (int) Math.round(c.y());
        swZ = (int) Math.round(c.z());
        swDim = c.dim();
        swActive = true;
        swCurrent = 1;
        swTick = 0;
        SW_CLAIMED.clear();
        SW_QUEUE.clear();
        swRadiusCap = Math.max(4, (int) Math.round(SW_RADIUS * scale(host)));
        host.addTask(() -> swTick(host));
    }

    /** the add-on's shockwave_stop has an empty body: nothing stops it before the radius cap */
    static void shockwaveStop() {
    }

    private static boolean swTick(McHost host) {
        if (!swActive) return true;
        if (!griefable(host)) return false;
        swTick++;
        ServerLevel lv = host.level(swDim);
        if (lv == null) return false;
        if (!SW_QUEUE.isEmpty()) {
            for (int i = 0; i < SW_CHUNKS_PER_WAVE && !SW_QUEUE.isEmpty(); i++) swFill(lv, SW_QUEUE.poll());
            return false;
        }
        if (swTick % SW_TICKS_PER_WAVE != 0) return false;
        if (swCurrent > swRadiusCap) {
            return false;
        }
        int count = SW_CHUNKS_PER_WAVE * 2;
        int attempts = count * 20;
        List<int[]> found = new ArrayList<>();
        for (int a = 0; a < attempts && found.size() < count; a++) {
            double r = swCurrent - RND.nextDouble() * 2;
            double phi = Math.acos(2 * RND.nextDouble() - 1), tht = RND.nextDouble() * 2 * Math.PI;
            int cx = swX + (int) Math.round(r * Math.sin(phi) * Math.cos(tht));
            int cz = swZ + (int) Math.round(r * Math.sin(phi) * Math.sin(tht));
            long key = ((long) cx << 32) ^ (cz & 0xffffffffL);
            if (SW_CLAIMED.contains(key)) continue;
            int hw = SW_CHUNK_MIN + RND.nextInt(SW_CHUNK_MAX - SW_CHUNK_MIN + 1);
            int x1 = cx - hw, x2 = cx + hw, y1 = swY, y2 = Math.min(320, swY + SW_FILL_UP), z1 = cz - hw, z2 = cz + hw;
            boolean blocked = false;
            int[][] corners = {{x1, y1, z1}, {x2, y2, z2}, {cx, y1, cz}};
            for (int[] b : corners) {
                BlockPos bp = new BlockPos(b[0], b[1], b[2]);
                if (lv.isOutsideBuildHeight(bp) || !lv.hasChunkAt(bp) || swProtected(lv.getBlockState(bp))) {
                    blocked = true;
                    break;
                }
            }
            if (blocked) continue;
            for (int ix = x1; ix <= x2; ix += 2) for (int iz = z1; iz <= z2; iz += 2) SW_CLAIMED.add(((long) ix << 32) ^ (iz & 0xffffffffL));
            SW_CLAIMED.add(key);
            found.add(new int[] {x1, y1, z1, x2, y2, z2, cx, y1, cz});
        }
        SW_QUEUE.addAll(found);
        swCurrent += 2;
        return false;
    }

    private static void swFill(ServerLevel lv, int[] j) {
        BlockPos centre = new BlockPos(j[6], j[7], j[8]);
        if (!lv.hasChunkAt(centre) || swProtected(lv.getBlockState(centre))) return;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int x = j[0]; x <= j[3]; x++) for (int y = j[1]; y <= j[4]; y++) for (int z = j[2]; z <= j[5]; z++) {
            mp.set(x, y, z);
            if (lv.isOutsideBuildHeight(mp) || !lv.hasChunkAt(mp)) continue;
            if (!lv.getBlockState(mp).isAir()) set(lv, mp, Blocks.AIR.defaultBlockState());
        }
        lv.sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE, j[6] + 0.5, j[7] + 1, j[8] + 0.5, 1, 0, 0, 0, 0);
    }
}
