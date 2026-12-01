package com.jujutsuenhancement.client;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.client.ui.HudClient;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * scripts/index.js: a player with the tag self_blind gets "delusional_cantsee2" (scale 0) on his own body, for himself only,
 * so he cannot see his own model (other players still see it).
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SelfBlind {
    private SelfBlind() {}

    @SubscribeEvent
    public static void onRender(RenderPlayerEvent.Pre e) {
        if (e.getEntity() == Minecraft.getInstance().player && (HudClient.vis() & 2) != 0) e.setCanceled(true);
    }
}
