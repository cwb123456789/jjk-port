package com.jujutsuenhancement.bfn;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.JujutsuEnhancement;
import com.mojang.logging.LogUtils;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * The add-on's {@code worldgen/structure_sets} (bedrock/worldgen.json, see tools/build_worldgen.py): each set places one building of the
 * building pack with {@code random_spread} (spacing / separation / salt, linear). A Java-style implementation (the user allows it for the buildings):
 * when the chunk a set picks for its region loads, the building is queued, and placed (by the engine's {@code structure load}) once every chunk of
 * its footprint is loaded and a player is near. Where it was placed is saved with the world.
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class WorldGen {
    private static final Logger LOG = LogUtils.getLogger();

    private record Set1(String id, String structure, int spacing, int separation, int salt, boolean surface, int y, boolean ocean) {}

    private static final class Pending {
        final Set1 s;
        final int cx, cz;
        int age;
        /** a feature placed at a fixed spot (the hidden crate), null for a structure set */
        BlockPos at;

        Pending(Set1 s, int cx, int cz) {
            this.s = s;
            this.cx = cx;
            this.cz = cz;
        }
    }

    private static List<Set1> sets;
    private static final Map<String, Pending> PENDING = new LinkedHashMap<>();
    private static int tick;

    private WorldGen() {}

    /** the ids of the places already built, saved with the overworld */
    public static final class Done extends SavedData {
        final Set<String> keys = new HashSet<>();

        static Done get(ServerLevel lv) {
            return lv.getDataStorage().computeIfAbsent(Done::load, Done::new, "jje_worldgen");
        }

        static Done load(CompoundTag tag) {
            Done d = new Done();
            for (Tag t : tag.getList("k", Tag.TAG_STRING)) d.keys.add(t.getAsString());
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag l = new ListTag();
            for (String k : keys) l.add(StringTag.valueOf(k));
            tag.put("k", l);
            return tag;
        }
    }

    private static synchronized List<Set1> sets() {
        if (sets != null) return sets;
        List<Set1> out = new ArrayList<>();
        try (InputStream in = WorldGen.class.getResourceAsStream("/assets/jujutsuenhancement/bedrock/worldgen.json")) {
            if (in != null) {
                JsonArray a = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
                for (JsonElement e : a) {
                    JsonObject o = e.getAsJsonObject();
                    out.add(new Set1(o.get("id").getAsString(), o.get("structure").getAsString(), o.get("spacing").getAsInt(), o.get("separation").getAsInt(),
                            o.get("salt").getAsInt(), o.get("surface").getAsBoolean(), o.get("y").getAsInt(), o.get("ocean").getAsBoolean()));
                }
            }
        } catch (Exception ex) {
            LOG.warn("worldgen.json could not be read: {}", ex.toString());
        }
        sets = out;
        return out;
    }

    /** the chunk a set picks in the region of (cx, cz): Minecraft's random_spread with the linear spread */
    private static int[] startChunk(long seed, Set1 s, int cx, int cz) {
        int rx = Math.floorDiv(cx, s.spacing), rz = Math.floorDiv(cz, s.spacing);
        Random r = new Random((long) rx * 341873128712L + (long) rz * 132897987541L + seed + s.salt);
        int range = Math.max(1, s.spacing - s.separation);
        return new int[] {rx * s.spacing + r.nextInt(range), rz * s.spacing + r.nextInt(range)};
    }

    private static final Set1 CRATE = new Set1("hiddencrate", "hiddencrate", 0, 0, 0, false, 0, false);
    private static final Set<String> CRATE_BLOCKS = Set.of("minecraft:dirt", "minecraft:stone", "minecraft:gravel", "minecraft:deepslate", "minecraft:sandstone");

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load e) {
        if (!(e.getLevel() instanceof ServerLevel lv) || lv.dimension() != Level.OVERWORLD) return;
        int cx = e.getChunk().getPos().x, cz = e.getChunk().getPos().z;
        long seed = lv.getSeed();
        // feature_rules/hiddencrate_feature_rule: one try per chunk, 1 in 12, a spot of the chunk between y -60 and 42 (it must sit in dirt / stone / gravel / deepslate / sandstone)
        Random cr = new Random(seed ^ ((long) cx * 3418731287L) ^ ((long) cz * 1328979875L) ^ 0x68696464L);
        if (cr.nextInt(12) == 0) {
            String ck = "hiddencrate:" + cx + ":" + cz;
            if (!PENDING.containsKey(ck)) {
                Pending pc = new Pending(CRATE, cx, cz);
                pc.at = new BlockPos(cx * 16 + cr.nextInt(16), -60 + cr.nextInt(103), cz * 16 + cr.nextInt(16));
                PENDING.put(ck, pc);
            }
        }
        for (Set1 s : sets()) {
            int[] c = startChunk(seed, s, cx, cz);
            if (c[0] != cx || c[1] != cz) continue;
            String key = s.id + ":" + cx + ":" + cz;
            if (PENDING.containsKey(key)) continue;
            PENDING.put(key, new Pending(s, cx, cz));
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || PENDING.isEmpty() || ++tick % 20 != 0) return;
        ServerLevel lv = e.getServer().overworld();
        if (lv == null) return;
        Done done = Done.get(lv);
        McHost host = BfnRuntime.hostOrNull();
        boolean placed = false;
        for (Iterator<Map.Entry<String, Pending>> it = PENDING.entrySet().iterator(); it.hasNext() && !placed; ) {
            Pending p = it.next().getValue();
            String key = p.s.id + ":" + p.cx + ":" + p.cz;
            if (p.at != null) {
                if (done.keys.contains(key)) {
                    it.remove();
                    continue;
                }
                if (!lv.hasChunkAt(p.at) || !lv.hasChunkAt(p.at.offset(4, 0, 4))) {
                    if (++p.age > 120) it.remove();
                    continue;
                }
                it.remove();
                done.keys.add(key);
                done.setDirty();
                if (!CRATE_BLOCKS.contains(net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(lv.getBlockState(p.at).getBlock()).toString())) continue;
                if (host == null) {
                    BfnRuntime.ensure(e.getServer());
                    host = BfnRuntime.hostOrNull();
                    if (host == null) continue;
                }
                LOG.info("worldgen: hidden crate at {}", p.at);
                BfnRuntime.runAt(lv, p.at.getX(), p.at.getY(), p.at.getZ(), "structure load hiddencrate " + p.at.getX() + " " + p.at.getY() + " " + p.at.getZ());
                placed = true;
                continue;
            }
            if (done.keys.contains(key)) {
                it.remove();
                continue;
            }
            double mx = p.cx * 16 + 8, mz = p.cz * 16 + 8;
            boolean near = false;
            for (ServerPlayer pl : lv.players()) if (pl.distanceToSqr(mx, pl.getY(), mz) < 160.0 * 160.0) near = true;
            if (!near || ++p.age > 120) {
                it.remove();   // gone from view: it queues again when its chunk loads next time
                continue;
            }
            if (host == null) {
                BfnRuntime.ensure(e.getServer());
                host = BfnRuntime.hostOrNull();
                if (host == null) continue;
            }
            int[] size = Structures.sizeOf(host, p.s.structure);
            if (size == null) {
                it.remove();
                done.keys.add(key);
                done.setDirty();
                continue;
            }
            int ox = p.cx * 16 + 8 - size[0] / 2, oz = p.cz * 16 + 8 - size[2] / 2;
            boolean loaded = true;
            for (int x = ox; x <= ox + size[0] + 15 && loaded; x += 16)
                for (int z = oz; z <= oz + size[2] + 15 && loaded; z += 16) if (!lv.hasChunkAt(new BlockPos(Math.min(x, ox + size[0] - 1), 64, Math.min(z, oz + size[2] - 1)))) loaded = false;
            if (!loaded) continue;
            BlockPos mid = new BlockPos((int) mx, lv.getHeight(Heightmap.Types.WORLD_SURFACE, (int) mx, (int) mz), (int) mz);
            if (!p.s.ocean && lv.getBiome(mid).is(BiomeTags.IS_OCEAN)) {
                it.remove();
                done.keys.add(key);
                done.setDirty();
                continue;
            }
            int oy = p.s.surface ? mid.getY() + p.s.y : p.s.y;
            oy = Math.max(oy, lv.getMinBuildHeight() + 1);
            it.remove();
            done.keys.add(key);
            done.setDirty();
            LOG.info("worldgen: {} at {} {} {}", p.s.structure, ox, oy, oz);
            BfnRuntime.runAt(lv, ox, oy, oz, "structure load " + p.s.structure + " " + ox + " " + oy + " " + oz);
            placed = true;
        }
    }
}
