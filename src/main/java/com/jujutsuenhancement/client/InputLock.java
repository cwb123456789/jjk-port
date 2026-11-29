package com.jujutsuenhancement.client;

import com.jujutsuenhancement.JujutsuEnhancement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client side of {@code inputpermission}: movement / lateral movement keys are zeroed, the camera keeps the rotation it had when it was locked. */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class InputLock {
    private InputLock() {}

    private static int mask;
    private static boolean camHeld;
    private static float yaw, pitch;

    public static void set(int m) {
        mask = m;
        if ((m & 2) == 0) camHeld = false;
    }

    @SubscribeEvent
    public static void onMove(MovementInputUpdateEvent e) {
        var in = e.getInput();
        if ((mask & 1) != 0) {
            in.forwardImpulse = 0;
            in.leftImpulse = 0;
            in.up = false;
            in.down = false;
            in.left = false;
            in.right = false;
            in.jumping = false;
            in.shiftKeyDown = false;
        } else if ((mask & 4) != 0) {
            in.leftImpulse = 0;
            in.left = false;
            in.right = false;
        }
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent e) {
        if ((mask & 2) == 0) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        if (e.phase == TickEvent.Phase.START) {
            // we reset the rotation at the end of every frame, so a different value now was set by the server (teleport, facing): follow it
            camHeld = true;
            yaw = p.getYRot();
            pitch = p.getXRot();
        } else if (camHeld) {
            // the mouse already turned the player this frame: put it back
            p.setYRot(yaw);
            p.setXRot(pitch);
            p.yRotO = yaw;
            p.xRotO = pitch;
        }
    }

    @SubscribeEvent
    public static void onAngles(ViewportEvent.ComputeCameraAngles e) {
        if ((mask & 2) == 0 || !camHeld) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.getCameraType().isFirstPerson()) {
            e.setYaw(yaw);
            e.setPitch(pitch);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut e) {
        mask = 0;
        camHeld = false;
    }
}
