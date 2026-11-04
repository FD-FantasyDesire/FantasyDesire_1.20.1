package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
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
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.network.StarlessMessages;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessStar;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessNova;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;

import java.util.*;

/** 星空在粒子前写入世界深度，星座特效在 AFTER_LEVEL 独立合成；owner 的墙后交互提示单独显示。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class StarlessConstellationRenderer {
    private static final Map<UUID, StarlessMessages.Snapshot> SESSIONS = new HashMap<>();
    private static final List<Burst> BURSTS = new ArrayList<>();
    private static final Map<Activation, Long> ACTIVATIONS = new HashMap<>();
    private static ClientLevel currentLevel;
    private static RenderTarget depthCopy;
    private static RenderTarget cloudTarget;
    private static RenderTarget sceneCopy;
    private static VertexBuffer quad;
    private static Frame pending;
    private static UUID selectedCast;
    private static int selectedStar = -1;
    private static long lastHint;

    private StarlessConstellationRenderer() { }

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
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || ShaderPackCompat.isRenderingShadowPass())
            return;
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null || !FDShaderHandler.isStarlessEffectShaderLoaded()) {
            pending = null;
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        boolean shaderPack = ShaderPackCompat.isShaderPackInUse();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && !shaderPack) {
            // 星空必须先于粒子绘制；否则粒子的颜色已经写入主颜色附件，后面的全屏天空无法再按深度恢复它。
            Frame frame = captureFrame(event, mc, main, !shaderPack);
            if (frame == null)
                return;
            try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                captureDepth(main);
                main.bindWrite(true);
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.disableScissor();
                RenderSystem.disableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.disableCull();
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE,
                        GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
                drawSky(main, frame);
            }
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            pending = null;
            Frame frame = captureFrame(event, mc, main, !shaderPack);
            if (frame == null)
                return;
            if (!shaderPack) {
                try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                    captureDepth(main);
                }
            }
            pending = frame;
            return;
        }
        Frame frame = pending;
        pending = null;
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
            shader.setSampler("DepthSampler", depthCopy.getDepthTextureId());
            shader.setSampler("AuraSampler", depthCopy.getDepthTextureId());
            shader.safeGetUniform("InvViewProj").set(frame.inverse);
            shader.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
            Vec3 forward = frame.right.cross(frame.up);
            shader.safeGetUniform("IViewRotMat").set(new Matrix3f()
                    .setColumn(0, new Vector3f((float) frame.right.x, (float) frame.right.y, (float) frame.right.z))
                    .setColumn(1, new Vector3f((float) frame.up.x, (float) frame.up.y, (float) frame.up.z))
                    .setColumn(2, new Vector3f((float) forward.x, (float) forward.y, (float) forward.z)));
            if (!frame.skyDrawn())
                drawSky(main, frame);
            Matrix4f projection = new Matrix4f(frame.inverse).invert();
            // 多星同时爆发时降低云团分辨率；斩痕、星芒与碎屑仍保持原分辨率。
            int cloudDivisor = frame.effects.stream().filter(effect -> effect.mode == 1).count() > 3 ? 4 : 3;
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
                shader.safeGetUniform("ActivationAge").set(effect.mode == 0 ? (float) effect.right.x : 99F);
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
                if (effect.mode == 1) {
                    int width = Math.max(1, (main.width + cloudDivisor - 1) / cloudDivisor),
                            height = Math.max(1, (main.height + cloudDivisor - 1) / cloudDivisor);
                    boolean allocateCloud = cloudTarget == null || cloudTarget.width != width || cloudTarget.height != height;
                    if (cloudTarget == null)
                        cloudTarget = new TextureTarget(width, height, false, Minecraft.ON_OSX);
                    else if (cloudTarget.width != width || cloudTarget.height != height)
                        cloudTarget.resize(width, height, Minecraft.ON_OSX);
                    if (allocateCloud) {
                        RenderSystem.bindTexture(cloudTarget.getColorTextureId());
                        org.lwjgl.opengl.GL11.glTexImage2D(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0,
                                org.lwjgl.opengl.GL30.GL_RGBA16F, width, height, 0,
                                org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_FLOAT, (java.nio.ByteBuffer) null);
                    }
                    RenderSystem.disableScissor();
                    cloudTarget.setClearColor(0, 0, 0, 0);
                    cloudTarget.clear(Minecraft.ON_OSX);
                    cloudTarget.bindWrite(true);
                    scissor(effect, projection, width, height);
                    shader.safeGetUniform("ResolvePass").set(0);
                    shader.safeGetUniform("RenderSize").set((float) width, (float) height);
                    // 绘制中间附件时不能绑定它自身作为采样器，即使当前分支不读取。
                    shader.setSampler("AuraSampler", depthCopy.getDepthTextureId());
                    draw(shader, true);
                    main.bindWrite(true);
                    scissor(effect, projection, main.width, main.height);
                    shader.safeGetUniform("ResolvePass").set(1);
                    shader.safeGetUniform("RenderSize").set((float) main.width, (float) main.height);
                    shader.setSampler("AuraSampler", cloudTarget.getColorTextureId());
                    draw(shader);
                } else {
                    main.bindWrite(true);
                    shader.safeGetUniform("ResolvePass").set(-1);
                    shader.safeGetUniform("RenderSize").set((float) main.width, (float) main.height);
                    draw(shader);
                }
            }
            drawImpact(main, frame, frame.level.getGameTime() + event.getPartialTick(), event.getCamera().getPosition());

        }
    }

    private static Frame captureFrame(RenderLevelStageEvent event, Minecraft mc, RenderTarget main,
            boolean skyDrawn) {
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
        return new Frame(mc.level, main.width, main.height, view.inverse(), right, up, effects, skyDrawn);
    }

    /** 裂口锚定施放时星核的世界位置，按世界平面深度遮挡，不随玩家移动。 */
    private static void drawSky(RenderTarget main, Frame frame) {
        if (!FDShaderHandler.isStarlessSkyShaderLoaded()) return;
        Effect opening = frame.effects.stream().filter(effect -> effect.mode == 6)
                .max(Comparator.comparingDouble(effect -> effect.age)).orElse(null);
        if (opening == null) return;
        float opacity = (float) frame.effects.stream().filter(effect -> effect.mode == 6)
                .mapToDouble(effect -> effect.opacity).max().orElse(0);
        ShaderInstance sky = FDShaderHandler.getStarlessSkyShader();
        RenderSystem.disableScissor();
        sky.setSampler("DepthSampler", depthCopy.getDepthTextureId());
        sky.safeGetUniform("InvViewProj").set(frame.inverse);
        sky.safeGetUniform("ViewProj").set(new Matrix4f(frame.inverse).invert());
        sky.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
        sky.safeGetUniform("OpeningCenter").set((float) opening.center.x, (float) opening.center.y, (float) opening.center.z);
        sky.safeGetUniform("OpeningRadius").set(StarlessNova.SKY_RADIUS);
        sky.safeGetUniform("EffectAge").set(opening.age);
        sky.safeGetUniform("LifeOpacity").set(opacity);
        sky.safeGetUniform("Seed").set(17F); // 与 cosmic_cleave 同一世界星海。
        sky.safeGetUniform("SkyTime").set(CosmicCleaveRenderer.skyTimeSeconds());
        // 天空片元会写入裂口平面的真实深度；全屏四边形本身固定在近裁面，
        // 因此必须在这个 draw 内开启深度测试和写入，随后交还给透明特效 pass。
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(org.lwjgl.opengl.GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        try {
            draw(sky);
        } finally {
            RenderSystem.depthMask(false);
            RenderSystem.disableDepthTest();
        }
    }

    private static void drawImpact(RenderTarget main, Frame frame, double tick, Vec3 camera) {
        if (!FDShaderHandler.isStarlessImpactShaderLoaded()) return;
        double age = Double.POSITIVE_INFINITY;
        for (Burst burst : BURSTS) {
            double candidate = (tick - burst.tick) / 20;
            if (candidate >= 0 && candidate < 0.3 && burst.center.distanceToSqr(camera) < 96 * 96)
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
            for (int i = 1; i < session.activationOrder().size(); i++) {
                int a = session.activationOrder().get(i - 1), b = session.activationOrder().get(i);
                if ((session.activeMask() & (1 << a)) == 0 || (session.activeMask() & (1 << b)) == 0) continue;
                addBeam(effects, session.stars().get(a).end(), session.stars().get(b).end(), origin, camera,
                        (float) (tick / 20), owner, 0.045F, 0.7F);
            }
            StarlessNova nova = session.nova();
            if (nova != null && tick < nova.impactTick()) {
                Vec3 center = nova.position(tick);
                float age = (float) ((tick - nova.chargeTick()) / 20);
                if (center.distanceToSqr(camera) <= 160 * 160) {
                    int seed = Math.floorMod(session.castId().hashCode(), 10000);
                    effects.add(new Effect(center.subtract(origin), Vec3.ZERO, age,
                            StarlessNova.VISUAL_RADIUS, seed, 1, current == session && selected == StarlessNova.TARGET,
                            owner, 4, new Vec3(nova.damageMultiplier(), nova.radius(), nova.baseDamage() + nova.storedDamage()),
                            new Vec3(nova.remainingSeconds(tick), nova.durationSeconds(), 0), nova.brightness()));
                    if (nova.charging(tick))
                        effects.add(new Effect(nova.start().subtract(origin), Vec3.ZERO, age,
                                StarlessNova.SKY_RADIUS, seed, Math.min(1, nova.remainingSeconds(tick) * 2), false, owner, 6,
                                Vec3.ZERO, Vec3.ZERO, nova.remainingSeconds(tick)));
                    if (nova.charging(tick)) {
                        for (int index : session.activationOrder())
                            if ((session.activeMask() & (1 << index)) != 0)
                                addBeam(effects, session.stars().get(index).position(tick), center, origin, camera, age, owner, 0.12F, 1.4F);
                    } else addBeam(effects, center, nova.start(), origin, camera, age, owner, 0.25F, 1.0F);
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

    private static void addBeam(List<Effect> effects, Vec3 start, Vec3 end, Vec3 origin, Vec3 camera,
            float age, boolean owner, float width, float opacity) {
        if (start.distanceToSqr(camera) > 160 * 160 && end.distanceToSqr(camera) > 160 * 160) return;
        effects.add(new Effect(start.subtract(origin), end.subtract(start), age, width, 0, opacity,
                false, owner, 2, Vec3.ZERO, Vec3.ZERO, 1));
    }

    /** 按世界包围域裁剪片元覆盖面积；穿过近裁面或镜头进入体积时使用全屏，避免截断。 */
    private static boolean scissor(Effect effect, Matrix4f projection, int width, int height) {
        double radius = effect.mode == 2 ? effect.radius * 8 : effect.radius * (effect.mode == 1 ? 1.4 : 1.8);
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

    private static void draw(ShaderInstance shader) { draw(shader, false); }

    private static void draw(ShaderInstance shader, boolean cloud) {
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
                        cloud ? GlStateManager.SourceFactor.ONE : GlStateManager.SourceFactor.ZERO,
                        cloud ? GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA : GlStateManager.DestFactor.ONE);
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
        pending = null;
        release();
    }

    private static void changeLevel(ClientLevel level) {
        if (currentLevel == level)
            return;
        currentLevel = level;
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
        RenderTarget oldCloud = cloudTarget;
        RenderTarget oldScene = sceneCopy;
        VertexBuffer oldQuad = quad;
        depthCopy = null;
        cloudTarget = null;
        sceneCopy = null;
        quad = null;
        Runnable dispose = () -> {
            if (oldDepth != null)
                oldDepth.destroyBuffers();
            if (oldCloud != null)
                oldCloud.destroyBuffers();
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
            List<Effect> effects, boolean skyDrawn) { }
}
