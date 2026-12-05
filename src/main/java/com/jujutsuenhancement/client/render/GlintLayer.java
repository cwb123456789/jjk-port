package com.jujutsuenhancement.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.Item;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoArmorRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

/** The enchantment glint over an attachable: the model drawn again with the armour glint render type when the stack is enchanted. */
public final class GlintLayer<T extends Item & GeoItem> extends GeoRenderLayer<T> {
    private final GeoArmorRenderer<T> owner;

    public GlintLayer(GeoArmorRenderer<T> renderer) {
        super(renderer);
        this.owner = renderer;
    }

    @Override
    public void render(PoseStack poseStack, T animatable, BakedGeoModel bakedModel, RenderType renderType, MultiBufferSource bufferSource,
                       VertexConsumer buffer, float partialTick, int packedLight, int packedOverlay) {
        var stack = owner.getCurrentStack();
        if (stack == null || !stack.hasFoil()) return;
        RenderType glint = RenderType.armorEntityGlint();
        owner.reRender(bakedModel, poseStack, bufferSource, animatable, glint, bufferSource.getBuffer(glint), partialTick, packedLight, packedOverlay,
                1.0F, 1.0F, 1.0F, 1.0F);
    }
}
