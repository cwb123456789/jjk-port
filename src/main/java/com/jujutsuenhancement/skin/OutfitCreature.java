package com.jujutsuenhancement.skin;

import com.jujutsuenhancement.bfn.BfnEntity;
import com.jujutsuenhancement.client.anim.AnimPlayerModel;
import com.jujutsuenhancement.client.anim.BedrockAnim;
import com.jujutsuenhancement.client.bedrock.BedrockModel;
import com.jujutsuenhancement.client.render.CreatureArmor;
import com.jujutsuenhancement.item.BedrockArmorItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/** 服饰替换 on a creature that wears a skin: the pieces follow the creature's own animation pose (same bones as the skin). */
final class OutfitCreature {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS};
    private static final ResourceLocation BLANK = new ResourceLocation("jujutsuenhancement", "textures/item/blank.png");
    private static AnimPlayerModel model;

    private OutfitCreature() {}

    /** called inside the creature's skin pose stack (same transform as the skin) */
    static void draw(BfnEntity e, PoseStack ps, MultiBufferSource buf, int light, BedrockAnim anim, float time, BedrockModel creature) {
        String[] ids = OutfitClient.visible(e.getId());
        if (ids == null) return;
        try {
            if (model == null) model = new AnimPlayerModel(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
            model.poseCreature(anim, time, creature == null ? null : creature::restRot);
            for (int i = 0; i < 3; i++) {
                if (ids[i].isEmpty()) continue;
                var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("jujutsuenhancement", ids[i]));
                if (!(item instanceof BedrockArmorItem armor)) continue;
                ItemStack stack = new ItemStack(armor);
                HumanoidModel<?> m = CreatureArmor.model(ids[i], e, stack, SLOTS[i], model);
                if (m == null || m == model) continue;
                ps.pushPose();
                ps.translate(0.0F, 0.75F, 0.0F);
                ps.scale(OutfitLayer.GROW, OutfitLayer.GROW, OutfitLayer.GROW);
                ps.translate(0.0F, -0.75F, 0.0F);
                try {
                    m.renderToBuffer(ps, buf.getBuffer(RenderType.armorCutoutNoCull(BLANK)), light, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
                } finally {
                    ps.popPose();
                }
            }
        } catch (RuntimeException ex) {
            // an outfit that cannot be drawn on this creature is skipped
        }
    }
}
