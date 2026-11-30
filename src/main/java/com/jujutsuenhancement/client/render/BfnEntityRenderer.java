package com.jujutsuenhancement.client.render;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.bfn.BfnEntity;
import com.jujutsuenhancement.client.anim.BedrockAnim;
import com.jujutsuenhancement.client.anim.PlayerAnims;
import com.jujutsuenhancement.client.bedrock.BedrockModel;
import com.jujutsuenhancement.client.bedrock.EntityDefs;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws the engine's entities with the geometry, texture and material of their Bedrock client entity and the animation they play
 * ({@code scripts.animate} or {@code playanimation}). Render controllers (texture arrays, part visibility) are not evaluated: the default
 * geometry and texture are used.
 */
public final class BfnEntityRenderer extends EntityRenderer<BfnEntity> {
    public BfnEntityRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public ResourceLocation getTextureLocation(BfnEntity e) {
        return texture(EntityDefs.get(e.bid()));
    }

    private static ResourceLocation texture(EntityDefs.Def d) {
        if (d == null) return new ResourceLocation("minecraft", "textures/misc/white.png");
        String t = d.tex().get("default");
        if (t == null && !d.tex().isEmpty()) t = d.tex().values().iterator().next();
        if (t == null || !t.startsWith("textures/")) return new ResourceLocation("minecraft", "textures/misc/white.png");
        return new ResourceLocation(JujutsuEnhancement.MODID, "textures/bedrock/" + t.substring("textures/".length()) + ".png");
    }

    @Override
    public boolean shouldRender(BfnEntity e, Frustum frustum, double x, double y, double z) {
        return EntityDefs.get(e.bid()) != null;
    }

    @Override
    public void render(BfnEntity e, float yaw, float partialTick, PoseStack ps, MultiBufferSource buf, int light) {
        EntityDefs.Def d = EntityDefs.get(e.bid());
        if (d == null) return;
        String geo = d.geomap().getOrDefault("default", d.geos().isEmpty() ? null : d.geos().get(0));
        if (geo == null) return;
        BedrockModel m = BedrockModel.get(geo);
        if (m == null) return;
        String mat = d.mat().getOrDefault("default", "entity");
        ResourceLocation tex = texture(d);
        RenderType rt;
        boolean bright = false;
        if (mat.contains("additive")) {
            rt = RenderType.eyes(tex);
            bright = true;
        } else if (mat.contains("emissive")) {
            rt = RenderType.entityTranslucentEmissive(tex);
            bright = true;
        } else if (mat.contains("alphatest") || mat.contains("opaque") || mat.equals("entity") || mat.equals("blackout_box")) {
            rt = RenderType.entityCutoutNoCull(tex);
        } else {
            rt = RenderType.entityTranslucent(tex);
        }
        float[] t = new float[1];
        BedrockAnim anim = PlayerAnims.currentOf(e, partialTick, t);
        ps.pushPose();
        BedrockModel.prepare(ps, e.getYRot());
        m.render(ps, buf.getBuffer(rt), bright ? LightTexture.FULL_BRIGHT : light, anim, t[0], 1.0F, 1.0F, 1.0F, 1.0F);
        ps.popPose();
    }
}
