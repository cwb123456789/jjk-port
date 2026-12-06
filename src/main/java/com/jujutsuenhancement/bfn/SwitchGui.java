package com.jujutsuenhancement.bfn;

import com.jujutsuenhancement.JujutsuEnhancement;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * scripts/custom_cmds.js: {@code /ds:switchgui [Unchangeable <bool>] [new|old]} (permission level 0). Switches the player's own
 * HUD between the new and the old (action bar) UI by toggling the tags {@code oldui} / {@code ui_unchange}; the world rule in
 * _scores.mcfunction keeps flipping {@code oldui} for players without {@code ui_unchange}.
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID)
public final class SwitchGui {
    private static final SuggestionProvider<CommandSourceStack> UIS = (c, b) -> {
        b.suggest("new");
        b.suggest("old");
        return b.buildFuture();
    };

    private SwitchGui() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        for (String name : new String[] {"ds:switchgui", "switchgui"}) {
            LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(name).requires(s -> s.hasPermission(0));
            root.executes(c -> run(c.getSource(), true, null));
            root.then(Commands.argument("Unchangeable", BoolArgumentType.bool())
                    .executes(c -> run(c.getSource(), BoolArgumentType.getBool(c, "Unchangeable"), null))
                    .then(Commands.argument("ui", StringArgumentType.word()).suggests(UIS)
                            .executes(c -> run(c.getSource(), BoolArgumentType.getBool(c, "Unchangeable"),
                                    StringArgumentType.getString(c, "ui")))));
            event.getDispatcher().register(root);
        }
    }

    private static int run(CommandSourceStack src, boolean unchange, String ui) {
        if (!(src.getEntity() instanceof ServerPlayer p)) return 0;
        if (unchange) p.addTag("ui_unchange");
        else p.removeTag("ui_unchange");
        if ("new".equals(ui)) p.removeTag("oldui");
        else if ("old".equals(ui)) p.addTag("oldui");
        else if (p.getTags().contains("oldui")) p.removeTag("oldui");
        else p.addTag("oldui");
        boolean old = p.getTags().contains("oldui");
        p.sendSystemMessage(Component.translatable(old ? "text.switchgui.old" : "text.switchgui.new"));
        p.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 1.0f, old ? 0.5f : 2.0f);
        return 1;
    }
}
