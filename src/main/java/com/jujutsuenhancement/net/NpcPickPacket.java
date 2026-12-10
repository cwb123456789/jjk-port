package com.jujutsuenhancement.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** The player pressed a button of an NPC dialogue. */
public record NpcPickPacket(int entityId, int index) {
    public static void encode(NpcPickPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.entityId);
        buf.writeVarInt(p.index);
    }

    public static NpcPickPacket decode(FriendlyByteBuf buf) {
        return new NpcPickPacket(buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(NpcPickPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer sp = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (sp != null) com.jujutsuenhancement.bfn.Npcs.pick(sp, p.entityId, p.index);
        });
        ctx.get().setPacketHandled(true);
    }
}
