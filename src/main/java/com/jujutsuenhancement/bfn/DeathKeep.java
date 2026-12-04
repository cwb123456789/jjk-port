package com.jujutsuenhancement.bfn;

import com.jujutsuenhancement.JujutsuEnhancement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * What Bedrock keeps through a player's death and what an item can carry: the {@code give} components {@code minecraft:keep_on_death} (the
 * stack comes back with the respawned player) and {@code minecraft:item_lock} {@code lock_in_inventory} (it can not be dropped or put into a
 * container). Also, like Bedrock, a respawned player keeps their tags (and the engine's persistent values).
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DeathKeep {
    private static final String KEEP = "jje_keep_on_death", LOCK = "jje_lock_in_inventory";
    private static final Map<UUID, List<ItemStack>> KEPT = new HashMap<>();

    private DeathKeep() {}

    public static void mark(ItemStack st, boolean keep, boolean lock) {
        if (keep) st.getOrCreateTag().putBoolean(KEEP, true);
        if (lock) st.getOrCreateTag().putBoolean(LOCK, true);
    }

    private static boolean keeps(ItemStack st) {
        return !st.isEmpty() && st.hasTag() && st.getTag().getBoolean(KEEP);
    }

    private static boolean locked(ItemStack st) {
        return !st.isEmpty() && st.hasTag() && st.getTag().getBoolean(LOCK);
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent ev) {
        if (!(ev.getEntity() instanceof ServerPlayer p)) return;
        List<ItemStack> keep = new ArrayList<>();
        for (Iterator<ItemEntity> it = ev.getDrops().iterator(); it.hasNext(); ) {
            ItemStack st = it.next().getItem();
            if (keeps(st)) {
                keep.add(st.copy());
                it.remove();
            }
        }
        if (!keep.isEmpty()) KEPT.computeIfAbsent(p.getUUID(), k -> new ArrayList<>()).addAll(keep);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClone(PlayerEvent.Clone ev) {
        Player np = ev.getEntity(), old = ev.getOriginal();
        if (np.level().isClientSide) return;
        for (String t : old.getTags()) np.addTag(t);
        CompoundTag od = old.getPersistentData();
        for (String k : od.getAllKeys()) if (k.startsWith("bfn_") && !np.getPersistentData().contains(k)) np.getPersistentData().put(k, od.get(k).copy());
        if (ev.isWasDeath()) {
            List<ItemStack> keep = KEPT.remove(old.getUUID());
            if (keep != null) for (ItemStack st : keep) if (!np.getInventory().add(st)) np.drop(st, false);
        }
    }

    @SubscribeEvent
    public static void onToss(ItemTossEvent ev) {
        ItemStack st = ev.getEntity().getItem();
        if (!locked(st)) return;
        ev.setCanceled(true);
        Player p = ev.getPlayer();
        if (!p.level().isClientSide && !p.getInventory().add(st.copy())) p.drop(st.copy(), false);
    }

    /** a locked stack that ended up in a container (not the player's own inventory) goes back */
    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent ev) {
        if (ev.phase != TickEvent.Phase.END || !(ev.player instanceof ServerPlayer p) || p.tickCount % 5 != 0) return;
        if (p.containerMenu == p.inventoryMenu) return;
        for (Slot s : p.containerMenu.slots) {
            if (s.container instanceof Inventory) continue;
            ItemStack st = s.getItem();
            if (!locked(st)) continue;
            ItemStack back = st.copy();
            s.set(ItemStack.EMPTY);
            if (!p.getInventory().add(back)) p.drop(back, false);
        }
    }
}
