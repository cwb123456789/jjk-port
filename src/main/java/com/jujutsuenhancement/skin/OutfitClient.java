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

    /** the pieces of the player (target -1) or of the creature with that entity id */
    static String[] pieces(int target) {
        AbstractClientPlayer p = Minecraft.getInstance().player;
        int id = target < 0 ? (p == null ? -1 : p.getId()) : target;
        State s = STATES.get(id);
        return s == null ? new String[] {"", "", ""} : s.pieces().clone();
    }

    /** a creature of the mod that wears a skin can wear an outfit (a creature with its own model already has its clothes) */
    static boolean canDress(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(entityId) instanceof com.jujutsuenhancement.bfn.BfnEntity)) return false;
        for (SkinBridge b : SkinBridge.all()) {
            if (b.state(entityId) != null) return true;
        }
        return false;
    }

    static void openScreen(boolean replayAfter, int[] others) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        SkinClient.beginWait(replayAfter, others);
        mc.setScreen(new OutfitScreen(-1));
    }
}
