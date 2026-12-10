package com.jujutsuenhancement.client.ui;

import com.jujutsuenhancement.net.ModNet;
import com.jujutsuenhancement.net.NpcOpenPacket;
import com.jujutsuenhancement.net.NpcPickPacket;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** The dialogue window of a talking NPC (Bedrock's NPC form: text above, one button per action). */
public final class NpcScreen extends Screen {
    private final NpcOpenPacket npc;
    private List<FormattedCharSequence> lines = List.of();
    private int textTop, scroll, visible;

    private NpcScreen(NpcOpenPacket npc) {
        super(Component.literal(npc.name()));
        this.npc = npc;
    }

    public static void open(NpcOpenPacket p) {
        Minecraft.getInstance().setScreen(new NpcScreen(p));
    }

    @Override
    protected void init() {
        int bw = Math.min(260, width - 40);
        int n = npc.labels().length;
        int bh = 20, gap = 4;
        int btnArea = n * (bh + gap) + 8;
        int panelW = Math.min(width - 20, 340);
        // the stats NPC's text was written for a white page: black ones are unreadable on this panel
        String text = npc.text().replace("§0", "§f");
        lines = font.split(Component.literal(text), panelW - 24);
        textTop = 34;
        visible = Math.max(3, (height - textTop - btnArea - 30) / font.lineHeight);
        int y = Math.min(height - btnArea - 8, textTop + Math.min(lines.size(), visible) * font.lineHeight + 12);
        for (int i = 0; i < n; i++) {
            final int idx = i;
            addRenderableWidget(Button.builder(Component.literal(npc.labels()[i]), b -> {
                ModNet.CHANNEL.sendToServer(new NpcPickPacket(npc.entityId(), idx));
                onClose();
            }).bounds((width - bw) / 2, y + i * (bh + gap), bw, bh).build());
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        int max = Math.max(0, lines.size() - visible);
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(delta)));
        return true;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        int panelW = Math.min(width - 20, 340);
        int x0 = (width - panelW) / 2;
        int shown = Math.min(lines.size(), visible);
        g.fill(x0, 8, x0 + panelW, textTop + shown * font.lineHeight + 8, 0xC0101018);
        g.drawCenteredString(font, Component.literal(npc.name()), width / 2, 14, 0xFFFFFF);
        for (int i = 0; i < shown; i++) {
            int li = scroll + i;
            if (li >= lines.size()) break;
            g.drawString(font, lines.get(li), x0 + 12, textTop + i * font.lineHeight, 0xFFFFFF, false);
        }
        if (lines.size() > visible) g.drawString(font, "▲▼", x0 + panelW - 22, 14, 0xAAAAAA, false);
        super.render(g, mx, my, pt);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
