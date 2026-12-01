package com.jujutsuenhancement.client;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.item.BfnSpawnEggItem;
import com.jujutsuenhancement.registry.ModItems;
import net.minecraft.world.item.Item;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegistryObject;

/** the two tint layers of the Bedrock creatures' spawn eggs (spawn_egg base_color / overlay_color of the client entity) */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class EggColors {
    private EggColors() {}

    @SubscribeEvent
    public static void onColors(RegisterColorHandlersEvent.Item e) {
        for (RegistryObject<? extends Item> o : ModItems.BFN_EGGS) {
            Item item = o.get();
            if (item instanceof BfnSpawnEggItem egg) e.register((stack, tint) -> 0xFF000000 | egg.color(tint), item);
        }
    }
}
