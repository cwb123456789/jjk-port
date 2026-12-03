package com.jujutsuenhancement.item;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/** The item of a full-cube block of the add-on: name and description in the add-on's format. */
public class BedrockBlockItem extends BlockItem {
    public BedrockBlockItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        return BedrockItem.name(this);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        BedrockItem.addLore(this, tooltip);
        super.appendHoverText(stack, level, tooltip, flag);
    }
}
