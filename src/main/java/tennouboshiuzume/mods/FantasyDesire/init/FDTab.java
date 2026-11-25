package tennouboshiuzume.mods.FantasyDesire.init;

import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.SlashBladeItems;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.data.FantasySlashBladeDefinition;
import tennouboshiuzume.mods.FantasyDesire.data.builtin.FantasySlashBladeBuiltInRegistry;
import tennouboshiuzume.mods.FantasyDesire.utils.ItemUtils;

public class FDTab {
    // 创建一个 `DeferredRegister` 用于注册创造模式物品栏
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, FantasyDesire.MODID);

    // 注册 `Fantasy Desire` 物品栏
    public static final RegistryObject<CreativeModeTab> FANTASY_TAB = CREATIVE_MODE_TABS.register("fantasy_tab",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.fantasydesire")).icon(() -> {
                        ItemStack stack = new ItemStack(SlashBladeItems.SLASHBLADE.get());
                        stack.getCapability(ItemSlashBlade.BLADESTATE).ifPresent(s -> {
                            s.setModel(new ResourceLocation(FantasyDesire.MODID, "models/chikeflare.obj"));
                            s.setTexture(new ResourceLocation(FantasyDesire.MODID, "models/chikeflare.png"));
                        });
                        return stack;
                    }).displayItems((parameters, output) -> {
//                        output.accept(ItemUtils.CustomEffectShard(new ItemStack(SlashBladeItems.PROUDSOUL_CRYSTAL.get()), SpecialEffectsRegistry.WITHER_EDGE.get())); // 添加物品
                        fillBlades(parameters, output);
                        ItemUtils.fillSEShards(output);
//                        fillBlades(parameters, output);
                    })
                    .build());
    // 方法用于注册物品栏
    public static void register(IEventBus eventBus) {
        CREATIVE_MODE_TABS.register(eventBus);
    }
    private static void fillBlades(CreativeModeTab.ItemDisplayParameters features, CreativeModeTab.Output output) {
        FantasyDesire.getFantasySlashBladeDefinitionRegistry(features.holders()).listElements()
                .filter(entry -> !entry.is(FantasySlashBladeBuiltInRegistry.TestBlade))
                .sorted(FantasySlashBladeDefinition.COMPARATOR)
                .forEach(entry -> output.accept(entry.value().getBlade()));
    }

}