package com.jujutsuenhancement.bfn;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** {@code ds:line distance:D spacing:S length:L width:W}: dashes of the ds:snipline particle along the view direction (projectiles_particles.js). */
final class SnipLine {
    private SnipLine() {}

    private static double num(String msg, String key, double def) {
        Matcher m = Pattern.compile("\\b" + key + ":([\\d.]+)").matcher(msg);
        return m.find() ? Double.parseDouble(m.group(1)) : def;
    }

    static void run(McHost host, Ctx c, Entity src, List<String> args) {
        String msg = String.join(" ", args);
        double distance = num(msg, "distance", 50);
        double spacing = Math.max(0.05, num(msg, "spacing", 1));
        double length = Math.max(0.01, num(msg, "length", 0.5));
        double width = Math.max(0.01, num(msg, "width", 0.05));
        Vec3 dir = src.getViewVector(1f);
        double l = dir.length();
        if (l < 1e-4) return;
        dir = dir.scale(1 / l);
        Vec3 o = src.getEyePosition();
        int steps = (int) Math.floor(distance / spacing);
        for (int i = 0; i <= steps; i++) {
            double d = i * spacing;
            host.sendNear(c.dim(), o.x + dir.x * d, o.y + dir.y * d, o.z + dir.z * d, 128.0, "L",
                new double[] {o.x + dir.x * d, o.y + dir.y * d, o.z + dir.z * d, dir.x, dir.y, dir.z, length / 2, width / 2, 0, 0, 0}, "snipline");
        }
    }
}
