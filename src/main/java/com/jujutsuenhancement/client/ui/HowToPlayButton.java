package com.jujutsuenhancement.client.ui;

import com.jujutsuenhancement.JujutsuEnhancement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Bedrock's pause menu has "How to Play"; the addon's pages live there, so the pause menu gets a button for them. */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class HowToPlayButton {
    private HowToPlayButton() {}

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post e) {
        if (!(e.getScreen() instanceof PauseScreen ps)) return;
        e.addListener(Button.builder(Component.translatable("jje.howtoplay"), b -> Minecraft.getInstance().setScreen(new HowToPlayScreen(ps)))
                .bounds(6, 6, 100, 20).build());
    }
}
