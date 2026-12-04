package com.jujutsuenhancement.client.render;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.item.BedrockWeaponItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The cursed tools in the player's own view. In the addon the attachable is bound to the first-person arm (its geometry carries the arm and item bones),
 * so the player sees the arm with the 3D model in it instead of the flat icon. The arm is posed like the vanilla empty hand (swing included) and the
 * weapon is drawn in the arm's own model space, exactly like worn armour; the attachable's first-person animation (if it has one) applies on top.
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, value = Dist.CLIENT)
public final class FirstPersonWeapon {
    private static final Map<String, HeldWeaponRenderer> RENDERERS = new HashMap<>();
    private static HumanoidModel<AbstractClientPlayer> base;

    private FirstPersonWeapon() {}

    @SubscribeEvent
    public static void onHand(RenderHandEvent event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Minecraft mc = Minecraft.getInstance();
        AbstractClientPlayer player = mc.player;
        if (player == null || player.isInvisible() || mc.options.getCameraType() != net.minecraft.client.CameraType.FIRST_PERSON) return;
        var stack = event.getItemStack();
        if (!(stack.getItem() instanceof BedrockWeaponItem weapon) || !weapon.hasModel()) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer pr)) return;
        try {
            if (base == null) base = new HumanoidModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER));
            HeldWeaponRenderer renderer = RENDERERS.computeIfAbsent(weapon.id(), HeldWeaponRenderer::new);
            PoseStack ps = event.getPoseStack();
            ps.pushPose();
            armTransform(ps, player.getMainArm(), event.getSwingProgress(), event.getEquipProgress());
            renderer.prepForRender(player, stack, EquipmentSlot.CHEST, base);
            ResourceLocation texture = new ResourceLocation(JujutsuEnhancement.MODID, "textures/armor/" + weapon.id() + ".png");
            HeldWeaponRenderer.firstPerson = true;
            try {
                renderer.renderToBuffer(ps, event.getMultiBufferSource().getBuffer(RenderType.armorCutoutNoCull(texture)), event.getPackedLight(),
                        OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
            } finally {
                HeldWeaponRenderer.firstPerson = false;
            }
            if (player.getMainArm() == HumanoidArm.RIGHT) pr.renderRightHand(ps, event.getMultiBufferSource(), event.getPackedLight(), player);
            else pr.renderLeftHand(ps, event.getMultiBufferSource(), event.getPackedLight(), player);
            ps.popPose();
            event.setCanceled(true);
        } catch (RuntimeException e) {
            // a weapon that cannot be drawn in the view keeps the flat icon
            HeldWeaponRenderer.firstPerson = false;
        }
    }

    /** the vanilla pose of the bare arm in the view (ItemInHandRenderer.renderPlayerArm), up to the arm model's own space */
    private static void armTransform(PoseStack ps, HumanoidArm arm, float swing, float equip) {
        float f = arm == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        float f1 = Mth.sqrt(swing);
        float f2 = -0.3F * Mth.sin(f1 * (float) Math.PI);
        float f3 = 0.4F * Mth.sin(f1 * ((float) Math.PI * 2.0F));
        float f4 = -0.4F * Mth.sin(swing * (float) Math.PI);
        ps.translate(f * (f2 + 0.64000005F), f3 + -0.6F + equip * -0.6F, f4 + -0.71999997F);
        ps.mulPose(Axis.YP.rotationDegrees(f * 45.0F));
        float f5 = Mth.sin(swing * swing * (float) Math.PI);
        float f6 = Mth.sin(f1 * (float) Math.PI);
        ps.mulPose(Axis.YP.rotationDegrees(f * f6 * 70.0F));
        ps.mulPose(Axis.ZP.rotationDegrees(f * f5 * -20.0F));
        ps.translate(f * -1.0F, 3.6F, 3.5F);
        ps.mulPose(Axis.ZP.rotationDegrees(f * 120.0F));
        ps.mulPose(Axis.XP.rotationDegrees(200.0F));
        ps.mulPose(Axis.YP.rotationDegrees(f * -135.0F));
        ps.translate(f * 5.6F, 0.0F, 0.0F);
    }
}
