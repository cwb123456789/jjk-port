package com.jujutsuenhancement.item;

import com.jujutsuenhancement.bfn.BedrockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

/** The spawn egg of a creature of the behaviour pack (is_spawnable): spawns the Bedrock entity and starts it with minecraft:entity_spawned. */
public class BfnSpawnEggItem extends Item {
    private final String bedrockId;
    private final int base, overlay;

    public BfnSpawnEggItem(String bedrockId, int base, int overlay, Properties properties) {
        super(properties);
        this.bedrockId = bedrockId;
        this.base = base;
        this.overlay = overlay;
    }

    public int color(int tintIndex) {
        return tintIndex == 0 ? base : overlay;
    }

    @Override
    public Component getName(ItemStack stack) {
        return BedrockItem.name(this);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (!(ctx.getLevel() instanceof ServerLevel lv)) return InteractionResult.SUCCESS;
        BlockPos pos = ctx.getClickedPos();
        Direction face = ctx.getClickedFace();
        BlockPos at = lv.getBlockState(pos).getCollisionShape(lv, pos).isEmpty() ? pos : pos.relative(face);
        Entity e = BedrockEntities.create(lv, bedrockId);
        if (e == null) return InteractionResult.FAIL;
        e.moveTo(at.getX() + 0.5, at.getY() + (face == Direction.DOWN ? -e.getBbHeight() : 0), at.getZ() + 0.5, ctx.getLevel().random.nextFloat() * 360F, 0);
        if (ctx.getItemInHand().hasCustomHoverName()) e.setCustomName(ctx.getItemInHand().getHoverName());
        lv.addFreshEntity(e);
        BedrockEntities.start(e, null);
        if (ctx.getPlayer() == null || !ctx.getPlayer().getAbilities().instabuild) ctx.getItemInHand().shrink(1);
        return InteractionResult.CONSUME;
    }
}
