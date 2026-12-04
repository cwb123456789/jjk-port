package com.jujutsuenhancement.client.render;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** The attachable renderers of the armour pieces for creatures of the mod (not LivingEntity, so the item's armour-model hook cannot be used). */
public final class CreatureArmor {
    private static final Map<String, BedrockArmorRenderer> CACHE = new HashMap<>();

    private CreatureArmor() {}

    public static HumanoidModel<?> model(String id, Entity wearer, ItemStack stack, EquipmentSlot slot, HumanoidModel<?> base) {
        BedrockArmorRenderer r = CACHE.get(id);
        if (r == null && !CACHE.containsKey(id)) {
            try {
                r = new BedrockArmorRenderer(id);
            } catch (Exception e) {
                r = null;
            }
            CACHE.put(id, r);
        }
        if (r == null) return null;
        r.prepForRender(wearer, stack, slot, base);
        return r;
    }
}
