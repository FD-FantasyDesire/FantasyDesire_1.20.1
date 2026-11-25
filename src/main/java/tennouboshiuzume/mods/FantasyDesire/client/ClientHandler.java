package tennouboshiuzume.mods.FantasyDesire.client;

import mods.flammpfeil.slashblade.client.renderer.LockonCircleRender;
import mods.flammpfeil.slashblade.client.renderer.gui.RankRenderer;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModel;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.client.renderer.model.BladeMotionManager;
import mods.flammpfeil.slashblade.compat.playerAnim.PlayerAnimationOverrider;
import mods.flammpfeil.slashblade.event.client.AdvancementsRecipeRenderer;
import mods.flammpfeil.slashblade.event.client.SneakingMotionCanceller;
import mods.flammpfeil.slashblade.event.client.UserPoseOverrider;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.item.ClampedItemPropertyFunction;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.registries.ForgeRegistries;
import org.apache.logging.log4j.util.LoaderUtil;
import org.jetbrains.annotations.Nullable;
import tennouboshiuzume.mods.FantasyDesire.client.particle.*;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.entity.*;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.TwinBladeMirrorRenderer;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.layer.CometBladeLayer;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.layer.FrostCrownLayer;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.layer.VoidFlameLayer;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.layer.VoidFlameSlimeOuterLayer;
import tennouboshiuzume.mods.FantasyDesire.client.text.RichClientTooltipComponent;
import tennouboshiuzume.mods.FantasyDesire.client.text.RichTooltipComponent;
import tennouboshiuzume.mods.FantasyDesire.init.FDEntitys;
import tennouboshiuzume.mods.FantasyDesire.init.FDItemsRegistry;
import tennouboshiuzume.mods.FantasyDesire.init.FDParticles;

@SuppressWarnings("removal")
@Mod.EventBusSubscriber(modid = "fantasydesire", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
@OnlyIn(Dist.CLIENT)
public class ClientHandler {
    @SubscribeEvent
    public static void onRegisterTooltipFactories(RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(RichTooltipComponent.class, RichClientTooltipComponent::new);
    }

    @SubscribeEvent
    public static void doClientStuff(final FMLClientSetupEvent event) {
        MinecraftForge.EVENT_BUS.register(BladeModelManager.getInstance());
        MinecraftForge.EVENT_BUS.register(BladeMotionManager.getInstance());
        SneakingMotionCanceller.getInstance().register();
        if (LoaderUtil.isClassAvailable("dev.kosmx.playerAnim.api.layered.AnimationStack")) {
            PlayerAnimationOverrider.getInstance().register();
        } else {
            UserPoseOverrider.getInstance().register();
        }
        LockonCircleRender.getInstance().register();
        AdvancementsRecipeRenderer.getInstance().register();
        RankRenderer.getInstance().register();
        ItemProperties.register(FDItemsRegistry.FANTASY_SLASHBLADE.get(), new ResourceLocation("slashblade:user"),
                new ClampedItemPropertyFunction() {
                    @Override
                    public float unclampedCall(ItemStack p_174564_, @Nullable ClientLevel p_174565_,
                            @Nullable LivingEntity p_174566_, int p_174567_) {
                        BladeModel.user = p_174566_;
                        return 0;
                    }
                });
    }

    @SubscribeEvent
    public static void Baked(final ModelEvent.ModifyBakingResult event) {
        bakeBlade(FDItemsRegistry.FANTASY_SLASHBLADE.get(), event);
    }

    public static void bakeBlade(Item blade, final ModelEvent.ModifyBakingResult event) {
        ModelResourceLocation loc = new ModelResourceLocation(ForgeRegistries.ITEMS.getKey(blade), "inventory");
        BladeModel model = new BladeModel(event.getModels().get(loc), event.getModelBakery());
        event.getModels().put(loc, model);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(final EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(FDEntitys.PhantomGun.get(), PhantomGunRenderer::new);
        event.registerEntityRenderer(FDEntitys.FDPhantomSword.get(), FDPhantomSwordRender::new);
        event.registerEntityRenderer(FDEntitys.FDDriveEx.get(), FDDriveExRender::new);
        event.registerEntityRenderer(FDEntitys.FDRainbowPhantomSword.get(), FDPhantomSwordRender::new);
        event.registerEntityRenderer(FDEntitys.FDEnergyBullet.get(), FDPhantomSwordRender::new);
        event.registerEntityRenderer(FDEntitys.FDBFG.get(), FDBFGRender::new);
        event.registerEntityRenderer(FDEntitys.RefinedMissile.get(), FDPhantomSwordRender::new);
        event.registerEntityRenderer(FDEntitys.FDHuntSword.get(), FDHuntSwordRender::new);
        event.registerEntityRenderer(FDEntitys.FDSlashEffect.get(), FDSlashEffectRender::new);
        event.registerEntityRenderer(FDEntitys.EnderSlashEffect.get(), EnderSlashEffectRender::new);
        event.registerEntityRenderer(FDEntitys.FDSoulPhantomSword.get(), FDSoulPhantomSwordRender::new);
        event.registerEntityRenderer(FDEntitys.FDSpearPhantomSword.get(), FDSpearPhantomSwordRender::new);
    }

    @SubscribeEvent
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        TwinBladeMirrorRenderer.reloadRenderers(event.getContext());
        for (String skin : event.getSkins()) {
            LivingEntityRenderer<Player, EntityModel<Player>> renderer = event.getSkin(skin);
            if (renderer != null) {
                PlayerRenderer rendererd = event.getSkin(skin);
                rendererd.addLayer(new CometBladeLayer(rendererd));
                rendererd.addLayer(new FrostCrownLayer(rendererd));
                rendererd.addLayer(new VoidFlameLayer<>(rendererd));
            }
        }

        for (EntityType<?> entityType : ForgeRegistries.ENTITY_TYPES.getValues()) {
            addVoidFlameLayer(event, entityType);
        }
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void addVoidFlameLayer(EntityRenderersEvent.AddLayers event, EntityType<?> entityType) {
        try {
            LivingEntityRenderer renderer = event.getRenderer((EntityType) entityType);
            if (renderer != null) {
                renderer.addLayer(new VoidFlameLayer<>(renderer));
                // 按渲染器识别，避免把继承 Slime 的岩浆怪误当作透明史莱姆。
                if (renderer instanceof net.minecraft.client.renderer.entity.SlimeRenderer slimeRenderer) {
                    slimeRenderer.addLayer(new VoidFlameSlimeOuterLayer(slimeRenderer, event.getEntityModels()));
                }
            }
        } catch (ClassCastException ignored) {
            // 末影龙由 EnderDragonRendererMixin 接入；其他非 LivingEntityRenderer 跳过附着层注册。
        }
    }

    @SubscribeEvent
    public static void onRegisterFactories(RegisterParticleProvidersEvent event) {
        var explosionProvider = new TechExplosionParticle.Provider();
        event.registerSpecial(FDParticles.TECH_EXPLOSION.get(), explosionProvider);
        event.registerSpecial(FDParticles.ARCANE_EXPLOSION.get(), explosionProvider);
        event.registerSpecial(FDParticles.GLOWING_LINE.get(), new GlowingLineParticleProvider());
        event.registerSpecial(FDParticles.SPREADING_RING.get(), new SpreadingRingParticleProvider());
        event.registerSpecial(FDParticles.FLAT_SPREADING_RING.get(), new FlatSpreadingRingParticleProvider());
        event.registerSpecial(FDParticles.COLOR_SHARD.get(), new ColorShardParticle.Provider());
        event.registerSpecial(FDParticles.ENDER_SHARD.get(), new EnderShardParticle.Provider());
        event.registerSpecial(FDParticles.BLADE_RIFT.get(), new BladeRiftParticleProvider());
        event.registerSpecial(FDParticles.COSMIC_CLEAVE.get(), new CosmicCleaveParticleProvider());
        event.registerSpecial(FDParticles.ASTRA_LIGHTNING.get(), new AstraLightningParticleProvider());
        event.registerSpecial(FDParticles.ASTRA_STAR.get(), new AstraStarParticleProvider());
    }
}
