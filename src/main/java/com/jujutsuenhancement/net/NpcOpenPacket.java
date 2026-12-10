package com.jujutsuenhancement.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** The server opens the dialogue of a talking NPC: its name, its text and the labels of its buttons. */
public record NpcOpenPacket(int entityId, String name, String text, String[] labels) {
    public static void encode(NpcOpenPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.entityId);
        buf.writeUtf(p.name, 4096);
        buf.writeUtf(p.text, 32767);
        buf.writeVarInt(p.labels.length);
        for (String l : p.labels) buf.writeUtf(l, 1024);
    }

    public static NpcOpenPacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        String n = buf.readUtf(4096);
        String t = buf.readUtf(32767);
        String[] l = new String[buf.readVarInt()];
        for (int i = 0; i < l.length; i++) l[i] = buf.readUtf(1024);
        return new NpcOpenPacket(id, n, t, l);
    }

    public static void handle(NpcOpenPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.jujutsuenhancement.client.ui.NpcScreen.open(p)));
        ctx.get().setPacketHandled(true);
    }
}
