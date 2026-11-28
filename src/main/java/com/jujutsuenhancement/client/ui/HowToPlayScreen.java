package com.jujutsuenhancement.client.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.JujutsuEnhancement;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

/**
 * The pack's ui/how_to_play_screen.json: a topic list on the left (two categories) and the topic's headers, paragraphs and
 * pictures on the right (bedrock/how_to_play.json is the pack's content, 212 blocks in 12 topics).
 */
public final class HowToPlayScreen extends Screen {
    private static JsonObject DATA;
    /** the selector order of the pack: topic ids */
    private static final String[] MAIN = {"jujutsuawakening", "jujutsuawakening11", "jujutsuawakening4", "jujutsuawakening2", "jujutsuawakening3",
            "jujutsuawakening5", "jujutsuawakening6", "jujutsuawakening7", "jujutsuawakening8", "jujutsuawakening10"};
    private static final String[] CHEATS = {"jujutsuawakening9", "jujutsuawakening12"};

    private final Screen parent;
    private String topic = "jujutsuawakening";
    private double scroll;
    private int contentH;

    public HowToPlayScreen(Screen parent) {
        super(Component.translatable("jje.howtoplay"));
        this.parent = parent;
        load();
    }

    private static void load() {
        if (DATA != null) return;
        try (var in = HowToPlayScreen.class.getResourceAsStream("/assets/" + JujutsuEnhancement.MODID + "/bedrock/how_to_play.json")) {
            DATA = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            DATA = new JsonObject();
        }
    }

    private int left() {
        return 150;
    }

    @Override
    protected void init() {
        cats.clear();
        int y = 36;
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose()).bounds(width - 70, 6, 64, 20).build());
        y = addCategory("howtoplay.category.jujutsuawakening", MAIN, y);
        addCategory("howtoplay.category.jujutsuawakeningcheats", CHEATS, y + 6);
    }

    private final List<Object[]> cats = new ArrayList<>();

    private int addCategory(String key, String[] ids, int y) {
        cats.add(new Object[] {key, y});
        y += 12;
        for (String id : ids) {
            addRenderableWidget(Button.builder(Component.translatable("howtoplay." + id), b -> {
                topic = id;
                scroll = 0;
            }).bounds(6, y, left() - 12, 18).build());
            y += 20;
        }
        return y;
    }

    private record Block(int kind, List<FormattedCharSequence> lines, ResourceLocation tex, int h) {}

    private List<Block> blocks() {
        List<Block> out = new ArrayList<>();
        JsonArray arr = DATA.has(topic) ? DATA.getAsJsonArray(topic) : new JsonArray();
        int w = width - left() - 24;
        for (var el : arr) {
            JsonArray it = el.getAsJsonArray();
            String kind = it.get(0).getAsString(), v = it.get(1).getAsString();
            switch (kind) {
                case "header" -> out.add(new Block(0, font.split(Component.literal(v), (int) (w / 1.3f)), null, 0));
                case "paragraph" -> out.add(new Block(1, font.split(Component.literal(v), w), null, 0));
                default -> {
                    String name = v.substring(v.lastIndexOf('/') + 1);
                    out.add(new Block(2, List.of(), new ResourceLocation(JujutsuEnhancement.MODID, "textures/ui/howto/" + name + ".png"), 96));
                }
            }
        }
        return out;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        g.fill(0, 0, width, 32, 0xFF202020);
        g.drawString(font, title, 8, 12, 0xFFFFFF, true);
        g.fill(left(), 32, width, height, 0x88000000);
        for (Object[] c : cats) g.drawString(font, Component.translatable((String) c[0]), 8, (Integer) c[1] + 2, 0xFFFFFF, true);
        int x0 = left() + 12, w = width - left() - 24;
        g.enableScissor(left(), 32, width, height);
        int y = 40 - (int) scroll;
        for (Block b : blocks()) {
            switch (b.kind) {
                case 0 -> {
                    y += 6;
                    var ps = g.pose();
                    for (var l : b.lines) {
                        ps.pushPose();
                        ps.translate(x0, y, 0);
                        ps.scale(1.3f, 1.3f, 1f);
                        g.drawString(font, l, 0, 0, 0xFFFFFF, true);
                        ps.popPose();
                        y += 13;
                    }
                    y += 3;
                }
                case 1 -> {
                    for (var l : b.lines) {
                        g.drawString(font, l, x0, y, 0xFFFFFF, true);
                        y += 10;
                    }
                    y += 4;
                }
                default -> {
                    FormCommon.image(g, b.tex, x0 + (w - 96) / 2, y, 96);
                    y += b.h + 6;
                }
            }
        }
        contentH = y + (int) scroll - 40;
        g.disableScissor();
        super.render(g, mx, my, pt);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double d) {
        double max = Math.max(0, contentH - (height - 60));
        scroll = Math.max(0, Math.min(max, scroll - d * 20));
        return true;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    /** small helpers shared with the form screens */
    static final class FormCommon {
        static void image(GuiGraphics g, ResourceLocation t, int x, int y, int size) {
            var ps = g.pose();
            ps.pushPose();
            ps.translate(x, y, 0);
            float s = size / 64f;
            ps.scale(s, s, 1f);
            // the pack's pictures, fitted into 128x128 squares
            g.blit(t, 0, 0, 64, 64, 0, 0, 128, 128, 128, 128);
            ps.popPose();
        }
    }
}
