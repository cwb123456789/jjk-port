package com.jujutsuenhancement.bfn;

import com.jujutsuenhancement.JujutsuEnhancement;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The damage rules of the add-on's scripts (small_techniques.js, index.js entityHurt): inversion absorption, miracle lethal saves, the
 * failed domain upholding at 100+ damage; and the miracle grant loop. Bedrock's {@code damage} of the hurt event is the final damage
 * (after armor), which is {@link LivingDamageEvent}'s amount. Only while the engine is on.
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DamageRules {
    private DamageRules() {}

    private static double map(double v, double inMin, double inMax, double outMin, double outMax) {
        if (inMax <= inMin) return outMin;
        double t = Math.min(Math.max((v - inMin) / (inMax - inMin), 0), 1);
        return outMin + (outMax - outMin) * t;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDamage(LivingDamageEvent ev) {
        if (!BfnRuntime.isEnabled()) return;
        LivingEntity e = ev.getEntity();
        if (e.level().isClientSide) return;
        Scores sc = BfnRuntime.scoresOrNull();
        if (sc == null) return;
        McEnt me = new McEnt(e, McHost.dimOf(e.level()));
        String key = me.key();
        double scale = e instanceof ServerPlayer p ? CoreLoops.healthScale(p) : 1.0;
        double dmg = ev.getAmount() * scale;
        double orig = dmg;
        Set<String> tags = e.getTags();

        // ---- before: inversion (small_techniques.js)
        if (tags.contains("inversion") && dmg >= 5) {
            int cap = Math.min(Math.max(get(sc, "EnergyCap", key), 0), 10000);
            double t = cap / 10000.0;
            double threshold = 300 + (1000 - 300) * t;
            double outCap = 90 + (110 - 90) * t;
            double fin = dmg;
            if (dmg <= threshold) fin = map(dmg, 5, threshold, outCap, 10);
            double absorbed = Math.abs(dmg - fin);
            dmg = fin;
            final double ep = map(fin, 10, outCap, 0.6, 1.8);
            final double dp = map(absorbed, 0, threshold, 0.6, 2.0);
            BfnRuntime.afterTicks(1, () -> {
                if (e.isRemoved()) return;
                BfnRuntime.runAs(e, "playsound random.explode @a ~ ~ ~ 0.3 " + ep);
                BfnRuntime.runAs(e, "playsound mob.distort3 @a ~ ~ ~ 0.3 " + dp);
                BfnRuntime.runAs(e, "particle ds:inversion ~ ~ ~");
            });
        }

        // ---- before: miracles, a lethal hit leaves 1 HP
        if (dmg > 0 && tags.contains("miracles") && !tags.contains("nocts") && get(sc, "Evasive", key) < 1 && get(sc, "miracles", key) >= 1) {
            double cur = e.getHealth() * scale;
            if (dmg >= cur) {
                dmg = Math.max(cur - 1, 0);
                BfnRuntime.afterTicks(1, () -> miracleSave(e, key));
            }
        }

        if (dmg != orig) ev.setAmount((float) (dmg / scale));

        // ---- after: a domain that is upheld fails at 100+ damage
        if (dmg >= 100 && get(sc, "domainactive", key) >= 1) {
            BfnRuntime.afterTicks(1, () -> {
                Scores s = BfnRuntime.scoresOrNull();
                if (s == null) return;
                s.set("domainactive", key, 0);
                if (e instanceof ServerPlayer) BfnRuntime.runAs(e, "tellraw @s {\"rawtext\":[{\"translate\":\"text.failed_upholdDE\"}]}");
                BfnRuntime.runAs(e, "particle ds:blood_hit ~ ~1 ~");
                BfnRuntime.runAs(e, "execute as @e[tag=DomainExpansion,r=100] at @s run scoreboard players set @s Deleter 31");
                BfnRuntime.runAs(e, "execute as @e[tag=DomainExpansion,r=100] at @s run function domain_end");
            });
        }
    }

    private static int get(Scores sc, String o, String k) {
        Integer v = sc.get(o, k);
        return v == null ? 0 : v;
    }

    private static void miracleSave(LivingEntity e, String key) {
        Scores sc = BfnRuntime.scoresOrNull();
        if (sc == null || e.isRemoved()) return;
        int left = get(sc, "miracles", key) - 1;
        sc.set("miracles", key, left);
        syncFace(e, left);
        sc.set("Evasive", key, 21);
        sc.set("detect_health", key, 6);
        sc.set("Frames", key, 40);
        double scale = e instanceof ServerPlayer p ? CoreLoops.healthScale(p) : 1.0;
        e.heal((float) (32 / scale));
        BfnRuntime.runAs(e, "particle ds:miracles ~ ~ ~");
        BfnRuntime.runAs(e, "playsound random.orb @s ~ ~ ~ 9999 1.5 9999");
        if (e instanceof ServerPlayer) BfnRuntime.runAs(e, "tellraw @s {\"rawtext\":[{\"translate\":\"text.save.miracles\"}]}");
    }

    /** ct_face follows the miracle count (events miracle0..miracle6) */
    private static void syncFace(Entity e, int n) {
        BedrockEntities.fire(e, "miracle" + Math.min(Math.max(n, 0), 6), null);
    }

    /** every 200 ticks each entity with the tag miracles (not nocts) gets one with 1/50 */
    static void grantLoop(McHost host, Scores sc) {
        for (int dim = 0; dim < 3; dim++) {
            for (Ent en : toList(host.entities(dim))) {
                if (!(en instanceof McEnt m) || m.e.isRemoved()) continue;
                Set<String> tags = m.e.getTags();
                if (!tags.contains("miracles") || tags.contains("nocts")) continue;
                if (ThreadLocalRandom.current().nextDouble() >= 1.0 / 50) continue;
                String key = m.key();
                for (String c : new String[] {"fill ~33 ~1 ~33 ~-33 ~-1 ~-33 stone replace diamond_ore", "fill ~33 ~1 ~33 ~-33 ~-1 ~-33 stone replace emerald_ore",
                        "fill ~33 ~1 ~33 ~-33 ~-1 ~-33 netherrack replace ancient_debris", "fill ~15 ~15 ~15 ~-15 ~-15 ~-15 stone replace diamond_ore",
                        "fill ~15 ~15 ~15 ~-15 ~-15 ~-15 stone replace emerald_ore", "fill ~15 ~15 ~15 ~-15 ~-15 ~-15 netherrack replace ancient_debris"}) {
                    BfnRuntime.runAs(m.e, c);
                }
                sc.set("chance", key, 0);
                if (m.e instanceof ServerPlayer) {
                    BfnRuntime.runAs(m.e, "playsound random.orb @s ~ ~ ~ 9999 0.5 9999");
                    BfnRuntime.runAs(m.e, "tellraw @s {\"rawtext\":[{\"translate\":\"text.add.miracles\"}]}");
                }
                int n = Math.min(get(sc, "miracles", key) + 1, 6);
                sc.set("miracles", key, n);
                syncFace(m.e, n);
            }
        }
    }

    private static java.util.List<Ent> toList(Iterable<? extends Ent> it) {
        java.util.List<Ent> l = new java.util.ArrayList<>();
        for (Ent x : it) l.add(x);
        return l;
    }
}
