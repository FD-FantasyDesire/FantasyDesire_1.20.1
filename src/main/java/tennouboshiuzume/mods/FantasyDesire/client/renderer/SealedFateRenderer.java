package tennouboshiuzume.mods.FantasyDesire.client.renderer;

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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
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
import tennouboshiuzume.mods.FantasyDesire.network.SealedFateMessages.Snapshot;
import tennouboshiuzume.mods.FantasyDesire.network.SealedFateMessages.TargetEntry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 尘封天命 · 保存神域客户端世界渲染器（POST_WORLD）：
 * <ul>
 *   <li>{@code AFTER_PARTICLES}（无光影）提前保留场景深度，兼顾 Fabulous 透明合成；开启光影则在 {@code AFTER_LEVEL} 读取主深度；</li>
 *   <li>在独立离屏目标上依次合成 {@code fd_sealed_fate_sanctum}（45°斜升90°折转神域幕墙与基环）、
 *       {@code fd_sealed_fate_stars}（地表90°垂升拖尾寒星与终幕方块微尘）及 {@code fd_sealed_fate_judgment}
 *       （九钉锁印、高空天门与零延迟苍穹裁决主枪柱），最后仅将颜色回写主目标。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class SealedFateRenderer {
    public static final int FINALE_DURATION_TICKS = 40;
    private static final int CANCEL_FADE_TICKS = 12;
    private static final int STAR_COPIES = 160;
    private static final int CLIMB_LINE_COPIES = 160;
    private static final int DUST_COPIES = 112;
    private static final int JUDGMENT_COPIES = 24;
    private static final double MAX_RENDER_DIST_SQR = 144.0D * 144.0D;

    private static final Map<UUID, Snapshot> SESSIONS = new HashMap<>();
    private static ClientLevel currentLevel;
    private static RenderTarget depthSnapshot;
    private static RenderTarget compositeTarget;
    private static VertexBuffer screenQuad;
    private static VertexBuffer starsQuadBatch;
    private static VertexBuffer climbLinesQuadBatch;
    private static VertexBuffer dustQuadBatch;
    private static VertexBuffer judgmentQuadBatch;

    private record PendingFrame(
            ClientLevel level,
            int width,
            int height,
            Vec3 camera,
            Matrix4f view,
            Matrix4f projection,
            Matrix4f invViewProj,
            float partialTick,
            List<Snapshot> visible) {
    }

    private static PendingFrame pendingFrame;

    private SealedFateRenderer() {
    }

    public static void accept(Snapshot msg) {
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (currentLevel == null || !msg.dimension().equals(currentLevel.dimension().location())) {
            return;
        }
        long now = currentLevel.getGameTime();
        if (msg.startTick() > now + 40 || now >= msg.hardEndTick() + 80) {
            return;
        }
        Snapshot prev = SESSIONS.get(msg.owner());
        if (prev != null && !msg.newerThan(prev)) {
            return;
        }
        if (SESSIONS.size() >= 64 && !SESSIONS.containsKey(msg.owner())) {
            return;
        }
        SESSIONS.put(msg.owner(), msg);
    }

    public static void onShaderReload() {
        pendingFrame = null;
        releaseRenderTargets();
        releaseGeometries();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        changeLevel(null);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        changeLevel(Minecraft.getInstance().level);
        if (currentLevel == null) {
            return;
        }
        long now = currentLevel.getGameTime();
        SESSIONS.values().removeIf(s -> now >= s.hardEndTick() + 80 || now >= effectiveEndTick(s));
    }

    private static long effectiveEndTick(Snapshot s) {
        return switch (s.phase()) {
            case Snapshot.ACTIVE -> s.endTick() + FINALE_DURATION_TICKS;
            case Snapshot.FINALE -> s.stopTick() + FINALE_DURATION_TICKS + 4;
            default -> s.stopTick() + CANCEL_FADE_TICKS + 4;
        };
    }

    private static List<Snapshot> collectVisible(double now, Vec3 camera) {
        return SESSIONS.values().stream()
                .filter(s -> {
                    if (camera.distanceToSqr(s.center()) > MAX_RENDER_DIST_SQR) {
                        return false;
                    }
                    if (s.phase() == Snapshot.ACTIVE) {
                        return now < s.endTick() + 2.0D;
                    } else if (s.phase() == Snapshot.FINALE) {
                        double fAge = now - s.stopTick();
                        return fAge >= -1.0D && fAge < FINALE_DURATION_TICKS;
                    } else {
                        double cAge = now - s.stopTick();
                        return cAge >= -1.0D && cAge < CANCEL_FADE_TICKS;
                    }
                })
                .sorted(Comparator.comparingDouble((Snapshot s) -> s.center().distanceToSqr(camera)).reversed())
                .limit(4)
                .toList();
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (ShaderPackCompat.isRenderingShadowPass()) {
            return;
        }
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_PARTICLES && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (currentLevel == null
                || !FDShaderHandler.isSealedFateSanctumShaderLoaded()
                || !FDShaderHandler.isSealedFateStarsShaderLoaded()
                || !FDShaderHandler.isSealedFateJudgmentShaderLoaded()) {
            pendingFrame = null;
            return;
        }

        if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            pendingFrame = null;
            double now = currentLevel.getGameTime() + event.getPartialTick();
            Vec3 camera = event.getCamera().getPosition();
            List<Snapshot> visible = collectVisible(now, camera);
            if (visible.isEmpty()) {
                return;
            }
            RenderTarget main = mc.getMainRenderTarget();
            Matrix4f view = new Matrix4f(event.getPoseStack().last().pose());
            Matrix4f proj = new Matrix4f(event.getProjectionMatrix());
            Matrix4f invViewProj = new Matrix4f(proj).mul(view).invert();
            if (!invViewProj.isFinite()) {
                return;
            }

            if (!ShaderPackCompat.isShaderPackInUse()) {
                try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                    RenderSystem.disableScissor();
                    ensureTargets(main);
                    depthSnapshot.copyDepthFrom(main);
                    compositeTarget.copyDepthFrom(main);
                }
            }
            pendingFrame = new PendingFrame(
                    currentLevel, main.width, main.height, camera, view, proj, invViewProj,
                    event.getPartialTick(), visible);
            return;
        }

        PendingFrame frame = pendingFrame;
        pendingFrame = null;
        RenderTarget main = mc.getMainRenderTarget();
        if (frame == null || frame.level != currentLevel || frame.width != main.width || frame.height != main.height) {
            return;
        }

        double now = currentLevel.getGameTime() + frame.partialTick;
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            ensureTargets(main);
            if (ShaderPackCompat.isShaderPackInUse()) {
                depthSnapshot.copyDepthFrom(main);
                compositeTarget.copyDepthFrom(main);
            }
            blitColor(main, compositeTarget);
            compositeTarget.bindWrite(true);
            RenderSystem.disableScissor();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            ensureGeometries();

            try {
                for (Snapshot s : frame.visible) {
                    renderSession(s, frame, main, now);
                }
            } finally {
                VertexBuffer.unbind();
            }

            blitColor(compositeTarget, main);
        } catch (RuntimeException error) {
            System.err.println("[FantasyDesire] 尘封天命渲染异常: " + error);
        }
    }

    private static void renderSession(Snapshot s, PendingFrame frame, RenderTarget main, double now) {
        double activeAgeTicks = Math.max(0.0D, now - s.startTick());
        float reveal = Mth.clamp((float) (activeAgeTicks / 12.0D), 0.01F, 1.0F);
        float domainTimeSec;
        float stillness = 0.0F;
        float finaleFlash = 0.0F;
        float hammerFlash = 0.0F;
        float pillarIntensity = 0.0F;
        float shockExpand = 0.0F;
        float dissolve = 0.0F;
        float opacity = 1.0F;
        float starsGain = 1.15F * Mth.clamp((float) (activeAgeTicks / 10.0D), 0.0F, 1.0F);
        double finaleAge = -1.0D;

        if (s.phase() == Snapshot.ACTIVE) {
            domainTimeSec = (float) (activeAgeTicks / 20.0D);
        } else if (s.phase() == Snapshot.FINALE) {
            finaleAge = Math.max(0.0D, now - s.stopTick());
            float frozenSec = (float) Math.max(0.0D, (s.stopTick() - s.startTick()) / 20.0D);
            // 0–20 tick 保持 Stillness 完全冻结，20 tick 第三拍贯爆后重新加速冲天崩解
            domainTimeSec = finaleAge <= 20.0D
                    ? frozenSec
                    : frozenSec + (float) ((finaleAge - 20.0D) / 20.0D) * 1.6F;

            stillness = finaleAge <= 20.0D
                    ? Mth.clamp((float) (finaleAge / 6.0D), 0.0F, 1.0F)
                    : 1.0F - Mth.clamp((float) ((finaleAge - 20.0D) / 10.0D), 0.0F, 1.0F);

            double b1 = Math.exp(-Math.abs(finaleAge - 13.0D) * 0.85D);
            double b2 = Math.exp(-Math.abs(finaleAge - 17.0D) * 0.85D);
            double b3 = finaleAge >= 20.0D ? Math.exp(-(finaleAge - 20.0D) * 0.22D) : 0.0D;
            double b3Sharp = finaleAge >= 20.0D ? Math.exp(-(finaleAge - 20.0D) * 0.55D) : 0.0D;

            finaleFlash = (float) (0.55D * b1 + 0.80D * b2 + 1.65D * b3);
            hammerFlash = (float) (1.35D * b1 + 1.65D * b2 + 2.15D * b3Sharp);

            if (finaleAge >= 19.6D) {
                float rise = Mth.clamp((float) ((finaleAge - 19.6D) / 0.8D), 0.0F, 1.0F);
                float tail = 1.0F - Mth.clamp((float) ((finaleAge - 24.0D) / 15.0D), 0.0F, 1.0F);
                pillarIntensity = 1.45F * rise * tail;
                shockExpand = Mth.clamp((float) ((finaleAge - 20.0D) / 16.0D), 0.0F, 1.0F);
            }
            if (finaleAge > 23.0D) {
                dissolve = Mth.clamp((float) ((finaleAge - 23.0D) / 16.5D), 0.0F, 1.02F);
            }
            starsGain = finaleAge <= 20.0D ? 1.25F : 2.0F * (1.0F - Mth.clamp((float) ((finaleAge - 20.0D) / 14.0D), 0.0F, 1.0F));
            opacity = 1.0F - Mth.clamp((float) ((finaleAge - 34.0D) / 6.0D), 0.0F, 1.0F);
        } else {
            double cancelAge = Math.max(0.0D, now - s.stopTick());
            domainTimeSec = (float) Math.max(0.0D, (s.stopTick() - s.startTick()) / 20.0D);
            float t = Mth.clamp((float) (cancelAge / CANCEL_FADE_TICKS), 0.0F, 1.0F);
            dissolve = t;
            opacity = 1.0F - t;
            starsGain *= (1.0F - t);
        }

        Vec3 relCenter = s.center().subtract(frame.camera);
        float seedVal = (float) ((s.seed() & 0xFFFF) * 0.0137D + 11.0D);

        // 1. 绘制世界锚定地面中心放射折转流线网络与边界光环泛光
        ShaderInstance sanctumShader = FDShaderHandler.getSealedFateSanctumShader();
        if (sanctumShader != null && opacity > 0.002F && dissolve < 0.999F) {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);

            sanctumShader.setSampler("DepthSampler", depthSnapshot.getDepthTextureId());
            sanctumShader.safeGetUniform("InvViewProj").set(frame.invViewProj);
            sanctumShader.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
            sanctumShader.safeGetUniform("SanctumCenter").set((float) relCenter.x, (float) relCenter.y, (float) relCenter.z);
            sanctumShader.safeGetUniform("SanctumRadius").set(s.radius());
            sanctumShader.safeGetUniform("DomainTime").set(domainTimeSec);
            sanctumShader.safeGetUniform("Reveal").set(reveal);
            sanctumShader.safeGetUniform("Stillness").set(stillness);
            sanctumShader.safeGetUniform("FinaleFlash").set(finaleFlash);
            sanctumShader.safeGetUniform("Dissolve").set(dissolve);
            sanctumShader.safeGetUniform("Opacity").set(opacity);
            sanctumShader.safeGetUniform("Seed").set(seedVal);

            screenQuad.bind();
            sanctumShader.apply();
            screenQuad.draw();
            sanctumShader.clear();
        }

        // 后续立体几何层启用硬件 LEQUAL 深度测试（与保存的场景深度比较）
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        Matrix4f centerModelView = new Matrix4f(frame.view)
                .translate((float) relCenter.x, (float) relCenter.y, (float) relCenter.z);

        // 2. 绘制神域范围内随机生成的 90° 垂直升星（Mode = 0）与 45° 斜升 90° 弯折空间线条（Mode = 2）
        ShaderInstance starsShader = FDShaderHandler.getSealedFateStarsShader();
        if (starsShader != null && starsGain > 0.004F && dissolve < 0.999F) {
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);

            float expandedRadius = Math.max(0.5F, s.radius() * Mth.clamp(reveal / 0.90F, 0.06F, 1.0F));

            starsShader.safeGetUniform("ModelViewMat").set(centerModelView);
            starsShader.safeGetUniform("ProjMat").set(frame.projection);
            starsShader.safeGetUniform("DomainTime").set(domainTimeSec);
            starsShader.safeGetUniform("SanctumRadius").set(expandedRadius);
            starsShader.safeGetUniform("Gain").set(starsGain * opacity);
            starsShader.safeGetUniform("Mode").set(0);
            starsShader.safeGetUniform("Dissolve").set(dissolve);
            starsShader.safeGetUniform("Seed").set(seedVal);

            starsQuadBatch.bind();
            starsShader.apply();
            starsQuadBatch.draw();
            starsShader.clear();

            float linesGain = (1.10F + finaleFlash * 0.55F + stillness * 0.18F)
                    * Mth.clamp((float) (activeAgeTicks / 8.0D), 0.0F, 1.0F) * opacity;
            if (linesGain > 0.004F) {
                starsShader.safeGetUniform("ModelViewMat").set(centerModelView);
                starsShader.safeGetUniform("ProjMat").set(frame.projection);
                starsShader.safeGetUniform("DomainTime").set(domainTimeSec);
                starsShader.safeGetUniform("SanctumRadius").set(expandedRadius);
                starsShader.safeGetUniform("Gain").set(linesGain);
                starsShader.safeGetUniform("Mode").set(2);
                starsShader.safeGetUniform("Dissolve").set(dissolve);
                starsShader.safeGetUniform("Seed").set(seedVal + 43.0F);

                climbLinesQuadBatch.bind();
                starsShader.apply();
                climbLinesQuadBatch.draw();
                starsShader.clear();
            }
        }

        // 3. 绘制每个受钉目标脚下的九钉保存锁印，并在终幕降下零延迟苍穹裁决主枪柱
        ShaderInstance judgmentShader = FDShaderHandler.getSealedFateJudgmentShader();
        List<Vec3> strikeAnchors = new ArrayList<>();
        if (judgmentShader != null && s.phase() != Snapshot.CANCELLED && dissolve < 0.999F) {
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);

            judgmentQuadBatch.bind();
            float animSec = (float) (activeAgeTicks / 20.0D);

            for (TargetEntry entry : s.targets()) {
                Vec3 worldPos = resolveTargetGroundPos(entry, s.phase() == Snapshot.ACTIVE, frame.partialTick);
                strikeAnchors.add(worldPos);
                Vec3 relTarget = worldPos.subtract(frame.camera);
                float sigilScale = s.phase() == Snapshot.FINALE ? 0.85F : 0.62F;
                Matrix4f targetMV = new Matrix4f(frame.view)
                        .translate((float) relTarget.x, (float) relTarget.y, (float) relTarget.z)
                        .scale(sigilScale, 1.0F, sigilScale);

                float charge = Mth.clamp(entry.nails() / 9.0F + (entry.below90() ? 0.35F : 0.15F), 0.22F, 1.0F) * reveal;
                judgmentShader.safeGetUniform("ModelViewMat").set(targetMV);
                judgmentShader.safeGetUniform("ProjMat").set(frame.projection);
                judgmentShader.safeGetUniform("SigilCharge").set(charge);
                judgmentShader.safeGetUniform("HammerFlash").set(hammerFlash);
                judgmentShader.safeGetUniform("PillarIntensity").set(pillarIntensity);
                judgmentShader.safeGetUniform("ShockExpand").set(shockExpand);
                judgmentShader.safeGetUniform("Dissolve").set(dissolve);
                judgmentShader.safeGetUniform("AnimTime").set(animSec);
                judgmentShader.safeGetUniform("Seed").set(seedVal + (entry.uuid().hashCode() & 0xFF) * 0.17F);

                judgmentShader.apply();
                judgmentQuadBatch.draw();
                judgmentShader.clear();
            }

            // 空场测试或神域中心主圣坛：若场上无受钉目标，终幕在神域中心降下主裁决神枪，保证空场施放演出完整
            if (s.targets().isEmpty()) {
                strikeAnchors.add(s.center());
                float centerCharge = (s.phase() == Snapshot.FINALE ? 1.0F : 0.45F) * reveal;
                judgmentShader.safeGetUniform("ModelViewMat").set(centerModelView);
                judgmentShader.safeGetUniform("ProjMat").set(frame.projection);
                judgmentShader.safeGetUniform("SigilCharge").set(centerCharge);
                judgmentShader.safeGetUniform("HammerFlash").set(hammerFlash);
                judgmentShader.safeGetUniform("PillarIntensity").set(pillarIntensity);
                judgmentShader.safeGetUniform("ShockExpand").set(shockExpand);
                judgmentShader.safeGetUniform("Dissolve").set(dissolve);
                judgmentShader.safeGetUniform("AnimTime").set(animSec);
                judgmentShader.safeGetUniform("Seed").set(seedVal);

                judgmentShader.apply();
                judgmentQuadBatch.draw();
                judgmentShader.clear();
            }
        }

        // 4. 终幕第三拍后（20–40 tick）：在所有贯爆点绘制化尘归封的上浮金青几何方块微尘（Mode = 1）
        if (starsShader != null && s.phase() == Snapshot.FINALE && finaleAge >= 20.0D && finaleAge < FINALE_DURATION_TICKS) {
            float dustSec = (float) ((finaleAge - 20.0D) / 20.0D) * 1.42F;
            float p = Mth.clamp((float) ((finaleAge - 20.0D) / 20.0D), 0.0F, 1.0F);
            float dustGain = 1.65F * Mth.clamp(p / 0.12F, 0.0F, 1.0F) * (1.0F - Mth.clamp((p - 0.55F) / 0.45F, 0.0F, 1.0F));
            if (dustGain > 0.005F) {
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(
                        GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE,
                        GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);

                dustQuadBatch.bind();
                int drawn = 0;
                for (Vec3 anchor : strikeAnchors) {
                    if (drawn++ >= 8) {
                        break;
                    }
                    Vec3 rel = anchor.subtract(frame.camera);
                    Matrix4f dustMV = new Matrix4f(frame.view)
                            .translate((float) rel.x, (float) rel.y, (float) rel.z);
                    starsShader.safeGetUniform("ModelViewMat").set(dustMV);
                    starsShader.safeGetUniform("ProjMat").set(frame.projection);
                    starsShader.safeGetUniform("DomainTime").set(dustSec);
                    starsShader.safeGetUniform("SanctumRadius").set(4.8F);
                    starsShader.safeGetUniform("Gain").set(dustGain);
                    starsShader.safeGetUniform("Mode").set(1);
                    starsShader.safeGetUniform("Dissolve").set(0.0F);
                    starsShader.safeGetUniform("Seed").set(seedVal + drawn * 13.0F);

                    starsShader.apply();
                    dustQuadBatch.draw();
                    starsShader.clear();
                }
            }
        }
    }

    private static Vec3 resolveTargetGroundPos(TargetEntry entry, boolean followLiveEntity, float partialTick) {
        if (followLiveEntity && currentLevel != null && entry.entityId() >= 0) {
            Entity entity = currentLevel.getEntity(entry.entityId());
            if (entity != null && entity.getUUID().equals(entry.uuid()) && entity.isAlive()) {
                return entity.getPosition(partialTick);
            }
        }
        return entry.position();
    }

    private static void changeLevel(ClientLevel next) {
        if (currentLevel != next) {
            SESSIONS.clear();
            pendingFrame = null;
            currentLevel = next;
            releaseRenderTargets();
            releaseGeometries();
        }
    }

    private static void ensureTargets(RenderTarget main) {
        depthSnapshot = ensureTarget(depthSnapshot, main);
        compositeTarget = ensureTarget(compositeTarget, main);
    }

    private static RenderTarget ensureTarget(RenderTarget target, RenderTarget main) {
        boolean stencil = main.isStencilEnabled();
        if (target != null && target.width == main.width && target.height == main.height
                && target.isStencilEnabled() == stencil) {
            return target;
        }
        if (target != null) {
            target.destroyBuffers();
        }
        TextureTarget created = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
        if (stencil) {
            created.enableStencil();
        }
        return created;
    }

    private static void blitColor(RenderTarget from, RenderTarget to) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, to.frameBufferId);
        GL30.glBlitFramebuffer(0, 0, from.width, from.height, 0, 0, to.width, to.height,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
    }

    private static void ensureGeometries() {
        if (screenQuad == null) {
            BufferBuilder b = new BufferBuilder(128);
            b.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
            b.vertex(-1.0D, -1.0D, 0.0D).endVertex();
            b.vertex(1.0D, -1.0D, 0.0D).endVertex();
            b.vertex(1.0D, 1.0D, 0.0D).endVertex();
            b.vertex(1.0D, 1.0D, 0.0D).endVertex();
            b.vertex(-1.0D, 1.0D, 0.0D).endVertex();
            b.vertex(-1.0D, -1.0D, 0.0D).endVertex();
            screenQuad = new VertexBuffer(VertexBuffer.Usage.STATIC);
            screenQuad.bind();
            screenQuad.upload(b.end());
            VertexBuffer.unbind();
        }
        if (starsQuadBatch == null) {
            starsQuadBatch = buildPosTexBatch(STAR_COPIES);
        }
        if (climbLinesQuadBatch == null) {
            climbLinesQuadBatch = buildPosTexBatch(CLIMB_LINE_COPIES);
        }
        if (dustQuadBatch == null) {
            dustQuadBatch = buildPosTexBatch(DUST_COPIES);
        }
        if (judgmentQuadBatch == null) {
            judgmentQuadBatch = buildPosTexBatch(JUDGMENT_COPIES);
        }
    }

    private static VertexBuffer buildPosTexBatch(int copies) {
        BufferBuilder b = new BufferBuilder(copies * 6 * 24);
        b.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        float[][] verts = {
                {-0.5F, -0.5F, 0.0F, 0.0F},
                {0.5F, -0.5F, 1.0F, 0.0F},
                {0.5F, 0.5F, 1.0F, 1.0F},
                {0.5F, 0.5F, 1.0F, 1.0F},
                {-0.5F, 0.5F, 0.0F, 1.0F},
                {-0.5F, -0.5F, 0.0F, 0.0F}
        };
        for (int i = 0; i < copies; i++) {
            for (float[] v : verts) {
                b.vertex(v[0], v[1], 0.0D).uv(v[2], v[3]).endVertex();
            }
        }
        VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
        vb.bind();
        vb.upload(b.end());
        VertexBuffer.unbind();
        return vb;
    }

    private static void releaseRenderTargets() {
        RenderTarget a = depthSnapshot;
        RenderTarget b = compositeTarget;
        depthSnapshot = null;
        compositeTarget = null;
        Runnable task = () -> {
            if (a != null) a.destroyBuffers();
            if (b != null) b.destroyBuffers();
        };
        if (RenderSystem.isOnRenderThread()) task.run();
        else RenderSystem.recordRenderCall(task::run);
    }

    private static void releaseGeometries() {
        VertexBuffer q0 = screenQuad;
        VertexBuffer q1 = starsQuadBatch;
        VertexBuffer q1b = climbLinesQuadBatch;
        VertexBuffer q2 = dustQuadBatch;
        VertexBuffer q3 = judgmentQuadBatch;
        screenQuad = null;
        starsQuadBatch = null;
        climbLinesQuadBatch = null;
        dustQuadBatch = null;
        judgmentQuadBatch = null;
        Runnable task = () -> {
            if (q0 != null) q0.close();
            if (q1 != null) q1.close();
            if (q1b != null) q1b.close();
            if (q2 != null) q2.close();
            if (q3 != null) q3.close();
        };
        if (RenderSystem.isOnRenderThread()) task.run();
        else RenderSystem.recordRenderCall(task::run);
    }
}
