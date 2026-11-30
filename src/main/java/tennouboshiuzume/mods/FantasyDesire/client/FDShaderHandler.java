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
import tennouboshiuzume.mods.FantasyDesire.client.renderer.TechExplosionRenderer;
import tennouboshiuzume.mods.FantasyDesire.particle.TechExplosionParticleOptions.Variant;

import java.io.IOException;

/**
 * 自定义核心着色器处理器
 * 注册和管理模组自定义的 GLSL 着色器程序（.vsh / .fsh / .json）
 */
@OnlyIn(Dist.CLIENT)
public class FDShaderHandler {
    private static final java.util.Map<String, ShaderInstance> explosionShaders = new java.util.HashMap<>();
    public static ShaderInstance getExplosionShader(Variant variant, String material) {
        return explosionShaders.get(variant.id + "_" + material);
    }

    public static boolean isExplosionLoaded(Variant variant) {
        for (String material : TechExplosionRenderer.materials(variant)) {
            if (getExplosionShader(variant, material) == null) return false;
        }
        return true;
    }

    public static ShaderInstance getTechExplosionShader(String material) { return getExplosionShader(Variant.TECH, material); }
    public static boolean isTechExplosionLoaded() { return isExplosionLoaded(Variant.TECH); }

    /** 十字星型闪光的自定义核心着色器实例 */
    private static ShaderInstance crossFlashShader;

    /** BFG 日冕电浆能量球的自定义核心着色器实例 */
    private static ShaderInstance bfgCoronaShader;

    /** BFG 敌人连接桥的自定义核心着色器实例 */
    private static ShaderInstance bfgBridgeShader;
    /** RefinedMissile 科幻聚能微导弹爆炸着色器实例 */
    private static ShaderInstance missileBlastShader;
    private static ShaderInstance bladeRiftShader;
    private static ShaderInstance cosmicCleaveShader;
    private static ShaderInstance cosmicCleaveCoverageShader;
    private static ShaderInstance cosmicCleaveSparkShader;
    private static ShaderInstance astraLightningShader;
    private static ShaderInstance astraStarShader;
    private static ShaderInstance frostFieldShader;
    private static ShaderInstance frostCrystalShader;
    private static ShaderInstance glacierWaveShader;
    private static boolean glacierWaveShaderLoaded;
    private static ShaderInstance glacierScorchShader;
    private static ShaderInstance glacierShockShader;
    private static ShaderInstance glacierMistShader;
    public static ShaderInstance getGlacierScorchShader() { return glacierScorchShader; }
    public static ShaderInstance getGlacierShockShader() { return glacierShockShader; }
    public static ShaderInstance getGlacierMistShader() { return glacierMistShader; }
    private static ShaderInstance voidFlameShader;
    private static ShaderInstance voidFlameAuraShader;
    private static ShaderInstance shinShader;
    private static ShaderInstance starlessEffectShader;
    private static ShaderInstance starlessImpactShader;
    private static ShaderInstance starlessSkyShader;
    private static boolean starlessSkyShaderLoaded;
    private static boolean starlessImpactShaderLoaded;
    private static boolean starlessEffectShaderLoaded;
    private static ShaderInstance twinDuelShader;
    private static ShaderInstance twinCelestialShader;
    private static ShaderInstance twinSkyShader;
    private static ShaderInstance smartPistolChassisShader;
    private static ShaderInstance smartPistolFxShader;
    private static ShaderInstance crimsonSkyShader;
    private static ShaderInstance crimsonSolidShader;
    private static ShaderInstance crimsonGardenShader;
    private static ShaderInstance crimsonBloomShader;
    private static ShaderInstance crimsonFinaleShader;
    private static ShaderInstance crimsonGroundShader;
    private static ShaderInstance pureSnowPrismShader;
    private static ShaderInstance rainbowFilamentsShader;
    private static ShaderInstance pureSnowCrystalShader;
    private static ShaderInstance pureSnowBeamShader;
    private static ShaderInstance pureSnowFlareShader;
    private static ShaderInstance pureSnowSkyShader;
    private static ShaderInstance vfxBloomShader;
    private static ShaderInstance sealedFateSanctumShader;
    private static ShaderInstance sealedFateStarsShader;
    private static ShaderInstance sealedFateSpearsShader;
    private static ShaderInstance sealedFateJudgmentShader;
    public static ShaderInstance getSealedFateSanctumShader() { return sealedFateSanctumShader; }
    public static boolean isSealedFateSanctumShaderLoaded() { return sealedFateSanctumShader != null; }
    public static ShaderInstance getSealedFateStarsShader() { return sealedFateStarsShader; }
    public static boolean isSealedFateStarsShaderLoaded() { return sealedFateStarsShader != null; }
    public static ShaderInstance getSealedFateSpearsShader() { return sealedFateSpearsShader; }
    public static boolean isSealedFateSpearsShaderLoaded() { return sealedFateSpearsShader != null; }
    public static ShaderInstance getSealedFateJudgmentShader() { return sealedFateJudgmentShader; }
    public static boolean isSealedFateJudgmentShaderLoaded() { return sealedFateJudgmentShader != null; }
    public static ShaderInstance getRainbowFilamentsShader() { return rainbowFilamentsShader; }
    public static boolean isRainbowFilamentsShaderLoaded() { return rainbowFilamentsShader != null; }
    public static ShaderInstance getPureSnowPrismShader() { return pureSnowPrismShader; }
    public static boolean isPureSnowPrismShaderLoaded() {
        return pureSnowPrismShader != null;
    }
    public static ShaderInstance getPureSnowCrystalShader() { return pureSnowCrystalShader; }
    public static ShaderInstance getPureSnowBeamShader() { return pureSnowBeamShader; }
    public static ShaderInstance getPureSnowFlareShader() { return pureSnowFlareShader; }
    public static ShaderInstance getPureSnowSkyShader() { return pureSnowSkyShader; }
    public static ShaderInstance getVfxBloomShader() { return vfxBloomShader; }
    public static boolean isVfxBloomShaderLoaded() { return vfxBloomShader != null; }
    public static boolean isPureSnowOpticalLoaded() {
        return pureSnowCrystalShader != null
                && pureSnowBeamShader != null
                && pureSnowFlareShader != null
                && pureSnowSkyShader != null;
    }
    public static ShaderInstance getCrimsonSkyShader() { return crimsonSkyShader; }
    public static boolean isCrimsonSkyShaderLoaded() { return crimsonSkyShader != null; }
    public static ShaderInstance getCrimsonSolidShader() { return crimsonSolidShader; }
    public static boolean isCrimsonSolidShaderLoaded() { return crimsonSolidShader != null; }
    public static ShaderInstance getCrimsonGardenShader() { return crimsonGardenShader; }
    public static boolean isCrimsonGardenShaderLoaded() { return crimsonGardenShader != null; }
    public static ShaderInstance getCrimsonBloomShader() { return crimsonBloomShader; }
    public static boolean isCrimsonBloomShaderLoaded() { return crimsonBloomShader != null; }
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
    private static boolean voidFlameAuraShaderLoaded = false;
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

    public static ShaderInstance getMissileBlastShader() {
        return missileBlastShader;
    }

    public static boolean isMissileBlastShaderLoaded() {
        return missileBlastShader != null;
    }

    public static ShaderInstance getBladeRiftShader() {
        return bladeRiftShader;
    }

    public static ShaderInstance getStarlessImpactShader() {
        return starlessImpactShader;
    }

    public static ShaderInstance getTwinDuelShader() { return twinDuelShader; }

    public static ShaderInstance getTwinCelestialShader() { return twinCelestialShader; }

    public static ShaderInstance getSmartPistolChassisShader() { return smartPistolChassisShader; }

    public static ShaderInstance getSmartPistolFxShader() { return smartPistolFxShader; }

    public static boolean isSmartPistolExoLoaded() {
        return smartPistolChassisShader != null && smartPistolFxShader != null;
    }

    public static ShaderInstance getTwinSkyShader() { return twinSkyShader; }

    public static boolean isTwinDuelShaderLoaded() {
        return twinDuelShaderLoaded
                && twinDuelShader != null
                && twinCelestialShader != null
                && twinSkyShader != null;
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

    public static ShaderInstance getCosmicCleaveCoverageShader() {
        return cosmicCleaveCoverageShader;
    }

    public static ShaderInstance getCosmicCleaveSparkShader() {
        return cosmicCleaveSparkShader;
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

    public static ShaderInstance getVoidFlameAuraShader() {
        return voidFlameAuraShader;
    }

    public static boolean isVoidFlameAuraShaderLoaded() {
        return voidFlameAuraShaderLoaded && voidFlameAuraShader != null;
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
        explosionShaders.clear();
        TechExplosionRenderer.onShaderReload();
        for (Variant variant : Variant.values()) {
            for (String material : TechExplosionRenderer.materials(variant)) {
                String key = variant.id + "_" + material;
                try {
                    ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                            FantasyDesire.prefix("fd_" + key), DefaultVertexFormat.POSITION_COLOR_TEX);
                    FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD,
                            loaded -> explosionShaders.put(key, loaded));
                } catch (IOException error) {
                    System.err.println("[FantasyDesire] 爆炸材质加载失败 " + key + ": " + error);
                }
            }
        }
        tennouboshiuzume.mods.FantasyDesire.client.renderer.GlacierWaveRenderer.onShaderReload();
        glacierWaveShader = null;
        glacierWaveShaderLoaded = false;
        glacierScorchShader = null;
        glacierShockShader = null;
        glacierMistShader = null;
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_glacier_wave"), DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> {
                        glacierWaveShader = loaded;
                        glacierWaveShaderLoaded = true;
                    });
        } catch (IOException error) {
            System.err.println("[FantasyDesire] 冰浪尖塔着色器加载失败: " + error.getMessage());
        }
        try {
            ShaderInstance scorch = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_glacier_scorch"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, scorch, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> glacierScorchShader = loaded);
        } catch (IOException error) {
            System.err.println("[FantasyDesire] 冰浪冻痕着色器加载失败: " + error.getMessage());
        }
        try {
            ShaderInstance shock = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_glacier_shock"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, shock, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> glacierShockShader = loaded);
        } catch (IOException error) {
            System.err.println("[FantasyDesire] 冰浪激波着色器加载失败: " + error.getMessage());
        }
        try {
            ShaderInstance mist = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_glacier_mist"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, mist, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> glacierMistShader = loaded);
        } catch (IOException error) {
            System.err.println("[FantasyDesire] 冰浪寒雾着色器加载失败: " + error.getMessage());
        }
        pureSnowPrismShader = null;
        rainbowFilamentsShader = null;
        pureSnowCrystalShader = null;
        pureSnowBeamShader = null;
        pureSnowFlareShader = null;
        pureSnowSkyShader = null;
        vfxBloomShader = null;
        tennouboshiuzume.mods.FantasyDesire.client.renderer.PureSnowPrismRenderer.onShaderReload();
        try {
            ShaderInstance vfxBloom = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_vfx_bloom"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, vfxBloom, FDShaderCompat.Pass.POST_WORLD, loaded -> vfxBloomShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 通用离屏辉光着色器加载失败: " + error); }
        try {
            ShaderInstance prism = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_pure_snow_prism"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, prism, FDShaderCompat.Pass.POST_WORLD, loaded -> pureSnowPrismShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 七曜棱镜旧着色器加载失败: " + error); }
        try {
            ShaderInstance filaments = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_rainbow_filaments"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, filaments, FDShaderCompat.Pass.POST_WORLD, loaded -> rainbowFilamentsShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 虹彩气旋加载失败: " + error); }
        try {
            ShaderInstance crystal = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_puresnow_crystal"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, crystal, FDShaderCompat.Pass.POST_WORLD, loaded -> pureSnowCrystalShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 七曜棱镜本体着色器加载失败: " + error); }
        try {
            ShaderInstance beam = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_puresnow_beam"), DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, beam, FDShaderCompat.Pass.POST_WORLD, loaded -> pureSnowBeamShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 七曜棱镜光束着色器加载失败: " + error); }
        try {
            ShaderInstance flare = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_puresnow_flare"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, flare, FDShaderCompat.Pass.POST_WORLD, loaded -> pureSnowFlareShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 七曜棱镜星闪着色器加载失败: " + error); }
        try {
            ShaderInstance sky = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_puresnow_sky"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, sky, FDShaderCompat.Pass.POST_WORLD, loaded -> pureSnowSkyShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 七曜棱镜天空日冕着色器加载失败: " + error); }
        sealedFateSanctumShader = null;
        sealedFateStarsShader = null;
        sealedFateSpearsShader = null;
        sealedFateJudgmentShader = null;
        tennouboshiuzume.mods.FantasyDesire.client.renderer.SealedFateRenderer.onShaderReload();
        try {
            ShaderInstance sanctum = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_sealed_fate_sanctum"), DefaultVertexFormat.POSITION);
            FDShaderCompat.registerShader(event, sanctum, FDShaderCompat.Pass.POST_WORLD, loaded -> sealedFateSanctumShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 尘封天命神域着色器加载失败: " + error); }
        try {
            ShaderInstance stars = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_sealed_fate_stars"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, stars, FDShaderCompat.Pass.POST_WORLD, loaded -> sealedFateStarsShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 尘封天命升星着色器加载失败: " + error); }
        try {
            ShaderInstance spears = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_sealed_fate_spears"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, spears, FDShaderCompat.Pass.POST_WORLD, loaded -> sealedFateSpearsShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 尘封天命钉枪着色器加载失败: " + error); }
        try {
            ShaderInstance judgment = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_sealed_fate_judgment"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, judgment, FDShaderCompat.Pass.POST_WORLD, loaded -> sealedFateJudgmentShader = loaded);
        } catch (IOException error) { System.err.println("[FantasyDesire] 尘封天命终审着色器加载失败: " + error); }
        crimsonSkyShader = null;
        crimsonSolidShader = null;
        crimsonGardenShader = null;
        crimsonBloomShader = null;
        crimsonFinaleShader = null;
        crimsonGroundShader = null;
        tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenRenderer.onShaderReload();
        try {
            ShaderInstance sky = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_crimson_sky"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, sky, FDShaderCompat.Pass.POST_WORLD, loaded -> crimsonSkyShader = loaded);
        } catch (java.io.IOException error) {
            System.err.println("[FantasyDesire] 永恒庭院血月天空盒着色器加载失败: " + error);
        }
        try {
            ShaderInstance ground = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_crimson_ground"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, ground, FDShaderCompat.Pass.POST_WORLD, loaded -> crimsonGroundShader = loaded);
        } catch (java.io.IOException error) {
            System.err.println("[FantasyDesire] 永恒庭院地面投影加载失败: " + error);
        }
        try {
            ShaderInstance solid = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_crimson_solid"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, solid, FDShaderCompat.Pass.POST_WORLD, loaded -> crimsonSolidShader = loaded);
        } catch (java.io.IOException error) {
            System.err.println("[FantasyDesire] 永恒庭院实体暗核着色器加载失败: " + error);
        }
        try {
            ShaderInstance garden = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_crimson_garden"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, garden, FDShaderCompat.Pass.POST_WORLD, loaded -> crimsonGardenShader = loaded);
        } catch (java.io.IOException error) {
            System.err.println("[FantasyDesire] 永恒庭院着色器加载失败: " + error);
        }
        try {
            ShaderInstance bloom = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_crimson_bloom"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, bloom, FDShaderCompat.Pass.POST_WORLD, loaded -> crimsonBloomShader = loaded);
        } catch (java.io.IOException error) {
            System.err.println("[FantasyDesire] 永恒庭院辉光着色器加载失败: " + error);
        }
        try {
            ShaderInstance finale = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_crimson_finale"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, finale, FDShaderCompat.Pass.POST_WORLD, loaded -> crimsonFinaleShader = loaded);
        } catch (java.io.IOException error) {
            System.err.println("[FantasyDesire] 永恒庭院终幕滤镜加载失败: " + error);
        }
        smartPistolChassisShader = null;
        smartPistolFxShader = null;
        tennouboshiuzume.mods.FantasyDesire.client.renderer.SmartPistolExoRenderer.onShaderReload();
        try {
            ShaderInstance spChassis = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_smartpistol_chassis"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, spChassis, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> smartPistolChassisShader = loaded);
        } catch (IOException exception) {
            System.err.println("[FantasyDesire] SmartPistol 外骨骼实装着色器加载失败：" + exception.getMessage());
        }
        try {
            ShaderInstance spFx = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_smartpistol_fx"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, spFx, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> smartPistolFxShader = loaded);
        } catch (IOException exception) {
            System.err.println("[FantasyDesire] SmartPistol 外骨骼战术特效着色器加载失败：" + exception.getMessage());
        }
        twinDuelShader = null;
        twinCelestialShader = null;
        twinSkyShader = null;
        twinDuelShaderLoaded = false;
        tennouboshiuzume.mods.FantasyDesire.client.renderer.TwinBladeDuelVisuals.onShaderReload();
        try {
            ShaderInstance sky = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_twin_sky"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, sky, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> twinSkyShader = loaded);
        } catch (IOException exception) {
            System.err.println("[FantasyDesire] 双子苍穹星辰着色器加载失败：" + exception.getMessage());
        }
        try {
            ShaderInstance celestial = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_twin_celestial"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, celestial, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> twinCelestialShader = loaded);
        } catch (IOException exception) {
            System.err.println("[FantasyDesire] 双子天体日冕着色器加载失败：" + exception.getMessage());
        }
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_twin_duel"), DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                twinDuelShader = loaded;
                twinDuelShaderLoaded = true;
            });
        } catch (IOException exception) {
            System.err.println("[FantasyDesire] 双子决斗牵引流着色器加载失败：" + exception.getMessage());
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
        cosmicCleaveCoverageShader = null;
        cosmicCleaveSparkShader = null;
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_cosmic_cleave_coverage"),
                    DefaultVertexFormat.POSITION_COLOR);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> cosmicCleaveCoverageShader = loaded);
        } catch (IOException e) {
            System.err.println("[FantasyDesire] CosmicCleave 覆盖着色器加载失败：" + e.getMessage());
        }
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_cosmic_cleave_spark"),
                    DefaultVertexFormat.POSITION_COLOR_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> cosmicCleaveSparkShader = loaded);
        } catch (IOException e) {
            System.err.println("[FantasyDesire] CosmicCleave 星屑着色器加载失败：" + e.getMessage());
        }
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(FantasyDesire.MODID, "fd_cosmic_cleave"), DefaultVertexFormat.POSITION_TEX);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                cosmicCleaveShader = loaded;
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

        tennouboshiuzume.mods.FantasyDesire.client.renderer.BfgAndMissileVfxRenderer.onShaderReload();
        bfgCoronaShader = null;
        bfgCoronaShaderLoaded = false;
        missileBlastShader = null;
        try {
            ShaderInstance shader = new ShaderInstance(
                    event.getResourceProvider(),
                    FantasyDesire.prefix("fd_bfg_corona"),
                    DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, shaderInstance -> {
                bfgCoronaShader = shaderInstance;
                bfgCoronaShaderLoaded = true;
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] BFG-9000 电浆着色器加载失败: " + e.getMessage());
            bfgCoronaShader = null;
            bfgCoronaShaderLoaded = false;
        }
        try {
            ShaderInstance missile = new ShaderInstance(
                    event.getResourceProvider(),
                    FantasyDesire.prefix("fd_missile_blast"),
                    DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, missile, FDShaderCompat.Pass.POST_WORLD,
                    loaded -> missileBlastShader = loaded);
        } catch (IOException e) {
            System.err.println("[FantasyDesire] RefinedMissile 聚能爆炸着色器加载失败: " + e.getMessage());
            missileBlastShader = null;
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

        tennouboshiuzume.mods.FantasyDesire.client.renderer.FrostStormFieldRenderer.onShaderReload();
        frostFieldShader = null;
        frostFieldShaderLoaded = false;
        frostCrystalShader = null;
        frostCrystalShaderLoaded = false;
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
                    DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                frostCrystalShader = loaded;
                frostCrystalShaderLoaded = true;
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register frost crystal shader: " + e.getMessage());
            frostCrystalShader = null;
            frostCrystalShaderLoaded = false;
        }

        tennouboshiuzume.mods.FantasyDesire.client.renderer.VoidFlameRenderer.onShaderReload();
        voidFlameShader = null;
        voidFlameShaderLoaded = false;
        voidFlameAuraShader = null;
        voidFlameAuraShaderLoaded = false;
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
        try {
            ShaderInstance aura = new ShaderInstance(event.getResourceProvider(),
                    FantasyDesire.prefix("fd_void_flame_aura"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            FDShaderCompat.registerShader(event, aura, FDShaderCompat.Pass.POST_WORLD, loaded -> {
                voidFlameAuraShader = loaded;
                voidFlameAuraShaderLoaded = true;
            });
        } catch (IOException e) {
            System.err.println("[FantasyDesire] Failed to register void flame enveloping aura shader: " + e.getMessage());
            voidFlameAuraShader = null;
            voidFlameAuraShaderLoaded = false;
        }
    }
}
