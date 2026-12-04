package com.jujutsuenhancement.skin;

import com.jujutsuenhancement.registry.CreativeLayout;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/** 服饰替换: choose the piece for head / chest / legs from the add-on's outfit group (the choice is worn at once, 完成 closes the screen). */
final class OutfitScreen extends Screen {
    private static final String[] PART_NAMES = {"头部", "上衣", "下装"};
    private static final int COLS = 3, ROWS = 6, W = 130, H = 20;
    private int part;
    private int page;
    private final int target;
    private final String[] chosen;

    /** target -1: the player's own outfit; otherwise the entity id of a creature (the other person of a CG) */
    OutfitScreen(int target) {
        super(Component.literal(target < 0 ? "服饰替换" : "服饰替换 - CG 中的另一个人"));
        this.target = target;
        this.chosen = OutfitClient.pieces(target);
    }

    private List<String> list() {
        return CreativeLayout.outfit(part);
    }

    private static ItemStack stack(String id) {
        var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("jujutsuenhancement", id));
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    private void choose(int slot, String id) {
        chosen[slot] = id;
        SkinNet.CHANNEL.sendToServer(new SkinNet.SetOutfit(target, slot, id));
        rebuildWidgets();
    }

    @Override
    protected void init() {
        int left = this.width / 2 - 3 * 70;
        for (int i = 0; i < 3; i++) {
            final int slot = i;
            Button b = Button.builder(Component.literal((part == i ? "▶ " : "") + PART_NAMES[i]), btn -> {
                part = slot;
                page = 0;
                rebuildWidgets();
            }).bounds(left + i * 142, 24, 136, 20).build();
            addRenderableWidget(b);
        }
        List<String> ids = list();
        int per = COLS * ROWS;
        int top = 52;
        int pages = Math.max(1, (ids.size() + per - 1) / per);
        page = Math.min(page, pages - 1);
        for (int k = 0; k < per; k++) {
            int idx = page * per + k;
            if (idx >= ids.size()) break;
            String id = ids.get(idx);
            boolean on = id.equals(chosen[part]);
            Component name = stack(id).getHoverName();
            Button b = Button.builder(on ? Component.literal("✔ ").append(name) : name, btn -> choose(part, on ? "" : id))
                    .bounds(this.width / 2 - 3 * 70 + (k % COLS) * (W + 12), top + (k / COLS) * 24, W, H).build();
            addRenderableWidget(b);
        }
        int bottom = this.height - 30;
        addRenderableWidget(Button.builder(Component.literal("◀"), btn -> {
            page = Math.max(0, page - 1);
            rebuildWidgets();
        }).bounds(this.width / 2 - 150, bottom, 30, 20).build());
        addRenderableWidget(Button.builder(Component.literal("▶"), btn -> {
            page = Math.min(pages - 1, page + 1);
            rebuildWidgets();
        }).bounds(this.width / 2 - 114, bottom, 30, 20).build());
        addRenderableWidget(Button.builder(Component.literal("全部脱下"), btn -> {
            for (int s = 0; s < 3; s++) choose(s, "");
        }).bounds(this.width / 2 - 70, bottom, 70, 20).build());
        addRenderableWidget(Button.builder(Component.literal("完成"), btn -> onClose()).bounds(this.width / 2 + 10, bottom, 140, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        g.drawCenteredString(this.font, this.title, this.width / 2, 8, 0xFFFFFF);
        super.render(g, mx, my, pt);
        g.drawCenteredString(this.font, Component.literal("已有真正的盔甲的部位不会显示服饰；带着衣服的变身模型不换衣"), this.width / 2, this.height - 44, 0xAAAAAA);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
