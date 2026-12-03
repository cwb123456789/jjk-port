package com.jujutsuenhancement.block;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** A full cube of the addon (crates, ores, the void blocks...): its Bedrock tags (ds:crowbar_needed...) and light dampening. */
public class BedrockBlock extends Block {
    private final Set<String> tags;
    private final int dampen;

    public BedrockBlock(Properties properties, Set<String> tags, int dampen) {
        super(properties);
        this.tags = tags;
        this.dampen = dampen;
    }

    public boolean hasTag(String tag) {
        return tags.contains(tag);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return dampen < 0 ? super.getLightBlock(state, level, pos) : dampen;
    }
}
