package com.jujutsuenhancement.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** The input permissions the add-on switched off with {@code inputpermission set} (bit 1 movement, 2 camera, 4 lateral movement, 8 mount/dismount). */
public record PermPacket(int mask) {
    public static void encode(PermPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.mask);
    }

    public static PermPacket decode(FriendlyByteBuf buf) {
        return new PermPacket(buf.readVarInt());
    }

    public static void handle(PermPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.jujutsuenhancement.client.InputLock.set(p.mask)));
        ctx.get().setPacketHandled(true);
    }
}
