package com.jujutsuenhancement.client;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.client.ui.HudClient;
import com.mojang.brigadier.Command;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;

/** {@code /jjecl report}: writes logs/jje-client-report.txt (GL state, window, HUD state, camera, loaded mods) for the bug reports. */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientReport {
    private ClientReport() {}

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("jjecl").then(Commands.literal("report").executes(c -> {
            String msg;
            try {
                Path f = Minecraft.getInstance().gameDirectory.toPath().resolve("logs").resolve("jje-client-report.txt");
                Files.createDirectories(f.getParent());
                Files.writeString(f, text());
                msg = "已写入 " + f;
            } catch (Throwable t) {
                msg = "写入失败: " + t;
            }
            final String shown = msg;
            c.getSource().sendSuccess(() -> Component.literal(shown), false);
            return Command.SINGLE_SUCCESS;
        })));
    }

    private static String text() {
        Minecraft mc = Minecraft.getInstance();
        StringBuilder sb = new StringBuilder();
        sb.append("GL_VENDOR=").append(GL11.glGetString(GL11.GL_VENDOR)).append('\n');
        sb.append("GL_RENDERER=").append(GL11.glGetString(GL11.GL_RENDERER)).append('\n');
        sb.append("GL_VERSION=").append(GL11.glGetString(GL11.GL_VERSION)).append('\n');
        int[] vp = new int[4], box = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, vp);
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, box);
        sb.append("viewport=").append(java.util.Arrays.toString(vp)).append(" scissorBox=").append(java.util.Arrays.toString(box))
                .append(" scissorOn=").append(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)).append(" stencilTestOn=").append(GL11.glIsEnabled(GL11.GL_STENCIL_TEST)).append('\n');
        var w = mc.getWindow();
        sb.append("window=").append(w.getWidth()).append('x').append(w.getHeight()).append(" fb=").append(w.getScreenWidth()).append('x').append(w.getScreenHeight())
                .append(" guiScale=").append(w.getGuiScale()).append(" gui=").append(w.getGuiScaledWidth()).append('x').append(w.getGuiScaledHeight()).append('\n');
        var t = mc.getMainRenderTarget();
        sb.append("mainTarget=").append(t.width).append('x').append(t.height).append(" view=").append(t.viewWidth).append('x').append(t.viewHeight)
                .append(" stencil=").append(t.isStencilEnabled()).append('\n');
        sb.append("stencilOptIn=").append(Boolean.getBoolean("jje.stencil")).append(" fps=").append(mc.getFps()).append('\n');
        sb.append("hud fresh=").append(HudClient.fresh()).append(" flags=").append(HudClient.flags()).append(" vis=").append(HudClient.vis())
                .append(" title=").append(HudClient.title).append(" nums=").append(java.util.Arrays.toString(HudClient.nums)).append('\n');
        sb.append("cgCamera=").append(com.jujutsuenhancement.client.bedrock.CgCamera.active()).append(" screen=").append(mc.screen == null ? "none" : mc.screen.getClass().getName()).append('\n');
        sb.append("cameraType=").append(mc.options.getCameraType()).append(" hideGui=").append(mc.options.hideGui).append(" renderDistance=").append(mc.options.getEffectiveRenderDistance()).append('\n');
        if (mc.player != null) {
            sb.append("player pos=").append(mc.player.position()).append(" effects=");
            for (var ef : mc.player.getActiveEffects()) sb.append(ef.getEffect().getDescriptionId()).append('x').append(ef.getAmplifier()).append(' ');
            sb.append('\n');
        }
        sb.append("mods(").append(ModList.get().size()).append("):");
        ModList.get().getMods().forEach(m -> sb.append(' ').append(m.getModId()).append('@').append(m.getVersion()));
        sb.append('\n');
        return sb.toString();
    }
}
