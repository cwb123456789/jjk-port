package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;

/** domain_clashing.js: the clash damage/resistance loops, ds:clash_winner, ds:standoff and ds:beamclash_seek. */
final class DomainClash {
    private DomainClash() {}

    private static final class Track {
        float health;
    }

    private static final Map<String, Track> HEALTH = new HashMap<>();
    private static final Map<String, Integer> MILESTONE = new HashMap<>(), SNEAK = new HashMap<>();
    private static final Set<String> STRENGTH = new HashSet<>();
    private static final Map<String, Long> STANDOFF_LOCK = new HashMap<>(), BEAM_LOCK = new HashMap<>();
    private static long tick;
    private static boolean installed;

    static void reset() {
        installed = false;
        HEALTH.clear();
        MILESTONE.clear();
        SNEAK.clear();
        STRENGTH.clear();
        STANDOFF_LOCK.clear();
        BEAM_LOCK.clear();
    }

    /** the always-running loops of the script (damage tracking every tick, the resistance notifier every tick) */
    static void install(McHost host, Engine eng) {
        if (installed) return;
        installed = true;
        eng.scores().addObjective("domain_resistance");
        host.addTask(() -> {
            if (!BfnRuntime.isEnabled()) return false;
            tick++;
            damage(host, eng);
            notifier(host, eng);
            return false;
        });
    }

    private static Ctx at(Ent e) {
        return new Ctx(e, e.x(), e.y(), e.z(), e.yaw(), e.pitch(), false, e.dim());
    }

    private static float health(Ent e) {
        return e.handle() instanceof LivingEntity le ? le.getHealth() : 0;
    }

    private static void damage(McHost host, Engine eng) {
        List<Ent> clashers = new ArrayList<>();
        for (int d = 0; d < 3; d++) for (Ent e : host.entities(d)) if (e.isAlive() && e.tags().contains("domainclashing")) clashers.add(e);
        if (clashers.isEmpty()) {
            HEALTH.clear();
            return;
        }
        for (Ent e : clashers) {
            float hp = health(e);
            if (hp == 0) continue;
            Track t = HEALTH.get(e.key());
            if (t == null) {
                t = new Track();
                t.health = hp;
                HEALTH.put(e.key(), t);
                continue;
            }
            if (hp < t.health) {
                int dmg = (int) Math.floor(t.health - hp);
                if (dmg > 0 && nearby(e, clashers)) {
                    Integer cur = eng.scores().get("domain_resistance", e.key());
                    eng.scores().set("domain_resistance", e.key(), Math.max(0, (cur == null ? 0 : cur) - dmg));
                }
            }
            t.health = hp;
        }
    }

    private static boolean nearby(Ent e, List<Ent> all) {
        for (Ent o : all) {
            if (o.key().equals(e.key())) continue;
            double dx = e.x() - o.x(), dy = e.y() - o.y(), dz = e.z() - o.z();
            if (dx * dx + dy * dy + dz * dz <= 2500) return true;
        }
        return false;
    }

    private static boolean commenced(McHost host, int dim) {
        for (Ent e : host.entities(dim)) if (e.typeId().equals("ds:domain_clash_main") && e.tags().contains("domain_clashing_commence")) return true;
        return false;
    }

    private static void notifier(McHost host, Engine eng) {
        if (!commenced(host, 0)) {
            MILESTONE.clear();
            SNEAK.clear();
            STRENGTH.clear();
            return;
        }
        for (int d = 0; d < 3; d++)
            for (Ent e : host.entities(d)) {
                if (!e.isPlayer() || !(e.handle() instanceof ServerPlayer p)) continue;
                String k = e.key();
                Integer res = eng.scores().get("domain_resistance", k), cap = eng.scores().get("domain_resistancecap", k);
                boolean skip = false;
                if (res != null && cap != null) {
                    if (res > cap) {
                        eng.scores().set("domain_resistance", k, cap);
                        skip = true;
                    } else {
                        int pct = cap > 0 ? (int) Math.floor((res / (double) cap) * 100) : 0;
                        int milestone = (int) Math.floor(pct / 10.0) * 10;
                        Integer last = MILESTONE.get(k);
                        if (last == null || milestone < last) {
                            MILESTONE.put(k, milestone);
                            String color = pct <= 20 ? "§c" : pct <= 50 ? "§6" : pct <= 70 ? "§e" : "§a";
                            p.sendSystemMessage(Component.literal(color).append(Component.translatable("text.domain_resistance")).append(Component.literal(pct + "%% §7(" + res + "/" + cap + ")")));
                            eng.runLine("playsound note.pling @s", at(e));
                        }
                    }
                }
                if (skip) continue;
                if (p.isShiftKeyDown()) {
                    int cur = SNEAK.getOrDefault(k, 0);
                    SNEAK.put(k, cur + 1);
                    if (cur == 100 && !STRENGTH.contains(k)) {
                        STRENGTH.add(k);
                        p.sendSystemMessage(Component.translatable("text.strengthening_barrier"));
                        eng.runLine("playsound random.levelup @s", at(e));
                    }
                    if (STRENGTH.contains(k) && cur % 5 == 0) {
                        Integer r2 = eng.scores().get("domain_resistance", k), c2 = eng.scores().get("domain_resistancecap", k);
                        if (r2 != null && c2 != null && r2 < c2) eng.scores().set("domain_resistance", k, r2 + 1);
                        else if (r2 != null && c2 != null && r2 >= c2) {
                            p.sendSystemMessage(Component.translatable("text.strengthening_done"));
                            eng.runLine("playsound random.orb @s ~ ~ ~ 0.5", at(e));
                            STRENGTH.remove(k);
                        }
                    }
                } else {
                    if (STRENGTH.contains(k)) {
                        p.sendSystemMessage(Component.translatable("text.strengthening_stopped"));
                        eng.runLine("playsound random.break @s ~ ~ ~ 0.5", at(e));
                    }
                    SNEAK.remove(k);
                    STRENGTH.remove(k);
                }
            }
    }

    // ------------------------------------------------------------------------------------------------------------ ds:clash_winner

    static void winner(McHost host, Engine eng) {
        Ent main = null;
        int dim = 0;
        for (int d = 0; d < 3 && main == null; d++)
            for (Ent e : host.entities(d))
                if (e.typeId().equals("ds:domain_clash_main") && e.tags().contains("domain_clashing_commence")) {
                    main = e;
                    dim = d;
                    break;
                }
        if (main == null) return;
        List<Ent> near = new ArrayList<>();
        for (Ent e : host.entities(dim)) {
            if (!e.tags().contains("domainclashing")) continue;
            double dx = e.x() - main.x(), dy = e.y() - main.y(), dz = e.z() - main.z();
            if (dx * dx + dy * dy + dz * dz <= 3600) near.add(e);
        }
        if (near.isEmpty() || eng.scores().objective("domain_resistance") == null) return;
        int highest = -999999;
        List<Ent> win = new ArrayList<>();
        for (Ent e : near) {
            Integer s = eng.scores().get("domain_resistance", e.key());
            if (s == null || s <= 0) continue;
            if (s > highest) {
                highest = s;
                win.clear();
                win.add(e);
            } else if (s == highest) win.add(e);
        }
        if (win.isEmpty() || highest <= 0) return;
        if (win.size() > 1) {
            if (eng.scores().objective("detect_health") != null) {
                int best = -999999;
                Ent fin = null;
                for (Ent e : win) {
                    Integer h = eng.scores().get("detect_health", e.key());
                    if (h != null && h > best) {
                        best = h;
                        fin = e;
                    }
                }
                Ent f = fin != null ? fin : win.get(0);
                win.clear();
                win.add(f);
            } else {
                Ent f = win.get(0);
                win.clear();
                win.add(f);
            }
        }
        win.get(0).tags().add("domain_winner");
    }

    // ------------------------------------------------------------------------------------------------------------ ds:standoff

    private static final double STANDOFF = 50;

    private static boolean air(ServerLevel lv, double x, double y, double z) {
        BlockPos bp = BlockPos.containing(x, Math.floor(y), z);
        if (!lv.hasChunkAt(bp) || lv.isOutsideBuildHeight(bp)) return true;
        return lv.getBlockState(bp).isAir();
    }

    private static int safeY(ServerLevel lv, double x, double startY, double z) {
        for (int o = 0; o <= 10; o++) {
            int ty = (int) Math.floor(startY) + o;
            if (air(lv, x, ty, z) && air(lv, x, ty + 1, z)) return ty;
        }
        return (int) Math.floor(startY) + 11;
    }

    private static void floor(ServerLevel lv, double x, double y, double z) {
        BlockPos bp = new BlockPos((int) Math.floor(x), (int) Math.floor(y) - 1, (int) Math.floor(z));
        if (air(lv, bp.getX(), bp.getY(), bp.getZ()) && lv.hasChunkAt(bp) && !lv.isOutsideBuildHeight(bp)) lv.setBlock(bp, Blocks.BARRIER.defaultBlockState(), 3);
    }

    private static float yawTo(double fx, double fz, double tx, double tz) {
        return (float) (-Math.atan2(tx - fx, tz - fz) * (180 / Math.PI));
    }

    static void standoff(McHost host, Engine eng, Ctx c, Ent src) {
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        List<Ent> cand = new ArrayList<>();
        for (Ent e : host.entities(c.dim())) if (e.isAlive() && e.tags().contains("opposition_face")) cand.add(e);
        if (cand.size() < 2) return;
        Ent a = null, b = null;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < cand.size(); i++)
            for (int j = i + 1; j < cand.size(); j++) {
                Ent p = cand.get(i), q = cand.get(j);
                double d = Math.sqrt(Math.pow(p.x() - q.x(), 2) + Math.pow(p.y() - q.y(), 2) + Math.pow(p.z() - q.z(), 2));
                if (d < best) {
                    best = d;
                    a = p;
                    b = q;
                }
            }
        if (a == null) return;
        String ka = a.key(), kb = b.key();
        String pair = ka.compareTo(kb) < 0 ? ka + "|" + kb : kb + "|" + ka;
        Long last = STANDOFF_LOCK.get(pair);
        if (last != null && tick - last < 5) return;
        STANDOFF_LOCK.put(pair, tick);
        boolean srcA = src.key().equals(a.key());
        Ent exec = srcA ? a : b, mover = srcA ? b : a;
        double ex = exec.x(), ey = exec.y(), ez = exec.z();
        double dx = mover.x() - ex, dz = mover.z() - ez;
        double hl = Math.sqrt(dx * dx + dz * dz);
        if (hl < 0.01) {
            dx = 1;
            dz = 0;
        } else {
            dx /= hl;
            dz /= hl;
        }
        double mx = ex + dx * STANDOFF, mz = ez + dz * STANDOFF;
        int shared = Math.max(safeY(lv, ex, ey, ez), safeY(lv, mx, ey, mz));
        double medX = (ex + mx) / 2, medZ = (ez + mz) / 2;
        floor(lv, ex, shared, ez);
        floor(lv, mx, shared, mz);
        tp(exec, ex, shared, ez, yawTo(ex, ez, mx, mz));
        tp(mover, mx, shared, mz, yawTo(mx, mz, ex, ez));
        eng.runLine(String.format(Locale.ROOT, "summon ds:clash_median %.3f %.3f %.3f", medX, (double) shared, medZ), new Ctx(null, 0, 0, 0, 0, 0, false, c.dim()));
    }

    private static void tp(Ent e, double x, double y, double z, float yaw) {
        Object h = e.handle();
        if (h instanceof ServerPlayer sp) sp.teleportTo((ServerLevel) sp.level(), x, y, z, yaw, 0);
        else if (h instanceof Entity en) {
            en.moveTo(x, y, z, yaw, 0);
            en.setDeltaMovement(0, 0, 0);
        }
    }

    // ------------------------------------------------------------------------------------------------------------ ds:beamclash_seek

    private static boolean charge(Ent e, Integer move) {
        if (move == null) return false;
        if (e.tags().contains("blood_beam")) return move >= 34 && move <= 61;
        if (e.tags().contains("light_beam")) return move >= 54 && move <= 101;
        return move >= 65 && move <= 120;
    }

    static void beamSeek(McHost host, Engine eng, Ctx c, Ent src) {
        List<Ent> cand = new ArrayList<>();
        for (Ent e : host.entities(c.dim())) {
            if (!e.isAlive() || e.key().equals(src.key()) || !e.tags().contains("gbclash_seeking")) continue;
            if (e.tags().contains("gbclash_locked") || e.tags().contains("opposition_face")) continue;
            double dx = e.x() - src.x(), dy = e.y() - src.y(), dz = e.z() - src.z();
            if (dx * dx + dy * dy + dz * dz <= 3600) cand.add(e);
        }
        if (cand.isEmpty()) return;
        boolean srcBlood = src.tags().contains("blood_beam");
        Ent partner = null;
        double best = Double.MAX_VALUE;
        for (Ent e : cand) {
            if (!charge(e, eng.scores().get("move", e.key()))) continue;
            double dx = e.x() - src.x(), dy = e.y() - src.y(), dz = e.z() - src.z();
            double d = dx * dx + dy * dy + dz * dz;
            if (d < best) {
                best = d;
                partner = e;
            }
        }
        if (partner == null) return;
        String ka = src.key(), kb = partner.key();
        String pair = ka.compareTo(kb) < 0 ? ka + "|" + kb : kb + "|" + ka;
        Long last = BEAM_LOCK.get(pair);
        if (last != null && tick - last < 5) return;
        BEAM_LOCK.put(pair, tick);

        src.tags().add("gbclash_locked");
        src.tags().add("opposition_face");
        src.tags().add("beamclash1");
        src.tags().remove("gbclash_seeking");
        if (srcBlood) src.tags().add("blood_beam");
        boolean pBlood = partner.tags().contains("blood_beam");
        partner.tags().add("gbclash_locked");
        partner.tags().add("opposition_face");
        partner.tags().add("beamclash2");
        partner.tags().remove("gbclash_seeking");
        if (pBlood) partner.tags().add("blood_beam");
        eng.scores().set("move", src.key(), 1007);
        eng.scores().set("move", partner.key(), 1007);

        for (Ent e : host.entities(c.dim())) {
            double dx = e.x() - src.x(), dy = e.y() - src.y(), dz = e.z() - src.z();
            if (dx * dx + dy * dy + dz * dz > 4900) continue;
            Integer cd = eng.scores().get("domainCD", e.key());
            if (cd != null && cd == 0) eng.scores().set("domainCD", e.key(), 50);
        }
        eng.runLine("camera @e[r=60,type=player,tag=opposition_face] fade time 0 0.1 0.1 color 0 0 0", at(src));
        eng.runLine("camera @e[r=60,type=player,tag=opposition_face] fade time 0 0.1 0.1 color 0 0 0", at(partner));
        for (Ent e : new Ent[] {src, partner}) {
            String t = e.typeId();
            if ((t.equals("ds:ryu_ishigori") || t.equals("ds:modulo_yuji") || t.equals("ds:dabura")) && e.handle() instanceof Entity h) BedrockEntities.fire(h, "gbclash_start", null);
        }
        Ent caller = src.typeId().equals("player") ? src : partner.typeId().equals("player") ? partner : src;
        standoff(host, eng, at(caller), caller);
    }
}
