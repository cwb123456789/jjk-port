package com.jujutsuenhancement.registry;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.block.BedrockBlock;
import com.jujutsuenhancement.block.ModelBlock;
import com.jujutsuenhancement.block.ModelBlockEntity;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * The blocks of the add-on (bedrock/blocks.json from tools/build_blocks.py): full cubes and blocks with a custom geometry
 * (plushies, the death painting, the prison realm block) that a block entity renderer draws.
 */
public final class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, JujutsuEnhancement.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, JujutsuEnhancement.MODID);

    /** a row of blocks.json */
    public record Row(String id, String geo, String render, boolean flammable) {}

    public static final Map<String, Row> ROWS = new LinkedHashMap<>();
    public static final Map<String, RegistryObject<Block>> REGISTERED = new LinkedHashMap<>();

    static {
        try (InputStream in = ModBlocks.class.getResourceAsStream("/assets/" + JujutsuEnhancement.MODID + "/bedrock/blocks.json")) {
            if (in != null) {
                JsonArray rows = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
                for (JsonElement e : rows) add(e.getAsJsonObject());
            }
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static SoundType sound(String name) {
        return switch (name) {
            case "wood" -> SoundType.WOOD;
            case "cloth" -> SoundType.WOOL;
            case "glass" -> SoundType.GLASS;
            case "netherite" -> SoundType.NETHERITE_BLOCK;
            case "beacon" -> SoundType.METAL;
            default -> SoundType.STONE;
        };
    }

    private static void add(JsonObject o) {
        String id = o.get("id").getAsString();
        String geo = o.get("geo").isJsonNull() ? null : o.get("geo").getAsString();
        double seconds = o.get("time").getAsDouble();
        float resist = o.get("resist").getAsFloat();
        int light = o.get("light").getAsInt();
        int dampen = o.get("dampen").isJsonNull() ? -1 : o.get("dampen").getAsInt();
        boolean unbreakable = o.get("unbreakable").getAsBoolean();
        JsonArray b = o.getAsJsonArray("box");
        Set<String> tags = new HashSet<>();
        for (JsonElement t : o.getAsJsonArray("tags")) tags.add(t.getAsString());
        BlockBehaviour.Properties p = BlockBehaviour.Properties.of().sound(sound(o.get("sound").getAsString()))
                .lightLevel(s -> light);
        // seconds_to_destroy is the time with the bare hand, Java's hardness is that time / 1.5
        if (unbreakable) p.strength(-1.0F, 3600000.0F);
        else p.strength((float) (seconds / 1.5), resist);
        Block block;
        if (geo == null) {
            block = new BedrockBlock(p, tags, dampen);
        } else {
            double x = 8 + b.get(0).getAsDouble(), y = b.get(1).getAsDouble(), z = 8 + b.get(2).getAsDouble();
            VoxelShape shape = Shapes.box(x / 16, y / 16, z / 16, (x + b.get(3).getAsDouble()) / 16, (y + b.get(4).getAsDouble()) / 16,
                    (z + b.get(5).getAsDouble()) / 16);
            block = new ModelBlock(p.noOcclusion(), shape, dampen);
        }
        ROWS.put(id, new Row(id, geo, o.get("render").getAsString(), o.get("flammable").getAsBoolean()));
        REGISTERED.put(id, BLOCKS.register(id, () -> block));
    }

    /** the one block entity type of every block with a geometry */
    public static final RegistryObject<BlockEntityType<ModelBlockEntity>> MODEL_ENTITY = BLOCK_ENTITIES.register("model_block",
            () -> BlockEntityType.Builder.of(ModelBlockEntity::new, ROWS.values().stream().filter(r -> r.geo() != null)
                    .map(r -> REGISTERED.get(r.id()).get()).toArray(Block[]::new)).build(null));

    /** minecraft:flammable (catch 5, destroy 20) of the plushies */
    public static void registerFlammable() {
        FireBlock fire = (FireBlock) Blocks.FIRE;
        for (Row r : ROWS.values()) if (r.flammable()) fire.setFlammable(REGISTERED.get(r.id()).get(), 5, 20);
    }

    private ModBlocks() {}
}
