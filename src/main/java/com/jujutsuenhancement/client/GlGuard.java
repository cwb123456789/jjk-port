package com.jujutsuenhancement.client;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;

/**
 * Safety net against leaked GL state: at the start of every frame the scissor and stencil tests are switched off, the colour / depth
 * masks are restored and the viewport is the whole window again. (A leaked scissor or viewport shows as a 3D view clipped to a small
 * rectangle with everything else black.)
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class GlGuard {
    private static int leaks;

    private GlGuard() {}

    @SubscribeEvent
    public static void onFrame(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.START) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (leaks < 5) {
                boolean sc = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST), st = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
                int[] vp = new int[4];
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, vp);
                int w0 = mc.getWindow().getWidth(), h0 = mc.getWindow().getHeight();
                boolean badVp = vp[2] != w0 || vp[3] != h0;
                if (sc || st || badVp) {
                    leaks++;
                    int[] box = new int[4];
                    GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, box);
                    com.mojang.logging.LogUtils.getLogger().warn("[JujutsuEnhancement] GL state leaked into a new frame: scissor={} box={} stencilTest={} viewport={} window={}x{} (reset)",
                            sc, java.util.Arrays.toString(box), st, java.util.Arrays.toString(vp), w0, h0);
                }
            }
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GL11.glStencilMask(0xFF);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
            if (w > 0 && h > 0) RenderSystem.viewport(0, 0, w, h);
        } catch (Throwable ignored) {
            // never break a frame for a safety net
        }
    }
}
