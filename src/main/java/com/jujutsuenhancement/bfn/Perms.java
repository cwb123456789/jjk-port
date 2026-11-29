package com.jujutsuenhancement.bfn;

import com.jujutsuenhancement.net.ModNet;
import com.jujutsuenhancement.net.PermPacket;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

/** Bedrock input permissions ({@code inputpermission set @s movement disabled}, selector {@code haspermission={movement=disabled}}). */
public final class Perms {
    private Perms() {}

    private static final Map<UUID, Set<String>> OFF = new HashMap<>();

    private static int mask(Set<String> off) {
        int m = 0;
        if (off.contains("movement")) m |= 1;
        if (off.contains("camera")) m |= 2;
        if (off.contains("lateral_movement")) m |= 4;
        if (off.contains("mount_dismount")) m |= 8;
        return m;
    }

    public static void set(ServerPlayer p, String perm, boolean enabled) {
        Set<String> off = OFF.computeIfAbsent(p.getUUID(), k -> new HashSet<>());
        int before = mask(off);
        if (enabled) off.remove(perm);
        else off.add(perm);
        int after = mask(off);
        if (before != after) ModNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new PermPacket(after));
    }

    public static boolean disabled(Ent e, String perm) {
        return e.handle() instanceof ServerPlayer p && OFF.getOrDefault(p.getUUID(), Set.of()).contains(perm);
    }

    /** body of {@code haspermission={movement=disabled,camera=enabled}}; non-players never match (they have no permissions) */
    public static boolean match(Ent e, String body) {
        if (!(e.handle() instanceof ServerPlayer)) return false;
        String b = body.startsWith("{") ? body.substring(1, body.length() - 1) : body;
        for (String kv : Tok.commas(b)) {
            int eq = kv.indexOf('=');
            if (eq < 0) continue;
            String k = kv.substring(0, eq).trim(), v = kv.substring(eq + 1).trim();
            boolean off = disabled(e, k);
            if (v.equals("disabled") != off) return false;
        }
        return true;
    }

    public static void forget(UUID id) {
        OFF.remove(id);
    }
}
