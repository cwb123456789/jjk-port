package com.jujutsuenhancement.client.render;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The properties of the players this client sees that the extra models depend on (mirrored by the server, see PlayerPropsSync). */
public final class PlayerExtras {
    private static final Map<Integer, Map<String, Double>> PROPS = new ConcurrentHashMap<>();

    private PlayerExtras() {}

    public static void set(int entityId, String text) {
        Map<String, Double> m = new HashMap<>();
        for (String kv : text.split(";")) {
            int i = kv.indexOf('=');
            if (i <= 0) continue;
            try {
                m.put(kv.substring(0, i), Double.parseDouble(kv.substring(i + 1)));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        if (m.isEmpty()) PROPS.remove(entityId);
        else PROPS.put(entityId, m);
    }

    public static boolean any(int entityId) {
        return PROPS.containsKey(entityId);
    }

    public static double prop(int entityId, String name) {
        String n = name.contains(":") ? name.substring(name.indexOf(':') + 1) : name;
        Map<String, Double> m = PROPS.get(entityId);
        Double v = m == null ? null : m.get(n);
        return v == null ? 0 : v;
    }
}
