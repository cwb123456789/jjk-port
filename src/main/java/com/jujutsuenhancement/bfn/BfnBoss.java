package com.jujutsuenhancement.bfn;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

/**
 * {@code minecraft:boss} of the Bedrock entities: a boss bar with the entity's name and health, shown to the players within {@code hud_range}
 * (Bedrock's boss bar is the purple progress bar).
 */
final class BfnBoss {
    private static final Map<UUID, ServerBossEvent> BARS = new HashMap<>();

    private BfnBoss() {}

    static void tick(BfnEntity e, JsonObject def) {
        JsonElement c = BedrockEntities.component(e, def, "minecraft:boss");
        if (c == null || !c.isJsonObject()) {
            clear(e);
            return;
        }
        JsonObject b = c.getAsJsonObject();
        double range = b.has("hud_range") ? b.get("hud_range").getAsDouble() : 55;
        boolean darken = b.has("should_darken_sky") && b.get("should_darken_sky").getAsBoolean();
        ServerBossEvent bar = BARS.get(e.getUUID());
        if (bar == null) {
            String key = b.has("name") ? b.get("name").getAsString() : "entity." + e.bid() + ".name";
            bar = new ServerBossEvent(Component.translatableWithFallback(key, e.bid()), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS);
            bar.setDarkenScreen(darken);
            BARS.put(e.getUUID(), bar);
        }
        bar.setProgress(Math.max(0, Math.min(1, e.hp() / e.maxHp())));
        for (ServerPlayer p : e.getServer().getPlayerList().getPlayers()) {
            boolean in = p.level() == e.level() && p.distanceToSqr(e) <= range * range;
            if (in) bar.addPlayer(p);
            else bar.removePlayer(p);
        }
    }

    static void clear(BfnEntity e) {
        ServerBossEvent bar = BARS.remove(e.getUUID());
        if (bar != null) bar.removeAllPlayers();
    }
}
