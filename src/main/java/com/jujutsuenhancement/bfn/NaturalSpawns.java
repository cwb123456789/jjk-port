package com.jujutsuenhancement.bfn;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;

/**
 * The add-on's {@code spawn_rules/*.json} (bedrock/spawn_rules.json, see tools/build_spawns.py). All behaviour-pack mobs are one generic
 * entity type here, so Forge's biome spawn lists cannot name them: this spawner picks the mob itself. Every 2 s, per player in the
 * overworld, one attempt: a spot 24..48 blocks away on the surface and/or underground, a mob among the rules whose light range and
 * biome fit (weighted by the rule's {@code weight}), a herd of {@code min_size..max_size}. At most 12 naturally spawned mobs near a player.
 */
public final class NaturalSpawns {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TAG = "nspawn";
    private static final int CAP = 12;

    private record Cond(boolean surface, boolean underground, int min, int max, double weight, int herdMin, int herdMax, String biome) {}

    private record Rule(String id, List<Cond> conds) {}

    private static List<Rule> rules;
    private static int tick;

    private NaturalSpawns() {}

    private static void load() {
        rules = new ArrayList<>();
        try (InputStream in = NaturalSpawns.class.getResourceAsStream("/assets/jujutsuenhancement/bedrock/spawn_rules.json")) {
            if (in == null) return;
            JsonArray a = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
            for (JsonElement el : a) {
                JsonObject o = el.getAsJsonObject();
                String id = o.get("id").getAsString();
                // the hand-written Java flyhead keeps its own Forge biome spawn (data/forge/biome_modifier)
                if (id.equals("ds:flyhead")) continue;
                if (!BedrockEntities.has(id)) continue;
                List<Cond> cs = new ArrayList<>();
                for (JsonElement ce : o.getAsJsonArray("conds")) {
                    JsonObject c = ce.getAsJsonObject();
                    cs.add(new Cond(c.get("surface").getAsBoolean(), c.get("underground").getAsBoolean(), c.get("min").getAsInt(),
                            c.get("max").getAsInt(), c.get("weight").getAsDouble(), c.get("herdMin").getAsInt(), c.get("herdMax").getAsInt(),
                            c.get("biome").getAsString()));
                }
                rules.add(new Rule(id, cs));
            }
            LOGGER.info("natural spawns: {} mobs", rules.size());
        } catch (Exception e) {
            LOGGER.warn("spawn rules not loaded: {}", e.toString());
        }
    }

    public static void tick(MinecraftServer server) {
        if (++tick % 40 != 0) return;
        if (rules == null) load();
        if (rules.isEmpty()) return;
        ServerLevel lv = server.getLevel(Level.OVERWORLD);
        if (lv == null || lv.getDifficulty() == Difficulty.PEACEFUL || !lv.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        for (ServerPlayer p : lv.players()) {
            if (p.isSpectator()) continue;
            attempt(lv, p);
        }
    }

    private static void attempt(ServerLevel lv, ServerPlayer p) {
        AABB box = p.getBoundingBox().inflate(96);
        if (lv.getEntitiesOfClass(BfnEntity.class, box, e -> e.getTags().contains(TAG)).size() >= CAP) return;
        RandomSource r = lv.getRandom();
        double ang = r.nextDouble() * Math.PI * 2, dist = 24 + r.nextDouble() * 24;
        int x = (int) Math.floor(p.getX() + Math.cos(ang) * dist), z = (int) Math.floor(p.getZ() + Math.sin(ang) * dist);
        BlockPos probe = new BlockPos(x, p.getBlockY(), z);
        if (!lv.hasChunkAt(probe) || !lv.getWorldBorder().isWithinBounds(probe)) return;
        int top = lv.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        boolean underground = r.nextInt(3) == 0 && top - lv.getMinBuildHeight() > 24;
        BlockPos pos = underground ? cave(lv, x, z, top, r) : new BlockPos(x, top, z);
        if (pos == null || !lv.getBlockState(pos.below()).isFaceSturdy(lv, pos.below(), net.minecraft.core.Direction.UP)
                || !lv.getBlockState(pos).getFluidState().isEmpty() || !lv.getBlockState(pos).getCollisionShape(lv, pos).isEmpty()) return;
        int light = lv.getMaxLocalRawBrightness(pos);
        boolean beach = lv.getBiome(pos).is(BiomeTags.IS_BEACH);
        boolean mushroom = lv.getBiome(pos).is(Biomes.MUSHROOM_FIELDS);
        List<Object[]> ok = new ArrayList<>();
        double total = 0;
        for (Rule rule : rules) {
            for (Cond c : rule.conds()) {
                if (underground ? !c.underground() : !c.surface()) continue;
                if (light < c.min() || light > c.max()) continue;
                if (c.biome().equals("beach") ? !beach : mushroom) continue;
                ok.add(new Object[] {rule, c});
                total += c.weight();
                break;
            }
        }
        if (ok.isEmpty()) return;
        double pick = r.nextDouble() * total;
        Rule rule = null;
        Cond cond = null;
        for (Object[] o : ok) {
            pick -= ((Cond) o[1]).weight();
            if (pick <= 0) {
                rule = (Rule) o[0];
                cond = (Cond) o[1];
                break;
            }
        }
        if (rule == null) return;
        int n = cond.herdMin() + (cond.herdMax() > cond.herdMin() ? r.nextInt(cond.herdMax() - cond.herdMin() + 1) : 0);
        for (int i = 0; i < Math.max(1, n); i++) {
            Entity e = BedrockEntities.create(lv, rule.id());
            if (e == null) return;
            double ex = pos.getX() + 0.5 + (i == 0 ? 0 : (r.nextDouble() - 0.5) * 4), ez = pos.getZ() + 0.5 + (i == 0 ? 0 : (r.nextDouble() - 0.5) * 4);
            e.moveTo(ex, pos.getY(), ez, r.nextFloat() * 360F, 0);
            if (!lv.noCollision(e)) {
                e.discard();
                continue;
            }
            e.addTag(TAG);
            lv.addFreshEntity(e);
            BedrockEntities.start(e, null);
        }
    }

    /** a floor with two free blocks above somewhere below the surface (a cave), else null */
    private static BlockPos cave(ServerLevel lv, int x, int z, int top, RandomSource r) {
        int lo = lv.getMinBuildHeight() + 6, hi = top - 8;
        if (hi <= lo) return null;
        int y0 = lo + r.nextInt(hi - lo);
        for (int dy = 0; dy < 12; dy++) {
            BlockPos p = new BlockPos(x, y0 + dy, z);
            if (lv.getBlockState(p).isAir() && lv.getBlockState(p.above()).isAir() && !lv.getBlockState(p.below()).isAir()
                    && !lv.canSeeSky(p)) {
                return p;
            }
        }
        return null;
    }
}
