package com.jujutsuenhancement.client.bedrock;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/** The client side of {@link com.jujutsuenhancement.net.FxOncePacket}. */
public final class OnceFx {
    private OnceFx() {}

    public static void run(String op, double[] d, String s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        switch (op) {
            case "P" -> FxShow.particleAt(s, d[0], d[1], d[2], d[3]);
            case "S" -> {
                double vol = d[3];
                boolean global = vol >= 100.0D;
                mc.getSoundManager().play(new SimpleSoundInstance(new ResourceLocation(s), SoundSource.HOSTILE, global ? 1.0F : (float) vol, (float) d[4],
                        RandomSource.create(), false, 0, global ? SoundInstance.Attenuation.NONE : SoundInstance.Attenuation.LINEAR, d[0], d[1], d[2], global));
            }
            case "T" -> mc.getSoundManager().stop(s.isEmpty() ? null : new ResourceLocation(s), null);
            case "PB" -> {
                for (int i = 0; i + 2 < d.length; i += 3) FxShow.particleAt(s, d[i], d[i + 1], d[i + 2], 0.0F);
            }
            case "L" -> FxShow.lineAt(s, d[0], d[1], d[2], d[3], d[4], d[5], d[6], d[7], d[8], d[9], d[10]);
            case "K" -> FxShow.shakeFor(d[0], (int) d[1]);
            case "F" -> MoveFx.fade(d[0], d[1], d[2], (int) d[3], (int) d[4], (int) d[5]);
            case "C" -> CgCamera.setAbs(d[0], s, d[1], d[2], d[3], d[4], d[5]);
            case "X" -> CgCamera.clear();
            case "CV" -> CgCamera.preset((int) d[0]);
            case "I" -> {
                if ((int) d[0] == 0) ImpactFrames.clear();
                else ImpactFrames.show((int) d[0]);
            }
            case "E" -> EntityAnimAuto.play((int) d[0], s, (int) d[1]);
            case "A" -> {
                mc.gui.setOverlayMessage(text(s), false);
                com.jujutsuenhancement.client.ui.HudOverlay.actionBar(text(s));
            }
            case "M" -> mc.player.sendSystemMessage(text(s));
            case "H" -> HudHide.apply(s);
            case "G" -> HudHide.fog(s);
            default -> { }
        }
    }

    /** a JSON component array of the server's rawJson, or plain text */
    private static Component text(String s) {
        if (s.startsWith("[")) {
            try {
                Component c = Component.Serializer.fromJson(s);
                if (c != null) return c;
            } catch (RuntimeException ignored) {
            }
        }
        return Component.literal(s);
    }
}
