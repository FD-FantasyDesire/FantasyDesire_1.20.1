package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;
import tennouboshiuzume.mods.FantasyDesire.network.PureSnowPrismMessage;

import static tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.PureSnowPrismLogic.*;

/**
/**
 * PureSnow 超 SA「光通量过载 · 七曜棱镜」赛璐璐卡通风格化四层渲染器（POST_WORLD）：
 * <ol>
 *   <li>{@code fd_puresnow_sky}：超 SA 32 格范围内所有玩家可见的天空盒流动彩虹日冕与跨天穹环状日珥；</li>
 *   <li>{@code fd_puresnow_crystal}（桶 A · 写深度）：7 枚赛璐璐二分描边七曜三棱镜；</li>
 *   <li>{@code fd_puresnow_beam}（桶 B · 预乘）：浑仪星冕轨环、高压喷射激流束（带克制描边外激光柔晕）与全长 6 股螺旋彩带；</li>
 *   <li>{@code fd_puresnow_flare}（桶 B · 预乘）：紧凑卡通缺口冲击小环、四角星闪与菱星花火（移除误导性地面大范围 AOE）。</li>
 * </ol>
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class PureSnowPrismRenderer {
    private static final int SKY_CUBE_FACES = 6 + 8 * 48;
    private static final int BEAM_BATCH_COPIES = 701;
    private static final int FLARE_BATCH_COPIES = 64;
    private static final double CANCEL_COLLAPSE_TICKS = 6.5D;

    private static final ResourceLocation BEAM_TEX = FantasyDesire.prefix("textures/vfx/puresnow/optical_beam.png");
    private static final ResourceLocation FLARE_TEX = FantasyDesire.prefix("textures/vfx/puresnow/optical_flare.png");
    private static final ResourceLocation SKY_TEX = FantasyDesire.prefix("textures/vfx/puresnow/sky_corona.png");
    private static final ResourceLocation PRISM_OBJ = FantasyDesire.prefix("models/vfx/puresnow/prism_optics.obj");

    private static final Map<UUID, Playback> LATEST = new HashMap<>();
    private static ClientLevel currentLevel;
    private static RenderTarget compositeTarget;
    private static VertexBuffer skyGeometry;
    private static VertexBuffer crystalGeometry;
    private static int prismVertsPerCopy = 1224;
    private static VertexBuffer beamGeometry;
    private static VertexBuffer flareGeometry;
    private static boolean meshLoadFailed;
    private static boolean texturesPrepared;
    private static Frame pending;

    private static final boolean DIAGNOSTICS = Boolean.getBoolean("fantasydesire.prismDiagnostics");
    private static long lastCaptureDiagnostic = Long.MIN_VALUE;
    private static long lastDrawDiagnostic = Long.MIN_VALUE;

    private record RainbowState(float activeGain, float timeSec, Vec3 source, Vec3 target) { }

    private record SkyCorona(float strength, float focusBoost, float timeSec, float seed) { }

    private record Cast(
            float ageSec,
            float timeSec,
            float seed,
            float focus,
            float pumpGain,
            float internalCharge,
            float beamIgnite,
            float flareBoost,
            float shutterClose,
            Vec3 orbitCenter,
            Vec3 nexusPoint,
            float nexusActive,
            Vec3[] sources,
            Vec3[] normals,
            Vec3[] entries,
            Vec3[] endpoints,
            float[] overshoots,
            Vec3[] meetings,
            int[] masks,
            RainbowState rainbow) { }

    private record Frame(
            ClientLevel level,
            int width,
            int height,
            Matrix4f view,
            Matrix4f projection,
            SkyCorona sky,
            List<Cast> casts) { }

    private static final class Playback {
        PureSnowPrismMessage latest;
        PureSnowPrismMessage activeSnapshot;
        final Follow[] paths = new Follow[PRISM_COUNT];
        final Follow[] entries = new Follow[PRISM_COUNT];
        final Map<UUID, Follow> meetings = new HashMap<>();
        float focusFrom;
        double focusTime;
        UUID rainbowTarget;
        double rainbowSince = -1.0D;
        boolean engaged;
        double engageSince = -1.0D;
        double cancelledAt = -1.0D;

        Playback(PureSnowPrismMessage message, double now) {
            update(message, now);
        }

        float focus(double now) {
            if (activeSnapshot == null) return 0.0F;
            float goal = activeSnapshot.focusTarget() == null ? 0.0F : 1.0F;
            return Mth.lerp((float) Math.min(1.0D, Math.max(0.0D, now - focusTime) / 5.0D), focusFrom, goal);
        }

        void update(PureSnowPrismMessage next, double now) {
            if (next.cancelled()) {
                latest = next;
                if (cancelledAt < 0.0D) {
                    cancelledAt = now;
                }
                return;
            }

            float previous = activeSnapshot == null ? 0.0F : focus(now);
            if (activeSnapshot == null || !Objects.equals(activeSnapshot.focusTarget(), next.focusTarget())) {
                focusFrom = previous;
                focusTime = now;
            }

            Map<UUID, Vec3> groupMeetings = new HashMap<>();
            for (var prism : next.prisms()) {
                if (prism.convergence() != null) {
                    groupMeetings.put(prism.target(), prism.convergence());
                }
            }
            meetings.keySet().retainAll(groupMeetings.keySet());
            groupMeetings.forEach((target, point) -> {
                Follow follow = meetings.get(target);
                if (follow == null) meetings.put(target, new Follow(point, now));
                else follow.retarget(point, now);
            });

            boolean anyTarget = false;
            for (var prism : next.prisms()) {
                int slot = prism.slot();
                Vec3 endpoint = prism.endpoint();
                if (endpoint != null) anyTarget = true;
                UUID previousTarget = activeSnapshot == null ? null : activeSnapshot.prisms().stream()
                        .filter(p -> p.slot() == slot)
                        .map(PureSnowPrismMessage.PrismTarget::target)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .orElse(null);
                if (!Objects.equals(previousTarget, prism.target())) {
                    paths[slot] = null;
                    entries[slot] = null;
                }
                if (endpoint == null) {
                    paths[slot] = null;
                    entries[slot] = null;
                } else if (paths[slot] == null) {
                    paths[slot] = new Follow(endpoint, now);
                } else {
                    paths[slot].retarget(endpoint, now);
                }
                if (prism.entryEnd() != null) {
                    if (entries[slot] == null) entries[slot] = new Follow(prism.entryEnd(), now);
                    else entries[slot].retarget(prism.entryEnd(), now);
                }
            }

            if (anyTarget && !engaged) {
                engaged = true;
                engageSince = Math.max(now, next.start() + 7.2D);
            } else if (!anyTarget) {
                engaged = false;
            }

            latest = next;
            activeSnapshot = next;
            cancelledAt = -1.0D;
        }
    }

    private static final class Follow {
        Vec3 point, goal, velocity = Vec3.ZERO;
        double time;

        Follow(Vec3 point, double now) {
            this.point = point;
            this.goal = point;
            this.time = now;
        }

        Vec3 sample(double now) {
            double dt = Math.min(100.0D, Math.max(0.0D, now - time));
            if (dt > 0.0D) {
                Vec3 offset = point.subtract(goal);
                Vec3 c = velocity.add(offset.scale(1.2D));
                double decay = Math.exp(-1.2D * dt);
                point = goal.add(offset.add(c.scale(dt)).scale(decay));
                velocity = velocity.subtract(c.scale(1.2D * dt)).scale(decay);
                time = now;
            }
            return point;
        }

        void retarget(Vec3 target, double now) {
            sample(now);
            goal = target;
        }
    }

    private PureSnowPrismRenderer() { }

    public static void accept(PureSnowPrismMessage message) {
        ClientLevel level = Minecraft.getInstance().level;
        changeLevel(level);
        if (level == null || !message.dimension().equals(level.dimension().location())) return;
        long now = level.getGameTime();
        if (message.tick() > now + 40 || now >= message.start() + DURATION + 40
                || !message.cancelled() && now >= message.start() + DURATION) return;

        Playback playback = LATEST.get(message.owner());
        if (playback != null) {
            var old = playback.latest;
            if (message.generation() < old.generation() || message.generation() == old.generation()
                    && (!message.castId().equals(old.castId()) || old.cancelled()
                    || message.revision() <= old.revision() || message.tick() < old.tick())) return;
        } else if (LATEST.size() >= 128) {
            return;
        }

        double received = now + Minecraft.getInstance().getFrameTime();
        boolean newCast = playback == null || playback.latest.generation() != message.generation();
        if (newCast) {
            if (!message.cancelled()) {
                LATEST.put(message.owner(), new Playback(message, received));
            }
        } else {
            playback.update(message, received);
        }

        if (DIAGNOSTICS && (newCast || message.cancelled())) {
            long targeted = message.prisms().stream().filter(prism -> prism.endpoint() != null).count();
            System.out.println("[PureSnowPrism] snapshot accepted cast=" + message.castId()
                    + " revision=" + message.revision() + " targets=" + targeted + "/" + PRISM_COUNT
                    + " focus=" + (message.focusTarget() != null) + " cancelled=" + message.cancelled());
        }
    }

    private static void changeLevel(ClientLevel level) {
        if (level == currentLevel) return;
        currentLevel = level;
        LATEST.clear();
        onShaderReload();
    }

    public static void onShaderReload() {
        pending = null;
        texturesPrepared = false;
        meshLoadFailed = false;
        RenderTarget oldComp = compositeTarget;
        VertexBuffer oldSky = skyGeometry;
        VertexBuffer oldCrystal = crystalGeometry;
        VertexBuffer oldBeam = beamGeometry;
        VertexBuffer oldFlare = flareGeometry;
        compositeTarget = null;
        skyGeometry = null;
        crystalGeometry = null;
        beamGeometry = null;
        flareGeometry = null;
        Runnable close = () -> {
            if (oldComp != null) oldComp.destroyBuffers();
            if (oldSky != null) oldSky.close();
            if (oldCrystal != null) oldCrystal.close();
            if (oldBeam != null) oldBeam.close();
            if (oldFlare != null) oldFlare.close();
        };
        if (RenderSystem.isOnRenderThread()) close.run();
        else RenderSystem.recordRenderCall(close::run);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        changeLevel(null);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        changeLevel(Minecraft.getInstance().level);
        if (currentLevel != null) {
            long now = currentLevel.getGameTime();
            LATEST.values().removeIf(p -> now >= p.latest.start() + DURATION + 40
                    || (p.cancelledAt >= 0.0D && now > p.cancelledAt + CANCEL_COLLAPSE_TICKS + 4.0D));
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (ShaderPackCompat.isRenderingShadowPass()) return;
        var stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;

        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (currentLevel == null || !FDShaderHandler.isPureSnowOpticalLoaded()) {
            pending = null;
            return;
        }

        RenderTarget main = mc.getMainRenderTarget();
        if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            pending = null;
            Matrix4f view = new Matrix4f(event.getPoseStack().last().pose());
            Matrix4f projection = new Matrix4f(event.getProjectionMatrix());
            if (!view.isFinite() || !projection.isFinite()) return;

            double now = currentLevel.getGameTime() + event.getPartialTick();
            Vec3 camera = event.getCamera().getPosition();
            Entity camEntity = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
            Vec3 viewerPos = camEntity != null ? camEntity.getPosition(event.getPartialTick()) : camera;

            Frame built = collectFrame(mc, main, view, projection, now, event.getPartialTick(), camera, viewerPos);
            if (built == null) return;

            if (!ShaderPackCompat.isShaderPackInUse()) {
                try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                    RenderSystem.disableScissor();
                    ensureCompositeTarget(main);
                    compositeTarget.copyDepthFrom(main);
                }
            }

            long diagnosticSecond = currentLevel.getGameTime() / 20;
            if (DIAGNOSTICS && diagnosticSecond != lastCaptureDiagnostic) {
                lastCaptureDiagnostic = diagnosticSecond;
                long endpoints = built.casts.stream().flatMap(cast -> Arrays.stream(cast.endpoints))
                        .filter(Objects::nonNull).count();
                System.out.println("[PureSnowPrism] capture casts=" + built.casts.size()
                        + " sky=" + (built.sky != null) + " endpoints=" + endpoints
                        + "/" + (built.casts.size() * PRISM_COUNT) + " size=" + main.width + "x" + main.height
                        + " shaderPack=" + ShaderPackCompat.isShaderPackInUse());
            }
            pending = built;
            return;
        }

        Frame frame = pending;
        pending = null;
        if (frame == null || frame.level != mc.level || frame.width != main.width || frame.height != main.height) {
            return;
        }

        int drawError = GL11.GL_NO_ERROR;
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            ensureCompositeTarget(main);
            if (ShaderPackCompat.isShaderPackInUse()) {
                compositeTarget.copyDepthFrom(main);
            }
            blitColor(main, compositeTarget);

            ensureTextures(mc);
            ensureGeometry(mc.getResourceManager());
            if (skyGeometry == null || crystalGeometry == null || beamGeometry == null || flareGeometry == null) {
                return;
            }

            int beamTexId = mc.getTextureManager().getTexture(BEAM_TEX).getId();
            int flareTexId = mc.getTextureManager().getTexture(FLARE_TEX).getId();
            int skyTexId = mc.getTextureManager().getTexture(SKY_TEX).getId();

            compositeTarget.bindWrite(true);
            RenderSystem.disableScissor();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();

            try {
                // 0. 天空盒层：超 SA 32 格范围内所有玩家可见的流动彩虹日冕（NDC z = 1.0 + GL_LEQUAL 仅作用于天空盒像素！）
                ShaderInstance skyShader = FDShaderHandler.getPureSnowSkyShader();
                if (skyShader != null && frame.sky != null && frame.sky.strength > 0.002F) {
                    RenderSystem.depthMask(false);
                    skyShader.setSampler("SkySampler", skyTexId);
                    skyShader.safeGetUniform("ModelViewMat").set(frame.view);
                    skyShader.safeGetUniform("ProjMat").set(frame.projection);
                    skyShader.safeGetUniform("Time").set(frame.sky.timeSec);
                    skyShader.safeGetUniform("CoronaStrength").set(frame.sky.strength);
                    skyShader.safeGetUniform("FocusBoost").set(frame.sky.focusBoost);
                    skyShader.safeGetUniform("Seed").set(frame.sky.seed);
                    drawBuffer(skyGeometry, skyShader);
                }

                // 1. 桶 A · 写深度硬件遮挡：绘制 7 枚赛璐璐二分描边七曜三棱镜
                ShaderInstance crystalShader = FDShaderHandler.getPureSnowCrystalShader();
                if (crystalShader != null && !frame.casts.isEmpty()) {
                    RenderSystem.depthMask(true);
                    crystalShader.setSampler("BeamSampler", beamTexId);
                    crystalShader.safeGetUniform("ModelViewMat").set(frame.view);
                    crystalShader.safeGetUniform("ProjMat").set(frame.projection);
                    crystalShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
                    crystalShader.safeGetUniform("OrbitSim").set(0.0F);
                    crystalShader.safeGetUniform("PrismScale").set(PRISM_SCALE);
                    crystalShader.safeGetUniform("VertsPerCopy").set(prismVertsPerCopy);
                    for (Cast cast : frame.casts) {
                        uploadCrystalUniforms(crystalShader, cast);
                        drawBuffer(crystalGeometry, crystalShader);
                    }
                }

                // 2. 桶 B · 预乘卡通描边光束、全距离旋流彩带与紧凑星闪（关闭深度写入）
                RenderSystem.depthMask(false);

                ShaderInstance beamShader = FDShaderHandler.getPureSnowBeamShader();
                if (beamShader != null && !frame.casts.isEmpty()) {
                    beamShader.setSampler("BeamSampler", beamTexId);
                    beamShader.safeGetUniform("ModelViewMat").set(frame.view);
                    beamShader.safeGetUniform("ProjMat").set(frame.projection);
                    beamShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
                    beamShader.safeGetUniform("OrbitSim").set(0.0F);
                    for (Cast cast : frame.casts) {
                        uploadBeamUniforms(beamShader, cast);
                        drawBuffer(beamGeometry, beamShader);
                    }
                }

                ShaderInstance flareShader = FDShaderHandler.getPureSnowFlareShader();
                if (flareShader != null && !frame.casts.isEmpty()) {
                    flareShader.setSampler("FlareSampler", flareTexId);
                    flareShader.safeGetUniform("ModelViewMat").set(frame.view);
                    flareShader.safeGetUniform("ProjMat").set(frame.projection);
                    flareShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
                    flareShader.safeGetUniform("OrbitSim").set(0.0F);
                    for (Cast cast : frame.casts) {
                        uploadFlareUniforms(flareShader, cast);
                        drawBuffer(flareGeometry, flareShader);
                    }
                }
            } finally {
                VertexBuffer.unbind();
            }

            blitColor(compositeTarget, main);
            main.bindWrite(true);

            if (DIAGNOSTICS) drawError = GL11.glGetError();
            long diagnosticSecond = currentLevel.getGameTime() / 20;
            if (DIAGNOSTICS && diagnosticSecond != lastDrawDiagnostic) {
                lastDrawDiagnostic = diagnosticSecond;
                int framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
                System.out.println("[PureSnowPrism] submit casts=" + frame.casts.size()
                        + " framebuffer=" + framebuffer + " expected=" + main.frameBufferId
                        + " glError=0x" + Integer.toHexString(drawError));
            }
        } catch (RuntimeException | Error failure) {
            System.err.println("[PureSnowPrism] submit failed: " + failure);
            throw failure;
        }
    }

    private static Frame collectFrame(Minecraft mc, RenderTarget main, Matrix4f view, Matrix4f projection,
            double now, float partialTick, Vec3 camera, Vec3 viewerPos) {
        List<Cast> casts = new ArrayList<>();
        SkyCorona bestSky = null;
        float durationSec = DURATION / 20.0F;

        for (Playback playback : LATEST.values()) {
            var snapshot = playback.activeSnapshot;
            if (snapshot == null) continue;

            double effectiveNow = playback.cancelledAt >= 0.0D ? playback.cancelledAt : now;
            double ageTicks = effectiveNow - snapshot.start();
            if (ageTicks < 0.0D || (playback.cancelledAt < 0.0D && ageTicks >= DURATION)) continue;

            float shutterClose;
            if (playback.cancelledAt >= 0.0D) {
                double cancelElapsed = now - playback.cancelledAt;
                if (cancelElapsed >= CANCEL_COLLAPSE_TICKS) continue;
                shutterClose = smooth01((float) (cancelElapsed / CANCEL_COLLAPSE_TICKS));
            } else {
                float ageSec = (float) (ageTicks / 20.0D);
                shutterClose = smooth01((ageSec - (durationSec - 0.75F)) / 0.75F);
            }
            if (shutterClose >= 0.998F) continue;

            var player = currentLevel.getPlayerByUUID(snapshot.owner());
            // 支持观察者自身与同世界其他施放者（即使实体未在本地玩家列表，仍可回退至服务端同步坐标）
            Vec3 ownerPos = player != null ? player.getPosition(partialTick) : snapshot.ownerPosition();
            float ageSec = (float) (ageTicks / 20.0D);
            float seedVal = (snapshot.castId().hashCode() & 65535) * 0.01F + 1.0F;
            float focusVal = playback.focus(effectiveNow);

            // 超 SA 32 格范围内任意玩家（含施放者与其他玩家）均可见天空盒流动彩虹日冕
            double distToViewer = viewerPos.distanceTo(ownerPos);
            if (distToViewer <= RANGE + 1.0D) {
                float rangeFade = 1.0F - smooth01((float) ((distToViewer - (RANGE - 5.0D)) / 6.0D));
                float skyStr = rangeFade * smooth01(ageSec / 0.45F) * (1.0F - shutterClose);
                if (skyStr > 0.002F && (bestSky == null || skyStr > bestSky.strength)) {
                    bestSky = new SkyCorona(skyStr, focusVal, ageSec, seedVal);
                }
            }

            if (ownerPos.distanceToSqr(camera) > 128.0D * 128.0D) continue;

            Vec3 worldOrbitCenter = player != null
                    ? orbitCenter(player.getBoundingBox()).add(ownerPos.subtract(player.position()))
                    : new Vec3(ownerPos.x, ownerPos.y + 1.8D + PRISM_HEIGHT_ABOVE_HEAD, ownerPos.z);
            Vec3 relOrbitCenter = worldOrbitCenter.subtract(camera);

            Vec3[] sources = new Vec3[PRISM_COUNT];
            Vec3[] normals = new Vec3[PRISM_COUNT];
            Vec3[] entries = new Vec3[PRISM_COUNT];
            Vec3[] endpoints = new Vec3[PRISM_COUNT];
            float[] overshoots = new float[PRISM_COUNT];
            Vec3[] meetings = new Vec3[PRISM_COUNT];
            int[] masks = new int[PRISM_COUNT];
            Map<UUID, Integer> transmitted = new HashMap<>();
            boolean anyEndpoint = false;

            for (int slot = 0; slot < PRISM_COUNT; slot++) {
                Vec3 normal = orbitNormal(snapshot.castId(), slot, ageSec);
                Vec3 startWorld = source(worldOrbitCenter, snapshot.castId(), slot, ageSec);
                sources[slot] = startWorld.subtract(camera);
                normals[slot] = normal;

                Follow follow = playback.paths[slot];
                if (follow == null) continue;

                Vec3 targetWorld = follow.sample(effectiveNow);
                final int slotIndex = slot;
                var prism = snapshot.prisms().stream().filter(p -> p.slot() == slotIndex).findFirst().orElse(null);
                if (prism == null || prism.target() == null) continue;

                Follow group = playback.meetings.get(prism.target());
                Vec3 meetingWorld = group == null ? null : group.sample(effectiveNow);
                boolean joined = meetingWorld != null && prism.convergence() != null
                        && prism.entryEnd() != null
                        && prism.entryEnd().distanceToSqr(prism.convergence()) < 1.0E-6D;

                Vec3 entryGoal = joined ? meetingWorld
                        : (playback.entries[slot] != null ? playback.entries[slot].sample(effectiveNow) : targetWorld);
                Vec3 entryEndWorld = clip(startWorld, entryGoal);
                entries[slot] = entryEndWorld.subtract(camera);

                if (joined && entryEndWorld.distanceToSqr(meetingWorld) < 1.0E-6D) {
                    Vec3 finalHitWorld = clip(meetingWorld, targetWorld);
                    endpoints[slot] = finalHitWorld.subtract(camera);
                    meetings[slot] = meetingWorld.subtract(camera);
                    transmitted.merge(prism.target(), 1 << slot, (a, b) -> a | b);
                    // 若光束实际抵达目标实体（未被前方墙体截断），视觉上沿射向射穿目标并向后穿出一小段距离（受后方墙体裁剪保护）
                    if (finalHitWorld.distanceToSqr(targetWorld) < 1.0E-4D) {
                        Vec3 rayDir = targetWorld.subtract(meetingWorld);
                        double rayLen = rayDir.length();
                        if (rayLen > 1.0E-4D) {
                            Vec3 exitEnd = clip(targetWorld, targetWorld.add(rayDir.scale(2.55D / rayLen)));
                            overshoots[slot] = (float) targetWorld.distanceTo(exitEnd);
                        }
                    }
                } else {
                    endpoints[slot] = entries[slot];
                    if (!joined && entryEndWorld.distanceToSqr(targetWorld) < 1.0E-4D) {
                        Vec3 rayDir = targetWorld.subtract(startWorld);
                        double rayLen = rayDir.length();
                        if (rayLen > 1.0E-4D) {
                            Vec3 exitEnd = clip(targetWorld, targetWorld.add(rayDir.scale(1.75D / rayLen)));
                            overshoots[slot] = (float) targetWorld.distanceTo(exitEnd);
                        }
                    }
                }
                anyEndpoint = true;
            }

            for (var prism : snapshot.prisms()) {
                if (meetings[prism.slot()] != null && prism.target() != null) {
                    masks[prism.slot()] = transmitted.getOrDefault(prism.target(), 0);
                }
            }

            UUID rainbowTarget = masks[0] == 127
                    ? snapshot.prisms().stream().filter(p -> p.slot() == 0).findFirst().map(PureSnowPrismMessage.PrismTarget::target).orElse(null)
                    : null;
            if (!Objects.equals(playback.rainbowTarget, rainbowTarget)) {
                playback.rainbowTarget = rainbowTarget;
                playback.rainbowSince = effectiveNow;
            }

            float pumpGain = smooth01((ageSec - 0.06F) / 0.30F);
            float chargePeak = (float) Math.exp(-Math.pow((ageSec - 0.36F) / 0.10F, 2.0D)) * 0.55F;
            float internalCharge = smooth01(ageSec / 0.26F) + chargePeak;

            float beamIgnite = 0.0F;
            if (anyEndpoint && playback.engaged && playback.engageSince >= 0.0D) {
                double engageSec = (effectiveNow - playback.engageSince) / 20.0D;
                beamIgnite = smooth01((float) (engageSec / 0.16D));
            }

            float initialFlare = (float) Math.exp(-Math.pow((ageSec - 0.36F) / 0.09F, 2.0D)) * 1.35F;
            float rainbowFlare = 0.0F;
            RainbowState rainbow = null;
            Vec3 nexusPoint = relOrbitCenter;
            float nexusActive = 0.0F;

            if (rainbowTarget != null && meetings[0] != null && endpoints[0] != null) {
                float rbAgeSec = (float) Math.max(0.0D, (effectiveNow - playback.rainbowSince) / 20.0D);
                float rbGain = smooth01(rbAgeSec / 0.22F);
                rainbowFlare = (float) Math.exp(-rbAgeSec * 4.5D) * 1.20F;
                rainbow = new RainbowState(rbGain, rbAgeSec, meetings[0], endpoints[0]);
                nexusPoint = meetings[0];
                nexusActive = rbGain;
            } else {
                for (int s = 0; s < PRISM_COUNT; s++) {
                    if (meetings[s] != null) {
                        nexusPoint = meetings[s];
                        nexusActive = 0.65F;
                        break;
                    }
                }
            }

            casts.add(new Cast(
                    ageSec,
                    ageSec,
                    seedVal,
                    focusVal,
                    pumpGain,
                    internalCharge,
                    beamIgnite,
                    Math.max(initialFlare, rainbowFlare),
                    shutterClose,
                    relOrbitCenter,
                    nexusPoint,
                    nexusActive,
                    sources,
                    normals,
                    entries,
                    endpoints,
                    overshoots,
                    meetings,
                    masks,
                    rainbow));
        }

        if (casts.isEmpty() && bestSky == null) return null;
        casts.sort(Comparator.comparingDouble((Cast c) -> c.orbitCenter.lengthSqr()));
        return new Frame(currentLevel, main.width, main.height, view, projection,
                bestSky, List.copyOf(casts.subList(0, Math.min(8, casts.size()))));
    }

    private static void uploadCrystalUniforms(ShaderInstance shader, Cast cast) {
        shader.safeGetUniform("Age").set(cast.ageSec);
        shader.safeGetUniform("Time").set(cast.timeSec);
        shader.safeGetUniform("ShutterClose").set(cast.shutterClose);
        shader.safeGetUniform("Focus").set(cast.focus);
        shader.safeGetUniform("InternalCharge").set(cast.internalCharge);
        shader.safeGetUniform("Seed").set(cast.seed);
        shader.safeGetUniform("OrbitCenter").set((float) cast.orbitCenter.x, (float) cast.orbitCenter.y, (float) cast.orbitCenter.z);
        shader.safeGetUniform("NexusPoint").set((float) cast.nexusPoint.x, (float) cast.nexusPoint.y, (float) cast.nexusPoint.z, cast.nexusActive);
        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            Vec3 src = cast.sources[slot];
            Vec3 nrm = cast.normals[slot];
            Vec3 end = cast.endpoints[slot];
            shader.safeGetUniform("Source" + slot).set((float) src.x, (float) src.y, (float) src.z);
            shader.safeGetUniform("Normal" + slot).set((float) nrm.x, (float) nrm.y, (float) nrm.z);
            float targetW = end == null ? 0.0F : (1.0F + Math.max(0.0F, cast.overshoots[slot]));
            shader.safeGetUniform("Target" + slot).set(
                    end == null ? 0.0F : (float) end.x,
                    end == null ? 0.0F : (float) end.y,
                    end == null ? 0.0F : (float) end.z,
                    targetW);
        }
    }

    private static void uploadBeamUniforms(ShaderInstance shader, Cast cast) {
        shader.safeGetUniform("Time").set(cast.timeSec);
        shader.safeGetUniform("PumpGain").set(cast.pumpGain);
        shader.safeGetUniform("BeamIgnite").set(cast.beamIgnite);
        shader.safeGetUniform("ShutterClose").set(cast.shutterClose);
        shader.safeGetUniform("Focus").set(cast.focus);
        shader.safeGetUniform("Seed").set(cast.seed);
        shader.safeGetUniform("OrbitCenter").set((float) cast.orbitCenter.x, (float) cast.orbitCenter.y, (float) cast.orbitCenter.z);
        RainbowState rb = cast.rainbow;
        shader.safeGetUniform("RainbowActive").set(rb == null ? 0.0F : rb.activeGain);
        Vec3 rbSrc = rb == null ? Vec3.ZERO : rb.source;
        Vec3 rbTgt = rb == null ? Vec3.ZERO : rb.target;
        shader.safeGetUniform("RainbowSource").set((float) rbSrc.x, (float) rbSrc.y, (float) rbSrc.z);
        shader.safeGetUniform("RainbowTarget").set((float) rbTgt.x, (float) rbTgt.y, (float) rbTgt.z);

        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            Vec3 src = cast.sources[slot];
            Vec3 entry = cast.entries[slot] == null ? src : cast.entries[slot];
            Vec3 meet = cast.meetings[slot];
            Vec3 end = cast.endpoints[slot];
            shader.safeGetUniform("Source" + slot).set((float) src.x, (float) src.y, (float) src.z);
            shader.safeGetUniform("Entry" + slot).set((float) entry.x, (float) entry.y, (float) entry.z);
            shader.safeGetUniform("Meeting" + slot).set(
                    meet == null ? 0.0F : (float) meet.x,
                    meet == null ? 0.0F : (float) meet.y,
                    meet == null ? 0.0F : (float) meet.z,
                    (float) cast.masks[slot]);
            float targetW = end == null ? 0.0F : (1.0F + Math.max(0.0F, cast.overshoots[slot]));
            shader.safeGetUniform("Target" + slot).set(
                    end == null ? 0.0F : (float) end.x,
                    end == null ? 0.0F : (float) end.y,
                    end == null ? 0.0F : (float) end.z,
                    targetW);
        }
    }

    private static void uploadFlareUniforms(ShaderInstance shader, Cast cast) {
        shader.safeGetUniform("Time").set(cast.timeSec);
        shader.safeGetUniform("BeamIgnite").set(cast.beamIgnite);
        shader.safeGetUniform("ShutterClose").set(cast.shutterClose);
        shader.safeGetUniform("FlareBoost").set(cast.flareBoost);
        shader.safeGetUniform("Focus").set(cast.focus);
        shader.safeGetUniform("Seed").set(cast.seed);
        shader.safeGetUniform("OrbitCenter").set((float) cast.orbitCenter.x, (float) cast.orbitCenter.y, (float) cast.orbitCenter.z);
        RainbowState rb = cast.rainbow;
        shader.safeGetUniform("RainbowActive").set(rb == null ? 0.0F : rb.activeGain);
        Vec3 rbSrc = rb == null ? Vec3.ZERO : rb.source;
        Vec3 rbTgt = rb == null ? Vec3.ZERO : rb.target;
        shader.safeGetUniform("RainbowSource").set((float) rbSrc.x, (float) rbSrc.y, (float) rbSrc.z);
        shader.safeGetUniform("RainbowTarget").set((float) rbTgt.x, (float) rbTgt.y, (float) rbTgt.z);

        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            Vec3 src = cast.sources[slot];
            Vec3 meet = cast.meetings[slot];
            Vec3 end = cast.endpoints[slot];
            shader.safeGetUniform("Source" + slot).set((float) src.x, (float) src.y, (float) src.z);
            shader.safeGetUniform("Meeting" + slot).set(
                    meet == null ? 0.0F : (float) meet.x,
                    meet == null ? 0.0F : (float) meet.y,
                    meet == null ? 0.0F : (float) meet.z,
                    (float) cast.masks[slot]);
            float targetW = end == null ? 0.0F : (1.0F + Math.max(0.0F, cast.overshoots[slot]));
            shader.safeGetUniform("Target" + slot).set(
                    end == null ? 0.0F : (float) end.x,
                    end == null ? 0.0F : (float) end.y,
                    end == null ? 0.0F : (float) end.z,
                    targetW);
        }
    }

    private static Vec3 clip(Vec3 start, Vec3 target) {
        if (!currentLevel.hasChunksAt(BlockPos.containing(start), BlockPos.containing(target))) return start;
        var hit = currentLevel.clip(new ClipContext(start, target, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, Minecraft.getInstance().player));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : target;
    }

    private static float smooth01(float x) {
        float t = Mth.clamp(x, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static void drawBuffer(VertexBuffer geometry, ShaderInstance shader) {
        geometry.bind();
        BlendModeAccessor.fantasydesire$setLastApplied(null);
        shader.apply();
        try {
            geometry.draw();
        } finally {
            shader.clear();
        }
    }

    private static void ensureCompositeTarget(RenderTarget main) {
        boolean stencilChanged = compositeTarget != null && compositeTarget.isStencilEnabled() != main.isStencilEnabled();
        if (compositeTarget == null || stencilChanged) {
            if (compositeTarget != null) compositeTarget.destroyBuffers();
            compositeTarget = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled()) compositeTarget.enableStencil();
        } else if (compositeTarget.width != main.width || compositeTarget.height != main.height) {
            compositeTarget.resize(main.width, main.height, Minecraft.ON_OSX);
        }
    }

    private static void blitColor(RenderTarget src, RenderTarget dst) {
        int readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, src.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, dst.frameBufferId);
            GL30.glBlitFramebuffer(0, 0, src.width, src.height, 0, 0, dst.width, dst.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
        }
    }

    private static void ensureTextures(Minecraft mc) {
        if (texturesPrepared) return;
        mc.getTextureManager().bindForSetup(BEAM_TEX);
        mc.getTextureManager().bindForSetup(FLARE_TEX);
        mc.getTextureManager().bindForSetup(SKY_TEX);
        texturesPrepared = true;
    }

    private static void ensureGeometry(ResourceManager resources) {
        if (skyGeometry == null) skyGeometry = createUvBatchQuads(SKY_CUBE_FACES);
        if (beamGeometry == null) beamGeometry = createColorBatchQuads(BEAM_BATCH_COPIES);
        if (flareGeometry == null) flareGeometry = createUvBatchQuads(FLARE_BATCH_COPIES);
        if (!meshLoadFailed && crystalGeometry == null) {
            try {
                LoadedObj loaded = loadPrismObj(resources, PRISM_OBJ, PRISM_COUNT);
                crystalGeometry = loaded.vbo();
                prismVertsPerCopy = loaded.vertsPerCopy();
            } catch (IOException | RuntimeException error) {
                meshLoadFailed = true;
                System.err.println("[FantasyDesire] 七曜棱镜 3D 模型加载失败: " + error.getMessage());
            }
        }
    }

    private static VertexBuffer createColorBatchQuads(int copies) {
        VertexBuffer geometry = new VertexBuffer(VertexBuffer.Usage.STATIC);
        BufferBuilder builder = new BufferBuilder(copies * 6 * 24);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR_TEX);
        float[][] corners = {{-1, -1, 0, 0}, {1, -1, 1, 0}, {1, 1, 1, 1}, {1, 1, 1, 1}, {-1, 1, 0, 1}, {-1, -1, 0, 0}};
        for (int copy = 0; copy < copies; copy++) {
            for (float[] c : corners) {
                builder.vertex(c[0], c[1], 0.0).color(255, 255, 255, 255).uv(c[2], c[3]).endVertex();
            }
        }
        geometry.bind();
        geometry.upload(builder.end());
        VertexBuffer.unbind();
        return geometry;
    }

    private static VertexBuffer createUvBatchQuads(int copies) {
        VertexBuffer geometry = new VertexBuffer(VertexBuffer.Usage.STATIC);
        BufferBuilder builder = new BufferBuilder(copies * 6 * 20);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        float[][] corners = {{-0.5F, -0.5F, 0.0F, 1.0F}, {0.5F, -0.5F, 1.0F, 1.0F}, {0.5F, 0.5F, 1.0F, 0.0F},
                {0.5F, 0.5F, 1.0F, 0.0F}, {-0.5F, 0.5F, 0.0F, 0.0F}, {-0.5F, -0.5F, 0.0F, 1.0F}};
        for (int copy = 0; copy < copies; copy++) {
            for (float[] c : corners) {
                builder.vertex(c[0], c[1], 0.0).uv(c[2], c[3]).endVertex();
            }
        }
        geometry.bind();
        geometry.upload(builder.end());
        VertexBuffer.unbind();
        return geometry;
    }

    private static LoadedObj loadPrismObj(ResourceManager resources, ResourceLocation location, int copies) throws IOException {
        List<float[]> positions = new ArrayList<>();
        List<int[]> colors = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        List<ObjVert> prismVerts = new ArrayList<>();
        String group = "";

        try (BufferedReader reader = resources.openAsReader(location)) {
            for (String raw; (raw = reader.readLine()) != null;) {
                String line = raw.split("#", 2)[0].trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+");
                switch (parts[0]) {
                    case "v" -> {
                        positions.add(new float[]{Float.parseFloat(parts[1]), Float.parseFloat(parts[2]), Float.parseFloat(parts[3])});
                        if (parts.length >= 7) {
                            int r = Math.round(Mth.clamp(Float.parseFloat(parts[4]), 0.0F, 1.0F) * 255.0F);
                            int g = Math.round(Mth.clamp(Float.parseFloat(parts[5]), 0.0F, 1.0F) * 255.0F);
                            int b = Math.round(Mth.clamp(Float.parseFloat(parts[6]), 0.0F, 1.0F) * 255.0F);
                            int a = parts.length >= 8
                                    ? Math.round(Mth.clamp(Float.parseFloat(parts[7]), 0.0F, 1.0F) * 255.0F)
                                    : 255;
                            colors.add(new int[]{r, g, b, a});
                        } else {
                            colors.add(new int[]{255, 255, 255, 255});
                        }
                    }
                    case "vt" -> uvs.add(new float[]{Float.parseFloat(parts[1]), 1.0F - Float.parseFloat(parts[2])});
                    case "vn" -> normals.add(new float[]{Float.parseFloat(parts[1]), Float.parseFloat(parts[2]), Float.parseFloat(parts[3])});
                    case "g", "o" -> group = parts.length > 1 ? parts[1] : "";
                    case "f" -> {
                        if (!"prism".equals(group)) continue;
                        if (parts.length != 4) throw new IOException("棱镜 OBJ 面片必须为三角形");
                        for (int k = 1; k <= 3; k++) {
                            String[] idx = parts[k].split("/");
                            int vi = Integer.parseInt(idx[0]) - 1;
                            int ti = Integer.parseInt(idx[1]) - 1;
                            float[] nrm = idx.length > 2 && !idx[2].isEmpty()
                                    ? normals.get(Integer.parseInt(idx[2]) - 1)
                                    : new float[]{0.0F, 1.0F, 0.0F};
                            prismVerts.add(new ObjVert(positions.get(vi), colors.get(vi), uvs.get(ti), nrm));
                        }
                    }
                    default -> { }
                }
            }
        }
        if (prismVerts.isEmpty()) {
            throw new IOException("prism_optics.obj 缺少 prism 分组");
        }

        int singleCount = prismVerts.size();
        BufferBuilder builder = new BufferBuilder(singleCount * copies * 28);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        for (int c = 0; c < copies; c++) {
            for (ObjVert v : prismVerts) {
                builder.vertex(v.pos[0], v.pos[1], v.pos[2])
                        .uv(v.uv[0], v.uv[1])
                        .color(v.col[0], v.col[1], v.col[2], v.col[3])
                        .normal(v.normal[0], v.normal[1], v.normal[2])
                        .endVertex();
            }
        }
        VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            vbo.bind();
            vbo.upload(builder.end());
        } catch (RuntimeException error) {
            vbo.close();
            throw error;
        } finally {
            VertexBuffer.unbind();
        }
        return new LoadedObj(vbo, singleCount);
    }

    private record ObjVert(float[] pos, int[] col, float[] uv, float[] normal) { }
    private record LoadedObj(VertexBuffer vbo, int vertsPerCopy) { }
}
