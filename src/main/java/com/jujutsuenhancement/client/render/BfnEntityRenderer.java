package com.jujutsuenhancement.client.render;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.bfn.BfnEntity;
import com.jujutsuenhancement.client.anim.BedrockAnim;
import com.jujutsuenhancement.client.anim.PlayerAnims;
import com.jujutsuenhancement.client.bedrock.BedrockModel;
import com.jujutsuenhancement.client.bedrock.EntityDefs;
import com.jujutsuenhancement.client.bedrock.RenderControllers;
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
        return com.jujutsuenhancement.client.bedrock.BedrockAssets.orTransparent(new ResourceLocation(JujutsuEnhancement.MODID, "textures/bedrock/" + t.substring("textures/".length()) + ".png"));
    }

    @Override
    public boolean shouldRender(BfnEntity e, Frustum frustum, double x, double y, double z) {
        if (EntityDefs.get(e.bid()) == null) return false;
        int vis = com.jujutsuenhancement.client.ui.HudClient.vis();
        // scripts/index.js: Takada-chan is seen only by the players with the tag "delusional"; self_blind2 things not by them
        if (e.bid().equals("ds:takada_chan") && (vis & 1) == 0) return false;
        return !(e.blind2() && (vis & 1) != 0);
    }

    /** Implemented by the skin add-on: draws a creature that wears a skin instead of its own primary geometry (true = drawn). The stack is at the creature's feet. */
    public interface SkinHook {
        boolean draw(BfnEntity e, PoseStack ps, MultiBufferSource buffers, int light, int overlay, BedrockAnim anim, float time, BedrockModel creature);
    }

    public static volatile SkinHook skinHook;

    private static int hurtOverlay(BfnEntity e) {
        return e.hurtTicks() > 0 || e.deathTicks() > 0
                ? net.minecraft.client.renderer.texture.OverlayTexture.pack(net.minecraft.client.renderer.texture.OverlayTexture.u(0.0F),
                        net.minecraft.client.renderer.texture.OverlayTexture.v(true))
                : net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
    }

    @Override
    public void render(BfnEntity e, float yaw, float partialTick, PoseStack ps, MultiBufferSource buf, int light) {
        EntityDefs.Def d = EntityDefs.get(e.bid());
        if (d == null) return;
        float[] t = new float[1];
        BedrockAnim anim = PlayerAnims.currentOf(e, partialTick, t);
        // a creature that wears a skin: the skin's bones take the pose of the creature's animation, the creature's own primary geometry is not drawn
        boolean skinned = false;
        SkinHook hook = skinHook;
        String primary = d.geomap().get("default");
        if (hook != null && primary != null) {
            ps.pushPose();
            float sc = e.scale();
            if (sc != 1.0F) ps.scale(sc, sc, sc);
            if (e.deathTicks() > 0) {
                float f = (float) Math.sqrt(Math.min(1.0F, (e.deathTicks() + partialTick - 1.0F) / 20.0F * 1.6F));
                float a = 180.0F - e.getYRot();
                ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(a));
                ps.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(f * 90.0F));
                ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-a));
            }
            skinned = hook.draw(e, ps, buf, light, hurtOverlay(e), anim, t[0], BedrockModel.get(primary));
            ps.popPose();
        }
        for (RenderControllers.Layer layer : RenderControllers.layers(e, d, d.rc())) {
            if (layer.geometry() == null) continue;
            if (skinned && layer.geometry().equals(primary)) continue;
            BedrockModel m = BedrockModel.get(layer.geometry());
            if (m == null) continue;
            String mat = layer.material();
            ResourceLocation tex = texturePath(layer.texture());
            RenderType rt;
            boolean bright = layer.fullBright();
            boolean immediate = false;
            if (BedrockRenderTypes.has(mat)) {
                rt = BedrockRenderTypes.get(mat, tex);
                bright |= BedrockRenderTypes.bright(mat);
                immediate = true;
            } else if (mat.contains("additive") || mat.contains("outline")) {
                rt = RenderType.eyes(tex);
                bright = true;
            } else if (mat.contains("emissive")) {
                rt = RenderType.entityTranslucentEmissive(tex);
                bright = true;
            } else if (mat.contains("alphatest") || mat.contains("opaque") || mat.equals("entity") || mat.equals("default") || mat.equals("blackout_box")) {
                rt = RenderType.entityCutoutNoCull(tex);
            } else {
                rt = RenderType.entityTranslucent(tex);
            }
            ps.pushPose();
            float sc = e.scale();
            if (sc != 1.0F) ps.scale(sc, sc, sc);
            if (e.deathTicks() > 0) {
                // vanilla death: the creature falls sideways over a second (rotation about the axis along its body)
                float f = (float) Math.sqrt(Math.min(1.0F, (e.deathTicks() + partialTick - 1.0F) / 20.0F * 1.6F));
                float a = 180.0F - e.getYRot();
                ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(a));
                ps.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(f * 90.0F));
                ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-a));
            }
            BedrockModel.prepare(ps, e.getYRot());
            // a hit (or dead) creature is red, like the vanilla ones
            BedrockModel.overlay = e.hurtTicks() > 0 || e.deathTicks() > 0
                    ? net.minecraft.client.renderer.texture.OverlayTexture.pack(net.minecraft.client.renderer.texture.OverlayTexture.u(0.0F),
                            net.minecraft.client.renderer.texture.OverlayTexture.v(true))
                    : net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
            m.render(ps, buf.getBuffer(rt), bright ? LightTexture.FULL_BRIGHT : light, anim, t[0], 1.0F, 1.0F, 1.0F, 1.0F);
            BedrockModel.overlay = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
            ps.popPose();
            // the stencil materials depend on the order they are drawn in
            if (immediate && buf instanceof MultiBufferSource.BufferSource bs) bs.endBatch(rt);
        }
    }

    private static ResourceLocation texturePath(String t) {
        if (t == null || !t.startsWith("textures/")) return new ResourceLocation("minecraft", "textures/misc/white.png");
        return com.jujutsuenhancement.client.bedrock.BedrockAssets.orTransparent(new ResourceLocation(JujutsuEnhancement.MODID, "textures/bedrock/" + t.substring("textures/".length()) + ".png"));
    }
}
