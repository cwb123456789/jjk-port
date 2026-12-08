package com.jujutsuenhancement.bfn;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;

/** gamerule / time / weather / tickingarea of the add-on's functions (the world side effects Bedrock has and the engine used to ignore). */
final class WorldCmds {
    private WorldCmds() {}

    /** {@code gamerule <rule> <value>} for the rules Java has an equivalent of */
    static void gamerule(McHost host, List<String> a) {
        if (a.size() < 2) return;
        boolean v = a.get(1).equals("true");
        GameRules.Key<GameRules.BooleanValue> k = switch (a.get(0).toLowerCase()) {
            case "mobgriefing" -> GameRules.RULE_MOBGRIEFING;
            case "falldamage" -> GameRules.RULE_FALL_DAMAGE;
            case "domobspawning" -> GameRules.RULE_DOMOBSPAWNING;
            case "dodaylightcycle" -> GameRules.RULE_DAYLIGHT;
            case "doimmediaterespawn" -> GameRules.RULE_DO_IMMEDIATE_RESPAWN;
            case "dotiledrops" -> GameRules.RULE_DOBLOCKDROPS;
            case "sendcommandfeedback" -> GameRules.RULE_SENDCOMMANDFEEDBACK;
            case "commandblockoutput" -> GameRules.RULE_COMMANDBLOCKOUTPUT;
            case "keepinventory" -> GameRules.RULE_KEEPINVENTORY;
            case "doweathercycle" -> GameRules.RULE_WEATHER_CYCLE;
            case "dofiretick" -> GameRules.RULE_DOFIRETICK;
            case "domobloot" -> GameRules.RULE_DOMOBLOOT;
            default -> null;
        };
        if (k != null) host.server.getGameRules().getRule(k).set(v, host.server);
    }

    /** {@code time set <word|ticks>} (Bedrock: day 1000, noon 6000, sunset 12000, night 13000, midnight 18000, sunrise 23000) */
    static void time(McHost host, int dim, List<String> a) {
        if (a.size() < 2 || !a.get(0).equals("set")) return;
        long t;
        switch (a.get(1)) {
            case "day" -> t = 1000;
            case "noon" -> t = 6000;
            case "sunset" -> t = 12000;
            case "night" -> t = 13000;
            case "midnight" -> t = 18000;
            case "sunrise" -> t = 23000;
            default -> {
                try { t = Long.parseLong(a.get(1)); } catch (NumberFormatException ex) { return; }
            }
        }
        ServerLevel lv = host.level(dim);
        if (lv != null) lv.setDayTime(t);
    }

    /** {@code weather clear|rain|thunder [duration]} */
    static void weather(McHost host, int dim, List<String> a) {
        if (a.isEmpty()) return;
        ServerLevel lv = host.level(dim);
        if (lv == null) return;
        int dur = a.size() > 1 ? (int) (Double.parseDouble(a.get(1)) * 20) : 6000;
        switch (a.get(0)) {
            case "clear" -> lv.setWeatherParameters(dur, 0, false, false);
            case "rain" -> lv.setWeatherParameters(0, dur, true, false);
            case "thunder" -> lv.setWeatherParameters(0, dur, true, true);
            default -> { }
        }
    }

    // ---------------------------------------------------------------------------------------------------------- ticking areas

    private static final Map<String, Object[]> AREAS = new HashMap<>();   // name -> {ServerLevel, long[] chunks}
    private static final int MAX_CHUNKS = 100, LIFETIME = 20 * 60 * 20;

    /** {@code tickingarea add [circle] x y z (x2 y2 z2 | radius) name} / {@code tickingarea remove name}: keep the chunks loaded */
    static void tickingArea(McHost host, Engine eng, Ctx c, List<String> a) {
        if (a.size() < 2) return;
        if (a.get(0).equals("remove")) {
            remove(a.get(1));
            return;
        }
        if (!a.get(0).equals("add")) return;
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        int i = 1;
        boolean circle = a.get(i).equals("circle");
        if (circle) i++;
        int[] nx = new int[1];
        double[] p1 = eng.resolve(Coords.read(a, i, nx), c);
        int minX, minZ, maxX, maxZ;
        String name;
        if (circle) {
            double r = Double.parseDouble(a.get(nx[0]));
            name = a.size() > nx[0] + 1 ? a.get(nx[0] + 1) : "area";
            minX = (int) Math.floor(p1[0] - r) >> 4;
            maxX = (int) Math.floor(p1[0] + r) >> 4;
            minZ = (int) Math.floor(p1[2] - r) >> 4;
            maxZ = (int) Math.floor(p1[2] + r) >> 4;
        } else {
            double[] p2 = eng.resolve(Coords.read(a, nx[0], nx), c);
            name = a.size() > nx[0] ? a.get(nx[0]) : "area";
            minX = (int) Math.floor(Math.min(p1[0], p2[0])) >> 4;
            maxX = (int) Math.floor(Math.max(p1[0], p2[0])) >> 4;
            minZ = (int) Math.floor(Math.min(p1[2], p2[2])) >> 4;
            maxZ = (int) Math.floor(Math.max(p1[2], p2[2])) >> 4;
        }
        remove(name);
        int n = (maxX - minX + 1) * (maxZ - minZ + 1);
        if (n <= 0 || n > MAX_CHUNKS) return;
        long[] chunks = new long[n];
        int k = 0;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            chunks[k++] = ChunkPos.asLong(x, z);
            lv.setChunkForced(x, z, true);
        }
        Object[] rec = {lv, chunks};
        AREAS.put(name, rec);
        final int[] left = {LIFETIME};
        host.addTask(() -> {   // never keep chunks forever when the function that should remove the area never runs
            if (AREAS.get(name) != rec) return true;
            if (--left[0] > 0) return false;
            remove(name);
            return true;
        });
    }

    private static void remove(String name) {
        Object[] rec = AREAS.remove(name);
        if (rec == null) return;
        ServerLevel lv = (ServerLevel) rec[0];
        for (long ch : (long[]) rec[1]) {
            boolean other = false;
            for (Object[] o : AREAS.values()) if (o[0] == lv) for (long x : (long[]) o[1]) if (x == ch) other = true;
            if (!other) lv.setChunkForced(ChunkPos.getX(ch), ChunkPos.getZ(ch), false);
        }
    }

    /** server stop: the forced chunks are saved with the world, so release them */
    static void clearAll() {
        for (String n : List.copyOf(AREAS.keySet())) remove(n);
    }
}
