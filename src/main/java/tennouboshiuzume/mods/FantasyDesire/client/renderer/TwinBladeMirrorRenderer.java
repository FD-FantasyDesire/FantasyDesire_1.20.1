package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import mods.flammpfeil.slashblade.client.renderer.layers.LayerMainBlade;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.client.renderer.util.BladeRenderState;
import mods.flammpfeil.slashblade.init.DefaultResources;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.network.TwinBladeMessages;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade.TwinBladeMirror;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 双子镜像超 SA 客户端渲染协调器：
 * <ul>
 *   <li>{@code AFTER_ENTITIES}：绘制纯视觉玩家半透明皮肤虚影，采集 32 格内苍穹双星决斗天空盒与世界新月剑气/星爆数据，并在无光影时原地零拷贝绘制；</li>
 *   <li>{@code AFTER_LEVEL}：仅在开启光影包时重放已暂存的 VBO，全程零离屏缓冲分配。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class TwinBladeMirrorRenderer {
    private static final long SESSION_RETENTION_TICKS = 40L;
    /** 苍穹双星碰撞演出的客户端内置冷却（80 tick = 4.0 秒），避免高频连斩引爆时双星频繁抽动。 */
    private static final double SKY_COLLISION_COOLDOWN_TICKS = 80.0D;
    private static final double SKY_VISIBILITY_RANGE = 32.0D;
    /** 苍穹冲突双星固定在世界天球恒定方位（仰角约 36°），不随玩家视角、走位或决斗连线方向移动。 */
    private static final Vec3 FIXED_SKY_ARENA_DIR = new Vec3(-0.46D, 0.58D, -0.67D);
    private static final Map<UUID, TwinBladeMessages.Snapshot> SESSIONS = new HashMap<>();
    private static final List<TwinBladeMessages.Pulse> PULSES = new ArrayList<>();
    private static final Map<UUID, Double> SKY_COLLISION_START_TICKS = new HashMap<>();
    private static final MultiBufferSource.BufferSource BUFFERS =
            MultiBufferSource.immediate(new BufferBuilder(262144));
    private static ClientLevel currentLevel;
    private static GhostRenderer normal, slim;
    private static float activeSkyStrength;
    private static boolean skyDrawnThisFrame;

    private TwinBladeMirrorRenderer() { }

    /** 供云层 Mixin 查询当前帧双子核心 32 格天体冲突领域天穹强度，平滑淡出并隐藏原版方块白云。 */
    public static float currentSkyStrength() {
        return activeSkyStrength;
    }

    /** AddLayers 在资源重载后重新提供模型与材质上下文；不缓存旧玩家模型。 */
    public static void reloadRenderers(EntityRendererProvider.Context context) {
        normal = new GhostRenderer(context, false);
        slim = new GhostRenderer(context, true);
    }

    public static void accept(TwinBladeMessages.Snapshot message) {
        ClientLevel level = Minecraft.getInstance().level;
        changeLevel(level);
        if (level == null || !level.dimension().location().equals(message.dimension())
                || level.getGameTime() >= message.expireTick() + SESSION_RETENTION_TICKS) return;
        TwinBladeMessages.Snapshot previous = SESSIONS.get(message.owner());
        if (previous != null && !message.newerThan(previous)) return;
        SESSIONS.put(message.owner(), message);
    }

    public static void accept(TwinBladeMessages.Pulse message) {
        ClientLevel level = Minecraft.getInstance().level;
        changeLevel(level);
        if (level == null || !level.dimension().location().equals(message.dimension())
                || level.getGameTime() >= message.tick() + pulseLifetime(message)
                || message.tick() > level.getGameTime() + 40) return;
        TwinBladeMessages.Snapshot session = SESSIONS.get(message.owner());
        if (session != null && (message.tick() < session.startTick()
                || !session.castId().equals(message.castId()) && message.tick() <= session.startTick()
                || !session.active() && message.mode() == TwinBladeMessages.Pulse.CLASH)) return;
        if (PULSES.stream().anyMatch(pulse -> pulse.castId().equals(message.castId())
                && pulse.revision() == message.revision())) return;
        if (PULSES.size() >= 128) PULSES.remove(0);
        PULSES.add(message);

        // 仅在叠满众星爆炸（BURST / FINALE）且内置冷却就绪时，从当前精确帧时刻启动平滑苍穹双星碰撞演出
        if (message.mode() != TwinBladeMessages.Pulse.CLASH) {
            double nowExact = level.getGameTime() + Minecraft.getInstance().getFrameTime();
            Double prevStart = SKY_COLLISION_START_TICKS.get(message.castId());
            if (prevStart == null || nowExact - prevStart >= SKY_COLLISION_COOLDOWN_TICKS) {
                if (SKY_COLLISION_START_TICKS.size() >= 64) {
                    SKY_COLLISION_START_TICKS.clear();
                }
                SKY_COLLISION_START_TICKS.put(message.castId(), nowExact);
            }
        }
    }

    private static int pulseLifetime(TwinBladeMessages.Pulse pulse) {
        return switch (pulse.mode()) {
            case TwinBladeMessages.Pulse.CLASH -> 9;
            case TwinBladeMessages.Pulse.FINALE -> 36;
            default -> 26;
        };
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ClientLevel level = Minecraft.getInstance().level;
        changeLevel(level);
        if (level != null) {
            SESSIONS.values().removeIf(session -> level.getGameTime() >= session.expireTick() + SESSION_RETENTION_TICKS);
            PULSES.removeIf(pulse -> level.getGameTime() >= pulse.tick() + pulseLifetime(pulse));
            SKY_COLLISION_START_TICKS.entrySet().removeIf(e -> level.getGameTime() - e.getValue() > 200.0D);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        changeLevel(null);
    }

    private static void changeLevel(ClientLevel level) {
        if (currentLevel != level) {
            SESSIONS.clear();
            PULSES.clear();
            SKY_COLLISION_START_TICKS.clear();
            activeSkyStrength = 0.0F;
            skyDrawnThisFrame = false;
            currentLevel = level;
            TwinBladeDuelVisuals.onShaderReload();
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (ShaderPackCompat.isRenderingShadowPass()) return;
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_SKY
                && stage != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;

        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null) {
            activeSkyStrength = 0.0F;
            skyDrawnThisFrame = false;
            TwinBladeDuelVisuals.clearPending();
            return;
        }

        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            renderAfterSkyStage(event, mc);
            return;
        }
        if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            TwinBladeDuelVisuals.renderDeferredForShaderPack(mc.level);
            return;
        }
        renderWorldStage(event, mc);
    }

    /**
     * 每帧起手于 {@code AFTER_SKY} 评估 32 格苍穹双星天空盒强度：
     * <ul>
     *   <li>即时更新 {@link #activeSkyStrength}，使 {@code LevelRendererCloudsMixin} 在 {@code renderClouds} 阶段平滑隐藏原版方块白云；</li>
     *   <li>无光影模式下紧随原版天空后直接绘制 {@code fd_twin_sky}，保证地形、实体、水体、玻璃与粒子全部正确遮挡在其前方（兼容 Fast / Fancy / Fabulous）。</li>
     * </ul>
     */
    private static void renderAfterSkyStage(RenderLevelStageEvent event, Minecraft mc) {
        activeSkyStrength = 0.0F;
        skyDrawnThisFrame = false;
        if (SESSIONS.isEmpty()) return;

        float partial = event.getPartialTick();
        double tick = mc.level.getGameTime() + partial;
        float timeSeconds = (float) ((tick % 24000.0D) / 20.0D);
        Vec3 camera = event.getCamera().getPosition();
        Vec3 viewerPos = mc.player != null ? mc.player.getPosition(partial) : camera;

        TwinBladeDuelVisuals.SkyDraw bestSky = null;
        for (TwinBladeMessages.Snapshot session : SESSIONS.values()) {
            AbstractClientPlayer owner = mc.level.getPlayerByUUID(session.owner()) instanceof AbstractClientPlayer p
                    ? p : null;
            boolean activeSession = session.active() && tick < session.expireTick()
                    && owner != null && owner.isAlive() && !owner.isSpectator();
            Vec3 ownerPos = owner != null ? owner.getPosition(partial) : session.center();
            Vec3 center = owner != null
                    ? resolveSessionCenter(mc.level, session, owner, ownerPos, partial)
                    : session.center();

            TwinBladeDuelVisuals.SkyDraw candidateSky = evaluateSkyForSession(
                    session, owner, ownerPos, center, viewerPos, tick, timeSeconds, activeSession);
            if (candidateSky != null && (bestSky == null || candidateSky.skyStrength() > bestSky.skyStrength())) {
                bestSky = candidateSky;
            }
        }
        if (bestSky == null || bestSky.skyStrength() <= 0.002F) return;

        activeSkyStrength = bestSky.skyStrength();
        if (!ShaderPackCompat.isShaderPackInUse()) {
            Matrix4f view = new Matrix4f(event.getPoseStack().last().pose());
            Matrix4f projection = new Matrix4f(event.getProjectionMatrix());
            TwinBladeDuelVisuals.drawSkyAfterVanillaSky(view, projection, bestSky);
            skyDrawnThisFrame = true;
        }
    }

    private static void renderWorldStage(RenderLevelStageEvent event, Minecraft mc) {
        if (SESSIONS.isEmpty() && PULSES.isEmpty()) {
            TwinBladeDuelVisuals.clearPending();
            return;
        }
        float partial = event.getPartialTick();
        double tick = mc.level.getGameTime() + partial;
        float timeSeconds = (float) ((tick % 24000.0D) / 20.0D);
        Vec3 camera = event.getCamera().getPosition();
        Vec3 viewerPos = mc.player != null ? mc.player.getPosition(partial) : camera;
        PoseStack pose = event.getPoseStack();

        TwinBladeDuelVisuals.SkyDraw bestSky = null;
        List<TwinBladeDuelVisuals.SessionDraw> sessionDraws = new ArrayList<>();

        if (!SESSIONS.isEmpty()) {
            try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                try {
                    int rendered = 0;
                    for (TwinBladeMessages.Snapshot session : SESSIONS.values()) {
                        AbstractClientPlayer owner = mc.level.getPlayerByUUID(session.owner()) instanceof AbstractClientPlayer p
                                ? p : null;
                        boolean activeSession = session.active() && tick < session.expireTick()
                                && owner != null && owner.isAlive() && !owner.isSpectator();

                        Vec3 ownerPos = owner != null ? owner.getPosition(partial) : session.center();
                        Vec3 center = owner != null
                                ? resolveSessionCenter(mc.level, session, owner, ownerPos, partial)
                                : session.center();

                        // 评估周围 32 格内观察玩家的天空盒环境效果（含自然终幕余韵平滑淡出）
                        TwinBladeDuelVisuals.SkyDraw candidateSky = evaluateSkyForSession(
                                session, owner, ownerPos, center, viewerPos, tick, timeSeconds, activeSession);
                        if (candidateSky != null && (bestSky == null || candidateSky.skyStrength() > bestSky.skyStrength())) {
                            bestSky = candidateSky;
                        }

                        if (!activeSession || normal == null || slim == null) continue;
                        Vec3 feet = TwinBladeMirror.feet(owner, ownerPos, center);
                        if (!TwinBladeMirror.valid(feet) || camera.distanceToSqr(feet) > 192.0D * 192.0D) continue;
                        if (++rendered > 16) break;

                        float flash = clashFlash(session.castId(), tick);
                        float envelope = Mth.clamp((float) ((tick - session.startTick()) / 3.0D), 0.0F, 1.0F)
                                * Mth.clamp((float) ((session.expireTick() - tick) / 10.0D), 0.0F, 1.0F);
                        float opacity = (0.55F + 0.2F * flash) * envelope;
                        GhostRenderer renderer = "slim".equals(owner.getModelName()) ? slim : normal;
                        MultiBufferSource ghost = type -> new GhostVertex(BUFFERS.getBuffer(type), opacity);
                        pose.pushPose();
                        try {
                            pose.translate(feet.x - camera.x, feet.y - camera.y, feet.z - camera.z);
                            pose.mulPose(Axis.YP.rotationDegrees(180.0F));
                            renderer.render(owner, Mth.rotLerp(partial, owner.yRotO, owner.getYRot()), partial, pose,
                                    ghost, 0xF000F0);
                        } finally {
                            pose.popPose();
                        }

                        Vec3 ownerCenter = ownerPos.add(owner.getBoundingBox().getCenter().subtract(owner.position()));
                        Vec3 centerRel = center.subtract(camera);
                        Vec3 ownerRel = ownerCenter.subtract(camera);
                        Vec3 duelAxis = TwinBladeDuelVisuals.computeDuelAxis(centerRel, ownerRel);
                        float seed = TwinBladeDuelVisuals.computeSeed(session.castId().getLeastSignificantBits(), 0);
                        sessionDraws.add(new TwinBladeDuelVisuals.SessionDraw(
                                centerRel, ownerRel, duelAxis, timeSeconds, session.charge(),
                                envelope * (1.0F + 0.28F * flash), seed));
                    }
                } finally {
                    BUFFERS.endBatch();
                }
            }
        }

        List<TwinBladeDuelVisuals.PulseDraw> pulseDraws = new ArrayList<>();
        int visiblePulses = 0, visibleBursts = 0;
        for (int i = PULSES.size() - 1; i >= 0 && visiblePulses < 48; i--) {
            TwinBladeMessages.Pulse pulse = PULSES.get(i);
            double age = tick - pulse.tick();
            if (age < 0.0D || age >= pulseLifetime(pulse)
                    || pulse.center().distanceToSqr(camera) > 192.0D * 192.0D) continue;
            TwinBladeMessages.Snapshot session = SESSIONS.get(pulse.owner());
            if (session != null && !session.castId().equals(pulse.castId())) continue;
            if (pulse.mode() != TwinBladeMessages.Pulse.CLASH && ++visibleBursts > 8) continue;

            Vec3 centerRel = pulse.center().subtract(camera);
            Vec3 originRel = pulse.origin().subtract(camera);
            Vec3 duelAxis = TwinBladeDuelVisuals.computeDuelAxis(centerRel, originRel);
            float pulseTimeSec = (float) (((pulse.tick() + age) % 24000.0D) / 20.0D);
            float rollRadians = (float) Math.toRadians(pulse.roll());
            float seed = TwinBladeDuelVisuals.computeSeed(pulse.castId().getLeastSignificantBits(), pulse.revision());
            pulseDraws.add(new TwinBladeDuelVisuals.PulseDraw(
                    pulse.mode(), centerRel, originRel, duelAxis,
                    pulseTimeSec, (float) age, rollRadians, pulse.strength(), pulse.radius(), seed));
            visiblePulses++;
        }

        TwinBladeDuelVisuals.SkyDraw submitSky = skyDrawnThisFrame ? null : bestSky;
        if (bestSky != null) {
            activeSkyStrength = bestSky.skyStrength();
        }
        if (submitSky == null && sessionDraws.isEmpty() && pulseDraws.isEmpty()) {
            TwinBladeDuelVisuals.clearPending();
            return;
        }
        Matrix4f view = new Matrix4f(pose.last().pose());
        Matrix4f projection = new Matrix4f(event.getProjectionMatrix());
        TwinBladeDuelVisuals.submitOrDefer(mc.level, view, projection, submitSky, sessionDraws, pulseDraws);
    }

    /** 计算周围 32 格内玩家可见的苍穹双星决斗参数，并与该会话最新交锋和星爆实时联动。 */
    private static TwinBladeDuelVisuals.SkyDraw evaluateSkyForSession(
            TwinBladeMessages.Snapshot session,
            AbstractClientPlayer owner,
            Vec3 ownerPos,
            Vec3 center,
            Vec3 viewerPos,
            double tick,
            float timeSeconds,
            boolean activeSession) {
        if (!TwinBladeMirror.valid(center) || !TwinBladeMirror.valid(viewerPos)) return null;
        double dist = Math.min(viewerPos.distanceTo(center),
                TwinBladeMirror.valid(ownerPos) ? viewerPos.distanceTo(ownerPos) : Double.MAX_VALUE);
        if (dist > SKY_VISIBILITY_RANGE) return null;

        float finaleSkyHold = 0.0F;
        for (int i = PULSES.size() - 1; i >= 0; i--) {
            TwinBladeMessages.Pulse p = PULSES.get(i);
            if (!p.castId().equals(session.castId())) continue;
            float age = (float) (tick - p.tick());
            if (age >= 0.0F && p.mode() == TwinBladeMessages.Pulse.FINALE && age < 32.0F) {
                finaleSkyHold = Math.max(finaleSkyHold, 1.0F - smooth01((age - 18.0F) / 14.0F));
            }
        }

        float timeEnvelope;
        if (activeSession) {
            float fadeIn = smooth01((float) ((tick - session.startTick()) / 9.0D));
            float fadeOut = smooth01((float) ((session.expireTick() - tick) / 12.0D));
            timeEnvelope = Math.max(fadeIn * fadeOut, finaleSkyHold);
        } else {
            // 非活动快照仅在触发自然终幕爆发后保持短暂余韵淡出；死亡/重施放取消则立即退出。
            timeEnvelope = finaleSkyHold;
        }
        if (timeEnvelope <= 0.002F) return null;

        float rangeFade = 1.0F - smooth01((float) ((dist - (SKY_VISIBILITY_RANGE - 6.0D)) / 6.0D));
        float skyStrength = rangeFade * timeEnvelope;
        if (skyStrength <= 0.002F) return null;

        Double collideStart = SKY_COLLISION_START_TICKS.get(session.castId());
        float collideElapsedSec = -1.0F;
        if (collideStart != null && tick >= collideStart) {
            float elapsed = (float) ((tick - collideStart) / 20.0D);
            if (elapsed < 1.95F) {
                collideElapsedSec = elapsed;
            }
        }

        float seed = TwinBladeDuelVisuals.computeSeed(session.castId().getLeastSignificantBits(), 3);
        float monotonicSec = (float) (Math.max(0.0D, tick - session.startTick()) / 20.0D);

        return new TwinBladeDuelVisuals.SkyDraw(
                FIXED_SKY_ARENA_DIR, monotonicSec + (timeSeconds * 0.0F), skyStrength,
                session.charge(), collideElapsedSec, seed);
    }

    private static float smooth01(float x) {
        float t = Mth.clamp(x, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static Vec3 resolveSessionCenter(ClientLevel level, TwinBladeMessages.Snapshot session,
            AbstractClientPlayer owner, Vec3 ownerPosition, float partial) {
        Vec3 center = session.targetId() < 0
                ? TwinBladeMirror.idleCenter(owner, ownerPosition, partial)
                : session.center();
        Entity target = level.getEntity(session.targetId());
        if (target instanceof LivingEntity && target.isAlive() && target.getUUID().equals(session.target())) {
            center = target.getBoundingBox().getCenter()
                    .add(target.getPosition(partial).subtract(target.position()));
        }
        return center;
    }

    private static float clashFlash(UUID castId, double tick) {
        float flash = 0.0F;
        for (TwinBladeMessages.Pulse pulse : PULSES) {
            if (pulse.castId().equals(castId) && pulse.mode() == TwinBladeMessages.Pulse.CLASH) {
                flash = Math.max(flash, Mth.clamp((float) (1.0D - (tick - pulse.tick()) / 6.0D), 0.0F, 1.0F));
            }
        }
        return flash;
    }

    /** 专用玩家渲染器保留皮肤和拔刀动作，不附加真实玩家的姓名、装备或领域渲染层。 */
    private static final class GhostRenderer extends PlayerRenderer {
        GhostRenderer(EntityRendererProvider.Context context, boolean slim) {
            super(context, slim);
            layers.clear();
            addLayer(new GhostBladeLayer(this));
        }

        @Override
        protected RenderType getRenderType(AbstractClientPlayer player, boolean visible, boolean translucent,
                boolean glowing) {
            return RenderType.entityTranslucent(player.getSkinTextureLocation());
        }

        @Override
        protected boolean shouldShowName(AbstractClientPlayer player) { return false; }

        @Override
        public Vec3 getRenderOffset(AbstractClientPlayer player, float partialTick) { return Vec3.ZERO; }
    }

    /** 副手佩刀始终按第三人称绘制，不沿用本体对本地玩家第一人称佩刀的隐藏条件。 */
    private static final class GhostBladeLayer
            extends LayerMainBlade<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        GhostBladeLayer(GhostRenderer renderer) { super(renderer); }

        @Override
        public void renderOffhandItem(PoseStack pose, MultiBufferSource buffer, int light, AbstractClientPlayer owner) {
            ItemStack blade = owner.getOffhandItem();
            blade.getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
                pose.pushPose();
                try {
                    pose.translate(0, 1.5F, 0);
                    switch (state.getCarryType()) {
                        case PSO2 -> {
                            pose.translate(1, -1.125F, 0.2F);
                            pose.mulPose(new Quaternionf().rotateZYX(-0.122173F, 0, 0));
                        }
                        case KATANA -> {
                            pose.translate(0.25F, -0.875F, -0.55F);
                            pose.mulPose(new Quaternionf().rotateZYX((float) Math.PI, (float) Math.PI / 2, 0.261799F));
                        }
                        case DEFAULT -> {
                            pose.translate(0.25F, -0.875F, -0.55F);
                            pose.mulPose(new Quaternionf().rotateZYX(0, (float) Math.PI / 2, 0.261799F));
                        }
                        case NINJA -> {
                            pose.translate(-0.5F, -2, 0.2F);
                            pose.mulPose(new Quaternionf().rotateZYX(-2.094395F, 0, (float) Math.PI));
                        }
                        case RNINJA -> {
                            pose.translate(0.5F, -2, 0.2F);
                            pose.mulPose(new Quaternionf().rotateZYX(-1.047198F, 0, 0));
                        }
                        default -> { return; }
                    }
                    pose.scale(0.0078125F, 0.0078125F, 0.0078125F);
                    var model = BladeModelManager.getInstance().getModel(state.getModel()
                            .orElse(DefaultResources.resourceDefaultModel));
                    var texture = state.getTexture().orElse(DefaultResources.resourceDefaultTexture);
                    String part = state.isBroken() ? "blade_damaged" : "blade";
                    for (String name : new String[] { part, "sheath" }) {
                        BladeRenderState.renderOverrided(blade, model, name, texture, pose, buffer, light);
                        BladeRenderState.renderOverridedLuminous(blade, model, name + "_luminous", texture, pose,
                                buffer, light);
                    }
                } finally {
                    pose.popPose();
                }
            });
        }
    }

    /** 直接调制顶点透明度，避免 RenderSystem 全局颜色影响其他玩家、刀具与后续手部。 */
    private record GhostVertex(VertexConsumer delegate, float opacity) implements VertexConsumer {
        @Override public VertexConsumer vertex(double x, double y, double z) {
            delegate.vertex(x, y, z); return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) {
            delegate.color((int) (r * 0.72F), (int) (g * 0.86F), b, (int) (a * opacity)); return this;
        }
        @Override public VertexConsumer uv(float u, float v) { delegate.uv(u, v); return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { delegate.overlayCoords(u, v); return this; }
        @Override public VertexConsumer uv2(int u, int v) { delegate.uv2(u, v); return this; }
        @Override public VertexConsumer normal(float x, float y, float z) {
            delegate.normal(x, y, z); return this;
        }
        @Override public void endVertex() { delegate.endVertex(); }
        @Override public void defaultColor(int r, int g, int b, int a) {
            delegate.defaultColor((int) (r * 0.72F), (int) (g * 0.86F), b, (int) (a * opacity));
        }
        @Override public void unsetDefaultColor() { delegate.unsetDefaultColor(); }
    }
}
