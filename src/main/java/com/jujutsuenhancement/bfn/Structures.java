package com.jujutsuenhancement.bfn;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.DataInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

/**
 * {@code structure load <name> x y z}.
 * <ul>
 * <li>the buildings of the add-on: {@code data/jujutsuenhancement/bedrock_structures/<name>.json} (tools/build_structures.py; shipped in the
 * separate building pack jje-structures.jar): blocks, water layer, block entities, entities, item frames and the always-active command blocks;</li>
 * <li>the "carve" structures (sphere holes, tools/build_carve_structures.py): {@code .air} files in the main jar.</li>
 * </ul>
 */
final class Structures {
    private Structures() {}

    private static final Logger LOG = LogUtils.getLogger();
    private static final int BUDGET = 40000;
    private static final Map<String, Object[]> CACHE = new HashMap<>();
    private static final Map<String, JsonObject> JSON = new HashMap<>();

    // ---------------------------------------------------------------------------------------------------------------- carve files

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

    // ---------------------------------------------------------------------------------------------------------------- building json

    /** the building json of a name (server data packs, so the separate building pack is found too), or null */
    private static synchronized JsonObject building(McHost host, String name) {
        if (JSON.containsKey(name)) return JSON.get(name);
        JsonObject o = null;
        try {
            ResourceLocation rl = new ResourceLocation("jujutsuenhancement", "bedrock_structures/" + name + ".json");
            var res = host.server.getResourceManager().getResource(rl);
            if (res.isPresent()) {
                try (var rd = new InputStreamReader(res.get().open(), StandardCharsets.UTF_8)) {
                    o = JsonParser.parseReader(rd).getAsJsonObject();
                }
            }
        } catch (Exception ex) {
            LOG.warn("building {} could not be read: {}", name, ex.toString());
        }
        JSON.put(name, o);
        return o;
    }

    /** {sx, sy, sz} of a building, or null when the building pack does not have it */
    static int[] sizeOf(McHost host, String name) {
        JsonObject o = building(host, name);
        return o == null || !o.has("size") ? null : ints(o.getAsJsonArray("size"));
    }

    /** forget the cached buildings (data reload) */
    static synchronized void reset() {
        JSON.clear();
    }

    private static int[] ints(JsonArray a) {
        int[] r = new int[a.size()];
        for (int i = 0; i < r.length; i++) r[i] = a.get(i).getAsInt();
        return r;
    }

    /** expands a [value, count, ...] run-length list to {@code total} cells (missing cells get {@code fill}) */
    private static int[] expand(JsonArray rle, int total, int fill) {
        int[] r = new int[total];
        java.util.Arrays.fill(r, fill);
        int at = 0;
        for (int i = 0; i + 1 < rle.size() && at < total; i += 2) {
            int v = rle.get(i).getAsInt(), n = rle.get(i + 1).getAsInt();
            for (int k = 0; k < n && at < total; k++) r[at++] = v;
        }
        return r;
    }

    private static BlockState parse(ServerLevel lv, String s) {
        try {
            return BlockStateParser.parseForBlock(lv.holderLookup(Registries.BLOCK), s, false).blockState();
        } catch (Exception ex) {
            return null;
        }
    }

    /** the first candidate that parses (and is not air when the candidate list says more) */
    private static BlockState resolve(ServerLevel lv, JsonArray cands) {
        for (JsonElement c : cands) {
            BlockState b = parse(lv, c.getAsString());
            if (b != null) return b;
        }
        return Blocks.STONE.defaultBlockState();
    }

    private static boolean needsShapeUpdate(BlockState b) {
        Block k = b.getBlock();
        return k instanceof StairBlock || k instanceof CrossCollisionBlock || k instanceof WallBlock || k instanceof RedStoneWireBlock;
    }

    private static void placeBuilding(McHost host, ServerLevel lv, JsonObject o, int ox, int oy, int oz) {
        int[] size = ints(o.getAsJsonArray("size"));
        final int sx = size[0], sy = size[1], sz = size[2];
        final int total = sx * sy * sz;
        final BlockState[] pal;
        final int[] cells;
        final int[] water;
        if (o.has("pal") && o.has("b") && total > 0) {
            JsonArray p = o.getAsJsonArray("pal");
            pal = new BlockState[p.size()];
            for (int i = 0; i < pal.length; i++) pal[i] = resolve(lv, p.get(i).getAsJsonArray());
            cells = expand(o.getAsJsonArray("b"), total, -1);
            water = o.has("w") ? expand(o.getAsJsonArray("w"), total, 0) : null;
        } else {
            pal = new BlockState[0];
            cells = new int[0];
            water = null;
        }
        final int count = cells.length;
        final int[] at = {0, 0};   // [cell, stage-2 cell]
        final List<BlockPos> shape = new ArrayList<>();
        final int[] stage = {0};
        final int[] lastChunk = {Integer.MIN_VALUE, Integer.MIN_VALUE};
        host.addTask(() -> {
            int n = 0;
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            if (stage[0] == 0) {
                while (at[0] < count && n < BUDGET) {
                    int i = at[0]++;
                    int v = cells[i];
                    boolean wet = water != null && water[i] != 0;
                    if (v < 0 && !wet) continue;
                    n++;
                    int z = i % sz, y = (i / sz) % sy, x = i / (sz * sy);
                    mp.set(ox + x, oy + y, oz + z);
                    if (lv.isOutsideBuildHeight(mp)) continue;
                    int cx = mp.getX() >> 4, cz = mp.getZ() >> 4;
                    if (cx != lastChunk[0] || cz != lastChunk[1]) {
                        lv.getChunk(cx, cz);
                        lastChunk[0] = cx;
                        lastChunk[1] = cz;
                    }
                    BlockState b;
                    if (v >= 0) {
                        b = pal[v];
                        if (wet) {
                            if (b.hasProperty(BlockStateProperties.WATERLOGGED)) b = b.setValue(BlockStateProperties.WATERLOGGED, true);
                            else if (b.isAir()) b = Blocks.WATER.defaultBlockState();
                        }
                    } else {
                        if (!lv.getBlockState(mp).isAir()) continue;
                        b = Blocks.WATER.defaultBlockState();
                    }
                    lv.setBlock(mp, b, 2 | 16);
                    if (needsShapeUpdate(b)) shape.add(mp.immutable());
                }
                if (at[0] >= count) stage[0] = 1;
                return false;
            }
            if (stage[0] == 1) {   // connections of stairs / fences / panes / walls / wire
                while (at[1] < shape.size() && n < BUDGET / 4) {
                    BlockPos p = shape.get(at[1]++);
                    n++;
                    BlockState cur = lv.getBlockState(p);
                    BlockState nw = Block.updateFromNeighbourShapes(cur, lv, p);
                    if (nw != cur) lv.setBlock(p, nw, 2 | 16);
                }
                if (at[1] < shape.size()) return false;
                stage[0] = 2;
            }
            // block entities, entities, item frames, command blocks
            try {
                finish(host, lv, o, ox, oy, oz);
            } catch (Exception ex) {
                LOG.warn("building could not be finished: {}", ex.toString());
            }
            return true;
        });
    }

    private static void finish(McHost host, ServerLevel lv, JsonObject o, int ox, int oy, int oz) {
        if (o.has("be")) {
            for (JsonElement e : o.getAsJsonArray("be")) {
                JsonArray a = e.getAsJsonArray();
                BlockPos p = new BlockPos(ox + a.get(0).getAsInt(), oy + a.get(1).getAsInt(), oz + a.get(2).getAsInt());
                try {
                    BlockEntity be = lv.getBlockEntity(p);
                    if (be == null) continue;
                    CompoundTag t = be.saveWithFullMetadata();
                    t.merge(TagParser.parseTag(a.get(3).getAsString()));
                    t.putInt("x", p.getX());
                    t.putInt("y", p.getY());
                    t.putInt("z", p.getZ());
                    be.load(t);
                    be.setChanged();
                    lv.sendBlockUpdated(p, be.getBlockState(), be.getBlockState(), 3);
                } catch (Exception ex) {
                    LOG.debug("block entity at {}: {}", p, ex.toString());
                }
            }
        }
        if (o.has("fr")) {
            for (JsonElement e : o.getAsJsonArray("fr")) {
                JsonArray a = e.getAsJsonArray();
                try {
                    BlockPos p = new BlockPos(ox + a.get(1).getAsInt(), oy + a.get(2).getAsInt(), oz + a.get(3).getAsInt());
                    Direction d = Direction.byName(a.get(4).getAsString());
                    if (d == null) d = Direction.NORTH;
                    ItemFrame fr = a.get(0).getAsString().contains("glow") ? new GlowItemFrame(lv, p, d) : new ItemFrame(lv, p, d);
                    ResourceLocation it = new ResourceLocation(a.get(5).getAsString());
                    if (ForgeRegistries.ITEMS.containsKey(it)) fr.setItem(new ItemStack(ForgeRegistries.ITEMS.getValue(it)), false);
                    fr.setRotation(a.size() > 6 ? a.get(6).getAsInt() & 7 : 0);
                    lv.addFreshEntity(fr);
                } catch (Exception ex) {
                    LOG.debug("item frame: {}", ex.toString());
                }
            }
        }
        if (o.has("en")) {
            for (JsonElement e : o.getAsJsonArray("en")) {
                JsonArray a = e.getAsJsonArray();
                String id = a.get(0).getAsString();
                double x = ox + a.get(1).getAsDouble(), y = oy + a.get(2).getAsDouble(), z = oz + a.get(3).getAsDouble();
                try {
                    String sn = a.size() > 4 ? a.get(4).getAsString() : "";
                    if (id.equals("minecraft:item")) {
                        CompoundTag t = TagParser.parseTag(sn);
                        ItemStack st = ItemStack.of(t.getCompound("Item"));
                        if (st.isEmpty()) continue;
                        lv.addFreshEntity(new ItemEntity(lv, x, y, z, st));
                        continue;
                    }
                    Entity en = BedrockEntities.create(lv, id);
                    if (en == null) {
                        host.unknown("structure entity " + id);
                        continue;
                    }
                    en.moveTo(x, y, z, 0, 0);
                    if (en instanceof Mob m && !(en instanceof BfnEntity)) {
                        m.finalizeSpawn(lv, lv.getCurrentDifficultyAt(en.blockPosition()), MobSpawnType.STRUCTURE, null, null);
                        m.setPersistenceRequired();
                    }
                    if (a.size() > 5 && a.get(5).isJsonObject()) Npcs.attach(en, a.get(5).getAsJsonObject());
                    lv.addFreshEntity(en);
                    host.track(en, McHost.dimOf(lv));
                    BedrockEntities.start(en, null);
                } catch (Exception ex) {
                    LOG.debug("structure entity {}: {}", id, ex.toString());
                }
            }
        }
        if (o.has("cmd")) {
            for (JsonElement e : o.getAsJsonArray("cmd")) {
                JsonArray a = e.getAsJsonArray();
                try {
                    BfnRuntime.runAt(lv, ox + a.get(0).getAsInt() + 0.5, oy + a.get(1).getAsInt(), oz + a.get(2).getAsInt() + 0.5, a.get(3).getAsString());
                } catch (Exception ex) {
                    LOG.debug("structure command: {}", ex.toString());
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------------- command

    static void load(McHost host, Engine eng, Ctx c, List<String> a) {
        if (a.size() < 2 || !a.get(0).equals("load")) return;
        String name = a.get(1);
        int colon = name.indexOf(':');
        if (colon >= 0) name = name.substring(colon + 1);
        double[] p = {c.x(), c.y(), c.z()};
        if (a.size() > 4) p = eng.resolve(Coords.read(a, 2, new int[] {2}), c);
        ServerLevel lv = host.level(c.dim());
        if (lv == null) return;
        final int ox = (int) Math.floor(p[0]), oy = (int) Math.floor(p[1]), oz = (int) Math.floor(p[2]);
        JsonObject b = building(host, name);
        if (b != null) {
            placeBuilding(host, lv, b, ox, oy, oz);
            return;
        }
        Object[] s = load(name);
        if (s == null) {
            host.unknown("structure " + name);
            return;
        }
        final int sx = (Integer) s[0], sy = (Integer) s[1], sz = (Integer) s[2];
        final byte[] bits = (byte[]) s[3];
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
