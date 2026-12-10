package com.jujutsuenhancement.bfn;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.jujutsuenhancement.net.ModNet;
import com.jujutsuenhancement.net.NpcOpenPacket;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/**
 * The talking NPCs of the addon ({@code minecraft:npc}: 夜蛾正道, 日下部笃也, the watcher, 设计师...): the dialogue text and the
 * buttons come from the structure's entity data ({@code InterativeText}, {@code Actions}); a button runs its command lines
 * as the NPC at its place, exactly like the Bedrock NPC dialogue does.
 */
@Mod.EventBusSubscriber(modid = com.jujutsuenhancement.JujutsuEnhancement.MODID)
public final class Npcs {
    private static final String KEY = "jje_npc";

    private Npcs() {}

    /** gives the spawned entity its dialogue ({@code npc}: {name,text,act:[{n,c:[...]}]}) and its name tag */
    public static void attach(Entity en, JsonObject npc) {
        CompoundTag t = new CompoundTag();
        String name = npc.has("name") ? npc.get("name").getAsString() : "";
        t.putString("name", name);
        t.putString("text", npc.has("text") ? npc.get("text").getAsString() : "");
        ListTag acts = new ListTag();
        List<String> seen = new ArrayList<>();
        if (npc.has("act")) {
            for (JsonElement e : npc.getAsJsonArray("act")) {
                JsonObject a = e.getAsJsonObject();
                CompoundTag c = new CompoundTag();
                c.putString("n", a.get("n").getAsString());
                ListTag cmds = new ListTag();
                JsonArray ca = a.getAsJsonArray("c");
                StringBuilder key = new StringBuilder(a.get("n").getAsString());
                for (JsonElement ce : ca) {
                    cmds.add(StringTag.valueOf(ce.getAsString()));
                    key.append('\n').append(ce.getAsString());
                }
                if (seen.contains(key.toString())) continue; // the watcher repeats one button many times
                seen.add(key.toString());
                c.put("c", cmds);
                acts.add(c);
            }
        }
        t.put("act", acts);
        en.getPersistentData().put(KEY, t);
        if (!name.isEmpty()) {
            en.setCustomName(Component.literal(name));
            en.setCustomNameVisible(true);
        }
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract ev) {
        if (!(ev.getEntity() instanceof ServerPlayer sp) || ev.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
        Entity en = ev.getTarget();
        if (!en.getPersistentData().contains(KEY)) return;
        // minecraft:interact of the NPC entities: a barrier in the hand removes the NPC ("Remove NPC")
        if (sp.getMainHandItem().is(net.minecraft.world.item.Items.BARRIER)) {
            en.discard();
            ev.setCancellationResult(InteractionResult.SUCCESS);
            ev.setCanceled(true);
            return;
        }
        CompoundTag t = en.getPersistentData().getCompound(KEY);
        ListTag acts = t.getList("act", 10);
        String[] labels = new String[acts.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = acts.getCompound(i).getString("n");
        ModNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), new NpcOpenPacket(en.getId(), t.getString("name"), t.getString("text"), labels));
        ev.setCancellationResult(InteractionResult.SUCCESS);
        ev.setCanceled(true);
    }

    /** the player pressed button {@code idx} of the NPC {@code entityId} */
    public static void pick(ServerPlayer sp, int entityId, int idx) {
        Entity en = sp.level().getEntity(entityId);
        if (en == null || !en.getPersistentData().contains(KEY) || sp.distanceToSqr(en) > 10 * 10) return;
        ListTag acts = en.getPersistentData().getCompound(KEY).getList("act", 10);
        if (idx < 0 || idx >= acts.size()) return;
        ListTag cmds = acts.getCompound(idx).getList("c", 8);
        for (int i = 0; i < cmds.size(); i++) {
            try {
                BfnRuntime.runAs(en, cmds.getString(i));
            } catch (Exception ex) {
                com.mojang.logging.LogUtils.getLogger().warn("npc button: {}", ex.toString());
            }
        }
    }
}
