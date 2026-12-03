package com.jujutsuenhancement.item;

import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import com.jujutsuenhancement.block.BedrockBlock;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** items/crowbar.json: 2000 durability, damage 4, digs the blocks tagged ds:crowbar_needed (the crates) at speed 10, repaired with iron. */
public class CrowbarItem extends BedrockItem {
    private static final java.util.UUID DAMAGE = java.util.UUID.fromString("5d3a3a1c-6f0e-4c63-9a1e-0b6b1c1d7a01");
    private final Multimap<Attribute, AttributeModifier> modifiers;

    public CrowbarItem() {
        super(new Properties().stacksTo(1).durability(2000));
        // Bedrock's minecraft:damage 4 is the total damage, the hand already gives 1
        modifiers = ImmutableMultimap.of(Attributes.ATTACK_DAMAGE,
                new AttributeModifier(DAMAGE, "Weapon modifier", 3.0, AttributeModifier.Operation.ADDITION));
    }

    @Override
    public float getDestroySpeed(ItemStack stack, BlockState state) {
        return state.getBlock() instanceof BedrockBlock b && b.hasTag("ds:crowbar_needed") ? 10.0F : 1.0F;
    }

    @Override
    public Multimap<Attribute, AttributeModifier> getDefaultAttributeModifiers(EquipmentSlot slot) {
        return slot == EquipmentSlot.MAINHAND ? modifiers : super.getDefaultAttributeModifiers(slot);
    }

    @Override
    public boolean isValidRepairItem(ItemStack stack, ItemStack repair) {
        return repair.is(Items.IRON_INGOT) || repair.is(Items.IRON_NUGGET) || super.isValidRepairItem(stack, repair);
    }

    @Override
    public int getEnchantmentValue() {
        return 1;
    }

    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack, net.minecraft.world.item.enchantment.Enchantment enchantment) {
        return enchantment.category == net.minecraft.world.item.enchantment.EnchantmentCategory.DIGGER
                || enchantment.category == net.minecraft.world.item.enchantment.EnchantmentCategory.BREAKABLE
                || enchantment.category == net.minecraft.world.item.enchantment.EnchantmentCategory.WEAPON;
    }
}
