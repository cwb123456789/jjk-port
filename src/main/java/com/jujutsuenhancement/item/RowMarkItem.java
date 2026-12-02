package com.jujutsuenhancement.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * A creative-tab layout piece: the header cell that opens a row of a group ("体术", "技能物品", ...) and the blank cells that
 * pad the row so the next group starts on a new row (the add-on's creative menu keeps its groups apart the same way).
 * They do nothing and never appear in the search tab.
 */
public class RowMarkItem extends Item {
    private final boolean blank;

    public RowMarkItem(boolean blank) {
        super(new Item.Properties().stacksTo(1));
        this.blank = blank;
    }

    @Override
    public Component getName(ItemStack stack) {
        return blank ? Component.empty() : super.getName(stack);
    }
}
