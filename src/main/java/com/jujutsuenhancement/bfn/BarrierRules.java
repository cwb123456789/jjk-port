package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** index.js barrierTeleport (every 80 ticks): a barrier_outside entity follows the domain projectile that has the same id (x/z only). */
final class BarrierRules {
    private BarrierRules() {}

    static void tick(McHost host, MinecraftServer server) {
        Scores sc = host.scores();
        if (sc.objective("barrierID") == null || sc.objective("domainID") == null) return;
        List<Entity> barriers = new ArrayList<>();
        List<Entity> domains = new ArrayList<>();
        for (ServerLevel lv : server.getAllLevels()) {
            int dim = McHost.dimOf(lv);
            for (Entity e : lv.getAllEntities()) {
                if (!(e instanceof BfnEntity)) continue;
                McEnt m = new McEnt(e, dim);
                List<String> fam = McHost.families(m);
                if (fam.contains("barrier_outside") && score(sc, "barrierID", m) >= 1) barriers.add(e);
                if (fam.contains("projectile") && score(sc, "domainID", m) >= 1) domains.add(e);
            }
        }
        if (barriers.isEmpty() || domains.isEmpty()) return;
        for (Entity b : barriers) {
            if (!b.isAlive()) continue;
            int bid = score(sc, "barrierID", new McEnt(b, McHost.dimOf(b.level())));
            for (Entity d : domains) {
                if (!d.isAlive()) continue;
                int did = score(sc, "domainID", new McEnt(d, McHost.dimOf(d.level())));
                if (bid == did && bid != 0) b.teleportTo(d.getX(), b.getY(), d.getZ());
            }
        }
    }

    private static int score(Scores sc, String obj, McEnt m) {
        Integer v = sc.get(obj, m.key());
        return v == null ? 0 : v;
    }
}
