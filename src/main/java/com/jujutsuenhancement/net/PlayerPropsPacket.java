package com.jujutsuenhancement.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** The properties of a player that its extra models depend on ("name=value;..."), for every client that sees the player. */
public record PlayerPropsPacket(int entityId, String text) {
    public static void encode(PlayerPropsPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.entityId);
        buf.writeUtf(p.text, 4096);
    }

    public static PlayerPropsPacket decode(FriendlyByteBuf buf) {
        return new PlayerPropsPacket(buf.readVarInt(), buf.readUtf(4096));
    }

    public static void handle(PlayerPropsPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.jujutsuenhancement.client.render.PlayerExtras.set(p.entityId, p.text)));
        ctx.get().setPacketHandled(true);
    }
}
