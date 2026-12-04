package com.jujutsuenhancement.bfn;

import com.jujutsuenhancement.JujutsuEnhancement;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/** index.js: the transfigured humans a Mahito player carries (scriptevents ds:human_count and ds:remove_humans, run by the player). */
final class MahitoItems {
    private MahitoItems() {}

    private static boolean human(ItemStack st) {
        if (st.isEmpty()) return false;
        ResourceLocation k = ForgeRegistries.ITEMS.getKey(st.getItem());
        return k != null && k.getNamespace().equals(JujutsuEnhancement.MODID)
                && (k.getPath().equals("unstable_transfigured_human") || k.getPath().equals("stable_transfigured_human"));
    }

    /** scoreboard transfigured_human_count of the player = the amount of both kinds in the whole inventory */
    static void count(Entity src) {
        if (!(src instanceof Player p)) return;
        int total = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (human(inv.getItem(i))) total += inv.getItem(i).getCount();
        BfnRuntime.runAs(p, "scoreboard objectives add transfigured_human_count dummy");
        BfnRuntime.runAs(p, "scoreboard players set @s transfigured_human_count " + total);
    }

    /** takes {@code amount} of them, first slots first */
    static void remove(Entity src, List<String> args) {
        if (!(src instanceof Player p) || args.isEmpty()) return;
        int left;
        try {
            left = (int) Double.parseDouble(args.get(0));
        } catch (NumberFormatException e) {
            return;
        }
        if (left <= 0) return;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (!human(st)) continue;
            if (st.getCount() <= left) {
                left -= st.getCount();
                inv.setItem(i, ItemStack.EMPTY);
            } else {
                st.shrink(left);
                left = 0;
            }
        }
    }
}
