package com.jujutsuenhancement.client.render;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.item.BedrockWeaponItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** Draws the cursed tools (not the katana) on the players that hold them; the flat item model is hidden in the third person. */
public final class HeldWeaponLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final java.util.Set<String> BROKEN = new java.util.HashSet<>();
    private final Map<String, HeldWeaponRenderer> renderers = new HashMap<>();

    public HeldWeaponLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int light, AbstractClientPlayer player, float limbSwing,
                       float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof BedrockWeaponItem weapon) || !weapon.hasModel() || player.isInvisible()) return;
        if (BROKEN.contains(weapon.id())) return;
        try {
            HeldWeaponRenderer renderer = renderers.computeIfAbsent(weapon.id(), HeldWeaponRenderer::new);
            renderer.prepForRender(player, stack, EquipmentSlot.CHEST, getParentModel());
            ResourceLocation texture = new ResourceLocation(JujutsuEnhancement.MODID, "textures/armor/" + weapon.id() + ".png");
            VertexConsumer consumer = buffer.getBuffer(RenderType.armorCutoutNoCull(texture));
            renderer.renderToBuffer(poseStack, consumer, light, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
        } catch (RuntimeException ex) {
            // a model that cannot be drawn must not take the game down: it is skipped from now on (reported once)
            BROKEN.add(weapon.id());
            com.mojang.logging.LogUtils.getLogger().warn("held model {} disabled: {}", weapon.id(), ex.toString());
        }
    }
}
