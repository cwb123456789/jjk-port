package com.jujutsuenhancement.client.render;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.client.anim.PlayerAnims;
import com.jujutsuenhancement.item.BedrockWeaponItem;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoArmorRenderer;
import software.bernie.geckolib.util.RenderUtils;

/**
 * Draws a weapon's attachable on its holder, like the addon does: the bones called after the player's own (head, body,
 * leftArm, rightArm, leftLeg, rightLeg) follow the holder, the item bones (rightItem / leftItem) are children of the arms
 * and the animation of the holder (PlayerAnims) may turn the right one.
 */
public final class HeldWeaponRenderer extends GeoArmorRenderer<BedrockWeaponItem> {
    /** the holder being drawn: the particle events of the idle animation (the executioner's sword) spawn their effects on it */
    private static net.minecraft.world.entity.Entity holder;

    public static net.minecraft.world.entity.Entity holder() {
        return holder;
    }

    /** true while the weapon is drawn in the local player's view (the attachables' context.is_first_person) */
    public static boolean firstPerson;

    @Override
    public void prepForRender(net.minecraft.world.entity.Entity entity, net.minecraft.world.item.ItemStack stack,
                              net.minecraft.world.entity.EquipmentSlot slot, net.minecraft.client.model.HumanoidModel<?> baseModel) {
        holder = entity;
        super.prepForRender(entity, stack, slot, baseModel);
    }

    private GeoBone item;
    /** the attachable's material: entity_beam_additive (executioners_sword), entity_emissive_alpha (beru_daggers, mountain_buster), else the armor material */
    private final int material;

    public HeldWeaponRenderer(String id) {
        super(new GeoModel<>() {
            private final ResourceLocation model = new ResourceLocation(JujutsuEnhancement.MODID, "geo/" + id + ".geo.json");
            private final ResourceLocation texture = new ResourceLocation(JujutsuEnhancement.MODID, "textures/armor/" + id + ".png");
            private final ResourceLocation animation = new ResourceLocation(JujutsuEnhancement.MODID, "animations/" + id + ".animation.json");

            @Override public ResourceLocation getModelResource(BedrockWeaponItem i) { return model; }
            @Override public ResourceLocation getTextureResource(BedrockWeaponItem i) { return texture; }
            @Override public ResourceLocation getAnimationResource(BedrockWeaponItem i) { return animation; }
        });
        addRenderLayer(new GlintLayer<>(this));
        this.material = id.equals("executioners_sword") ? 1 : id.equals("beru_daggers") || id.equals("mountain_buster") ? 2 : 0;
    }

    @Override
    public net.minecraft.client.renderer.RenderType getRenderType(BedrockWeaponItem animatable, ResourceLocation texture,
                                                                  net.minecraft.client.renderer.MultiBufferSource bufferSource, float partialTick) {
        if (material == 1) return net.minecraft.client.renderer.RenderType.eyes(texture);
        if (material == 2) return net.minecraft.client.renderer.RenderType.entityTranslucentEmissive(texture);
        return super.getRenderType(animatable, texture, bufferSource, partialTick);
    }

    @Override
    protected void grabRelevantBones(BakedGeoModel baked) {
        if (lastModel == baked) return;
        head = baked.getBone("head").orElse(null);
        body = baked.getBone("body").orElse(null);
        rightArm = baked.getBone("rightArm").orElse(null);
        leftArm = baked.getBone("leftArm").orElse(null);
        rightLeg = baked.getBone("rightLeg").orElse(null);
        leftLeg = baked.getBone("leftLeg").orElse(null);
        rightBoot = null;
        leftBoot = null;
        item = baked.getBone("rightItem").or(() -> baked.getBone("rightitem")).orElse(null);
        lastModel = baked;
    }

    @Override
    protected void applyBoneVisibilityBySlot(EquipmentSlot slot) {
        setAllBonesVisible(true);
    }

    @Override
    protected void applyBaseTransformations(HumanoidModel<?> base) {
        follow(head, base.head, 0, 0);
        follow(body, base.body, 0, 0);
        follow(rightArm, base.rightArm, 5, 2);
        follow(leftArm, base.leftArm, -5, 2);
        follow(rightLeg, base.rightLeg, 1.9F, 12);
        follow(leftLeg, base.leftLeg, -1.9F, 12);
        if (item != null && currentEntity != null) {
            float[] r = PlayerAnims.itemRot(currentEntity.getId());
            if (r != null) item.updateRotation(item.getRotX() + (float) Math.toRadians(-r[0]),
                    item.getRotY() + (float) Math.toRadians(-r[1]), item.getRotZ() + (float) Math.toRadians(r[2]));
        }
    }

    private static void follow(GeoBone bone, ModelPart part, float dx, float dy) {
        if (bone == null) return;
        RenderUtils.matchModelPartRot(part, bone);
        bone.updatePosition(part.x + dx, dy - part.y, part.z);
    }
}
