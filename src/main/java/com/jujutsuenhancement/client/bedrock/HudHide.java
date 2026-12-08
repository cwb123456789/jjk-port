package com.jujutsuenhancement.client.bedrock;

import com.jujutsuenhancement.JujutsuEnhancement;
import java.util.HashSet;
import java.util.Set;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The client side of the Bedrock {@code hud <player> hide <element>} / {@code hud <player> reset} and {@code fog <player> push|remove} commands.
 * Elements: hotbar, hunger, armor, health, progress_bar, status_effects, air_bubbles, touch_controls, paper_doll, crosshair, tooltips...
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class HudHide {
    private static final Set<String> HIDDEN = new HashSet<>();
    /** the active fog ids by user-defined name, in push order; the last one is drawn */
    private static final java.util.LinkedHashMap<String, String> FOG = new java.util.LinkedHashMap<>();

    private HudHide() {}

    /** "reset" or "hide:<element>" / "show:<element>" */
    public static void apply(String s) {
        if (s.equals("reset")) {
            HIDDEN.clear();
            return;
        }
        int i = s.indexOf(':');
        if (i < 0) return;
        String el = s.substring(i + 1);
        if (s.startsWith("hide")) HIDDEN.add(el);
        else HIDDEN.remove(el);
    }

    public static boolean hidden(String element) {
        return HIDDEN.contains(element);
    }

    /** "push:<fog id>|<name>" or "remove:<name>" */
    public static void fog(String s) {
        int i = s.indexOf(':');
        if (i < 0) return;
        String rest = s.substring(i + 1);
        if (s.startsWith("push")) {
            int b = rest.indexOf('|');
            FOG.put(b < 0 ? rest : rest.substring(b + 1), b < 0 ? rest : rest.substring(0, b));
        } else FOG.remove(rest);
    }

    /** a vanilla fog id to a (r, g, b, near, far) in blocks, 0 = default fog */
    private static float[] fogOf(String id) {
        String n = id.startsWith("minecraft:") ? id.substring(10) : id;
        return switch (n) {
            case "fog_the_end" -> new float[] {0.075F, 0.047F, 0.094F, 0F, 32F};
            case "fog_hell" -> new float[] {0.20F, 0.03F, 0.03F, 0F, 48F};
            case "fog_warped_forest" -> new float[] {0.10F, 0.05F, 0.14F, 0F, 40F};
            case "fog_crimson_forest" -> new float[] {0.19F, 0.03F, 0.03F, 0F, 40F};
            case "fog_soulsand_valley" -> new float[] {0.11F, 0.18F, 0.20F, 0F, 40F};
            case "fog_basalt_deltas" -> new float[] {0.40F, 0.40F, 0.42F, 0F, 32F};
            case "fog_deep_dark" -> new float[] {0F, 0F, 0F, 0F, 24F};
            default -> null;
        };
    }

    @SubscribeEvent
    public static void onPre(RenderGuiOverlayEvent.Pre e) {
        if (HIDDEN.isEmpty()) return;
        var id = e.getOverlay();
        boolean cancel = HIDDEN.contains("hotbar") && id == VanillaGuiOverlay.HOTBAR.type()
                || HIDDEN.contains("hunger") && id == VanillaGuiOverlay.FOOD_LEVEL.type()
                || HIDDEN.contains("armor") && id == VanillaGuiOverlay.ARMOR_LEVEL.type()
                || HIDDEN.contains("health") && id == VanillaGuiOverlay.PLAYER_HEALTH.type()
                || HIDDEN.contains("progress_bar") && id == VanillaGuiOverlay.EXPERIENCE_BAR.type()
                || HIDDEN.contains("status_effects") && id == VanillaGuiOverlay.POTION_ICONS.type()
                || HIDDEN.contains("air_bubbles") && id == VanillaGuiOverlay.AIR_LEVEL.type()
                || HIDDEN.contains("crosshair") && id == VanillaGuiOverlay.CROSSHAIR.type()
                || HIDDEN.contains("tooltips") && id == VanillaGuiOverlay.ITEM_NAME.type();
        if (cancel) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor e) {
        if (FOG.isEmpty()) return;
        float[] f = null;
        for (String id : FOG.values()) {
            float[] g = fogOf(id);
            if (g != null) f = g;
        }
        if (f == null) return;
        e.setRed(f[0]);
        e.setGreen(f[1]);
        e.setBlue(f[2]);
    }

    @SubscribeEvent
    public static void onFogRender(ViewportEvent.RenderFog e) {
        if (FOG.isEmpty()) return;
        float[] f = null;
        for (String id : FOG.values()) {
            float[] g = fogOf(id);
            if (g != null) f = g;
        }
        if (f == null) return;
        e.setNearPlaneDistance(f[3]);
        e.setFarPlaneDistance(f[4]);
        e.setCanceled(true);
    }

    /** the world was left: nothing stays hidden or pushed */
    @SubscribeEvent
    public static void onLogout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut e) {
        HIDDEN.clear();
        FOG.clear();
    }
}
