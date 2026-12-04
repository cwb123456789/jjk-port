package com.jujutsuenhancement.skin;

import com.jujutsuenhancement.item.BedrockArmorItem;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import com.jujutsuenhancement.bfn.BfnEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 服饰替换, the server side: the outfit a player chose (pieces of the add-on's outfit group worn as a cosmetic layer in the slots that have no armour)
 * is kept in the player's persistent data and mirrored to every client that sees the player, with the flag "the model already comes with clothes"
 * (the transformed bodies of the add-on: Heian Sukuna, the Idle Transfiguration body...), where no outfit is changed.
 */
public final class OutfitServer {
    private static final String KEY = "jje_outfit";
    private static final String[] SLOTS = {"head", "chest", "legs"};
    private static final EquipmentSlot[] EQUIP = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS};
    private static final Map<Integer, String> LAST = new HashMap<>();

    private OutfitServer() {}

    static String[] pieces(Entity p) {
        CompoundTag t = p.getPersistentData().getCompound(KEY);
        return new String[] {t.getString("head"), t.getString("chest"), t.getString("legs")};
    }

    /** the tags / properties that switch the player's model to one that has its own clothes */
    static boolean clothed(ServerPlayer p) {
        CompoundTag d = p.getPersistentData();
        return p.getTags().contains("body_transformation") || d.getDouble("bfn_body_transformation") != 0 || d.getDouble("bfn_body_transfigure") != 0;
    }

    static void onSet(SkinNet.SetOutfit m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null || m.slot() < 0 || m.slot() > 2) return;
            Entity target = p;
            if (m.target() >= 0) {   // a creature of the mod near the sender (the other person of a CG)
                target = p.level().getEntity(m.target());
                if (!(target instanceof BfnEntity) || target.distanceToSqr(p) > 64.0 * 64.0) return;
            }
            String id = m.id();
            if (!id.isEmpty()) {
                var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("jujutsuenhancement", id));
                if (!(item instanceof BedrockArmorItem a) || a.getEquipmentSlot() != EQUIP[m.slot()]) return;
            }
            final Entity tgt = target;
            CompoundTag t = tgt.getPersistentData().getCompound(KEY);
            t.putString(SLOTS[m.slot()], id);
            tgt.getPersistentData().put(KEY, t);
            if (tgt instanceof ServerPlayer sp) push(sp, true);
            else SkinNet.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> tgt), new SkinNet.SyncOutfit(tgt.getId(), pieces(tgt), false));
        });
        ctx.get().setPacketHandled(true);
    }

    private static void push(ServerPlayer p, boolean force) {
        String[] o = pieces(p);
        boolean c = clothed(p);
        String sig = String.join("|", o) + c;
        if (!force && sig.equals(LAST.get(p.getId()))) return;
        LAST.put(p.getId(), sig);
        SkinNet.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> p), new SkinNet.SyncOutfit(p.getId(), o, c));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent e) {
        if (e.phase == TickEvent.Phase.END && e.player instanceof ServerPlayer p && p.tickCount % 10 == 0) push(p, false);
    }

    @SubscribeEvent
    public static void onTrack(PlayerEvent.StartTracking e) {
        if (e.getTarget() instanceof ServerPlayer t && e.getEntity() instanceof ServerPlayer viewer) {
            SkinNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new SkinNet.SyncOutfit(t.getId(), pieces(t), clothed(t)));
        } else if (e.getTarget() instanceof BfnEntity c && e.getEntity() instanceof ServerPlayer viewer && c.getPersistentData().contains(KEY)) {
            SkinNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new SkinNet.SyncOutfit(c.getId(), pieces(c), false));
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) push(p, true);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone e) {
        CompoundTag t = e.getOriginal().getPersistentData().getCompound(KEY);
        if (!t.isEmpty()) e.getEntity().getPersistentData().put(KEY, t.copy());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) push(p, true);
    }

    @SubscribeEvent
    public static void onDim(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) push(p, true);
    }
}
