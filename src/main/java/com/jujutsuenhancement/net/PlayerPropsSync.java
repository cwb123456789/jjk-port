package com.jujutsuenhancement.net;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/**
 * Properties are not sent to clients: the ones the player's extra models (the Bedrock player's render controllers: wheel, heart, hands, weapons...)
 * are chosen by are mirrored to every client that sees the player, when they change.
 */
@Mod.EventBusSubscriber(modid = com.jujutsuenhancement.JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerPropsSync {
    private static final Map<Integer, String> LAST = new HashMap<>();
    private static List<String> names;

    /**
     * The render controllers of the Bedrock player (player_entity.json) that draw an extra model on the player, chosen by its properties. Left out:
     * the vanilla player ones, the six eyes (own layer), the katana (held item layer), the Sukuna markings (not wanted) and the locators.
     */
    public static final List<String> CONTROLLERS = List.of(
            "controller.render.hazy_moon",
            "controller.render.pachinkohand1",
            "controller.render.mahoraga_wheel",
            "controller.render.extermination_sword",
            "controller.render.playful_cloud",
            "controller.render.extermination_swordretracted",
            "controller.render.joystick",
            "controller.render.evidence",
            "controller.render.ct_accessory",
            "controller.render.burnt_leg",
            "controller.render.heart",
            "controller.render.sky_fabric",
            "controller.render.sky_fabric_double",
            "controller.render.aether_collapse",
            "controller.render.sky_fabric_quad",
            "controller.render.heart_wound",
            "controller.render.fuga_spear",
            "controller.render.weapon_hands",
            "controller.render.fuga_scythe",
            "controller.render.torn_limb",
            "controller.render.kamutoke",
            "controller.render.miracle",
            "controller.render.hiten",
            "controller.render.hollow_basket",
            "controller.render.granite_cero",
            "controller.render.granite_cero_outline",
            "controller.render.slash_template",
            "controller.render.heian_sukuna", "controller.render.body_transfigure", "controller.render.mahito_weapons");

    private PlayerPropsSync() {}

    /** every property name the extra-model controllers read (scanned once from the pack's render controllers) */
    private static List<String> names() {
        if (names != null) return names;
        Set<String> out = new LinkedHashSet<>();
        try (var in = PlayerPropsSync.class.getResourceAsStream("/assets/jujutsuenhancement/bedrock/render_controllers.json")) {
            if (in != null) {
                JsonObject all = JsonParser.parseReader(new InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                Pattern pat = Pattern.compile("property:([A-Za-z0-9_]+)");
                for (String c : CONTROLLERS) {
                    if (!all.has(c)) continue;
                    Matcher m = pat.matcher(all.get(c).toString());
                    while (m.find()) out.add(m.group(1));
                }
            }
        } catch (Exception ignored) {
            // no extra models then
        }
        // the properties the player's animation controllers switch by (player_controllers.json)
        try (var in = PlayerPropsSync.class.getResourceAsStream("/assets/jujutsuenhancement/bedrock/player_controllers.json")) {
            if (in != null) {
                String all = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                Matcher m = Pattern.compile("property:([A-Za-z0-9_]+)").matcher(all);
                while (m.find()) out.add(m.group(1));
            }
        } catch (Exception ignored) {
            // no controllers then
        }
        names = new ArrayList<>(out);
        return names;
    }

    private static String text(ServerPlayer p) {
        StringBuilder sb = new StringBuilder();
        for (String n : names()) {
            double v = com.jujutsuenhancement.bfn.PropAccess.property(p, n);
            if (v != 0) sb.append(n).append('=').append(v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v)).append(';');
        }
        return sb.toString();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || p.tickCount % 4 != 0) return;
        String t = text(p);
        String old = LAST.get(p.getId());
        if (old == null ? t.isEmpty() : old.equals(t)) return;
        LAST.put(p.getId(), t);
        ModNet.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> p), new PlayerPropsPacket(p.getId(), t));
    }

    @SubscribeEvent
    public static void onTrack(PlayerEvent.StartTracking e) {
        if (e.getTarget() instanceof ServerPlayer t && e.getEntity() instanceof ServerPlayer viewer) {
            String s = text(t);
            if (!s.isEmpty()) ModNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new PlayerPropsPacket(t.getId(), s));
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) LAST.remove(p.getId());
    }
}
