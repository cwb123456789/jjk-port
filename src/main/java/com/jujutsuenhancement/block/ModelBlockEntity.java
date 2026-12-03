package com.jujutsuenhancement.block;

import com.jujutsuenhancement.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Carries nothing: it only exists so that the block is drawn by the Bedrock geometry renderer. */
public class ModelBlockEntity extends BlockEntity {
    public ModelBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.MODEL_ENTITY.get(), pos, state);
    }
}
