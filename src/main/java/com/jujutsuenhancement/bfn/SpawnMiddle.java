package com.jujutsuenhancement.bfn;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** {@code scriptevent ds:spawn_middle "tag" "mob" "nametag"}: spawns the mob at the centre of every entity carrying the tag (index.js spawnMiddle). */
final class SpawnMiddle {
    private SpawnMiddle() {}

    private static final double MAX_RADIUS = 33;
    private static final int COOLDOWN_TICKS = 2;
    private static final Map<String, Long> COOLDOWNS = new HashMap<>();

    static void run(McHost host, Engine eng, Ctx c, Entity src, List<String> args) {
        if (args.size() < 3) return;
        String tag = args.get(0), mob = args.get(1), name = args.get(2);
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        long now = lv.getGameTime();
        Long last = COOLDOWNS.get(name);
        if (last != null && now - last < COOLDOWN_TICKS) return;

        List<Ent> tagged = new ArrayList<>();
        for (Ent en : host.entities(c.dim())) {
            if (en.nameTag().equals(name)) return;   // a mob with that nametag already exists
            if (en.isAlive() && en.tags().contains(tag)) tagged.add(en);
        }
        if (tagged.isEmpty()) return;
        for (int i = 0; i < tagged.size(); i++)
            for (int j = i + 1; j < tagged.size(); j++) {
                double dx = tagged.get(i).x() - tagged.get(j).x(), dy = tagged.get(i).y() - tagged.get(j).y(), dz = tagged.get(i).z() - tagged.get(j).z();
                if (Math.sqrt(dx * dx + dy * dy + dz * dz) > MAX_RADIUS) return;
            }
        double sx = 0, sy = 0, sz = 0;
        for (Ent en : tagged) {
            sx += en.x();
            sy += en.y();
            sz += en.z();
        }
        int n = tagged.size();
        Entity e = BedrockEntities.create(lv, mob);
        if (e == null) return;
        e.moveTo(sx / n, sy / n, sz / n, 0, 0);
        e.setCustomName(net.minecraft.network.chat.Component.literal(name));
        lv.addFreshEntity(e);
        host.track(e, c.dim());
        BedrockEntities.start(e, null);
        COOLDOWNS.put(name, now);
        if (mob.equals("ds:clash_starting")) {
            String sk = new McEnt(src, c.dim()).key();
            Integer id = eng.scores().get("uniqueid", sk);
            if (id == null || id == 0) {
                eng.runFunction("uniqueid", c);
                id = eng.scores().get("uniqueid", sk);
            }
            if (id != null && id != 0) eng.scores().set("projectileID", new McEnt(e, c.dim()).key(), id);
        }
        if (COOLDOWNS.size() > 64) COOLDOWNS.values().removeIf(t -> now - t > 200);
    }
}
