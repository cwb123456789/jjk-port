package com.jujutsuenhancement.bfn;

import java.io.DataInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/** {@code structure load <name> x y z}: the "carve" structures (sphere holes, see tools/build_carve_structures.py); other structures are not ported yet. */
final class Structures {
    private Structures() {}

    private static final int BUDGET = 40000;
    private static final Map<String, Object[]> CACHE = new HashMap<>();

    private static Object[] load(String name) {
        if (CACHE.containsKey(name)) return CACHE.get(name);
        Object[] r = null;
        try (InputStream in = Structures.class.getResourceAsStream("/assets/jujutsuenhancement/bedrock/structures/" + name + ".air")) {
            if (in != null) {
                DataInputStream d = new DataInputStream(in);
                int sx = d.readInt(), sy = d.readInt(), sz = d.readInt();
                byte[] bits = d.readAllBytes();
                r = new Object[] {sx, sy, sz, bits};
            }
        } catch (Exception ignored) { }
        CACHE.put(name, r);
        return r;
    }

    static void load(McHost host, Engine eng, Ctx c, List<String> a) {
        if (a.size() < 2 || !a.get(0).equals("load")) return;
        String name = a.get(1);
        int colon = name.indexOf(':');
        if (colon >= 0) name = name.substring(colon + 1);
        Object[] s = load(name);
        if (s == null) {
            host.unknown("structure " + name);
            return;
        }
        double[] p = {c.x(), c.y(), c.z()};
        if (a.size() > 4) p = eng.resolve(Coords.read(a, 2, new int[] {2}), c);
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        final int sx = (Integer) s[0], sy = (Integer) s[1], sz = (Integer) s[2];
        final byte[] bits = (byte[]) s[3];
        final int ox = (int) Math.floor(p[0]), oy = (int) Math.floor(p[1]), oz = (int) Math.floor(p[2]);
        final int total = sx * sy * sz;
        final int[] at = {0};
        host.addTask(() -> {
            int n = 0;
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            while (at[0] < total && n < BUDGET) {
                int i = at[0]++;
                if ((bits[i >> 3] & (1 << (i & 7))) == 0) continue;
                n++;
                int z = i % sz, y = (i / sz) % sy, x = i / (sz * sy);
                mp.set(ox + x, oy + y, oz + z);
                if (!lv.hasChunkAt(mp) || lv.isOutsideBuildHeight(mp)) continue;
                if (lv.getBlockState(mp).isAir()) continue;
                lv.setBlock(mp, Blocks.AIR.defaultBlockState(), 2 | 16);
            }
            return at[0] >= total;
        });
    }
}
