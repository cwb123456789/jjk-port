package com.jujutsuenhancement.bfn;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * projectiles_particles.js ds:counter_projectile [radius:12] [time:20] [rotate:4]: for 2 ticks every projectile (family projectile, Deleter >= 1,
 * no DomainExpansion / not_projectile / own counter tag) in the radius is caught; it is then killed (despawn mode) or orbits the caster (rotate mode)
 * and after the hold time - once the caster may fire (sky_counter: move 15..25) - a copy flies back, 1.5 blocks per tick, at the nearest enemy.
 */
final class CounterProjectile {
    private CounterProjectile() {}

    private static final Set<UUID> CAPTURED = new HashSet<>();
    private static final Set<String> IGNORED = Set.of("ds:granite_beam");
    private static final Set<String> NO_FIRE = Set.of("ds:body_repel_max1", "ds:body_repel_max2");

    private static int score(Entity e, String obj) {
        Scores s = BfnRuntime.scoresOrNull();
        if (s == null || s.objective(obj) == null) return Integer.MIN_VALUE;
        Integer v = s.get(obj, new McEnt(e, McHost.dimOf(e.level())).key());
        return v == null ? Integer.MIN_VALUE : v;
    }

    private static void setScore(Entity e, String obj, int v) {
        Scores s = BfnRuntime.scoresOrNull();
        if (s == null) return;
        if (s.objective(obj) == null) s.addObjective(obj);
        s.set(obj, new McEnt(e, McHost.dimOf(e.level())).key(), v);
    }

    private static boolean canFireNow(Entity source) {
        if (source.isRemoved()) return false;
        if (!source.getTags().contains("sky_counter")) return true;
        int mv = score(source, "move");
        return mv != Integer.MIN_VALUE && mv >= 15 && mv <= 25;
    }

    private static boolean valid(Entity e, String sourceTag) {
        if (e == null || e.isRemoved() || e instanceof Player) return false;
        if (!(e instanceof BfnEntity b)) return false;
        var d = b.def();
        if (d == null) return false;
        List<String> fam = BedrockEntities.families(b, d);
        if (!fam.contains("projectile") || fam.contains("domain")) return false;
        if (IGNORED.contains(McEnt.bedrockId(e))) return false;
        var tags = e.getTags();
        if (tags.contains("DomainExpansion") || tags.contains("not_projectile") || tags.contains(sourceTag)) return false;
        int del = score(e, "Deleter");
        return del != Integer.MIN_VALUE && del >= 1;
    }

    private static Entity nearestDetect(Entity source) {
        Entity best = null;
        double bd = Double.MAX_VALUE;
        for (Entity c : source.level().getEntities(source, source.getBoundingBox().inflate(80))) {
            if (c.isRemoved()) continue;
            int s = score(c, "detect_health");
            if (s == Integer.MIN_VALUE || s < 1) continue;
            double d = c.position().distanceTo(source.position());
            if (d > 80) continue;
            if (d < bd) {
                bd = d;
                best = c;
            }
        }
        return best;
    }

    private static Vec3 norm(Vec3 v) {
        double l = v.length();
        return l == 0 ? new Vec3(0, 0, 1) : v.scale(1 / l);
    }

    private record Data(String type, String name, List<String> tags, int deleter, Vec3 fireDir) {}

    static void run(McHost host, Entity source, List<String> a) {
        if (!(source.level() instanceof ServerLevel lv)) return;
        double radius = 12;
        int time = 20;
        Double rotate = null;
        for (String p : a) {
            try {
                if (p.startsWith("radius:")) radius = nz(Double.parseDouble(p.split(":")[1]), 12);
                else if (p.startsWith("time:")) time = (int) nz(Double.parseDouble(p.split(":")[1]), 20);
                else if (p.startsWith("rotate:")) rotate = nz(Double.parseDouble(p.split(":")[1]), 4);
            } catch (NumberFormatException e) {
                if (p.startsWith("radius:")) radius = 12;
                else if (p.startsWith("time:")) time = 20;
                else if (p.startsWith("rotate:")) rotate = 4.0;
            }
        }
        final double rad = radius, rot = rotate == null ? 0 : rotate;
        final int hold = time;
        final boolean rotateMode = rotate != null;
        final String sourceTag = "cnt_" + source.getUUID().toString().replaceAll("[^a-zA-Z0-9]", "");
        final int[] scan = {0};
        host.addTask(() -> {
            if (++scan[0] > 2 || source.isRemoved()) return true;
            for (Entity e : lv.getEntities(source, source.getBoundingBox().inflate(rad))) {
                if (e.distanceTo(source) > rad || e == source) continue;
                if (CAPTURED.contains(e.getUUID()) || !valid(e, sourceTag)) continue;
                CAPTURED.add(e.getUUID());
                Vec3 fd = null;
                if (source instanceof Player) fd = source.getLookAngle();
                else {
                    Entity t = nearestDetect(source);
                    if (t != null) fd = norm(t.position().subtract(source.position()));
                }
                Data data = new Data(McEnt.bedrockId(e), e.hasCustomName() ? e.getCustomName().getString() : "", List.copyOf(e.getTags()),
                        Math.max(0, score(e, "Deleter")), fd);
                // the "<name>TRG" companions of the caught projectile are killed
                if (!data.name().isEmpty()) {
                    for (Entity c : lv.getEntities(source, source.getBoundingBox().inflate(80))) {
                        if (c.hasCustomName() && c.getCustomName().getString().equals(data.name() + "TRG")) c.discard();
                    }
                }
                if (rotateMode) orbit(host, source, e, data, rot, hold, sourceTag);
                else {
                    e.discard();
                    final int[] waited = {0};
                    final UUID id = e.getUUID();
                    host.addTask(() -> {
                        waited[0]++;
                        if (waited[0] > 600) {
                            CAPTURED.remove(id);
                            return true;
                        }
                        if (waited[0] < hold || !canFireNow(source)) return false;
                        if (!source.isRemoved() && !NO_FIRE.contains(data.type())) fireBack(host, source, data, sourceTag);
                        CAPTURED.remove(id);
                        return true;
                    });
                }
            }
            return false;
        });
    }

    private static double nz(double v, double d) {
        return v == 0 || Double.isNaN(v) ? d : v;
    }

    private static void orbit(McHost host, Entity source, Entity e, Data data, double radius, int hold, String sourceTag) {
        final double speed = (2 * Math.PI * 2) / hold;
        final double[] angle = {Math.random() * Math.PI * 2};
        final int[] t = {0};
        final UUID id = e.getUUID();
        host.addTask(() -> {
            if (source.isRemoved() || e.isRemoved()) {
                CAPTURED.remove(id);
                return true;
            }
            angle[0] += speed;
            t[0]++;
            e.teleportTo(source.getX() + Math.cos(angle[0]) * radius, source.getY() + 1.0 + Math.sin(t[0] * 0.05) * 0.6, source.getZ() + Math.sin(angle[0]) * radius);
            setScore(e, "Deleter", Math.max(0, score(e, "Deleter")) + 2);
            if (t[0] >= hold && canFireNow(source)) {
                e.discard();
                if (!NO_FIRE.contains(data.type())) fireBack(host, source, data, sourceTag);
                CAPTURED.remove(id);
                return true;
            }
            return false;
        });
    }

    private static void fireBack(McHost host, Entity source, Data data, String sourceTag) {
        if (!(source.level() instanceof ServerLevel lv)) return;
        Vec3 fd = data.fireDir();
        if (!(source instanceof Player)) {
            Entity t = nearestDetect(source);
            if (t != null) fd = norm(t.position().subtract(source.position()));
            else if (fd == null) {
                Vec3 v = source.getDeltaMovement();
                if (v.length() > 0.01) fd = norm(v);
            }
        }
        if (fd == null) return;
        final Vec3 dir = fd;
        Entity p = BedrockEntities.create(lv, data.type());
        if (p == null) return;
        p.moveTo(source.getX() + dir.x * 1.5, source.getY() + 1.0, source.getZ() + dir.z * 1.5, 0, 0);
        if (!data.name().isEmpty()) p.setCustomName(net.minecraft.network.chat.Component.literal(data.name()));
        lv.addFreshEntity(p);
        host.track(p, McHost.dimOf(lv));
        BedrockEntities.start(p, null);
        for (String tag : data.tags()) {
            if (tag.equals("DomainExpansion") || tag.equals("domain")) continue;
            p.addTag(tag);
        }
        p.addTag(sourceTag);
        p.addTag("Countered");
        setScore(p, "Deleter", data.deleter() + 20);
        final float yaw = (float) (Math.atan2(-dir.x, dir.z) * (180 / Math.PI));
        final float pitch = (float) (Math.asin(Math.max(-1, Math.min(1, -dir.y))) * (180 / Math.PI));
        host.addTask(() -> {
            if (p.isRemoved() || p.getTags().contains("stop_moving")) return true;
            p.teleportTo(p.getX() + dir.x * 1.5, p.getY() + dir.y * 1.5, p.getZ() + dir.z * 1.5);
            p.setYRot(yaw);
            p.setXRot(pitch);
            return false;
        });
    }
}
