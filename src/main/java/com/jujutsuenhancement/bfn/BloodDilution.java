package com.jujutsuenhancement.bfn;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * projectiles_particles.js (blood orb thingys): every 40 ticks an entity carrying a blood orb (property ct_particle 2..4) and every
 * ds:supernova that is in water, or under the rain with the sky above it, runs function blood/diluted_blood.
 * (The hit version, blood_dilute_singular, has no function in the addon: a no-op.)
 */
final class BloodDilution {
    private BloodDilution() {}

    static void tick(MinecraftServer server) {
        for (ServerLevel lv : server.getAllLevels()) {
            boolean raining = lv.isRaining();
            for (Entity e : lv.getAllEntities()) {
                boolean orb = false;
                if (e instanceof Player || e instanceof BfnEntity) {
                    CompoundTag pd = e.getPersistentData();
                    if (pd.contains("bfn_ct_particle")) {
                        int ct = (int) pd.getDouble("bfn_ct_particle");
                        orb = ct >= 2 && ct <= 4;
                    }
                }
                boolean supernova = e instanceof BfnEntity b && "ds:supernova".equals(b.bid());
                if (!orb && !supernova) continue;
                BlockPos p = e.blockPosition();
                boolean rainedOn = raining && lv.canSeeSky(p);
                if (e.isInWater() || rainedOn) BfnRuntime.runAs(e, "function blood/diluted_blood");
            }
        }
    }
}
