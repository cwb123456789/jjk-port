package com.jujutsuenhancement.bfn;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * prison_realm_isolation.js: while a non-player entity carrying the tag {@code prison_realm_trapped} exists, no other entity of its type may
 * exist (the others are removed without death or drops, and so is anything of that type that spawns later). Sorcerers, shikigami, familiars,
 * barrier / motionless things and the low grade curses are exempt. The script checks every second and on {@code scriptevent ds:prison_realm_check}.
 */
final class PrisonIsolation {
    private static final String TRAP_TAG = "prison_realm_trapped";
    private static final Set<String> EXEMPT_TYPES = Set.of("ds:finger_bearer", "ds:faceless_sorcerer", "ds:sorcerer_male", "ds:sorcerer_female",
            "ds:sorcerer_male_grade1", "ds:sorcerer_female_grade1", "ds:sorcerer_male_grade2", "ds:sorcerer_female_grade2");
    private static final List<String> EXEMPT_GRADES = List.of("grade1", "grade2", "grade3", "grade4");

    /** type id -> the entity holding the isolation for it */
    private static final Map<String, UUID> RESTRICTED = new HashMap<>();
    private static int tick;

    private PrisonIsolation() {}

    private static boolean exempt(McEnt m) {
        if (m.e.isRemoved()) return true;
        if (EXEMPT_TYPES.contains(m.typeId())) return true;
        List<String> fam = m.families();
        if (fam.contains("10s_shikigami") || fam.contains("familiar") || fam.contains("barrier_outside") || fam.contains("motionless")) return true;
        if (fam.contains("purecurse")) for (String g : EXEMPT_GRADES) if (fam.contains(g)) return true;
        return false;
    }

    static void tick(MinecraftServer server) {
        tick++;
        // the safety net of the script (1 s); the spawn rule of the script is covered by a short sweep while a type is restricted
        if (tick % 20 == 0) check(server);
        else if (!RESTRICTED.isEmpty() && tick % 4 == 0) enforce(server);
    }

    /** scriptevent ds:prison_realm_check */
    static void check(MinecraftServer server) {
        Set<String> active = new HashSet<>();
        for (ServerLevel lv : server.getAllLevels()) {
            for (Entity e : lv.getAllEntities()) {
                if (e instanceof Player || !e.getTags().contains(TRAP_TAG)) continue;
                McEnt m = new McEnt(e, McHost.dimOf(lv));
                if (exempt(m)) continue;
                String type = m.typeId();
                active.add(type);
                if (!e.getUUID().equals(RESTRICTED.get(type))) {
                    RESTRICTED.put(type, e.getUUID());
                    sweep(server, type, e.getUUID());
                }
            }
        }
        RESTRICTED.keySet().retainAll(active);
    }

    private static void sweep(MinecraftServer server, String type, UUID keep) {
        for (ServerLevel lv : server.getAllLevels()) {
            for (Entity e : lv.getAllEntities()) {
                if (e instanceof Player || e.getUUID().equals(keep)) continue;
                McEnt m = new McEnt(e, McHost.dimOf(lv));
                if (m.typeId().equals(type) && !exempt(m)) e.discard();
            }
        }
    }

    private static void enforce(MinecraftServer server) {
        for (Map.Entry<String, UUID> r : new HashMap<>(RESTRICTED).entrySet()) sweep(server, r.getKey(), r.getValue());
    }
}
