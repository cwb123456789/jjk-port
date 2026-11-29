package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

/** {@code ds:piercing_blood} / {@code ds:piercing_blood_clear}: the lagging blood beam of Yuji's Piercing Blood (projectiles_particles.js, pbl*). */
final class PiercingBlood {
    private PiercingBlood() {}

    private static final double BEAM_WIDTH = 0.05, HIT_RADIUS = 2.25;
    private static final int START_WINDOW = 3, GROW_TICKS = 6, INFLATE_TICKS = 2, FADE_TICKS = 5, LOCK_ON = 5, RETRIGGER = 2, HIT_COOLDOWN = 4, PULSE_PERIOD = 8;
    private static final double INFLATE_START = 3, PULSE_MIN = 0.45;
    private static final double STRIPE_CHANCE = 0.15, STRIPE_TRAVEL = 0.35, STRIPE_TRAIL = 0.02, STRIPE_WIDTH = 0.35;
    private static final int STRIPE_LIFE = 6;
    private static final double OVERLAP = 1.2;
    private static final double ARROW_MAIN_LEN = 0.6, ARROW_MAIN_W = 0.35, ARROW_SMALL_LEN = 0.35, ARROW_SMALL_W = 0.22, ARROW_BACK = 0.4;
    private static final double R = 150 / 255.0, G = 10 / 255.0, B = 15 / 255.0;
    private static final int SUBSTEPS = 4, CLEAR_RADIUS = 80;
    private static final Set<String> PROTECTED = Set.of("minecraft:bedrock", "minecraft:barrier", "minecraft:command_block", "minecraft:chain_command_block",
        "minecraft:repeating_command_block", "minecraft:structure_block", "minecraft:structure_void", "minecraft:jigsaw", "minecraft:end_portal_frame",
        "minecraft:end_portal", "minecraft:end_gateway", "minecraft:light", "minecraft:nether_portal", "minecraft:reinforced_deepslate",
        "minecraft:water", "minecraft:lava", "minecraft:air", "minecraft:cave_air", "minecraft:void_air");
    private static final Random RND = new Random();
    private static final List<Beam> ACTIVE = new ArrayList<>();

    private static final class Beam {
        int total, elapsed;
        Entity src;
    }

    private static final class Stripe {
        double startT;
        int spawn;
    }

    private static String find(String msg, String re) {
        Matcher m = Pattern.compile("\\b" + re).matcher(msg);
        return m.find() ? m.group(1) : null;
    }

    static void start(McHost host, Engine eng, Ctx c, Entity src, List<String> args) {
        String msg = String.join(" ", args);
        String t = find(msg, "time:(\\d+)"), rg = find(msg, "range:([\\d.]+)"), dl = find(msg, "delay:(\\d+)"), bn = find(msg, "bones:(\\d+)"), de = find(msg, "destruction:(on|off)");
        String onhit = find(msg, "onhit:(\\S+)"), onstart = find(msg, "onstart:(\\S+)");
        if (onstart == null) onstart = find(msg, "onpierce:(\\S+)");
        String endP = find(msg, "endparticle:(\\S+)");
        final int total = t != null ? Integer.parseInt(t) : 100;
        final double range = rg != null ? Double.parseDouble(rg) : 50;
        final int delay = dl != null ? Math.max(1, Integer.parseInt(dl)) : 3;
        final int bones = bn != null ? Math.max(2, Integer.parseInt(bn)) : 30;
        boolean destruction = de != null && de.equals("on");
        if (destruction) {
            boolean any = false;
            for (Ent e : host.entities(c.dim())) if (e.isPlayer() && e.tags().contains("griefable")) any = true;
            destruction = any;
        }
        final boolean destroy = destruction;
        final String fnHit = onhit, fnStart = onstart, endParticle = endP;
        final int dim = c.dim();
        ServerLevel lv = host.level(dim);
        if (lv == null) return;

        Beam beam = new Beam();
        beam.total = total;
        beam.src = src;
        ACTIVE.add(beam);
        Vec3[] node = new Vec3[bones];
        Map<String, Integer> cooldown = new HashMap<>(), streak = new HashMap<>();
        List<Stripe> stripes = new ArrayList<>();
        Ent[] locked = {null};

        host.addTask(() -> {
            if (beam.elapsed >= beam.total || !src.isAlive() || src.isRemoved()) {
                ACTIVE.remove(beam);
                return true;
            }
            Vec3 dir = src.getViewVector(1f);
            Vec3 eye = src.getEyePosition();
            double m = Math.hypot(dir.x, dir.z);
            Vec3 origin;
            if (m < 1e-4) origin = eye.add(dir.scale(0.75));
            else {
                double yl = Math.hypot(dir.x / m * -dir.y, m);
                Vec3 yy = new Vec3(dir.x / m * -dir.y, m, dir.z / m * -dir.y).scale(-0.25 / yl);
                origin = eye.add(yy).add(dir.scale(0.75));
            }
            Vec3[] prev = node.clone();
            double eff = range;
            if (locked[0] != null) {
                if (locked[0].isAlive()) eff = Math.min(range, origin.distanceTo(new Vec3(locked[0].x(), locked[0].y(), locked[0].z())));
                else locked[0] = null;
            }
            double grow = Math.min(1, (beam.elapsed + 1) / (double) GROW_TICKS);
            for (int i = 0; i < bones; i++) {
                double frac = i / (double) (bones - 1);
                Vec3 ideal = origin.add(dir.scale(eff * frac * grow));
                if (node[i] == null || grow < 1 || locked[0] != null) node[i] = ideal;
                else {
                    double a = 1 / (1 + delay * frac);
                    node[i] = node[i].add(ideal.subtract(node[i]).scale(a));
                }
            }
            int left = beam.total - beam.elapsed;
            double widthScale = left <= FADE_TICKS ? Math.max(0, left / (double) FADE_TICKS) : 1;
            double pulsePhase = (beam.elapsed % PULSE_PERIOD) / (double) PULSE_PERIOD;
            double pulse = beam.elapsed < INFLATE_TICKS ? 1 : PULSE_MIN + (1 - PULSE_MIN) * (0.5 + 0.5 * Math.sin(pulsePhase * 2 * Math.PI));
            double inflate = INFLATE_START + (1 - INFLATE_START) * Math.min(1, beam.elapsed / (double) INFLATE_TICKS);
            double segW = widthScale * pulse * inflate, tipW = widthScale * inflate;
            for (int i = 1; i < bones; i++) segment(host, dim, node[i - 1], node[i], segW);
            updateStripes(host, dim, node, stripes, beam.elapsed, widthScale);
            Vec3 tip = node[bones - 1];
            Vec3 td = tip.subtract(node[bones - 2]);
            td = td.lengthSqr() < 1e-8 ? Vec3.ZERO : td.normalize();
            arrow(host, dim, tip, td, tipW);
            if (endParticle != null && endParticle.startsWith("ds:"))
                host.sendNear(dim, tip.x, tip.y, tip.z, 128.0, "P", new double[] {tip.x, tip.y, tip.z, 0}, endParticle.substring(3));

            Set<String> hit = new HashSet<>();
            for (Ent e : host.entities(dim)) {
                if (!e.isAlive() || e.handle() == src) continue;
                String ty = e.typeId();
                if (ty.equals("item") || ty.equals("xp_orb") || ty.equals("falling_block") || e.families().contains("npc")) continue;
                Vec3 ep = new Vec3(e.x(), e.y(), e.z());
                if (ep.distanceTo(origin) > range + 2) continue;
                boolean h = false;
                for (int i = 1; i < bones && !h; i++) {
                    Vec3 a0 = prev[i - 1] != null ? prev[i - 1] : node[i - 1], b0 = prev[i] != null ? prev[i] : node[i];
                    if (swept(ep, a0, node[i - 1], b0, node[i]) <= HIT_RADIUS) h = true;
                }
                if (!h) continue;
                String k = e.key();
                hit.add(k);
                streak.merge(k, 1, Integer::sum);
                Integer last = cooldown.get(k);
                if (last == null || beam.elapsed - last >= HIT_COOLDOWN) {
                    cooldown.put(k, beam.elapsed);
                    String fn = beam.elapsed < START_WINDOW ? fnStart : fnHit;
                    if (fn != null) run(eng, e, fn);
                }
                if (locked[0] == null && streak.get(k) > LOCK_ON) locked[0] = e;
                if (locked[0] != null && locked[0].key().equals(k) && beam.elapsed % RETRIGGER == 0 && fnHit != null) run(eng, e, fnHit);
            }
            streak.keySet().removeIf(k -> !hit.contains(k));
            if (locked[0] != null && !hit.contains(locked[0].key())) locked[0] = null;

            if (destroy) for (int i = 1; i < bones; i++) destroy(lv, node[i - 1], node[i]);
            beam.elapsed++;
            return false;
        });
    }

    static void clear(McHost host, Engine eng, Ctx c, Entity runner) {
        for (Beam b : new ArrayList<>(ACTIVE)) {
            if (b.src.distanceTo(runner) > CLEAR_RADIUS) continue;
            int deadline = b.elapsed + FADE_TICKS;
            if (b.total > deadline) b.total = deadline;
            eng.scores().set("move", new McEnt(b.src, c.dim()).key(), 3);
        }
    }

    private static void run(Engine eng, Ent e, String fn) {
        eng.runFunction(fn, new Ctx(e, e.x(), e.y(), e.z(), e.yaw(), e.pitch(), false, e.dim()));
    }

    private static void segment(McHost host, int dim, Vec3 p1, Vec3 p2, double ws) {
        double d = p1.distanceTo(p2);
        if (d < 0.001) return;
        Vec3 mid = p1.add(p2).scale(0.5);
        host.sendNear(dim, mid.x, mid.y, mid.z, 128.0, "L", new double[] {mid.x, mid.y, mid.z, p1.x - p2.x, p1.y - p2.y, p1.z - p2.z, d / 2 * OVERLAP, BEAM_WIDTH * ws, R, G, B}, "piercing_blood_line");
    }

    private static Vec3 along(Vec3[] n, double t) {
        int seg = n.length - 1;
        double sc = Math.max(0, Math.min(1, t)) * seg;
        int idx = Math.min(seg - 1, (int) Math.floor(sc));
        return n[idx].add(n[idx + 1].subtract(n[idx]).scale(sc - idx));
    }

    private static void updateStripes(McHost host, int dim, Vec3[] n, List<Stripe> st, int tick, double fade) {
        if (RND.nextDouble() < STRIPE_CHANCE) {
            Stripe s = new Stripe();
            s.startT = RND.nextDouble() * 0.4;
            s.spawn = tick;
            st.add(s);
        }
        for (int i = st.size() - 1; i >= 0; i--) {
            Stripe s = st.get(i);
            int age = tick - s.spawn;
            if (age > STRIPE_LIFE) {
                st.remove(i);
                continue;
            }
            double life = age / (double) STRIPE_LIFE, head = s.startT + life * STRIPE_TRAVEL;
            if (head > 1) {
                st.remove(i);
                continue;
            }
            double tail = Math.max(0, head - STRIPE_TRAIL);
            segment(host, dim, along(n, tail), along(n, head), STRIPE_WIDTH * (1 - life) * fade);
        }
    }

    private static Vec3 nrm(Vec3 v) {
        double l = v.length();
        return l < 1e-4 ? Vec3.ZERO : v.scale(1 / l);
    }

    private static void arrow(McHost host, int dim, Vec3 tip, Vec3 dir, double ws) {
        Vec3 hr = nrm(dir.cross(new Vec3(0, 1, 0)));
        if (hr.length() < 0.01) hr = nrm(dir.cross(new Vec3(0, 0, 1)));
        Vec3 right = nrm(hr.cross(dir));
        Vec3 mainBack = tip.subtract(dir.scale(ARROW_MAIN_LEN));
        segment(host, dim, tip, mainBack.add(right.scale(ARROW_MAIN_W)), ws);
        segment(host, dim, tip, mainBack.subtract(right.scale(ARROW_MAIN_W)), ws);
        Vec3 apex = tip.subtract(dir.scale(ARROW_BACK));
        Vec3 smallBack = apex.subtract(dir.scale(ARROW_SMALL_LEN));
        segment(host, dim, apex, smallBack.add(right.scale(ARROW_SMALL_W)), ws);
        segment(host, dim, apex, smallBack.subtract(right.scale(ARROW_SMALL_W)), ws);
    }

    private static double pointSeg(Vec3 p, Vec3 a, Vec3 b) {
        Vec3 ab = b.subtract(a), ap = p.subtract(a);
        double l = ab.lengthSqr();
        double t = l > 0 ? Math.max(0, Math.min(1, ap.dot(ab) / l)) : 0;
        return p.distanceTo(a.add(ab.scale(t)));
    }

    private static double swept(Vec3 p, Vec3 a0, Vec3 a1, Vec3 b0, Vec3 b1) {
        double min = Double.MAX_VALUE;
        for (int s = 0; s <= SUBSTEPS; s++) {
            double t = s / (double) SUBSTEPS;
            min = Math.min(min, pointSeg(p, a0.add(a1.subtract(a0).scale(t)), b0.add(b1.subtract(b0).scale(t))));
        }
        return min;
    }

    private static void destroy(ServerLevel lv, Vec3 p1, Vec3 p2) {
        int x0 = (int) Math.floor(Math.min(p1.x, p2.x)), x1 = (int) Math.floor(Math.max(p1.x, p2.x));
        int y0 = (int) Math.floor(Math.min(p1.y, p2.y)), y1 = (int) Math.floor(Math.max(p1.y, p2.y));
        int z0 = (int) Math.floor(Math.min(p1.z, p2.z)), z1 = (int) Math.floor(Math.max(p1.z, p2.z));
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++) {
                    BlockPos bp = new BlockPos(x, y, z);
                    if (!lv.hasChunkAt(bp) || lv.isOutsideBuildHeight(bp)) continue;
                    BlockState st = lv.getBlockState(bp);
                    if (st.isAir() || !st.getFluidState().isEmpty()) continue;
                    String id = String.valueOf(ForgeRegistries.BLOCKS.getKey(st.getBlock()));
                    if (PROTECTED.contains(id)) continue;
                    lv.destroyBlock(bp, false);   // "fill ... air destroy" with doTileDrops off: no drops
                }
    }
}
