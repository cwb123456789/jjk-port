package com.jujutsuenhancement.item;

import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

/** The item of a block with a Bedrock geometry; the inventory / hand picture is the geometry itself. */
public class ModelBlockItem extends BlockItem {
    public ModelBlockItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public net.minecraft.network.chat.Component getName(ItemStack stack) {
        return BedrockItem.name(this);
    }

    @Override
    public void appendHoverText(ItemStack stack, @org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level, List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        BedrockItem.addLore(this, tooltip);
        super.appendHoverText(stack, level, tooltip, flag);
    }

    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return com.jujutsuenhancement.client.render.ModelBlockItemRenderer.INSTANCE;
            }
        });
    }
}
