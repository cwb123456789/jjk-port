package com.jujutsuenhancement.skin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** 服饰替换, the client side: the outfits of the players in view, the screen and the render layer. */
final class OutfitClient {
    private record State(String[] pieces, boolean clothed) {}

    private static final Map<Integer, State> STATES = new ConcurrentHashMap<>();

    private OutfitClient() {}

    static void init() {
        FMLJavaModLoadingContext.get().getModEventBus().addListener(OutfitClient::addLayers);
    }

    private static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (String skin : new String[] {"default", "slim"}) {
            if (event.getSkin(skin) instanceof PlayerRenderer r) r.addLayer(new OutfitLayer(r));
        }
    }

    static void set(int entityId, String[] pieces, boolean clothed) {
        STATES.put(entityId, new State(pieces, clothed));
    }

    /** the ids worn in head / chest / legs, or null when the player wears nothing of the outfit layer or the model already has clothes */
    static String[] visible(int entityId) {
        State s = STATES.get(entityId);
        return s == null || s.clothed() ? null : s.pieces();
    }

    static String[] mine() {
        AbstractClientPlayer p = Minecraft.getInstance().player;
        State s = p == null ? null : STATES.get(p.getId());
        return s == null ? new String[] {"", "", ""} : s.pieces().clone();
    }

    static void openScreen(boolean replayAfter) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        SkinClient.beginWait(replayAfter);
        mc.setScreen(new OutfitScreen());
    }
}
