package com.jujutsuenhancement.client.render;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.client.anim.AnimPlayerModel;
import com.jujutsuenhancement.client.bedrock.BedrockModel;
import com.jujutsuenhancement.client.bedrock.EntityDefs;
import com.jujutsuenhancement.client.bedrock.RenderControllers;
import com.jujutsuenhancement.net.PlayerPropsSync;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * The extra models of the Bedrock player (the render controllers of player_entity.json: Mahoraga's wheel, hearts, hands, spears...): the geometry,
 * texture and material come from the player's properties, the bones named like the player's skeleton follow the animated vanilla parts.
 */
public final class PlayerExtrasLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final String[] PARTS = {"head", "body", "rightArm", "leftArm", "rightLeg", "leftLeg"};

    public PlayerExtrasLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    private static ModelPart part(PlayerModel<?> m, String name) {
        return switch (name) {
            case "head" -> m.head;
            case "body" -> m.body;
            case "rightArm" -> m.rightArm;
            case "leftArm" -> m.leftArm;
            case "rightLeg" -> m.rightLeg;
            default -> m.leftLeg;
        };
    }

    /** the conditions of the controllers (player_entity.json) that are more than "not in the first person" */
    private static boolean shown(String controller, java.util.function.ToDoubleFunction<String> prop) {
        double heart = prop.applyAsDouble("heart");
        double acc = prop.applyAsDouble("ct_accessory");
        return switch (controller) {
            case "controller.render.heart" -> heart != 10 && heart != 11 && heart != 12 && heart != 13;
            case "controller.render.sky_fabric" -> heart == 10;
            case "controller.render.sky_fabric_double" -> heart == 11;
            case "controller.render.aether_collapse" -> heart == 12;
            case "controller.render.sky_fabric_quad" -> heart == 13;
            case "controller.render.ct_accessory" -> acc != 5;
            default -> true;
        };
    }

    @Override
    public void render(PoseStack ps, MultiBufferSource buffer, int light, AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (player.isInvisible() || !PlayerExtras.any(player.getId())) return;
        EntityDefs.Def d = EntityDefs.get("minecraft:player");
        if (d == null) return;
        PlayerModel<AbstractClientPlayer> model = getParentModel();
        java.util.function.ToDoubleFunction<String> prop = n -> PlayerExtras.prop(player.getId(), n);
        java.util.List<String> active = new java.util.ArrayList<>();
        for (String c : PlayerPropsSync.CONTROLLERS) if (d.rc().contains(c) && shown(c, prop)) active.add(c);
        if (active.isEmpty()) return;

        Map<String, Object[]> frames = new HashMap<>();
        for (String name : PARTS) {
            ModelPart p = part(model, name);
            var rest = p.getInitialPose();
            ps.pushPose();
            p.translateAndRotate(ps);
            ps.translate(-rest.x / 16F, -rest.y / 16F, -rest.z / 16F);
            frames.put(name, new Object[] {new Matrix4f(ps.last().pose()), new Matrix3f(ps.last().normal())});
            ps.popPose();
        }
        var anim = model instanceof AnimPlayerModel am ? am.curAnim : null;
        float time = model instanceof AnimPlayerModel am ? am.curTime : 0;
        var poser = PlayerCtl.poser(player, anim, time, partialTick);

        for (RenderControllers.Layer layer : RenderControllers.layers(prop, d, active, true)) {
            if (layer.geometry() == null || layer.texture() == null || layer.texture().endsWith("textureoff")) continue;
            BedrockModel m = BedrockModel.get(layer.geometry());
            if (m == null) continue;
            String mat = layer.material();
            // "Texture.default" of the player is the player's own skin
            ResourceLocation tex = layer.texture().equals(d.tex().get("default")) ? player.getSkinTextureLocation()
                    : com.jujutsuenhancement.client.bedrock.BedrockAssets.orTransparent(new ResourceLocation(JujutsuEnhancement.MODID, "textures/bedrock/" + layer.texture().substring("textures/".length()) + ".png"));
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
            } else if (mat.contains("alphatest") || mat.contains("opaque") || mat.equals("entity") || mat.equals("default")) {
                rt = RenderType.entityCutoutNoCull(tex);
            } else {
                rt = RenderType.entityTranslucent(tex);
            }
            m.renderPlayer(ps, buffer.getBuffer(rt), bright ? LightTexture.FULL_BRIGHT : light, poser, frames::get, 1F, 1F, 1F, 1F);
            if (immediate && buffer instanceof MultiBufferSource.BufferSource bs) bs.endBatch(rt);
        }
    }
}
