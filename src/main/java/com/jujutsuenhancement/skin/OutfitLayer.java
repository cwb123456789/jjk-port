package com.jujutsuenhancement.skin;

import com.jujutsuenhancement.item.BedrockArmorItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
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
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Draws the pieces of the chosen outfit exactly like worn armour of the add-on (same renderer, same bones, so they follow every animation and
 * skin pose), in the slots where the player wears no real armour. Nothing is drawn when the player's model already comes with clothes.
 */
final class OutfitLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS};
    private static final ResourceLocation BLANK = new ResourceLocation("jujutsuenhancement", "textures/item/blank.png");

    OutfitLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    /** how much larger than the worn armour an outfit is drawn (keeps it off the skin's surface) */
    static final float GROW = 1.03F;

    @Override
    public void render(PoseStack ps, MultiBufferSource buf, int light, AbstractClientPlayer p, float limb, float limbAmt, float pt,
                       float age, float yaw, float pitch) {
        String[] ids = OutfitClient.visible(p.getId());
        if (ids == null || p.isInvisible() || p.isSpectator()) return;
        for (int i = 0; i < 3; i++) {
            if (ids[i].isEmpty() || !p.getItemBySlot(SLOTS[i]).isEmpty()) continue;   // real armour wins
            var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("jujutsuenhancement", ids[i]));
            if (!(item instanceof BedrockArmorItem armor)) continue;
            ItemStack stack = new ItemStack(armor);
            HumanoidModel<?> base = getParentModel();
            HumanoidModel<?> model = IClientItemExtensions.of(stack).getHumanoidArmorModel(p, stack, SLOTS[i], base);
            if (model == null || model == base) continue;
            // a skin is not as slim as the vanilla body the armour geometry is made for: the outfit is drawn slightly larger about the body's middle
            ps.pushPose();
            ps.translate(0.0F, 0.75F, 0.0F);
            ps.scale(GROW, GROW, GROW);
            ps.translate(0.0F, -0.75F, 0.0F);
            try {
                model.renderToBuffer(ps, buf.getBuffer(RenderType.armorCutoutNoCull(BLANK)), light, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
            } finally {
                ps.popPose();
            }
        }
    }
}
