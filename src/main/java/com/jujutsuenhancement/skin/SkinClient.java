package com.jujutsuenhancement.skin;

import com.jujutsuenhancement.client.anim.AnimPlayerModel;
import com.jujutsuenhancement.client.anim.BedrockAnim;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Draws the players that wear a skin of the skin mods with the addon's animations: the skin mods' own renderer is switched off for the
 * frame (their skin state is taken out and put back), and the vanilla player render calls {@link #draw}, which poses the skin's Bedrock
 * bones with the Bedrock animation (or the vanilla pose), and draws them with the texture and a full-bright glow layer.
 */
final class SkinClient {
    private record Active(SkinBridge bridge, Object state, String skin, boolean bedrock, int entityId, MultiBufferSource buffers) {}

    private static Active active;
    private static final List<Active> TO_RESTORE = new ArrayList<>();
    private static final String[] NAMES = {"head", "body", "rightArm", "leftArm", "rightLeg", "leftLeg"};
    /** after 咒术替换: the skin screen was opened, tell the server when it is closed so the CG restarts */
    static boolean waitingScreen;
    private static final List<Integer> pendingOthers = new ArrayList<>();
    /** the pending screens of the other people of the CG are outfit screens (服饰替换) */
    private static boolean pendingOutfit;
    private static SkinBridge lastBridge;
    private static int waitTicks;

    private SkinClient() {}

    static void init() {
        MinecraftForge.EVENT_BUS.register(new SkinClient());
        AnimPlayerModel.hook = SkinClient::draw;
        com.jujutsuenhancement.client.render.BfnEntityRenderer.skinHook = SkinClient::drawCreature;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPre(RenderLivingEvent.Pre<?, ?> event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player)) return;
        for (SkinBridge b : SkinBridge.all()) {
            Object st = b.state(player.getId());
            if (st == null) continue;
            Active a = new Active(b, st, b.skinOf(st), b.bedrockOf(st), player.getId(), event.getMultiBufferSource());
            b.removeState(player.getId());   // the skin mod's own renderer sees no skin this frame
            TO_RESTORE.add(a);
            active = a;
            return;
        }
        active = null;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onPost(RenderLivingEvent.Post<?, ?> event) {
        restore();
    }

    @SubscribeEvent
    public void onRenderEnd(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END) restore();
    }

    private static void restore() {
        active = null;
        for (Active a : TO_RESTORE) a.bridge().setState(a.entityId(), a.skin(), a.bedrock());
        TO_RESTORE.clear();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !waitingScreen) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && ++waitTicks > 3) {
            waitTicks = 0;
            while (!pendingOthers.isEmpty() && (pendingOutfit || lastBridge != null)) {   // the other people of the CG: their screens, one after the other
                int id = pendingOthers.remove(0);
                if (mc.level == null || mc.level.getEntity(id) == null) continue;
                if (pendingOutfit) {
                    if (!OutfitClient.canDress(id)) continue;
                    mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal("请选择 CG 中另一个人的服饰: " + mc.level.getEntity(id).getName().getString()), true);
                    mc.setScreen(new OutfitScreen(id));
                    return;
                }
                mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal("请选择 CG 中另一个人的皮肤: " + mc.level.getEntity(id).getName().getString()), true);
                lastBridge.openScreen(id);
                return;
            }
            waitingScreen = false;
            SkinNet.CHANNEL.sendToServer(new SkinNet.Done());
        }
        if (mc.screen != null) waitTicks = 0;
    }

    /** Opens the skin screen of the (first or chosen) skin mod; the CG restarts when it is closed. */
    static void openScreen(boolean replayAfter, int[] others) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        List<SkinBridge> all = SkinBridge.all();
        if (all.isEmpty()) {
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal("没有安装皮肤包"), false);
            if (replayAfter) SkinNet.CHANNEL.sendToServer(new SkinNet.Done());
            return;
        }
        waitingScreen = replayAfter;
        waitTicks = 0;
        pendingOthers.clear();
        pendingOutfit = false;
        if (replayAfter) for (int id : others) pendingOthers.add(id);
        if (all.size() == 1) {
            lastBridge = all.get(0);
            lastBridge.openScreen(mc.player.getId());
        }
        else mc.setScreen(new PackSelectScreen(all));
    }

    /** the outfit screen replaces the skin screen: the CG restarts when it is closed, nobody else has a screen to go through */
    static void beginWait(boolean replayAfter, int[] others) {
        waitingScreen = replayAfter;
        waitTicks = 0;
        pendingOthers.clear();
        pendingOutfit = true;
        if (replayAfter) for (int id : others) pendingOthers.add(id);
    }

    static void openFrom(SkinBridge b) {
        Minecraft mc = Minecraft.getInstance();
        lastBridge = b;
        if (mc.player != null) b.openScreen(mc.player.getId());
    }

    /** the six bones of the player skeleton, whatever way a creature's geometry spells them (left_arm, leftarm, LeftArm ...) */
    private static String canonical(String name) {
        String k = name.toLowerCase(java.util.Locale.ROOT).replace("_", "").replace("-", "");
        return switch (k) {
            case "leftarm" -> "leftArm";
            case "rightarm" -> "rightArm";
            case "leftleg" -> "leftLeg";
            case "rightleg" -> "rightLeg";
            default -> name;
        };
    }

    private static float[] rad(float[] deg) {
        return new float[] {(float) Math.toRadians(deg[0]), (float) Math.toRadians(deg[1]), (float) Math.toRadians(deg[2])};
    }

    /**
     * A creature of the mod that wears a skin (the skin mods' state is by entity id): the skin's bones of the names the creature's geometry and its
     * animation use take the creature's rest rotation plus the animation's pose, so a creature that kneels or lies kneels or lies in the skin too.
     */
    private static boolean drawCreature(com.jujutsuenhancement.bfn.BfnEntity e, PoseStack ps, MultiBufferSource buffers, int light, int overlay, BedrockAnim anim, float time,
                                        com.jujutsuenhancement.client.bedrock.BedrockModel creature) {
        for (SkinBridge br : SkinBridge.all()) {
            Object st = br.state(e.getId());
            if (st == null) continue;
            String skin = br.skinOf(st);
            Object bm = skin == null ? null : br.model(st);
            SkinTextures.Pair tex = skin == null ? null : SkinTextures.get(br.texture(skin));
            if (bm == null || tex == null) return false;
            br.reset(bm);
            java.util.Set<String> names = new java.util.HashSet<>();
            if (anim != null) names.addAll(anim.boneNames());
            if (creature != null) names.addAll(creature.boneNames());
            for (String name : names) {
                Object bone = br.bone(bm, canonical(name));
                if (bone == null) continue;
                float[] rest = creature == null ? null : creature.restRot(name);
                BedrockAnim.Pose p = anim == null ? null : anim.sample(name, time);
                float[] rot = new float[3];
                if (rest != null) for (int i = 0; i < 3; i++) rot[i] += rest[i];
                if (p != null && p.rot != null) for (int i = 0; i < 3; i++) rot[i] += p.rot[i];
                br.setFromAnim(bone, rad(rot), p == null ? null : p.pos);
            }
            ps.pushPose();
            ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180.0F - e.getYRot()));
            ps.scale(-1.0F, -1.0F, 1.0F);
            ps.scale(0.9375F, 0.9375F, 0.9375F);
            ps.translate(0.0F, -1.501F, 0.0F);
            VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(tex.base()));
            br.render(bm, ps, vc, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F);
            if (tex.glow() != null) br.render(bm, ps, buffers.getBuffer(RenderType.eyes(tex.glow())), 0xF000F0, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
            OutfitCreature.draw(e, ps, buffers, light, anim, time, creature);
            ps.popPose();
            return true;
        }
        return false;
    }

    /** The render hook of the animated player model. */
    private static boolean draw(AnimPlayerModel m, PoseStack ps, VertexConsumer vanillaBuffer, int light, int overlay, float r, float g, float b, float a) {
        Active act = active;
        if (act == null || act.skin() == null) return false;
        SkinBridge br = act.bridge();
        Object bm = br.model(act.state());
        SkinTextures.Pair tex = SkinTextures.get(br.texture(act.skin()));
        if (bm == null || tex == null) return false;

        br.reset(bm);
        ModelPart[] parts = {m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg};
        // the vanilla pose as the skin mods do it: the part's change from its initial pose, added to the bone
        for (int i = 0; i < 6; i++) {
            Object bone = br.bone(bm, NAMES[i]);
            if (bone == null) continue;
            var init = parts[i].getInitialPose();
            float[] v = m.vanilla[i];
            br.addDelta(bone, v[0] - init.x, v[1] - init.y, v[2] - init.z, v[3] - init.xRot, v[4] - init.yRot, v[5] - init.zRot);
        }
        // a Bedrock animation names bones of the player skeleton: the skin's bones of those names take its pose
        BedrockAnim anim = m.curAnim;
        if (anim != null) {
            for (String name : anim.boneNames()) {
                Object bone = br.bone(bm, name);
                if (bone == null) continue;
                BedrockAnim.Pose p = anim.sample(name, m.curTime);
                if (p == null) continue;
                br.setFromAnim(bone, p.rot == null ? null : rad(p.rot), p.pos);
            }
        }
        MultiBufferSource buffers = act.buffers();
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(tex.base()));
        br.render(bm, ps, vc, light, overlay, r, g, b, a);
        if (tex.glow() != null) {
            br.render(bm, ps, buffers.getBuffer(RenderType.eyes(tex.glow())), 0xF000F0, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
        }
        if (com.jujutsuenhancement.client.render.SixEyes.has(act.entityId())) {
            Object head = br.bone(bm, "head");
            if (head != null) {
                ps.pushPose();
                br.translateTo(bm, head, ps);
                com.jujutsuenhancement.client.render.SixEyes.draw(ps, buffers);
                ps.popPose();
            }
        }
        return true;
    }
}
