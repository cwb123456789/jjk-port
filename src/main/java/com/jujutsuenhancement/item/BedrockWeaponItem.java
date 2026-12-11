package com.jujutsuenhancement.item;

import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.SingletonGeoAnimatable;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * A cursed tool (咒具) of the addon other than the katana. Its skills are the addon's own functions (held item + the
 * detect_left / detect_right / Sneaking scores, run by the Bedrock command engine); what the item adds is the model the
 * addon's attachable draws on the holder (geo/<id>.geo.json, see HeldWeaponLayer) and its idle animation.
 */
public class BedrockWeaponItem extends BedrockItem implements GeoItem {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final String id;
    @Nullable
    private final String idleAnimation;
    private final boolean hasModel;

    public BedrockWeaponItem(String id, boolean hasModel, @Nullable String idleAnimation) {
        this(id, hasModel, idleAnimation, 1, false);
    }

    /** a plain item of the add-on whose attachable draws a 3D model in the hand (the phone, the hairbrush...): it keeps its stack size and glint */
    public BedrockWeaponItem(String id, boolean hasModel, @Nullable String idleAnimation, int stack, boolean foil) {
        super(new Properties().stacksTo(stack), foil);
        this.id = id;
        this.hasModel = hasModel;
        this.idleAnimation = idleAnimation;
        SingletonGeoAnimatable.registerSyncedAnimatable(this);
    }

    public String id() {
        return id;
    }

    public boolean hasModel() {
        return hasModel;
    }

    /** the attachables that name a first-person animation (context.is_first_person): the offsets of the item and the arm in the player's view */
    private static final java.util.Map<String, String> FIRST_PERSON = java.util.Map.of(
            "festering_life_blade", "animation.festering_life_blade.firstperson");

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        String first = FIRST_PERSON.get(id);
        if (first != null) {
            controllers.add(new AnimationController<>(this, "first_person", 0, state -> {
                if (!com.jujutsuenhancement.client.render.HeldWeaponRenderer.firstPerson) return PlayState.STOP;
                state.setAnimation(RawAnimation.begin().thenLoop(first));
                return PlayState.CONTINUE;
            }));
        }
        if (idleAnimation == null) return;
        controllers.add(new AnimationController<>(this, "idle", 0, state -> {
            state.setAnimation(RawAnimation.begin().thenLoop(idleAnimation));
            return PlayState.CONTINUE;
        }).setParticleKeyframeHandler(event -> {
            // the animation's particle_effects: spawned on the holder at the named locator (locator_sword = the item's bone)
            var data = event.getKeyframeData();
            var holder = com.jujutsuenhancement.client.render.HeldWeaponRenderer.holder();
            if (holder != null) com.jujutsuenhancement.client.bedrock.FxShow.animParticle(data.getEffect(), holder, data.getLocator());
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
