package com.jujutsuenhancement.registry;

import com.jujutsuenhancement.JujutsuEnhancement;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * The creative tabs: the add-on's own categories 装备 / 物品 / 自然 (construction only holds blocks, which are not ported yet).
 * Inside a tab every group (术式, 咒物, 咒具, 体术, 服装, 技能物品, ...) has its own rows, see {@link CreativeLayout}.
 */
public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, JujutsuEnhancement.MODID);

    private static RegistryObject<CreativeModeTab> tab(String category, Supplier<ItemStack> icon) {
        return TABS.register(category, () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup." + JujutsuEnhancement.MODID + "." + category))
                .icon(icon)
                .displayItems((parameters, output) -> CreativeLayout.fill(category, output))
                .build());
    }

    public static final RegistryObject<CreativeModeTab> EQUIPMENT = tab("equipment", () -> new ItemStack(ModItems.LIMITLESS_TECHNIQUE.get()));
    public static final RegistryObject<CreativeModeTab> ITEMS = tab("items", () -> new ItemStack(ModItems.UNOBTANIUM_INGOT.get()));
    public static final RegistryObject<CreativeModeTab> CONSTRUCTION = tab("construction", () -> new ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(JujutsuEnhancement.MODID, "gojo_plushie"))));
    public static final RegistryObject<CreativeModeTab> NATURE = tab("nature", () -> new ItemStack(ModItems.FLYHEAD_SPAWN_EGG.get()));

    private ModCreativeTabs() {}
}
