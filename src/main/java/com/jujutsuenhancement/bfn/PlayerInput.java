package com.jujutsuenhancement.bfn;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The add-on's player animation controllers (animation_controllers/detect.json, listed in player.json "animate"): they turn the player's
 * input into scores - detect_left (swinging), detect_right, detect_jump, detect_sneak (+detect_doublesneak), detect_sprint, detect_health.
 * Every controller has the states default (score 0) and active (score 1); the score is written when the state is entered.
 */
public final class PlayerInput {
    private static final Map<UUID, Boolean> JUMP = new ConcurrentHashMap<>();
    private static final Map<UUID, int[]> STATE = new HashMap<>();   // left, right, jump, sneak, sprint, health

    private PlayerInput() {}

    public static void setJump(UUID id, boolean down) {
        JUMP.put(id, down);
    }

    static void forget(UUID id) {
        STATE.remove(id);
        JUMP.remove(id);
        LAST_SNEAK.remove(id);
        WAS_SNEAKING.remove(id);
    }

    static void tick(McHost host, Engine eng, MinecraftServer server) {
        Scores sc = host.scores();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String key = new McEnt(p, McHost.dimOf(p.level())).key();
            int[] st = STATE.computeIfAbsent(p.getUUID(), k -> new int[] {-1, -1, -1, -1, -1, -1});
            flag(sc, key, st, 0, "detect_left", p.swinging);
            flag(sc, key, st, 1, "detect_right", false);
            flag(sc, key, st, 2, "detect_jump", JUMP.getOrDefault(p.getUUID(), false));
            boolean sneak = p.isShiftKeyDown();
            doubleSneak(p, sneak);
            if (st[3] != (sneak ? 1 : 0)) {
                st[3] = sneak ? 1 : 0;
                sc.set("detect_sneak", key, st[3]);
                if (!sneak) sc.set("detect_doublesneak", key, 0);
            }
            flag(sc, key, st, 4, "detect_sprint", p.isSprinting());
            double scale = CoreLoops.healthScale(p);
            float h = (float) (p.getHealth() * scale);
            int n = st[5];
            if (!p.isAlive() || h <= 0) n = 0;
            else if ((scale > 1.0 || Math.abs(h - Math.round(h)) < 1e-4) && Math.round(h) >= 1 && Math.round(h) <= 10000) n = Math.round(h);
            if (n != st[5]) {
                st[5] = n;
                sc.set("detect_health", key, n);
            }
        }
    }

    private static final java.util.Map<UUID, Long> LAST_SNEAK = new java.util.HashMap<>();
    private static final java.util.Map<UUID, Boolean> WAS_SNEAKING = new java.util.HashMap<>();

    /** index.js: two sneak presses within 350 ms add the doublesneak tag, which is removed again on release */
    private static void doubleSneak(ServerPlayer p, boolean sneak) {
        boolean prev = WAS_SNEAKING.getOrDefault(p.getUUID(), false);
        if (sneak && !prev) {
            long now = System.currentTimeMillis();
            long last = LAST_SNEAK.getOrDefault(p.getUUID(), 0L);
            if (now - last <= 350) p.addTag("doublesneak");
            LAST_SNEAK.put(p.getUUID(), now);
        }
        if (!sneak && prev) p.removeTag("doublesneak");
        WAS_SNEAKING.put(p.getUUID(), sneak);
    }

    private static void flag(Scores sc, String key, int[] st, int i, String obj, boolean on) {
        int v = on ? 1 : 0;
        if (st[i] != v) {
            st[i] = v;
            sc.set(obj, key, v);
        }
    }
}
