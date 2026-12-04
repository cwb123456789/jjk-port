package com.jujutsuenhancement.skin;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Packets of the add-on: open the skin screen on the client (S2C) and tell the server that it was closed (C2S). */
final class SkinNet {
    private static final String VERSION = "2";
    static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation("jujutsuenhancement", "skin"),
            () -> VERSION, v -> true, v -> true);

    record Open(boolean replayAfter, int[] others, boolean outfit) {}

    /** C2S: wear (or, with an empty id, take off) a piece of outfit in the slot 0 head, 1 chest, 2 legs; target -1 = the sender, else a creature's entity id */
    record SetOutfit(int target, int slot, String id) {}

    /** S2C: the outfit of an entity (ids of head, chest, legs; "" for none) and whether its model already comes with clothes */
    record SyncOutfit(int entityId, String[] pieces, boolean clothed) {}

    record Done() {}

    private SkinNet() {}

    static void register() {
        int id = 0;
        CHANNEL.registerMessage(id++, Open.class, (m, b) -> {
            b.writeBoolean(m.replayAfter());
            b.writeVarIntArray(m.others());
            b.writeBoolean(m.outfit());
        }, b -> new Open(b.readBoolean(), b.readVarIntArray(), b.readBoolean()), SkinNet::onOpen);
        CHANNEL.registerMessage(id++, SetOutfit.class, (m, b) -> {
            b.writeInt(m.target());
            b.writeVarInt(m.slot());
            b.writeUtf(m.id());
        }, b -> new SetOutfit(b.readInt(), b.readVarInt(), b.readUtf()), OutfitServer::onSet);
        CHANNEL.registerMessage(id++, SyncOutfit.class, (m, b) -> {
            b.writeVarInt(m.entityId());
            for (int i = 0; i < 3; i++) b.writeUtf(m.pieces()[i]);
            b.writeBoolean(m.clothed());
        }, b -> new SyncOutfit(b.readVarInt(), new String[] {b.readUtf(), b.readUtf(), b.readUtf()}, b.readBoolean()), SkinNet::onSync);
        CHANNEL.registerMessage(id++, Done.class, (m, b) -> {}, b -> new Done(), SkinNet::onDone);
    }

    static void open(ServerPlayer p, boolean replayAfter, int[] others, boolean outfit) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new Open(replayAfter, others, outfit));
    }

    private static void onSync(SyncOutfit m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> OutfitClient.set(m.entityId(), m.pieces(), m.clothed())));
        ctx.get().setPacketHandled(true);
    }

    private static void onOpen(Open m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            if (m.outfit()) OutfitClient.openScreen(m.replayAfter(), m.others());
            else SkinClient.openScreen(m.replayAfter(), m.others());
        }));
        ctx.get().setPacketHandled(true);
    }

    private static void onDone(Done m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) com.jujutsuenhancement.combat.CgSessions.resume(p);
        });
        ctx.get().setPacketHandled(true);
    }
}
