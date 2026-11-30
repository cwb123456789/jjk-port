package com.jujutsuenhancement.client.bedrock;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.bfn.BfnEntity;
import com.jujutsuenhancement.client.anim.BedrockAnim;
import com.jujutsuenhancement.client.anim.PlayerAnims;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The animations of the engine's entities: the ones their client entity plays by itself ({@code scripts.animate}, only those that fire
 * particle or sound events) and the ones a {@code playanimation} command asks for. An animation asked for before the entity has reached the
 * client waits for it for two seconds.
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class EntityAnimAuto {
    private record Wait(int id, String anim, int block, int until) {}

    private static final List<Wait> WAITING = new ArrayList<>();
    private static final Set<Integer> SEEN = new HashSet<>();
    private static int tick;

    private EntityAnimAuto() {}

    /** a {@code playanimation} of the server: {@code anim} without the "animation." prefix */
    public static void play(int entityId, String anim, int loopTicks) {
        WAITING.add(new Wait(entityId, anim, loopTicks, tick + 40));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        tick++;
        Iterator<Wait> it = WAITING.iterator();
        while (it.hasNext()) {
            Wait w = it.next();
            Entity e = mc.level.getEntity(w.id());
            if (e != null) {
                PlayerAnims.start(w.id(), w.anim(), w.block());
                it.remove();
            } else if (tick > w.until()) it.remove();
        }
        if (tick % 2 != 0) return;
        Set<Integer> now = new HashSet<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof BfnEntity b)) continue;
            now.add(e.getId());
            if (!SEEN.add(e.getId())) continue;
            EntityDefs.Def d = EntityDefs.get(b.bid());
            if (d == null) continue;
            for (String s : d.animate()) {
                String full = d.anims().getOrDefault(s, s);
                BedrockAnim a = PlayerAnims.getFull(full.startsWith("animation.") ? full : "animation." + full);
                if (a != null && (!a.events.isEmpty() || a.length > 0)) PlayerAnims.start(e.getId(), full.startsWith("animation.") ? full.substring(10) : full, 1_000_000);
            }
        }
        SEEN.retainAll(now);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        WAITING.clear();
        SEEN.clear();
    }
}
