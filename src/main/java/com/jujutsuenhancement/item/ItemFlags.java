package com.jujutsuenhancement.item;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.JujutsuEnhancement;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingSwapItemsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Two item components of the add-on (bedrock/item_flags.json, from the behaviour pack's items):
 * {@code minecraft:can_destroy_in_creative: false} (a creative player cannot break blocks with the item in hand) and
 * {@code minecraft:allow_off_hand: false} (the swap key does not move the item to / from the off hand). The add-on's own functions still
 * put items into the off hand by command ({@code replaceitem ... slot.weapon.offhand}), which stays possible.
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ItemFlags {
    private static Set<String> noOffhand, noCreativeBreak;

    private ItemFlags() {}

    private static synchronized void load() {
        if (noOffhand != null) return;
        noOffhand = new HashSet<>();
        noCreativeBreak = new HashSet<>();
        try (InputStream in = ItemFlags.class.getResourceAsStream("/assets/" + JujutsuEnhancement.MODID + "/bedrock/item_flags.json")) {
            if (in == null) return;
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement e : o.getAsJsonArray("noOffhand")) noOffhand.add(e.getAsString());
            for (JsonElement e : o.getAsJsonArray("noCreativeBreak")) noCreativeBreak.add(e.getAsString());
        } catch (Exception ex) {
            // no flags: the items behave like plain items
        }
    }

    private static String id(ItemStack s) {
        var k = ForgeRegistries.ITEMS.getKey(s.getItem());
        return k != null && k.getNamespace().equals(JujutsuEnhancement.MODID) ? k.getPath() : "";
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock e) {
        load();
        if (e.getEntity().isCreative() && noCreativeBreak.contains(id(e.getItemStack()))) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onSwap(LivingSwapItemsEvent.Hands e) {
        load();
        if (noOffhand.contains(id(e.getItemSwappedToMainHand())) || noOffhand.contains(id(e.getItemSwappedToOffHand()))) e.setCanceled(true);
    }
}
