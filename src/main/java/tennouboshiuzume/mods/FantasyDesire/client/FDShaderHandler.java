package tennouboshiuzume.mods.FantasyDesire.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import tennouboshiuzume.mods.FantasyDesire.client.compat.FDShaderCompat;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;

import java.io.IOException;

/**
 * 自定义核心着色器处理器
 * 注册和管理模组自定义的 GLSL 着色器程序（.vsh / .fsh / .json）
 */
@OnlyIn(Dist.CLIENT)
public class FDShaderHandler {
    private static final java.util.Map<String, ShaderInstance> techExplosionShaders = new java.util.HashMap<>();
    public static ShaderInstance getTechExplosionShader(String material) { return techExplosionShaders.get(material); }
    public static boolean isTechExplosionLoaded() { return techExplosionShaders.size() == 5; }

    /** 十字星型闪光的自定义核心着色器实例 */
    private static ShaderInstance crossFlashShader;

    /** BFG 日冕电浆能量球的自定义核心着色器实例 */
    private static ShaderInstance bfgCoronaShader;

    /** BFG 敌人连接桥的自定义核心着色器实例 */
    private static ShaderInstance bfgBridgeShader;
    private static ShaderInstance bladeRiftShader;
    private static ShaderInstance cosmicCleaveShader;
    private static boolean cosmicCleaveShaderLoaded;
    private static ShaderInstance cosmicCleaveFastShader;
    private static boolean cosmicCleaveFastShaderLoaded;
    private static ShaderInstance cosmicCleaveDataShader;
    private static boolean cosmicCleaveDataShaderLoaded;
    private static ShaderInstance astraLightningShader;
    private static ShaderInstance astraStarShader;
    private static ShaderInstance frostFieldShader;
    private static ShaderInstance frostCrystalShader;
    private static ShaderInstance glacierWaveShader;
    private static boolean glacierWaveShaderLoaded;
    private static ShaderInstance voidFlameShader;
    private static ShaderInstance shinShader;
    private static ShaderInstance starlessEffectShader;
    private static ShaderInstance starlessImpactShader;
    private static ShaderInstance starlessSkyShader;
    private static boolean starlessSkyShaderLoaded;
    private static boolean starlessImpactShaderLoaded;
    private static boolean starlessEffectShaderLoaded;
    private static ShaderInstance twinDuelShader;
    private static ShaderInstance crimsonGardenShader;
    private static ShaderInstance crimsonFinaleShader;
    private static ShaderInstance crimsonGroundShader;
    private static ShaderInstance pureSnowPrismShader;
    private static ShaderInstance rainbowFilamentsShader;
    public static ShaderInstance getRainbowFilamentsShader() { return rainbowFilamentsShader; }
    public static boolean isRainbowFilamentsShaderLoaded() { return rainbowFilamentsShader != null; }
    public static ShaderInstance getPureSnowPrismShader() { return pureSnowPrismShader; }
    public static boolean isPureSnowPrismShaderLoaded() {
        return pureSnowPrismShader != null;
    }
    public static ShaderInstance getCrimsonGardenShader() { return crimsonGardenShader; }
    public static boolean isCrimsonGardenShaderLoaded() { return crimsonGardenShader != null; }
    public static ShaderInstance getCrimsonFinaleShader() { return crimsonFinaleShader; }
    public static boolean isCrimsonFinaleShaderLoaded() { return crimsonFinaleShader != null; }
    public static ShaderInstance getCrimsonGroundShader() { return crimsonGroundShader; }
    public static boolean isCrimsonGroundShaderLoaded() { return crimsonGroundShader != null; }
    private static boolean twinDuelShaderLoaded;

    /** 着色器是否成功加载 */
    private static boolean crossFlashShaderLoaded = false;

    /** BFG 日冕电浆能量球着色器是否成功加载 */
    private static boolean bfgCoronaShaderLoaded = false;

    /** BFG 敌人连接桥着色器是否成功加载 */
    private static boolean bfgBridgeShaderLoaded = false;
    private static boolean bladeRiftShaderLoaded = false;
    private static boolean astraLightningShaderLoaded = false;
    private static boolean astraStarShaderLoaded = false;

    /** 寒霜风暴球形能量场着色器是否成功加载 */
    private static boolean frostFieldShaderLoaded = false;
    private static boolean frostCrystalShaderLoaded = false;
    private static boolean voidFlameShaderLoaded = false;
    private static boolean shinShaderLoaded = false;

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(FDShaderHandler::onRegisterShaders);
        // System.out.println("[FantasyDesire] Registered cross flash shader handler on
        // MOD event bus.");
    }

    public static ShaderInstance getCrossFlashShader() {
        return crossFlashShader;
    }

    public static ShaderInstance getBfgCoronaShader() {
        return bfgCoronaShader;
    }

    public static ShaderInstance getBfgBridgeShader() {
        return bfgBridgeShader;
    }

    public static ShaderInstance getBladeRiftShader() {
        return bladeRiftShader;
    }

    public static ShaderInstance getStarlessImpactShader() {
        return starlessImpactShader;
    }

    public static ShaderInstance getTwinDuelShader() { return twinDuelShader; }

    public static boolean isTwinDuelShaderLoaded() {
        return twinDuelShaderLoaded && twinDuelShader != null;
    }

    public static ShaderInstance getStarlessSkyShader() {
        return starlessSkyShader;
    }

    public static boolean isStarlessSkyShaderLoaded() {
        return starlessSkyShaderLoaded && starlessSkyShader != null;
    }

    public static boolean isStarlessImpactShaderLoaded() {
        return starlessImpactShaderLoaded && starlessImpactShader != null;
    }

    public static ShaderInstance getStarlessEffectShader() {
        return starlessEffectShader;
    }

    public static boolean isStarlessEffectShaderLoaded() {
        return starlessEffectShaderLoaded && starlessEffectShader != null;
    }

    public static ShaderInstance getCosmicCleaveShader() {
        return cosmicCleaveShader;
    }

    public static boolean isCosmicCleaveShaderLoaded() {
        return cosmicCleaveShaderLoaded && cosmicCleaveShader != null;
    }

    public static ShaderInstance getCosmicCleaveFastShader() {
        return cosmicCleaveFastShader;
    }

    public static boolean isCosmicCleaveFastShaderLoaded() {
        return cosmicCleaveFastShaderLoaded && cosmicCleaveFastShader != null;
    }

    public static ShaderInstance getCosmicCleaveDataShader() {
        return cosmicCleaveDataShader;
    }

    public static boolean isCosmicCleaveDataShaderLoaded() {
        return cosmicCleaveDataShaderLoaded && cosmicCleaveDataShader != null;
    }

    public static ShaderInstance getAstraLightningShader() {
        return astraLightningShader;
    }

    public static boolean isAstraLightningShaderLoaded() {
        return astraLightningShaderLoaded && astraLightningShader != null;
    }

    public static ShaderInstance getAstraStarShader() {
        return astraStarShader;
    }

    public static boolean isAstraStarShaderLoaded() {
        return astraStarShaderLoaded && astraStarShader != null;
    }

    public static ShaderInstance getFrostFieldShader() {
        return frostFieldShader;
    }

    public static ShaderInstance getFrostCrystalShader() {
        return frostCrystalShader;
    }

    public static boolean isFrostCrystalShaderLoaded() {
        return frostCrystalShaderLoaded && frostCrystalShader != null;
    }

    public static ShaderInstance getGlacierWaveShader() {
        return glacierWaveShader;
    }

    public static boolean isGlacierWaveShaderLoaded() {
        return glacierWaveShaderLoaded && glacierWaveShader != null;
    }

    public static ShaderInstance getVoidFlameShader() {
        return voidFlameShader;
    }

    public static ShaderInstance getShinShader() {
        return shinShader;
    }

    public static boolean isShinShaderLoaded() {
        return shinShaderLoaded && shinShader != null;
    }

    public static boolean isCrossFlashShaderLoaded() {
        return crossFlashShaderLoaded && crossFlashShader != null;
    }

    public static boolean isBfgCoronaShaderLoaded() {
        return bfgCoronaShaderLoaded && bfgCoronaShader != null;
    }

    public static boolean isBfgBridgeShaderLoaded() {
        return bfgBridgeShaderLoaded && bfgBridgeShader != null;
    }

    public static boolean isBladeRiftShaderLoaded() {
        return bladeRiftShaderLoaded && bladeRiftShader != null;
    }

    public static boolean isFrostFieldShaderLoaded() {
        return frostFieldShaderLoaded && frostFieldShader != null;
    }

    public static boolean isVoidFlameShaderLoaded() {
        return voidFlameShaderLoaded && voidFlameShader != null;
    }

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        FDShaderCompat.resetShaders();
        techExplosionShaders.clear();
        tennouboshiuzume.mods.FantasyDesire.client.renderer.TechExplosionRenderer.onShaderReload();
        for (String material : tennouboshiuzume.mods.FantasyDesire.client.renderer.TechExplosionRenderer.MATERIALS) {
            try {
                ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                        FantasyDesire.prefix("fd_tech_explosion_" + material), DefaultVertexFormat.POSITION_COLOR_TEX);
                FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD,
                        loaded -> techExplosionShaders.put(material, loaded));
            } catch (IOException error) {
                System.err.println("[FantasyDesire] Tech 爆炸材质加载失败 " + material + ": " + error);
            }
        }
        tennouboshiuzume.mods.FantasyDesire.client.renderer.GlacierWaveRenderer.onShaderReload();
        glacierWaveShader = null;
        glacierWaveShaderLoaded = false;
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_glacier_wave"), DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> {
                        glacierWaveShader = loaded;
                        glacierWaveShaderLoaded = true;
                    });
        } catch (IOException error) {
            System.err.println("[FantasyDesire] 冰浪着色器加载失败: " + error.getMessage());
            glacierWaveShader = null;
            glacierWaveShaderLoaded = false;
        }
        pureSnowPrismShader = null;
        tennouboshiuzume.mods.FantasyDesire.client.renderer.PureSnowPrismRenderer.onShaderReload();
        try {
            ShaderInstance prism = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_pure_snow_prism"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, prism, FDShaderCompat.Pass.POST_WORLD, loaded -> pureSnowPrismShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 七曜棱镜加载失败: " + error); }
        rainbowFilamentsShader = null;
        try {
            ShaderInstance filaments = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_rainbow_filaments"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, filaments, FDShaderCompat.Pass.POST_WORLD, loaded -> rainbowFilamentsShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 虹彩气旋加载失败: " + error); }
        crimsonGardenShader = null;
        crimsonFinaleShader = null;
        crimsonGroundShader = null;
        tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenRenderer.onShaderReload();
        try {
            ShaderInstance ground = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_crimson_ground"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, ground, FDShaderCompat.Pass.POST_WORLD, loaded -> crimsonGroundShader = loaded);
        } catch (java.io.IOException error) {
            System.err.println("[FantasyDesire] 永恒庭院地面投影加载失败: " + error);
        }
        try {
            ShaderInstance finale = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_crimson_finale"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, finale, FDShaderCompat.Pass.POST_WORLD, loaded -> crimsonFinaleShader = loaded);
        } catch (java.io.IOException error) {
            System.err.println("[FantasyDesire] 永恒庭院终幕滤镜加载失败: " + error);
        }
        try {
            ShaderInstance garden = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_crimson_garden"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, garden, FDShaderCompat.Pass.DEFERRED_WORLD, loaded -> crimsonGardenShader = loaded);
        } catch (java.io.IOException error) {
            System.err.println("[FantasyDesire] 永恒庭院着色器加载失败: " + error);
        }
        twinDuelShader = null;
        twinDuelShaderLoaded = false;
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_twin_duel"), DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.DEFERRED_WORLD, loaded -> {
                twinDuelShader = loaded;
                twinDuelShaderLoaded = true;
            });
        } catch (IOException exception) {
            System.err.println("[FantasyDesire] 双子决斗着色器加载失败：" + exception.getMessage());
        }
        tennouboshiuzume.mods.FantasyDesire.client.renderer.StarlessConstellationRenderer.onShaderReload();
        starlessEffectShader = null;
        starlessEffectShaderLoaded = false;
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_starless_effect"), DefaultVertexFormat.POSITION);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                starlessEffectShader = loaded;
                starlessEffectShaderLoaded = true;
            });
        } catch (IOException exception) {
            System.err.println("[FantasyDesire] 无星之夜星阵着色器加载失败：" + exception.getMessage());
        }
        starlessImpactShader = null;
        starlessImpactShaderLoaded = false;
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_starless_impact"), DefaultVertexFormat.POSITION);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                starlessImpactShader = loaded;
                starlessImpactShaderLoaded = true;
            });
        } catch (IOException exception) {
            System.err.println("[FantasyDesire] 无星之夜黑白冲击着色器加载失败：" + exception.getMessage());
        }
        tennouboshiuzume.mods.FantasyDesire.client.renderer.CosmicCleaveRenderer.onShaderReload();
        starlessSkyShader = null;
        starlessSkyShaderLoaded = false;
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_starless_sky"), DefaultVertexFormat.POSITION);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                starlessSkyShader = loaded;
                starlessSkyShaderLoaded = true;
            });
        } catch (IOException exception) {
            System.err.println("[FantasyDesire] 无星之夜天空空间着色器加载失败：" + exception.getMessage());
        }
        cosmicCleaveShader = null;
        cosmicCleaveShaderLoaded = false;
        cosmicCleaveFastShader = null;
        cosmicCleaveFastShaderLoaded = false;
        cosmicCleaveDataShader = null;
        cosmicCleaveDataShaderLoaded = false;
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_cosmic_cleave_fast"),
                    DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                cosmicCleaveFastShader = loaded;
                cosmicCleaveFastShaderLoaded = true;
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register CosmicCleave fast shader: " + e.getMessage());
        }
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_cosmic_cleave_data"),
                    DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                cosmicCleaveDataShader = loaded;
                cosmicCleaveDataShaderLoaded = true;
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register CosmicCleave data shader: " + e.getMessage());
        }
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_cosmic_cleave"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                cosmicCleaveShader = loaded;
                cosmicCleaveShaderLoaded = true;
                System.out.println("[FantasyDesire] CosmicCleave shader loaded successfully.");
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register CosmicCleave shader: " + e.getMessage());
        }
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_shin"), DefaultVertexFormat.POSITION);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                shinShader = loaded;
                shinShaderLoaded = true;
                // System.out.println("[FantasyDesire] Shin aura shader loaded successfully.");
            });
        } catch (IOException e) {
            // System.err.println("[FantasyDesire] Failed to register Shin aura shader: " +
            // e.getMessage());
            shinShader = null;
            shinShaderLoaded = false;
        }

        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_astra_star"),
                    DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.DEFERRED_WORLD, loaded -> {
                astraStarShader = loaded;
                astraStarShaderLoaded = true;
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register AstraStar shader: " + e.getMessage());
            astraStarShader = null;
            astraStarShaderLoaded = false;
        }

        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_astra_lightning"),
                    DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.DEFERRED_WORLD, loaded -> {
                astraLightningShader = loaded;
                astraLightningShaderLoaded = true;
            });
        } catch (IOException e) {
            // System.err.println("[FantasyDesire] Failed to register AstraLightning shader:
            // " + e.getMessage());
            astraLightningShader = null;
            astraLightningShaderLoaded = false;
        }

        try {
            ShaderInstance shader = new ShaderInstance(
                    event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_cross_flash"),
                    DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.DEFERRED_WORLD, shaderInstance -> {
                crossFlashShader = shaderInstance;
                crossFlashShaderLoaded = true;
                // System.out.println(
                // "[FantasyDesire] Cross flash shader loaded successfully:
                // fantasydesire:fd_cross_flash");
            });
        } catch (IOException e) {
            // System.err.println("[FantasyDesire] ===== CRITICAL: Failed to register cross
            // flash shader! =====");
            // System.err.println("[FantasyDesire] Error: " + e.getMessage());
            e.printStackTrace();
            crossFlashShader = null;
            crossFlashShaderLoaded = false;
        }

        try {
            ShaderInstance shader = new ShaderInstance(
                    event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_bfg_corona"),
                    DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.DEFERRED_WORLD, shaderInstance -> {
                bfgCoronaShader = shaderInstance;
                bfgCoronaShaderLoaded = true;
                // System.out.println(
                // "[FantasyDesire] BFG corona plasma shader loaded successfully:
                // fantasydesire:fd_bfg_corona");
            });
        } catch (IOException e) {
            // System.err.println("[FantasyDesire] ===== CRITICAL: Failed to register BFG
            // corona plasma shader! =====");
            // System.err.println("[FantasyDesire] Error: " + e.getMessage());
            e.printStackTrace();
            bfgCoronaShader = null;
            bfgCoronaShaderLoaded = false;
        }

        try {
            ShaderInstance shader = new ShaderInstance(
                    event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_bfg_bridge"),
                    DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.DEFERRED_WORLD, shaderInstance -> {
                bfgBridgeShader = shaderInstance;
                bfgBridgeShaderLoaded = true;
                // System.out.println(
                // "[FantasyDesire] BFG plasma bridge shader loaded successfully:
                // fantasydesire:fd_bfg_bridge");
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] ===== CRITICAL: Failed to register BFG plasma bridge shader! =====");
            System.err.println("[FantasyDesire] Error: " + e.getMessage());
            e.printStackTrace();
            bfgBridgeShader = null;
            bfgBridgeShaderLoaded = false;
        }

        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_blade_rift"), DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.DEFERRED_WORLD, loaded -> {
                bladeRiftShader = loaded;
                bladeRiftShaderLoaded = true;
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register BladeRift shader: " + e.getMessage());
            bladeRiftShader = null;
            bladeRiftShaderLoaded = false;
        }

        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_frost_field"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                frostFieldShader = loaded;
                frostFieldShaderLoaded = true;
                System.out.println(
                        "[FantasyDesire] Frost storm energy field shader loaded successfully: fantasydesire:fd_frost_field");
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register frost storm energy field shader: " + e.getMessage());
            frostFieldShader = null;
            frostFieldShaderLoaded = false;
        }

        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_frost_crystal"),
                    DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                frostCrystalShader = loaded;
                frostCrystalShaderLoaded = true;
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register frost crystal shader: " + e.getMessage());
            frostCrystalShader = null;
            frostCrystalShaderLoaded = false;
        }

        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_void_flame"), DefaultVertexFormat.NEW_ENTITY);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                voidFlameShader = loaded;
                voidFlameShaderLoaded = true;
                System.out.println("[FantasyDesire] Void flame surface shader loaded successfully.");
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register void flame surface shader: " + e.getMessage());
            voidFlameShader = null;
            voidFlameShaderLoaded = false;
        }
    }
}
