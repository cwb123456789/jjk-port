package com.jujutsuenhancement.bfn;

import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/**
 * index.js scriptevent "ds:tpdown <radius>": the domain interior (a platform at height 301) is emptied. Every entity within the radius of the
 * point (source x, 301, source z) is dropped back to the source's height, or, when that does not get it far from the platform, to the source.
 */
final class Tpdown {
    private static final Set<String> TYPES = Set.of("minecraft:item", "minecraft:arrow", "minecraft:xp_orb", "minecraft:fireball", "minecraft:dragon_fireball", "minecraft:small_fireball",
            "minecraft:fireworks_rocket", "minecraft:fishing_hook", "minecraft:xp_bottle", "minecraft:lightning_bolt", "minecraft:splash_potion", "minecraft:lingering_potion",
            "minecraft:area_effect_cloud", "minecraft:snowball", "minecraft:egg", "minecraft:falling_block", "ds:lapse_explode", "ds:red_reversal", "ds:hollow_nuke", "ds:limitless_explosion",
            "ds:pressure", "ds:energy_explosion", "ds:massive_bomb", "ds:shrine_dmg", "ds:pachinko_impact1", "ds:bolt_explode", "ds:shikigami_impact", "ds:oxrushex", "ds:gojo_knockback",
            "gg:impact_frame", "ds:clash_starting");
    private static final Set<String> FAMILIES = Set.of("despawncito", "disappear", "barrier", "domain_clasher");

    private Tpdown() {}

    static void run(McHost host, Entity src, List<String> args) {
        if (!(src.level() instanceof ServerLevel lv)) return;
        BarrierRules.tick(host, lv.getServer());
        BfnRuntime.runAs(src, "event entity @s ds:disappear1");
        double radius = args.isEmpty() ? 0 : Double.parseDouble(args.get(0));
        double sx = src.getX(), sy = src.getY(), sz = src.getZ();
        double cy = 301;
        AABB box = new AABB(sx - radius, cy - radius, sz - radius, sx + radius, cy + radius, sz + radius);
        int dim = McHost.dimOf(lv);
        for (Entity e : lv.getEntities((Entity) null, box, x -> true)) {
            double dx = e.getX() - sx, dy = e.getY() - cy, dz = e.getZ() - sz;
            if (dx * dx + dy * dy + dz * dz > radius * radius) continue;
            McEnt m = new McEnt(e, dim);
            if (TYPES.contains(m.typeId()) || e.getTags().contains("DomainExpansion")) continue;
            boolean skip = false;
            for (String f : McHost.families(m)) if (FAMILIES.contains(f)) skip = true;
            if (skip) continue;
            // runTeleport: the first command moves it; it stops once the entity is 50 or more blocks from the platform height.
            // (The two spreadplayers lines of the script pass "@s <height>" where Bedrock wants the height before the victim, so they never run.)
            double y = sy + (Math.max(e.getY(), 301) - 300.8);
            move(e, e.getX(), y, e.getZ());
            if (Math.abs(y - 301) >= 50) continue;
            move(e, sx, sy, sz);
        }
    }

    private static void move(Entity e, double x, double y, double z) {
        if (e instanceof ServerPlayer sp) sp.teleportTo((ServerLevel) sp.level(), x, y, z, sp.getYRot(), sp.getXRot());
        else e.moveTo(x, y, z, e.getYRot(), e.getXRot());
    }
}
