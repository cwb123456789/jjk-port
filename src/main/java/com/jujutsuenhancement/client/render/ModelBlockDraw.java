package com.jujutsuenhancement.client.render;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.client.bedrock.BedrockModel;
import com.jujutsuenhancement.registry.ModBlocks;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Draws the geometry of a block (plushie, death painting, prison realm) with its texture, centred on the block, front to {@code yaw}. */
public final class ModelBlockDraw {
    public static void draw(String id, float yaw, PoseStack ps, MultiBufferSource buf, int light) {
        ModBlocks.Row row = ModBlocks.ROWS.get(id);
        if (row == null || row.geo() == null) return;
        BedrockModel m = BedrockModel.get(row.geo());
        if (m == null) return;
        ResourceLocation tex = new ResourceLocation(JujutsuEnhancement.MODID, "textures/block/" + id + ".png");
        RenderType rt = row.render().equals("blend") ? RenderType.entityTranslucent(tex) : RenderType.entityCutoutNoCull(tex);
        ps.pushPose();
        ps.translate(0.5, 0.0, 0.5);
        BedrockModel.prepare(ps, yaw);
        m.render(ps, buf.getBuffer(rt), light, null, 0.0F, 1.0F, 1.0F, 1.0F, 1.0F);
        ps.popPose();
    }

    private ModelBlockDraw() {}
}
