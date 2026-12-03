package com.jujutsuenhancement.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/** Draws the item of a block with a Bedrock geometry (inventory, hand, ground, frames). */
public final class ModelBlockItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final ModelBlockItemRenderer INSTANCE = new ModelBlockItemRenderer();

    private ModelBlockItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        String id = ForgeRegistries.ITEMS.getKey(stack.getItem()).getPath();
        // the inventory view looks at the north and east faces of the block (display rotation 30 / 225): the front is turned to
        // that corner, everywhere else the front is the block's north side, like a vanilla block model
        float yaw = ctx == ItemDisplayContext.GUI ? 225.0F : 180.0F;
        ModelBlockDraw.draw(id, yaw, ps, buf, light);
    }
}
