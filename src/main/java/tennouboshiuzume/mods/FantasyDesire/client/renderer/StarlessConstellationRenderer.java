package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.network.StarlessMessages;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessStar;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessNova;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;

import java.util.*;

/**
 * 无星之夜星座与 32 格圆柱体领域天空盒渲染器：
 * <ul>
 *   <li>无光影 Fancy/Fast：于 {@code AFTER_SKY} 绘制天穹本体（{@code SkyPass=1}，配合 {@code LevelRendererCloudsMixin} 平滑淡出白云，
 *       使方块实体、水体/染色玻璃、虚空焰火冠与粒子自然处于天穹之前），再于 {@code AFTER_TRANSLUCENT_BLOCKS}（方块实体与半透明水体之后、
 *       粒子之前）对远景地形/箱子/水体叠合深紫薄雾（{@code SkyPass=2}）；</li>
 *   <li>无光影 Fabulous：因半透明水体在 {@code AFTER_TRANSLUCENT_BLOCKS} 仍位于 {@code translucentTarget}，
 *       于 {@code AFTER_PARTICLES} 采集含水体与箱子的 {@code translucentTarget} 深度，在 {@code transparencyChain.process()} 合成完成后的
 *       {@code AFTER_LEVEL} 叠合 {@code SkyPass=2} 远景紫雾（跳过天空/粒子/火冠）；</li>
 *   <li>光影包模式：于 {@code AFTER_LEVEL} 按 {@code SkyPass=0} 统一合成天穹、远景紫雾与星座特效。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class StarlessConstellationRenderer {
    private static final double SKY_CYLINDER_RADIUS = 32.0D;
    private static final double SKY_CYLINDER_INNER = 22.0D;
    private static final ResourceLocation SKY_RIFT_TEX =
            FantasyDesire.prefix("textures/vfx/starless/starless_sky_rift.png");
    private static final ResourceLocation SKY_NEBULA_TEX =
            FantasyDesire.prefix("textures/vfx/starless/starless_nebula_flow.png");
    private static final Map<UUID, StarlessMessages.Snapshot> SESSIONS = new HashMap<>();
    private static final List<Burst> BURSTS = new ArrayList<>();
    private static final Map<Activation, Long> ACTIVATIONS = new HashMap<>();
    private static ClientLevel currentLevel;
    private static RenderTarget depthCopy;
    private static RenderTarget sceneCopy;
    private static VertexBuffer quad;
    private static boolean skyTexturesPrepared;
    private static boolean skyDrawnThisFrame;
    private static boolean fogDrawnThisFrame;
    private static float activeSkyStrength;
    private static Frame pending;
    private static UUID selectedCast;
    private static int selectedStar = -1;
    private static long lastHint;

    private StarlessConstellationRenderer() { }

    /** 供云层 Mixin 查询当前帧无星之夜 32 格领域天穹强度，平滑淡出/隐藏原版方块白云。 */
    public static float currentSkyStrength() {
        return activeSkyStrength;
    }

    public static void accept(StarlessMessages.Snapshot message) {
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null || !mc.level.dimension().location().equals(message.dimension()))
            return;
        long now = mc.level.getGameTime();
        if (expired(message, now) && message.activeMask() != 0)
            return;
        var previous = SESSIONS.get(message.owner());
        if (previous != null) {
            if (previous.castId().equals(message.castId()) && previous.revision() > message.revision())
                return;
            if (!previous.castId().equals(message.castId())
                    && previous.nova() != null && message.nova() != null
                    && previous.nova().chargeTick() > message.nova().chargeTick())
                return;
        }
        if (previous != null && previous.castId().equals(message.castId())) {
            int newlyActivated = message.activatedMask() & ~previous.activatedMask();
            for (int i = 0; i < message.stars().size(); i++)
                if ((newlyActivated & (1 << i)) != 0)
                    ACTIVATIONS.put(new Activation(message.castId(), i, message.stars().get(i).birthTick()), now);
        }
        SESSIONS.put(message.owner(), message);
    }

    public static void accept(StarlessMessages.Burst message) {
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null || !mc.level.dimension().location().equals(message.dimension()))
            return;
        long now = mc.level.getGameTime();
        if (now - message.tick() > 72 || message.tick() - now > 40)
            return;
        for (int i = 0; i < message.centers().size(); i++) {
            Burst burst = new Burst(message.castId(), message.centers().get(i), message.seeds().get(i),
                    message.tick(), message.radius());
            if (!BURSTS.contains(burst))
                BURSTS.add(burst);
            for (var session : SESSIONS.values()) {
                if (!session.castId().equals(message.castId())) continue;
                for (int j = 0; j < session.stars().size(); j++) {
                    var star = session.stars().get(j);
                    Activation key = new Activation(message.castId(), j, star.birthTick());
                    if (star.seed() == burst.seed && star.end().distanceToSqr(burst.center) < 0.0001)
                        ACTIVATIONS.putIfAbsent(key, message.tick());
                }
            }
        }
        // 仅约束极端情况下的视觉缓存，不影响服务端伤害；正常六星全爆保留全部节点。
        while (BURSTS.size() > 512)
            BURSTS.remove(0);
    }

    private static boolean expired(StarlessMessages.Snapshot session, long now) {
        return session.nova() != null ? now >= session.nova().impactTick() + 2
                : session.stars().stream().allMatch(star -> now >= star.expireTick());
    }

    @SubscribeEvent
    public static void onEmptySlash(PlayerInteractEvent.LeftClickEmpty event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && event.getEntity() == mc.player && currentSession() != null
                && selected(mc.level.getGameTime()) >= 0)
            FDNetwork.CHANNEL.sendToServer(new StarlessMessages.AirSlash());
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END)
            return;
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null || mc.player == null)
            return;
        long now = mc.level.getGameTime();
        SESSIONS.values().removeIf(session -> expired(session, now));
        BURSTS.removeIf(burst -> now - burst.tick >= 72);
        ACTIVATIONS.entrySet().removeIf(entry -> now - entry.getValue() > 40);
        var session = currentSession();
        int next = selected(now);
        UUID cast = session == null ? null : session.castId();
        if (next >= 0 && (next != selectedStar || !Objects.equals(cast, selectedCast)) && now - lastHint >= 4) {
            mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.25F, 1.8F);
            lastHint = now;
        }
        selectedStar = next;
        selectedCast = cast;
    }

    private static StarlessMessages.Snapshot currentSession() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !StarlessConstellation.isBlade(mc.player.getMainHandItem()))
            return null;
        var session = SESSIONS.get(mc.player.getUUID());
        ItemStack blade = mc.player.getMainHandItem();
        return session != null && blade.getTag() != null && blade.getTag().hasUUID(StarlessStar.BLADE_ID_TAG)
                && session.bladeId().equals(blade.getTag().getUUID(StarlessStar.BLADE_ID_TAG)) ? session : null;
    }

    private static int selected(double tick) {
        var session = currentSession();
        var player = Minecraft.getInstance().player;
        if (session == null || player == null || session.nova() == null || !session.nova().charging(tick)) return -1;
        int star = StarlessStar.select(session.stars(), session.activeMask() & ~session.activatedMask(),
                player.getEyePosition(), player.getLookAngle(), tick, session.selectRange());
        return star >= 0 ? star : session.nova().selected(player.getEyePosition(), player.getLookAngle(), tick, session.selectRange())
                ? StarlessNova.TARGET : -1;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL
                || ShaderPackCompat.isRenderingShadowPass())
            return;
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null || !FDShaderHandler.isStarlessEffectShaderLoaded()) {
            activeSkyStrength = 0.0F;
            skyDrawnThisFrame = false;
            fogDrawnThisFrame = false;
            pending = null;
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        boolean shaderPack = ShaderPackCompat.isShaderPackInUse();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            // 每帧起手更新领域天穹强度（供 LevelRendererCloudsMixin 平滑淡出/隐藏原版方块白云）；
            // 无光影路径紧随原版天空后绘制天穹本体（SkyPass=1），让所有地形/方块实体/水体/玻璃/粒子/虚空焰火冠自然遮挡在其前方！
            activeSkyStrength = 0.0F;
            skyDrawnThisFrame = false;
            fogDrawnThisFrame = false;
            Frame skyFrame = captureFrame(event, mc, main, true, false);
            if (skyFrame == null)
                return;
            Effect opening = skyFrame.effects.stream().filter(effect -> effect.mode == 6)
                    .max(Comparator.comparingDouble(effect -> effect.opacity)).orElse(null);
            if (opening == null || opening.opacity <= 0.002F)
                return;
            activeSkyStrength = opening.opacity;
            if (!shaderPack && FDShaderHandler.isStarlessSkyShaderLoaded()) {
                try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                    main.bindWrite(true);
                    RenderSystem.colorMask(true, true, true, true);
                    RenderSystem.disableScissor();
                    RenderSystem.disableDepthTest();
                    RenderSystem.depthMask(false);
                    RenderSystem.disableCull();
                    RenderSystem.enableBlend();
                    drawSky(main, skyFrame, 1);
                    skyDrawnThisFrame = true;
                }
            }
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            // 无光影 Fancy/Fast 模式：此时方块实体（箱子/信标）与半透明水体/染色玻璃均已写入 main，且早于粒子渲染；
            // 立即采集 main 深度并叠合远景紫雾（SkyPass=2），确保远景箱子与水体表面紫雾自然一致、水底沙子不被提前染雾、粒子位于雾前清晰可读。
            // Fabulous 极佳画质下半透明水体尚在 translucentTarget，延后至 AFTER_PARTICLES 采集深度并在 AFTER_LEVEL 合成。
            if (!shaderPack && !Minecraft.useShaderTransparency()
                    && skyDrawnThisFrame && FDShaderHandler.isStarlessSkyShaderLoaded()) {
                Frame fogFrame = captureFrame(event, mc, main, true, false);
                if (fogFrame != null) {
                    try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                        captureDepth(main);
                        main.bindWrite(true);
                        RenderSystem.colorMask(true, true, true, true);
                        RenderSystem.disableScissor();
                        RenderSystem.disableDepthTest();
                        RenderSystem.depthMask(false);
                        RenderSystem.disableCull();
                        RenderSystem.enableBlend();
                        drawSky(main, fogFrame, 2);
                        fogDrawnThisFrame = true;
                    }
                }
            }
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            // 采样已包含地形、实体、方块实体（箱子/信标）与半透明水体的完整深度，且早于云层与 Fabulous 清理深度。
            pending = null;
            Frame frame = captureFrame(event, mc, main, skyDrawnThisFrame, fogDrawnThisFrame);
            if (frame == null)
                return;
            if (!shaderPack) {
                RenderTarget depthSource = main;
                if (Minecraft.useShaderTransparency()) {
                    RenderTarget translucent = mc.levelRenderer.getTranslucentTarget();
                    if (translucent != null && translucent.width == main.width && translucent.height == main.height) {
                        depthSource = translucent;
                    }
                }
                try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                    captureDepth(depthSource);
                }
            }
            pending = frame;
            return;
        }
        Frame frame = pending;
        pending = null;
        skyDrawnThisFrame = false;
        fogDrawnThisFrame = false;
        if (frame == null || frame.level != mc.level || frame.width != main.width || frame.height != main.height)
            return;
        ShaderInstance shader = FDShaderHandler.getStarlessEffectShader();
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            if (shaderPack)
                captureDepth(main);
            main.bindWrite(true);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            ensureSkyTextures(mc);
            shader.setSampler("DepthSampler", depthCopy.getDepthTextureId());
            shader.setSampler("NebulaSampler", mc.getTextureManager().getTexture(SKY_NEBULA_TEX).getId());
            shader.safeGetUniform("InvViewProj").set(frame.inverse);
            shader.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
            Vec3 forward = frame.right.cross(frame.up);
            shader.safeGetUniform("IViewRotMat").set(new Matrix3f()
                    .setColumn(0, new Vector3f((float) frame.right.x, (float) frame.right.y, (float) frame.right.z))
                    .setColumn(1, new Vector3f((float) frame.up.x, (float) frame.up.y, (float) frame.up.z))
                    .setColumn(2, new Vector3f((float) forward.x, (float) forward.y, (float) forward.z)));
            // 光影路径或本帧尚未绘制天穹时按 SkyPass=0 合批绘制；Fabulous 无光影路径天穹已于 AFTER_SKY 绘制，此处补齐 SkyPass=2 远景紫雾；
            // Fancy/Fast 无光影路径天穹与远景紫雾已分别于 AFTER_SKY 与 AFTER_TRANSLUCENT_BLOCKS 完成，不再重复绘制。
            if (shaderPack || !frame.skyDrawn()) {
                drawSky(main, frame, 0);
            } else if (!frame.fogDrawn()) {
                drawSky(main, frame, 2);
            }
            Matrix4f projection = new Matrix4f(frame.inverse).invert();
            main.bindWrite(true);
            for (Effect effect : frame.effects) {
                if (effect.mode == 6) continue;
                if (!scissor(effect, projection, main.width, main.height))
                    continue;
                shader.safeGetUniform("EffectCenter").set((float) effect.center.x, (float) effect.center.y, (float) effect.center.z);
                shader.safeGetUniform("TailOffset").set((float) effect.tail.x, (float) effect.tail.y, (float) effect.tail.z);
                shader.safeGetUniform("EffectAge").set(effect.age);
                shader.safeGetUniform("EffectRadius").set(effect.radius);
                shader.safeGetUniform("EffectSeed").set(effect.seed);
                shader.safeGetUniform("LifeOpacity").set(effect.opacity);
                shader.safeGetUniform("Selected").set(effect.selected ? 1 : 0);
                shader.safeGetUniform("OwnerMarker").set(effect.owner ? 1 : 0);
                shader.safeGetUniform("EffectMode").set(effect.mode);
                shader.safeGetUniform("ActivationAge").set(
                        (effect.mode == 0 || effect.mode == 2) ? (float) effect.right.x : 99F);
                shader.safeGetUniform("FocusFade").set(effect.mode == 0 ? (float) effect.right.y : 1F);
                shader.safeGetUniform("SelectionRadius").set((float) StarlessStar.SELECT_RADIUS);
                shader.safeGetUniform("SlashRight").set((float) effect.right.x, (float) effect.right.y, (float) effect.right.z);
                shader.safeGetUniform("SlashUp").set((float) effect.up.x, (float) effect.up.y, (float) effect.up.z);
                shader.safeGetUniform("ChargePower").set(effect.power);
                shader.safeGetUniform("RingMultiplier").set(effect.mode == 4 ? (float) effect.right.x : 1.0F);
                shader.safeGetUniform("RingRadius").set(effect.mode == 4 ? (float) effect.right.y : StarlessNova.BASE_BLAST_RADIUS);
                shader.safeGetUniform("RingDamage").set(effect.mode == 4 ? (float) effect.right.z : 0.0F);
                shader.safeGetUniform("ChargeRemaining").set(effect.mode == 4 ? (float) effect.up.x : 0F);
                shader.safeGetUniform("ChargeDuration").set(effect.mode == 4 ? (float) effect.up.y : 5F);
                shader.safeGetUniform("FallProgress").set(effect.mode == 4 ? (float) effect.up.z : 0F);
                draw(shader);
            }
            drawImpact(main, frame, frame.level.getGameTime() + event.getPartialTick(), event.getCamera().getPosition());

        }
    }

    private static Frame captureFrame(RenderLevelStageEvent event, Minecraft mc, RenderTarget main,
            boolean skyDrawn, boolean fogDrawn) {
        var view = CosmicCleaveRenderer.captureView(event.getProjectionMatrix(), event.getPoseStack().last().pose());
        if (view == null)
            return null;
        double tick = mc.level.getGameTime() + event.getPartialTick();
        Vec3 camera = event.getCamera().getPosition();
        Vec3 origin = camera.add(view.origin());
        List<Effect> effects = collect(tick, camera, origin);
        if (effects.isEmpty())
            return null;
        // 从实际世界视图求屏幕右/上轴；Camera.rotation 的模型轴约定会让环数字水平镜像。
        Matrix3f inverseView = new Matrix3f(event.getPoseStack().last().pose()).invert();
        if (!inverseView.isFinite())
            return null;
        Vec3 right = new Vec3(inverseView.transform(new Vector3f(1, 0, 0)).normalize());
        Vec3 up = new Vec3(inverseView.transform(new Vector3f(0, 1, 0)).normalize());
        return new Frame(mc.level, main.width, main.height, view.inverse(), right, up, effects, skyDrawn, fogDrawn);
    }

    private static void ensureSkyTextures(Minecraft mc) {
        if (!skyTexturesPrepared) {
            mc.getTextureManager().bindForSetup(SKY_RIFT_TEX);
            mc.getTextureManager().bindForSetup(SKY_NEBULA_TEX);
            skyTexturesPrepared = true;
        }
    }

    /** 以超新星当前 XZ 水平位置为圆心、半径 32 格的竖直圆柱体领域天空盒：skyPass=0 合批 / 1 仅天穹 / 2 仅远景紫雾。 */
    private static void drawSky(RenderTarget main, Frame frame, int skyPass) {
        if (!FDShaderHandler.isStarlessSkyShaderLoaded()) return;
        Effect opening = frame.effects.stream().filter(effect -> effect.mode == 6)
                .max(Comparator.comparingDouble(effect -> effect.opacity)).orElse(null);
        if (opening == null || opening.opacity <= 0.002F) return;
        if (skyPass != 1 && depthCopy == null) return;
        Minecraft mc = Minecraft.getInstance();
        ensureSkyTextures(mc);
        int riftTexId = mc.getTextureManager().getTexture(SKY_RIFT_TEX).getId();
        int nebulaTexId = mc.getTextureManager().getTexture(SKY_NEBULA_TEX).getId();
        ShaderInstance sky = FDShaderHandler.getStarlessSkyShader();
        RenderSystem.disableScissor();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        // skyPass==1 不读取深度，改绑静态纹理避免与当前绑定主帧缓冲深度形成采样反馈
        sky.setSampler("DepthSampler", skyPass == 1 ? nebulaTexId : depthCopy.getDepthTextureId());
        sky.setSampler("RiftSampler", riftTexId);
        sky.setSampler("NebulaSampler", nebulaTexId);
        sky.safeGetUniform("InvViewProj").set(frame.inverse);
        sky.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
        sky.safeGetUniform("RiftDir").set((float) opening.right.x, (float) opening.right.y, (float) opening.right.z);
        sky.safeGetUniform("RiftScale").set(1.78F);
        sky.safeGetUniform("EffectAge").set(opening.age);
        sky.safeGetUniform("SkyTime").set(CosmicCleaveRenderer.skyTimeSeconds());
        sky.safeGetUniform("SkyStrength").set(opening.opacity);
        sky.safeGetUniform("Seed").set(17F);
        sky.safeGetUniform("SkyPass").set(skyPass);
        BlendModeAccessor.fantasydesire$setLastApplied(null);
        draw(sky);
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Math.max(0.0F, Math.min(1.0F, (x - edge0) / Math.max(edge1 - edge0, 1.0E-5F)));
        return t * t * (3.0F - 2.0F * t);
    }

    private static void drawImpact(RenderTarget main, Frame frame, double tick, Vec3 camera) {
        if (!FDShaderHandler.isStarlessImpactShaderLoaded()) return;
        double age = Double.POSITIVE_INFINITY;
        for (Burst burst : BURSTS) {
            double candidate = (tick - burst.tick) / 20;
            if (candidate >= 0 && candidate < 0.22 && burst.center.distanceToSqr(camera) < 96 * 96)
                age = Math.min(age, candidate);
        }
        List<Effect> waves = frame.effects.stream().filter(effect -> effect.mode == 1 && effect.age >= 0 && effect.age < 1.17F)
                .sorted(Comparator.comparingDouble((Effect effect) -> effect.radius / Math.max(1, effect.center.length()))
                        .reversed()).limit(8).toList();
        if (!Double.isFinite(age) && waves.isEmpty()) return;
        boolean fullScreen = Double.isFinite(age);
        ScreenBounds impactBounds = fullScreen ? new ScreenBounds(0, 0, main.width, main.height)
                : impactBounds(waves, new Matrix4f(frame.inverse).invert(), main.width, main.height);
        if (impactBounds == null) return;
        setScissor(impactBounds);
        if (sceneCopy == null) sceneCopy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        else if (sceneCopy.width != main.width || sceneCopy.height != main.height)
            sceneCopy.resize(main.width, main.height, Minecraft.ON_OSX);
        // 场景颜色必须复制到独立附件，禁止读写同一纹理产生反馈。
        org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER, sceneCopy.frameBufferId);
        org.lwjgl.opengl.GL30.glBlitFramebuffer(impactBounds.x, impactBounds.y,
                impactBounds.x + impactBounds.width, impactBounds.y + impactBounds.height,
                impactBounds.x, impactBounds.y, impactBounds.x + impactBounds.width,
                impactBounds.y + impactBounds.height,
                org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT, org.lwjgl.opengl.GL11.GL_NEAREST);
        org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, main.frameBufferId);
        main.bindWrite(true);
        ShaderInstance impact = FDShaderHandler.getStarlessImpactShader();
        impact.setSampler("SceneSampler", sceneCopy.getColorTextureId());
        impact.setSampler("DepthSampler", depthCopy.getDepthTextureId());
        impact.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
        impact.safeGetUniform("InvViewProj").set(frame.inverse);
        impact.safeGetUniform("IViewRotMat").set(new Matrix3f().set(
                (float) frame.right.x, (float) frame.right.y, (float) frame.right.z,
                (float) frame.up.x, (float) frame.up.y, (float) frame.up.z,
                0, 0, 1));
        impact.safeGetUniform("FlashAge").set(Double.isFinite(age) ? (float) age : 99F);
        for (int i = 0; i < 8; i++) {
            Effect wave = i < waves.size() ? waves.get(i) : null;
            impact.safeGetUniform("Wave" + i).set(wave == null ? 0F : (float) wave.center.x,
                    wave == null ? 0F : (float) wave.center.y, wave == null ? 0F : (float) wave.center.z,
                    wave == null ? 0F : wave.radius);
            impact.safeGetUniform("WaveAge" + i).set(wave == null ? 99F : wave.age);
        }
        BlendModeAccessor.fantasydesire$setLastApplied(null);
        draw(impact);
    }

    /** 合并压力波的屏幕包围框；爆闪期间仍需处理整张画面。 */
    private static ScreenBounds impactBounds(List<Effect> waves, Matrix4f projection, int width, int height) {
        int left = width, bottom = height, right = 0, top = 0;
        for (Effect wave : waves) {
            // 压力波最远扩张不足爆炸半径；额外留 8 像素供折射位移和边缘采样使用。
            ScreenBounds bounds = projectedBounds(wave, projection, width, height, wave.radius * 1.4, 8);
            if (bounds == null) continue;
            if (bounds.covers(width, height)) return bounds;
            left = Math.min(left, bounds.x);
            bottom = Math.min(bottom, bounds.y);
            right = Math.max(right, bounds.x + bounds.width);
            top = Math.max(top, bounds.y + bounds.height);
        }
        return right > left && top > bottom ? new ScreenBounds(left, bottom, right - left, top - bottom) : null;
    }

    private static List<Effect> collect(double tick, Vec3 camera, Vec3 origin) {
        Minecraft mc = Minecraft.getInstance();
        List<Effect> effects = new ArrayList<>();
        var current = currentSession();
        int selected = selected(tick);
        for (var session : SESSIONS.values()) {
            if (session.activeMask() == 0 && session.nova() == null) continue;
            boolean owner = mc.player != null && session.owner().equals(mc.player.getUUID());
            int activated = session.activatedMask();
            for (int i = 0; i < session.stars().size(); i++) {
                StarlessStar star = session.stars().get(i);
                boolean lit = (activated & (1 << i)) != 0;
                if ((session.activeMask() & (1 << i)) == 0 || tick < star.birthTick()
                        || !lit && tick >= star.expireTick()) continue;
                Vec3 position = star.position(tick);
                if (position.distanceToSqr(camera) > 128 * 128) continue;
                Vec3 tail = star.position(Math.max(star.birthTick(), tick - 5)).subtract(position);
                float fade = lit ? 1 : (float) Math.min(1, (star.expireTick() - tick) / 20);
                if (!lit && star.expireTick() - tick < 40) fade *= 0.6F + 0.4F * (float) Math.sin(tick * 0.8);
                float activationAge = (float) ((tick - ACTIVATIONS.getOrDefault(new Activation(session.castId(), i, star.birthTick()),
                        (long) tick - 2000)) / 20);
                float focusFade = 1;
                boolean selectable = current == session && star.armed(tick) && session.nova() != null
                        && session.nova().charging(tick) && mc.player != null
                        && position.distanceToSqr(mc.player.getEyePosition()) <= session.selectRange() * session.selectRange();
                if (lit && current == session && selected >= 0 && mc.player != null) {
                    Vec3 delta = position.subtract(mc.player.getEyePosition());
                    double alignment = delta.normalize().dot(mc.player.getLookAngle());
                    focusFade = (float) (1 - 0.75 * Math.max(0, Math.min(1, (alignment - 0.94) / 0.055)));
                }
                effects.add(new Effect(position.subtract(origin), tail, (float) ((tick - star.birthTick()) / 20),
                        lit ? 8 : 1.6F, star.seed(), fade, current == session && selected == i, selectable, 0,
                        new Vec3(Math.max(0, activationAge), focusFade, StarlessStar.SELECT_RADIUS), Vec3.ZERO, lit ? 1 : 0));
            }
            StarlessNova nova = session.nova();
            if (nova != null && tick < nova.impactTick()) {
                Vec3 center = nova.position(tick);
                float age = (float) ((tick - nova.chargeTick()) / 20);
                if (center.distanceToSqr(camera) <= 160 * 160) {
                    int seed = Math.floorMod(session.castId().hashCode(), 10000);
                    boolean charging = nova.charging(tick);
                    float fallProgress = charging ? 0.0F
                            : (float) Math.max(0.0D, Math.min(1.0D,
                                    (tick - nova.chargeEndTick()) / (double) StarlessNova.FALL_TICKS));
                    // 20 tick 加速坠落期以 TailOffset 指向起点 nova.start()，由 fd_starless_effect 渲染炽烈恒星核、弓形激波与三层虚空烈焰长彗尾
                    Vec3 novaTail = charging ? Vec3.ZERO : nova.start().subtract(center);
                    effects.add(new Effect(center.subtract(origin), novaTail, age,
                            StarlessNova.VISUAL_RADIUS, seed, 1, current == session && selected == StarlessNova.TARGET,
                            owner, 4, new Vec3(nova.damageMultiplier(), nova.radius(), nova.baseDamage() + nova.storedDamage()),
                            new Vec3(nova.remainingSeconds(tick), nova.durationSeconds(), fallProgress), nova.brightness()));
                    // 32 格水平圆柱体范围天空盒：以超新星当前 XZ 为圆心，跨越边界、施放起手与坠地结束均平滑过渡
                    double dxz = Math.hypot(camera.x - center.x, camera.z - center.z);
                    if (dxz < SKY_CYLINDER_RADIUS) {
                        float cylFade = 1.0F - smoothstep((float) SKY_CYLINDER_INNER, (float) SKY_CYLINDER_RADIUS, (float) dxz);
                        float startFade = smoothstep(0.0F, 0.35F, age);
                        float endFade = charging ? 1.0F : 1.0F - smoothstep(0.45F, 1.0F, fallProgress);
                        float skyStrength = cylFade * startFade * endFade;
                        if (skyStrength > 0.002F) {
                            // 碎裂天穹空洞严格固定在正上方天顶
                            Vec3 riftDir = new Vec3(0.0D, 1.0D, 0.0D);
                            effects.add(new Effect(center.subtract(origin), Vec3.ZERO, age,
                                    (float) SKY_CYLINDER_RADIUS, seed, skyStrength, false, owner, 6,
                                    riftDir, Vec3.ZERO, nova.remainingSeconds(tick)));
                        }
                    }
                    if (charging) {
                        // 移除呆板地面折线与直线光束，改由每颗被斩碎星辰腾空而起，沿优美三维螺旋弧线盘旋飞入超新星正中心
                        for (int index : session.activationOrder()) {
                            if ((session.activeMask() & (1 << index)) == 0) continue;
                            StarlessStar star = session.stars().get(index);
                            float actAge = Math.max(0.0F, (float) ((tick - ACTIVATIONS.getOrDefault(
                                    new Activation(session.castId(), index, star.birthTick()),
                                    (long) tick - 2000)) / 20.0D));
                            if (actAge < 2.05F) {
                                addSpiralArc(effects, star.position(tick), center, origin, camera, age, actAge, owner,
                                        0.16F, 1.35F, star.seed());
                            }
                        }
                    }
                }
            }
        }
        for (Burst burst : BURSTS) {
            if (tick >= burst.tick && tick - burst.tick < 72 && burst.center.distanceToSqr(camera) <= 160 * 160)
                effects.add(new Effect(burst.center.subtract(origin), Vec3.ZERO, (float) ((tick - burst.tick) / 20),
                        burst.radius, burst.seed, 1, false, false, 1, Vec3.ZERO, Vec3.ZERO, 1));
        }
        return effects;
    }

    private static void addSpiralArc(List<Effect> effects, Vec3 start, Vec3 end, Vec3 origin, Vec3 camera,
            float age, float activationAge, boolean owner, float width, float opacity, float seed) {
        if (start.distanceToSqr(camera) > 160 * 160 && end.distanceToSqr(camera) > 160 * 160) return;
        effects.add(new Effect(start.subtract(origin), end.subtract(start), age, width, seed, opacity,
                false, owner, 2, new Vec3(activationAge, 0.0D, 0.0D), Vec3.ZERO, 1));
    }

    /** 按世界包围域裁剪片元覆盖面积；Mode 2 螺旋弧线动态覆盖最大外拱幅度，穿过近裁面或镜头进入体积时全屏防截断。 */
    private static boolean scissor(Effect effect, Matrix4f projection, int width, int height) {
        double radius;
        if (effect.mode == 2) {
            double chordLen = effect.tail.length();
            double spiralBulge = Math.max(1.8D, Math.min(6.5D, chordLen * 0.16D));
            radius = Math.max(effect.radius * 8.0D, spiralBulge + 2.4D);
        } else {
            radius = effect.radius * (effect.mode == 1 ? 1.4D : 1.8D);
        }
        if (effect.mode == 0 && effect.power < 0.5F) radius = Math.max(radius, effect.right.z + 0.2);
        ScreenBounds bounds = projectedBounds(effect, projection, width, height, radius, 2);
        if (bounds == null) return false;
        setScissor(bounds);
        return true;
    }

    private static ScreenBounds projectedBounds(Effect effect, Matrix4f projection, int width, int height,
            double radius, int margin) {
        Vec3 endpoint = effect.center.add(effect.tail);
        Vec3 min = new Vec3(Math.min(effect.center.x, endpoint.x), Math.min(effect.center.y, endpoint.y),
                Math.min(effect.center.z, endpoint.z)).add(-radius, -radius, -radius);
        Vec3 max = new Vec3(Math.max(effect.center.x, endpoint.x), Math.max(effect.center.y, endpoint.y),
                Math.max(effect.center.z, endpoint.z)).add(radius, radius, radius);
        float left = 1, bottom = 1, right = -1, top = -1;
        boolean crossesNearPlane = false;
        boolean hasFrontCorner = false;
        for (int i = 0; i < 8; i++) {
            Vector4f point = projection.transform(new Vector4f((float) ((i & 1) == 0 ? min.x : max.x),
                    (float) ((i & 2) == 0 ? min.y : max.y), (float) ((i & 4) == 0 ? min.z : max.z), 1));
            if (!Float.isFinite(point.x) || !Float.isFinite(point.y) || !Float.isFinite(point.w))
                return new ScreenBounds(0, 0, width, height);
            if (point.w <= 0.01F) {
                crossesNearPlane = true;
                continue;
            }
            hasFrontCorner = true;
            left = Math.min(left, point.x / point.w);
            right = Math.max(right, point.x / point.w);
            bottom = Math.min(bottom, point.y / point.w);
            top = Math.max(top, point.y / point.w);
        }
        // 完全位于相机后方的包围盒不可能覆盖屏幕；穿过近裁面时则保守绘制全屏。
        if (!hasFrontCorner) return null;
        if (crossesNearPlane) return new ScreenBounds(0, 0, width, height);
        if (right < -1 || left > 1 || top < -1 || bottom > 1)
            return null;
        int x0 = Math.max(0, (int) Math.floor((Math.max(left, -1) * 0.5 + 0.5) * width) - margin);
        int x1 = Math.min(width, (int) Math.ceil((Math.min(right, 1) * 0.5 + 0.5) * width) + margin);
        int y0 = Math.max(0, (int) Math.floor((Math.max(bottom, -1) * 0.5 + 0.5) * height) - margin);
        int y1 = Math.min(height, (int) Math.ceil((Math.min(top, 1) * 0.5 + 0.5) * height) + margin);
        if (x1 <= x0 || y1 <= y0)
            return null;
        return new ScreenBounds(x0, y0, x1 - x0, y1 - y0);
    }

    private static void setScissor(ScreenBounds bounds) {
        RenderSystem.enableScissor(bounds.x, bounds.y, bounds.width, bounds.height);
    }

    private static void captureDepth(RenderTarget main) {
        RenderSystem.disableScissor();
        if (depthCopy == null || depthCopy.isStencilEnabled() != main.isStencilEnabled()) {
            if (depthCopy != null)
                depthCopy.destroyBuffers();
            depthCopy = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled())
                depthCopy.enableStencil();
        } else if (depthCopy.width != main.width || depthCopy.height != main.height)
            depthCopy.resize(main.width, main.height, Minecraft.ON_OSX);
        depthCopy.copyDepthFrom(main);
    }

    private static void draw(ShaderInstance shader) {
        if (quad == null) {
            quad = new VertexBuffer(VertexBuffer.Usage.STATIC);
            BufferBuilder builder = new BufferBuilder(256);
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            builder.vertex(-1, -1, 0).endVertex();
            builder.vertex(1, -1, 0).endVertex();
            builder.vertex(1, 1, 0).endVertex();
            builder.vertex(-1, 1, 0).endVertex();
            quad.bind();
            quad.upload(builder.end());
        } else
            quad.bind();
        try {
            shader.apply();
            if (shader == FDShaderHandler.getStarlessEffectShader())
                RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                        GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            quad.draw();
        } finally {
            shader.clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        changeLevel(null);
    }

    public static void onShaderReload() {
        activeSkyStrength = 0.0F;
        skyDrawnThisFrame = false;
        fogDrawnThisFrame = false;
        pending = null;
        skyTexturesPrepared = false;
        release();
    }

    private static void changeLevel(ClientLevel level) {
        if (currentLevel == level)
            return;
        currentLevel = level;
        activeSkyStrength = 0.0F;
        skyDrawnThisFrame = false;
        fogDrawnThisFrame = false;
        SESSIONS.clear();
        BURSTS.clear();
        ACTIVATIONS.clear();
        pending = null;
        selectedStar = -1;
        selectedCast = null;
        lastHint = Long.MIN_VALUE / 2;
        release();
    }

    private static void release() {
        RenderTarget oldDepth = depthCopy;
        RenderTarget oldScene = sceneCopy;
        VertexBuffer oldQuad = quad;
        depthCopy = null;
        sceneCopy = null;
        quad = null;
        Runnable dispose = () -> {
            if (oldDepth != null)
                oldDepth.destroyBuffers();
            if (oldScene != null)
                oldScene.destroyBuffers();
            if (oldQuad != null)
                oldQuad.close();
        };
        if (RenderSystem.isOnRenderThread())
            dispose.run();
        else
            RenderSystem.recordRenderCall(dispose::run);
    }

    private record Burst(UUID castId, Vec3 center, int seed, long tick, float radius) { }
    private record Activation(UUID castId, int index, long birthTick) { }
    private record ScreenBounds(int x, int y, int width, int height) {
        private boolean covers(int targetWidth, int targetHeight) {
            return x == 0 && y == 0 && width >= targetWidth && height >= targetHeight;
        }
    }
    private record Effect(Vec3 center, Vec3 tail, float age, float radius, float seed, float opacity,
            boolean selected, boolean owner, int mode, Vec3 right, Vec3 up, float power) { }
    private record Frame(ClientLevel level, int width, int height, Matrix4f inverse, Vec3 right, Vec3 up,
            List<Effect> effects, boolean skyDrawn, boolean fogDrawn) { }
}
