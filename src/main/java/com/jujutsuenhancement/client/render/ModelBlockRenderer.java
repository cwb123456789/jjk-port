package com.jujutsuenhancement.client.render;

import com.jujutsuenhancement.block.ModelBlock;
import com.jujutsuenhancement.block.ModelBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraftforge.registries.ForgeRegistries;

/** Block entity renderer of the blocks with a Bedrock geometry. */
public final class ModelBlockRenderer implements BlockEntityRenderer<ModelBlockEntity> {
    public ModelBlockRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(ModelBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        var state = be.getBlockState();
        String id = ForgeRegistries.BLOCKS.getKey(state.getBlock()).getPath();
        ModelBlockDraw.draw(id, state.getValue(ModelBlock.FACING).toYRot(), ps, buf, light);
    }

    @Override
    public boolean shouldRenderOffScreen(ModelBlockEntity be) {
        return false;
    }
}
