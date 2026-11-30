package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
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
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;
import tennouboshiuzume.mods.FantasyDesire.network.SmartPistolMessages;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.gunblade.SmartPistolRigMath;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * SmartPistol 超 SA「终焉裁决协议（Final Judgment Protocol）」双桶零拷贝外骨骼渲染器：
 * <ul>
 *   <li>桶 A（{@code fd_smartpistol_chassis}，写深度实心）：绘制背部动力脊柱、双协同机械臂、
 *       头顶双哨兵高置炮架、4 条可吸附附近墙面/地面的多关节动力节肢（GPU 解析 2-Bone IK + 滞回跨步步态），
 *       以及 4 把高精度实感 SmartPistol（暗炭枪铁 + 像素级导光槽）；</li>
 *   <li>桶 B（{@code fd_smartpistol_fx}，预乘半透明 + 纯加色）：绘制暗炭护目镜底 45° 切角战术 HUD、
 *       12 段弹药弧、贴臂供能总线、紧贴吸附平面的八角电磁接触环、三维制退器枪口焰及协议八角冲击波；
 *       不绘制冗余弹道激光（弹道交由真实射弹实体表现）；</li>
 *   <li>第一人称完整保留四枪机械支架、四枪本体与动力节肢可见性；</li>
 *   <li>无光影在 {@code AFTER_ENTITIES} 直接零拷贝绘制，开启光影包延后至 {@code AFTER_LEVEL} 重放。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class SmartPistolExoRenderer {
    private static final double MAX_RENDER_DIST_SQR = 96.0D * 96.0D;
    private static final int MAX_CONCURRENT_RIGS = 16;
    private static final float DEPLOY_DURATION_SEC = 0.62F;
    private static final float DEPLOY_SURGE_SEC = 0.48F;
    private static final float OVERCLOCK_SURGE_SEC = 0.52F;
    private static final float MORPH_DURATION_SEC = 0.44F;
    private static final float RETRACT_DURATION_SEC = 0.46F;
    private static final double MIN_STEP_TICKS = 1.30D;
    private static final double MAX_STEP_TICKS = 3.80D;
    private static final int LIMB_COUNT = 6;
    private static final double[] LIMB_MAX_REACHES = {2.17D, 2.17D, 2.51D, 2.51D, 2.61D, 2.61D};
    private static final double LIMB_SNAP_RESET_FACTOR = 1.45D;
    // 六足全后置经典三脚架步态邻居表（0/1=左右外低, 2/3=左右中侧, 4/5=左右后尾）：
    // 三角组 A = {0, 3, 4} 与 三角组 B = {1, 2, 5} 天然交替步进，任意时刻至少 3 足稳固支撑！
    private static final int[][] LIMB_NEIGHBORS = {
            {1, 2},       // 0 左外低
            {0, 3},       // 1 右外低
            {0, 3, 4},    // 2 左中侧
            {1, 2, 5},    // 3 右中侧
            {2, 5},       // 4 左后尾
            {3, 4}        // 5 右后尾
    };

    private static final ResourceLocation EXO_RIG_OBJ =
            FantasyDesire.prefix("models/vfx/smartpistol/exo_rig.obj");
    private static final ResourceLocation CHASSIS_TEX =
            FantasyDesire.prefix("textures/vfx/smartpistol/exo_chassis_atlas.png");
    private static final ResourceLocation GUN_ALBEDO_TEX =
            FantasyDesire.prefix("models/smartpistol_phantom.png");
    private static final ResourceLocation GUN_MASK_TEX =
            FantasyDesire.prefix("textures/vfx/smartpistol/gun_emissive_mask.png");
    private static final ResourceLocation HUD_TEX =
            FantasyDesire.prefix("textures/vfx/smartpistol/tactical_hud_atlas.png");
    private static final ResourceLocation MUZZLE_TEX =
            FantasyDesire.prefix("textures/vfx/smartpistol/muzzle_ballistic_atlas.png");

    private static final double COMPANION_MAX_CONVERGE_RAD = Math.toRadians(28.0D);
    private static final long SESSION_STALE_TIMEOUT_TICKS = 120L;

    private static final Map<UUID, ClientRigSession> SESSIONS = new HashMap<>();
    private static final Map<UUID, OwnerPulseState> PULSES = new HashMap<>();
    private static final Map<UUID, RetractSnapshot> RETRACTING = new HashMap<>();

    private record ClientRigSession(SmartPistolMessages.Snapshot snapshot, long lastReceiveTick) {
    }

    private static ClientLevel currentLevel;
    private static ExoMeshes exoMeshes;
    private static boolean meshLoadFailed;
    private static boolean texturesPrepared;
    private static DeferredFrame pendingShaderPackFrame;

    private SmartPistolExoRenderer() {
    }

    /** 供 PhantomGunRenderer 查询：仅当着色器与网格就绪时接管四枪渲染，否则安全回退旧版。 */
    public static boolean isTakingOver() {
        return FDShaderHandler.isSmartPistolExoLoaded() && !meshLoadFailed;
    }

    /** 单条动力节肢的客户端程序化蜘蛛步态与表面吸附状态（纯表现，不参与服务端物理）。 */
    private static final class LimbGaitState {
        boolean initialized;
        boolean anchored;
        Vec3 anchorPos = Vec3.ZERO;
        Vec3 anchorNormal = new Vec3(0.0D, 1.0D, 0.0D);

        boolean stepping;
        double stepStartTick;
        double stepDurationTicks = MAX_STEP_TICKS;
        Vec3 stepFrom = Vec3.ZERO;
        Vec3 stepTo = Vec3.ZERO;
        Vec3 stepNormal = new Vec3(0.0D, 1.0D, 0.0D);
        boolean stepToAnchored;

        long lastVerifyTick = -100L;
    }

    private static final class OwnerPulseState {
        long deployTick = -1000L;
        long morphTick = -1000L;
        long overclockSurgeTick = -1000L;
        long disengageTick = -1000L;
        final long[] fireTick = {-1000L, -1000L, -1000L, -1000L};
        final boolean[] fireIsSa = new boolean[4];
        final Vec3[] fireTarget = {Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO};
        final LimbGaitState[] limbs = {
                new LimbGaitState(), new LimbGaitState(), new LimbGaitState(),
                new LimbGaitState(), new LimbGaitState(), new LimbGaitState()
        };
        long lastSeenTick = -1000L;

        // 帧率无关 60~240 FPS 丝滑旋转平滑状态（彻底消灭 8-bit 实体转角阶梯抖动与空场反指后背！）
        long lastRenderNanos;
        boolean gunDirsInitialized;
        final Vec3[] smoothedGunDirs = {
                new Vec3(0, 0, 1), new Vec3(0, 0, 1),
                new Vec3(0, 0, 1), new Vec3(0, 0, 1)
        };

        // 实时低通滤波玩家移动速度估算（驱动速度超前预判落点与动态步频）
        boolean hasVelSample;
        double lastVelSampleTick;
        Vec3 lastVelSamplePos = Vec3.ZERO;
        Vec3 smoothedVelPerSec = Vec3.ZERO;

        // 最后一帧活跃快照，用于服务端结束时无缝衔接 0.46s 折叠解构退场尾声
        Vec3 lastOwnerPos = Vec3.ZERO;
        float lastBodyYawRad;
        float lastHeightScale = 1.0F;
        final float[] lastSlotModes = {0.0F, 1.0F, 0.0F, 0.0F};
        final float[] lastSlotAmmo = {1.0F, 1.0F, 1.0F, 1.0F};
        final Vec3[] lastGunDirs = {
                new Vec3(0, 0, 1), new Vec3(0, 0, 1),
                new Vec3(0.2, 0, 0.98), new Vec3(-0.2, 0, 0.98)
        };
        final Vec3[] lastLimbFootWorld = {
                Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO
        };
        final float[] lastLimbAnchor = new float[LIMB_COUNT];
        final Vec3[] lastLimbNorm = {
                new Vec3(0, 1, 0), new Vec3(0, 1, 0), new Vec3(0, 1, 0),
                new Vec3(0, 1, 0), new Vec3(0, 1, 0), new Vec3(0, 1, 0)
        };
    }

    private static final class RetractSnapshot {
        final UUID owner;
        final double startTick;
        final Vec3 fallbackPos;
        final float fallbackBodyYawRad;
        final float heightScale;
        final float[] slotModes;
        final float[] slotAmmo;
        final Vec3[] gunDirs;
        final Vec3[] limbFootWorld;
        final Vec3[] limbNorm;

        RetractSnapshot(UUID owner, double startTick, OwnerPulseState state) {
            this.owner = owner;
            this.startTick = startTick;
            this.fallbackPos = state.lastOwnerPos;
            this.fallbackBodyYawRad = state.lastBodyYawRad;
            this.heightScale = state.lastHeightScale;
            this.slotModes = state.lastSlotModes.clone();
            this.slotAmmo = state.lastSlotAmmo.clone();
            this.gunDirs = state.lastGunDirs.clone();
            this.limbFootWorld = state.lastLimbFootWorld.clone();
            this.limbNorm = state.lastLimbNorm.clone();
        }
    }

    private record SurfaceHit(Vec3 pos, Vec3 normal) {
    }

    private record RigDraw(
            Vec3 originRel,
            float bodyYawRad,
            float heightScale,
            float timeSeconds,
            float deployProgress,
            float dissolveProgress,
            float overclockHeat,
            float surgeProgress,
            int surgeMode,
            float firstPersonMask,
            float[] slotModes,
            float[] slotAmmo,
            float[] slotRecoil,
            float[] slotMuzzle,
            float[] slotMorph,
            Vec3[] gunDirs,
            Vec3[] limbFootRel,
            float[] limbAnchor,
            Vec3[] limbNorm) {
    }

    private record DeferredFrame(
            ClientLevel level,
            Matrix4f view,
            Matrix4f projection,
            List<RigDraw> rigs) {
    }

    private record ObjVert(float[] pos, int[] col, float[] uv, float[] normal) {
    }

    private record ExoMeshes(
            VertexBuffer chassis,
            VertexBuffer limbsBatch,
            int vertsPerLimb,
            VertexBuffer gunsBatch,
            int vertsPerGun,
            VertexBuffer holoHud,
            VertexBuffer anchorPadBatch,
            int vertsPerAnchorPad,
            VertexBuffer muzzleBatch,
            int vertsPerMuzzle,
            VertexBuffer beamBatch,
            int vertsPerBeam,
            VertexBuffer surgeRing,
            int vertsPerSurgeRing) {
        void closeAll() {
            chassis.close();
            limbsBatch.close();
            gunsBatch.close();
            holoHud.close();
            anchorPadBatch.close();
            muzzleBatch.close();
            beamBatch.close();
            surgeRing.close();
        }
    }

    public static void acceptSnapshot(SmartPistolMessages.Snapshot msg) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        changeLevel(level);
        if (level == null || !msg.dimension().equals(level.dimension().location())) return;

        long now = level.getGameTime();
        ClientRigSession existing = SESSIONS.get(msg.owner());
        if (existing != null && !msg.newerThan(existing.snapshot)) {
            return;
        }

        if (!msg.active()) {
            SESSIONS.remove(msg.owner());
            OwnerPulseState st = PULSES.get(msg.owner());
            if (st != null) {
                st.disengageTick = now;
                st.lastSeenTick = now;
                if (st.lastOwnerPos.lengthSqr() > 1e-6D && !RETRACTING.containsKey(msg.owner())) {
                    RETRACTING.put(msg.owner(), new RetractSnapshot(msg.owner(), now, st));
                }
            }
            return;
        }

        boolean isNewCast = existing == null || !existing.snapshot.castId().equals(msg.castId());
        SESSIONS.put(msg.owner(), new ClientRigSession(msg, now));

        OwnerPulseState st = PULSES.computeIfAbsent(msg.owner(), k -> new OwnerPulseState());
        st.lastSeenTick = now;
        if (isNewCast) {
            RETRACTING.remove(msg.owner());
            st.deployTick = msg.spawnTick();
            st.disengageTick = -1000L;
            st.morphTick = -1000L;
            st.overclockSurgeTick = -1000L;
            st.hasVelSample = false;
            st.smoothedVelPerSec = Vec3.ZERO;
            st.gunDirsInitialized = false;
            st.lastRenderNanos = 0L;
            for (int i = 0; i < 4; i++) {
                st.fireTick[i] = -1000L;
            }
            for (int i = 0; i < LIMB_COUNT; i++) {
                st.limbs[i].initialized = false;
            }
        }
    }

    public static void acceptEvent(SmartPistolMessages.VisualEvent msg) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        changeLevel(level);
        if (level == null || !msg.dimension().equals(level.dimension().location())) return;

        OwnerPulseState st = PULSES.computeIfAbsent(msg.owner(), k -> new OwnerPulseState());
        long now = level.getGameTime();
        long eventTick = Math.abs(now - msg.serverTick()) <= 20L ? msg.serverTick() : now;
        st.lastSeenTick = now;

        switch (msg.type()) {
            case SmartPistolMessages.VisualEvent.DEPLOY -> {
                RETRACTING.remove(msg.owner());
                st.deployTick = eventTick;
                st.disengageTick = -1000L;
                st.morphTick = -1000L;
                st.overclockSurgeTick = -1000L;
                st.hasVelSample = false;
                st.smoothedVelPerSec = Vec3.ZERO;
                st.gunDirsInitialized = false;
                st.lastRenderNanos = 0L;
                for (int i = 0; i < 4; i++) {
                    st.fireTick[i] = -1000L;
                }
                for (int i = 0; i < LIMB_COUNT; i++) {
                    st.limbs[i].initialized = false;
                }
            }
            case SmartPistolMessages.VisualEvent.FIRE -> {
                int s = msg.slot();
                if (s >= 0 && s < 4) {
                    st.fireTick[s] = eventTick;
                    st.fireIsSa[s] = msg.isSaShot();
                    st.fireTarget[s] = msg.targetPos();
                }
            }
            case SmartPistolMessages.VisualEvent.MORPH -> st.morphTick = eventTick;
            case SmartPistolMessages.VisualEvent.OVERCLOCK -> st.overclockSurgeTick = eventTick;
            case SmartPistolMessages.VisualEvent.DISENGAGE -> {
                SESSIONS.remove(msg.owner());
                st.disengageTick = eventTick;
                if (st.lastOwnerPos.lengthSqr() > 1e-6D && !RETRACTING.containsKey(msg.owner())) {
                    RETRACTING.put(msg.owner(), new RetractSnapshot(msg.owner(), eventTick, st));
                }
            }
            default -> { }
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ClientLevel level = Minecraft.getInstance().level;
        changeLevel(level);
        if (level == null) return;
        long now = level.getGameTime();
        SESSIONS.values().removeIf(s -> now - s.lastReceiveTick > SESSION_STALE_TIMEOUT_TICKS);
        PULSES.values().removeIf(st -> now - st.lastSeenTick > 1400L);
        RETRACTING.values().removeIf(r -> (now - r.startTick) / 20.0D > RETRACT_DURATION_SEC + 0.15D);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        changeLevel(null);
    }

    private static void changeLevel(ClientLevel level) {
        if (currentLevel != level) {
            currentLevel = level;
            pendingShaderPackFrame = null;
            SESSIONS.clear();
            PULSES.clear();
            RETRACTING.clear();
            if (level == null) {
                releaseGpuResources();
            }
        }
    }

    public static void onShaderReload() {
        pendingShaderPackFrame = null;
        texturesPrepared = false;
        meshLoadFailed = false;
        releaseGpuResources();
    }

    private static void releaseGpuResources() {
        ExoMeshes old = exoMeshes;
        exoMeshes = null;
        if (old == null) return;
        Runnable cleanup = old::closeAll;
        if (RenderSystem.isOnRenderThread()) {
            cleanup.run();
        } else {
            RenderSystem.recordRenderCall(cleanup::run);
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (ShaderPackCompat.isRenderingShadowPass()) return;
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        changeLevel(level);
        if (level == null || !FDShaderHandler.isSmartPistolExoLoaded()) {
            pendingShaderPackFrame = null;
            return;
        }

        if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            DeferredFrame frame = pendingShaderPackFrame;
            pendingShaderPackFrame = null;
            if (frame != null && frame.level == level) {
                drawFrame(frame, true);
            }
            return;
        }

        pendingShaderPackFrame = null;
        List<RigDraw> rigs = collectRigs(mc, level, event.getCamera().getPosition(), event.getPartialTick());
        if (rigs.isEmpty()) return;

        Matrix4f view = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f projection = new Matrix4f(event.getProjectionMatrix());
        if (!view.isFinite() || !projection.isFinite()) return;

        DeferredFrame frame = new DeferredFrame(level, view, projection, rigs);
        if (ShaderPackCompat.isShaderPackInUse()) {
            pendingShaderPackFrame = frame;
        } else {
            drawFrame(frame, false);
        }
    }

    private static List<RigDraw> collectRigs(Minecraft mc, ClientLevel level, Vec3 camera, float partial) {
        double nowTick = level.getGameTime() + partial;
        long gameTick = level.getGameTime();
        float timeSeconds = (float) ((nowTick % 24000.0D) / 20.0D);
        boolean localFirstPerson = mc.options.getCameraType().isFirstPerson();
        long reloadDuration = Math.max(1L, FDConfig.TRIPLE_BULLET.reloadCooldown());
        long nowNanos = System.nanoTime();
        List<RigDraw> result = new ArrayList<>();

        for (Map.Entry<UUID, ClientRigSession> entry : SESSIONS.entrySet()) {
            if (result.size() >= MAX_CONCURRENT_RIGS) break;
            UUID ownerId = entry.getKey();
            SmartPistolMessages.Snapshot snap = entry.getValue().snapshot;
            if (!snap.active() || !snap.dimension().equals(level.dimension().location())) continue;

            Player owner = level.getPlayerByUUID(ownerId);
            if (owner == null || !owner.isAlive() || owner.isSpectator() || owner.isRemoved()) continue;

            Vec3 ownerPos = owner.getPosition(partial);
            if (ownerPos.distanceToSqr(camera) > MAX_RENDER_DIST_SQR) continue;

            OwnerPulseState st = PULSES.computeIfAbsent(ownerId, k -> new OwnerPulseState());
            st.lastSeenTick = gameTick;

            // 帧率无关高精度渲染时间步（保证 60~240 FPS 旋转平滑响应一致！）
            double dtSec = st.lastRenderNanos > 0L
                    ? Mth.clamp((nowNanos - st.lastRenderNanos) / 1_000_000_000.0D, 0.0005D, 0.08D)
                    : 0.016D;
            st.lastRenderNanos = nowNanos;

            // 双端同源外骨骼基座偏航角与身高缩放（零 yBodyRot 死区滞后、与服务端出膛点 100% 对齐！）
            float rigYawRad = SmartPistolRigMath.rigYawRad(owner, partial);
            float heightScale = SmartPistolRigMath.heightScale(owner);

            long syncedSpawn = snap.spawnTick() > 0L ? snap.spawnTick()
                    : (st.deployTick > 0L ? st.deployTick : gameTick - 40L);
            long maxOverclockUntil = snap.overclockUntil();

            double deployAgeSec = Math.max(0.0D, (nowTick - syncedSpawn) / 20.0D);
            float deployProgress = computeDeployCurve((float) (deployAgeSec / DEPLOY_DURATION_SEC));
            float dissolveProgress = Mth.clamp((float) (deployAgeSec / DEPLOY_DURATION_SEC), 0.0F, 1.0F);

            float overclockHeat = 0.0F;
            if (maxOverclockUntil > 0L && nowTick < maxOverclockUntil + 5.0D) {
                double ocRemSec = (maxOverclockUntil - nowTick) / 20.0D;
                double ocStartAgeSec = st.overclockSurgeTick > 0L
                        ? Math.max(0.0D, (nowTick - st.overclockSurgeTick) / 20.0D) : 1.0D;
                float rampIn = Mth.clamp((float) (ocStartAgeSec / 0.14D), 0.0F, 1.0F);
                float rampOut = Mth.clamp((float) ((ocRemSec + 0.10D) / 0.30D), 0.0F, 1.0F);
                overclockHeat = smoothstep(0.0F, 1.0F, Math.min(rampIn, rampOut));
            }

            float surgeProgress = 0.0F;
            int surgeMode = 0;
            double ocSurgeSec = (nowTick - st.overclockSurgeTick) / 20.0D;
            if (st.overclockSurgeTick > 0L && ocSurgeSec >= 0.0D && ocSurgeSec < OVERCLOCK_SURGE_SEC) {
                surgeProgress = Mth.clamp((float) (ocSurgeSec / OVERCLOCK_SURGE_SEC), 0.01F, 0.99F);
                surgeMode = 1;
            } else if (deployAgeSec >= 0.0D && deployAgeSec < DEPLOY_SURGE_SEC) {
                surgeProgress = Mth.clamp((float) (deployAgeSec / DEPLOY_SURGE_SEC), 0.01F, 0.99F);
                surgeMode = 0;
            }

            float[] slotModes = {snap.modeB0() ? 1.0F : 0.0F, snap.modeB1() ? 1.0F : 0.0F, 0.0F, 0.0F};
            float[] slotAmmo = {1.0F, 1.0F, 1.0F, 1.0F};
            float[] slotRecoil = {0.0F, 0.0F, 0.0F, 0.0F};
            float[] slotMuzzle = {0.0F, 0.0F, 0.0F, 0.0F};
            float[] slotMorph = {0.0F, 0.0F, 0.0F, 0.0F};
            Vec3[] gunDirs = new Vec3[4];

            double morphAgeSec = (nowTick - st.morphTick) / 20.0D;
            if (st.morphTick > 0L && morphAgeSec >= 0.0D && morphAgeSec < MORPH_DURATION_SEC) {
                float mp = Mth.clamp((float) (morphAgeSec / MORPH_DURATION_SEC), 0.005F, 0.995F);
                slotMorph[0] = mp;
                slotMorph[1] = mp;
            }

            // 同源 35 格共同视线落点射线（驱动左右合击枪每渲染帧精确内八字汇聚瞄准！）
            Vec3 ownerEye = owner.getEyePosition(partial);
            Vec3 ownerView = SmartPistolRigMath.safeNormalize(owner.getViewVector(partial), new Vec3(0.0D, 0.0D, 1.0D));
            SmartPistolRigMath.AimPoint aim = SmartPistolRigMath.raycastAim(
                    level,
                    owner,
                    ownerEye,
                    ownerView,
                    living -> living.isAlive() && !living.isSpectator()
                            && living != owner && FDTargetSelector.canAttackEnemy(owner, living));

            for (int i = 0; i < 4; i++) {
                if (i < 2) {
                    long reloadUntil = snap.reloadUntilAt(i);
                    if (reloadUntil > 0L && nowTick < reloadUntil) {
                        float rem = (float) ((reloadUntil - nowTick) / (double) reloadDuration);
                        slotMorph[2 + i] = Mth.clamp(1.0F - rem, 0.02F, 0.99F);
                    }
                }
                slotAmmo[i] = Mth.clamp((float) snap.ammoAt(i) / (float) snap.capacityAt(i), 0.0F, 1.0F);

                // 单枪开火后坐力与星瓣枪口焰脉冲
                double fireAgeSec = (nowTick - st.fireTick[i]) / 20.0D;
                float fireDur = i < 2 ? (st.fireIsSa[i] ? 0.22F : 0.16F) : (st.fireIsSa[i] ? 0.11F : 0.13F);
                if (st.fireTick[i] > 0L && fireAgeSec >= 0.0D && fireAgeSec < fireDur) {
                    float u = (float) (fireAgeSec / fireDur);
                    slotMuzzle[i] = Mth.clamp(u, 0.015F, 0.985F);
                    slotRecoil[i] = u < 0.18F ? (u / 0.18F) : (float) Math.pow(Math.max(0.0F, 1.0F - (u - 0.18F) / 0.82F), 1.65F);
                }

                Vec3 anchorW = SmartPistolRigMath.slotAnchorWorld(ownerPos, rigYawRad, heightScale, i);
                Vec3 desiredDir;
                double smoothRate;

                if (i < 2) {
                    // 合击枪：实时射线交点汇聚 + 防极近贴脸自穿肩夹角限幅
                    if (aim.point() != null) {
                        Vec3 rawDir = aim.directionFrom(anchorW);
                        Vec3 clamped = SmartPistolRigMath.clampAngleToCone(rawDir, ownerView, COMPANION_MAX_CONVERGE_RAD);
                        double hitDist = aim.point().distanceTo(ownerEye);
                        if (hitDist < 1.60D) {
                            float closeBlend = smoothstep(0.65F, 1.60F, (float) hitDist);
                            desiredDir = SmartPistolRigMath.safeNormalize(ownerView.lerp(clamped, closeBlend), ownerView);
                        } else {
                            desiredDir = clamped;
                        }
                    } else {
                        desiredDir = ownerView;
                    }
                    smoothRate = 28.0D;
                } else {
                    // 哨兵枪：基于服务端权威 sentryTargetId 实时插值锁定实体中心；空场丝滑归正回玩家前方视线！
                    int targetId = snap.sentryTargetAt(i);
                    Entity target = targetId >= 0 ? level.getEntity(targetId) : null;
                    boolean hasLiveTarget = target instanceof LivingEntity living
                            && living.isAlive() && !living.isSpectator() && !living.isRemoved();
                    if (hasLiveTarget) {
                        Vec3 targetCenter = target.getPosition(partial).add(0.0D, target.getBbHeight() * 0.5D, 0.0D);
                        desiredDir = SmartPistolRigMath.safeNormalize(targetCenter.subtract(anchorW), ownerView);
                        smoothRate = (st.fireTick[i] > 0L && fireAgeSec >= 0.0D && fireAgeSec < 0.16D) ? 40.0D : 24.0D;
                    } else if (st.fireTick[i] > 0L && fireAgeSec >= 0.0D && fireAgeSec < 0.10D
                            && st.fireTarget[i].lengthSqr() > 1e-6D) {
                        // 最后一击秒杀敌人的 0.10s 极短尾帧维持出膛对齐，随后立即平滑归正！
                        desiredDir = SmartPistolRigMath.safeNormalize(st.fireTarget[i].subtract(anchorW), ownerView);
                        smoothRate = 32.0D;
                    } else {
                        // 空场 / 目标死亡 / 空匣休眠：平滑归正跟随玩家正前方视线（活跃态附带极微弱 ±2.2° 警戒呼吸扫视）
                        if (slotAmmo[i] > 0.001F) {
                            float scanYaw = (float) (Math.sin(timeSeconds * 1.6D + i * 2.1D) * 0.038D);
                            desiredDir = SmartPistolRigMath.safeNormalize(ownerView.yRot(scanYaw), ownerView);
                        } else {
                            desiredDir = ownerView;
                        }
                        smoothRate = 10.5D;
                    }
                }

                if (!st.gunDirsInitialized) {
                    st.smoothedGunDirs[i] = desiredDir;
                } else {
                    double alpha = 1.0D - Math.exp(-dtSec * smoothRate);
                    st.smoothedGunDirs[i] = slerpDirection(st.smoothedGunDirs[i], desiredDir, alpha);
                }
                gunDirs[i] = st.smoothedGunDirs[i];
            }
            st.gunDirsInitialized = true;

            // 更新 6 条全后置压低姿态动力节肢的三脚架步态与实时平面吸附
            Vec3[] limbFootRel = new Vec3[LIMB_COUNT];
            float[] limbAnchor = new float[LIMB_COUNT];
            Vec3[] limbNorm = new Vec3[LIMB_COUNT];
            updateLimbGaits(level, owner, ownerPos, rigYawRad, heightScale, gameTick, nowTick, st,
                    camera, limbFootRel, limbAnchor, limbNorm);

            // 缓存本帧状态用于退场无缝衔接
            st.lastOwnerPos = ownerPos;
            st.lastBodyYawRad = rigYawRad;
            st.lastHeightScale = heightScale;
            System.arraycopy(slotModes, 0, st.lastSlotModes, 0, 4);
            System.arraycopy(slotAmmo, 0, st.lastSlotAmmo, 0, 4);
            System.arraycopy(gunDirs, 0, st.lastGunDirs, 0, 4);

            float fpMask = (localFirstPerson && owner == mc.player) ? 1.0F : 0.0F;
            result.add(new RigDraw(
                    ownerPos.subtract(camera),
                    rigYawRad,
                    heightScale,
                    timeSeconds,
                    deployProgress,
                    dissolveProgress,
                    overclockHeat,
                    surgeProgress,
                    surgeMode,
                    fpMask,
                    slotModes,
                    slotAmmo,
                    slotRecoil,
                    slotMuzzle,
                    slotMorph,
                    gunDirs,
                    limbFootRel,
                    limbAnchor,
                    limbNorm));
        }

        // 绘制已终止但仍在播放 0.46s 折叠电路解构尾声的纯视觉实例
        Iterator<Map.Entry<UUID, RetractSnapshot>> it = RETRACTING.entrySet().iterator();
        while (it.hasNext() && result.size() < MAX_CONCURRENT_RIGS) {
            RetractSnapshot snap = it.next().getValue();
            double ageSec = (nowTick - snap.startTick) / 20.0D;
            if (ageSec < 0.0D || ageSec >= RETRACT_DURATION_SEC) {
                if (ageSec >= RETRACT_DURATION_SEC) it.remove();
                continue;
            }
            float u = Mth.clamp((float) (ageSec / RETRACT_DURATION_SEC), 0.0F, 1.0F);
            Vec3 pos = snap.fallbackPos;
            float yawRad = snap.fallbackBodyYawRad;
            float fpMask = 0.0F;
            var player = level.getPlayerByUUID(snap.owner);
            if (player != null && player.isAlive() && !player.isSpectator()) {
                pos = player.getPosition(partial);
                yawRad = SmartPistolRigMath.rigYawRad(player, partial);
                fpMask = (localFirstPerson && player == mc.player) ? 1.0F : 0.0F;
            }
            if (pos.distanceToSqr(camera) > MAX_RENDER_DIST_SQR) continue;

            float deployRem = 1.0F - smoothstep(0.0F, 0.92F, u);
            float dissolveRem = 1.0F - smoothstep(0.06F, 0.96F, u);
            Vec3[] limbRel = new Vec3[LIMB_COUNT];
            for (int i = 0; i < LIMB_COUNT; i++) {
                Vec3 hipW = limbHipWorld(pos, yawRad, snap.heightScale, i);
                Vec3 footW = snap.limbFootWorld[i];
                if (footW.distanceTo(hipW) > LIMB_MAX_REACHES[i] * LIMB_SNAP_RESET_FACTOR) {
                    footW = airborneIdleFootWorld(pos, yawRad, snap.heightScale, i);
                }
                limbRel[i] = footW.subtract(camera);
            }
            result.add(new RigDraw(
                    pos.subtract(camera),
                    yawRad,
                    snap.heightScale,
                    timeSeconds,
                    deployRem,
                    dissolveRem,
                    0.0F,
                    Mth.clamp(u, 0.01F, 0.99F),
                    2,
                    fpMask,
                    snap.slotModes,
                    snap.slotAmmo,
                    new float[]{0, 0, 0, 0},
                    new float[]{0, 0, 0, 0},
                    new float[]{0, 0, 0, 0},
                    snap.gunDirs,
                    limbRel,
                    new float[LIMB_COUNT],
                    snap.limbNorm));
        }

        if (result.size() > 1) {
            result.sort(Comparator.comparingDouble((RigDraw r) -> r.originRel.lengthSqr()).reversed());
        }
        return result;
    }

    /**
     * 程序化蜘蛛步态与大范围多向表面包裹吸附引擎（参考 PhilS94 Wall-Walking Spider & 对角交替步态）：
     * <ul>
     *   <li>前后各两组节肢：前组 (0/1) 压低姿态前探（最大伸展 2.85 格），后组 (2/3) 中后支撑（最大伸展 3.00 格）；</li>
     *   <li>实时速度估算 + 速度超前预判落点（Velocity Overshoot）+ 动态速度自适应步频（疾跑自动提频至 0.07–0.11s），
     *       彻底消除疾跑时节肢落后被拖着跑的问题；</li>
     *   <li>4 级多向包裹探测（近墙优先 → 必达地面垂直探测 → 悬崖内收补救 → 斜向兜底），站立不按 Shift 100% 稳吸地面；</li>
     *   <li>对角线交替协调 (0,3) ↔ (1,2) + 紧迫度排序 + 紧急防拉爆直通车 + 二次贝塞尔抬爪弧线。</li>
     * </ul>
     */
    private static void updateLimbGaits(
            ClientLevel level,
            LivingEntity owner,
            Vec3 ownerPos,
            float bodyYawRad,
            float heightScale,
            long gameTick,
            double nowTick,
            OwnerPulseState st,
            Vec3 camera,
            Vec3[] outFootRel,
            float[] outAnchor,
            Vec3[] outNorm) {

        // 1. 实时低通滤波速度估算与瞬移保护
        boolean teleported = false;
        if (!st.hasVelSample) {
            st.hasVelSample = true;
            st.lastVelSampleTick = nowTick;
            st.lastVelSamplePos = ownerPos;
            st.smoothedVelPerSec = Vec3.ZERO;
        } else {
            double dtTicks = nowTick - st.lastVelSampleTick;
            if (dtTicks > 0.02D) {
                Vec3 delta = ownerPos.subtract(st.lastVelSamplePos);
                if (delta.lengthSqr() > 25.0D || dtTicks > 15.0D) {
                    teleported = true;
                    st.smoothedVelPerSec = Vec3.ZERO;
                } else {
                    Vec3 rawVel = delta.scale(20.0D / dtTicks);
                    double rawLen = rawVel.length();
                    if (rawLen > 18.0D) rawVel = rawVel.scale(18.0D / rawLen);
                    double alpha = Mth.clamp(dtTicks * 0.42D, 0.15D, 0.65D);
                    st.smoothedVelPerSec = st.smoothedVelPerSec.lerp(rawVel, alpha);
                }
                st.lastVelSampleTick = nowTick;
                st.lastVelSamplePos = ownerPos;
            }
        }

        Vec3 horizVel = new Vec3(st.smoothedVelPerSec.x, 0.0D, st.smoothedVelPerSec.z);
        double horizSpeed = horizVel.length();
        // PhilS94 动态步频：疾跑/高移速自动加速跨步，慢走保持优雅节奏
        double dynamicStepTicks = Mth.clamp(12.0D / Math.max(horizSpeed, 3.0D), MIN_STEP_TICKS, MAX_STEP_TICKS);
        double dynamicStepSec = dynamicStepTicks / 20.0D;

        // 速度超前预判向量（Velocity Overshoot）：落点主动落在玩家前进方向前方，绝不被拖在身后！
        Vec3 velocityLead = horizSpeed > 0.35D
                ? horizVel.scale(dynamicStepSec * 1.55D + 0.13D)
                : Vec3.ZERO;
        double leadLen = velocityLead.length();
        if (leadLen > 1.35D) {
            velocityLead = velocityLead.scale(1.35D / leadLen);
        }

        // 2. 先结算本帧已完成的跨步，并预计算 6 条全后置压低节肢的理想落足点与步进紧迫度
        Vec3[] hipWorlds = new Vec3[LIMB_COUNT];
        Vec3[] homeWorlds = new Vec3[LIMB_COUNT];
        double[] maxReaches = LIMB_MAX_REACHES;
        double[] urgency = new double[LIMB_COUNT];
        boolean[] wantsStep = new boolean[LIMB_COUNT];
        boolean[] emergencyStep = new boolean[LIMB_COUNT];

        for (int i = 0; i < LIMB_COUNT; i++) {
            LimbGaitState g = st.limbs[i];
            hipWorlds[i] = limbHipWorld(ownerPos, bodyYawRad, heightScale, i);
            homeWorlds[i] = limbHomeWorld(ownerPos, bodyYawRad, i);

            if (teleported) {
                g.initialized = false;
                g.stepping = false;
            }
            if (g.stepping && nowTick - g.stepStartTick >= g.stepDurationTicks) {
                g.stepping = false;
                g.anchorPos = g.stepTo;
                g.anchorNormal = g.stepNormal;
                g.anchored = g.stepToAnchored;
            }

            if (!g.initialized) {
                snapResetLimb(level, owner, ownerPos, bodyYawRad, heightScale, hipWorlds[i], homeWorlds[i], i, maxReaches[i], g);
                continue;
            }

            double snapLimit = maxReaches[i] * LIMB_SNAP_RESET_FACTOR;
            if (g.stepping) {
                Vec3 stepPos = evaluateStepPos(g, ownerPos, bodyYawRad, heightScale, nowTick, i);
                // 瞬移 / 击飞 / 拔刀瞬步脱节硬保护：起点、终点或当前插值点任一越界 > 1.45x 最大伸展，立即本地重置绝不拉百米蜘蛛腿！
                if (g.stepFrom.distanceTo(hipWorlds[i]) > snapLimit
                        || (g.stepToAnchored && g.stepTo.distanceTo(hipWorlds[i]) > snapLimit)
                        || stepPos.distanceTo(hipWorlds[i]) > snapLimit) {
                    snapResetLimb(level, owner, ownerPos, bodyYawRad, heightScale, hipWorlds[i], homeWorlds[i], i, maxReaches[i], g);
                    continue;
                }
                // 空中跨步期间若玩家爆发反向极速冲刺导致目标略越界，提前截断并在下帧立刻重抓
                if (g.stepToAnchored && g.stepTo.distanceTo(hipWorlds[i]) > maxReaches[i] * 1.12D) {
                    g.stepping = false;
                    g.anchorPos = stepPos;
                    g.anchored = false;
                } else {
                    continue;
                }
            }

            // 每帧计算偏离理想落点距离（加入部分速度提前量让疾跑更早抬脚！）
            double hipDist = g.anchorPos.distanceTo(hipWorlds[i]);
            // 超远瞬移 / 击飞脱节保护：旧落点已被甩开 > 1.45x 最大伸展时，严禁从旧点做贝塞尔跨步拉丝，直接本地瞬时重锁！
            if (hipDist > snapLimit) {
                snapResetLimb(level, owner, ownerPos, bodyYawRad, heightScale, hipWorlds[i], homeWorlds[i], i, maxReaches[i], g);
                continue;
            }

            Vec3 triggerHome = homeWorlds[i].add(velocityLead.scale(0.32D));
            double drift = g.anchorPos.distanceTo(triggerHome);
            double strideThreshold = horizSpeed > 3.5D ? 0.65D : 0.86D;

            boolean blockLost = false;
            if (g.anchored && gameTick - g.lastVerifyTick >= 3L) {
                g.lastVerifyTick = gameTick;
                Vec3 p0 = g.anchorPos.add(g.anchorNormal.scale(0.18D));
                Vec3 p1 = g.anchorPos.subtract(g.anchorNormal.scale(0.18D));
                if (level.clip(new ClipContext(p0, p1, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner))
                        .getType() == HitResult.Type.MISS) {
                    blockLost = true;
                }
            }

            boolean needNormal = !g.anchored || blockLost
                    || drift > strideThreshold
                    || hipDist > maxReaches[i] * 0.84D
                    || hipDist < 0.48D;
            boolean needEmergency = blockLost
                    || hipDist > maxReaches[i] * 0.94D
                    || drift > 1.95D;

            wantsStep[i] = needNormal || needEmergency;
            emergencyStep[i] = needEmergency;
            urgency[i] = (needEmergency ? 10.0D : 0.0D) + drift + Math.max(0.0D, hipDist - maxReaches[i] * 0.74D) * 2.0D;
        }

        // 3. 按紧迫度降序调度迈步：常规遵守三脚架步态邻居互斥 (0,3,4) <-> (1,2,5)，紧急防拉爆直通解锁！
        Integer[] order = {0, 1, 2, 3, 4, 5};
        java.util.Arrays.sort(order, (a, b) -> Double.compare(urgency[b], urgency[a]));

        for (int idx : order) {
            if (!wantsStep[idx]) continue;
            LimbGaitState g = st.limbs[idx];
            if (g.stepping) continue;

            if (!emergencyStep[idx]) {
                boolean neighborBusy = false;
                for (int nb : LIMB_NEIGHBORS[idx]) {
                    if (st.limbs[nb].stepping) {
                        neighborBusy = true;
                        break;
                    }
                }
                if (neighborBusy) continue;
            }

            Vec3 predictedHome = homeWorlds[idx].add(velocityLead);
            SurfaceHit hit = findBestFoothold(level, owner, ownerPos, bodyYawRad, hipWorlds[idx], predictedHome, idx, maxReaches[idx]);
            double snapLimit = maxReaches[idx] * LIMB_SNAP_RESET_FACTOR;
            boolean oldTooFar = g.anchorPos.distanceTo(hipWorlds[idx]) > snapLimit;

            if (hit != null) {
                // 双重保险：旧点已脱节或新旧点跨度超限时直接本地瞬锁，绝不从远处拉丝插值！
                if (oldTooFar || g.anchorPos.distanceTo(hit.pos) > maxReaches[idx] * 1.60D) {
                    g.stepping = false;
                    g.anchored = true;
                    g.anchorPos = hit.pos;
                    g.anchorNormal = hit.normal;
                } else if (!g.anchored || hit.pos.distanceToSqr(g.anchorPos) > 0.04D || emergencyStep[idx]) {
                    // 正常范围内的丝滑贝塞尔跨步
                    g.stepping = true;
                    g.stepStartTick = nowTick;
                    g.stepDurationTicks = emergencyStep[idx] ? Math.min(dynamicStepTicks, 1.6D) : dynamicStepTicks;
                    g.stepFrom = g.anchored ? g.anchorPos : airborneIdleFootWorld(ownerPos, bodyYawRad, heightScale, idx);
                    g.stepTo = hit.pos;
                    g.stepNormal = hit.normal;
                    g.stepToAnchored = true;
                }
            } else if (g.anchored) {
                Vec3 airIdle = airborneIdleFootWorld(ownerPos, bodyYawRad, heightScale, idx);
                if (oldTooFar || g.anchorPos.distanceTo(airIdle) > maxReaches[idx] * 1.60D) {
                    g.stepping = false;
                    g.anchored = false;
                    g.anchorPos = airIdle;
                    g.anchorNormal = new Vec3(0.0D, 1.0D, 0.0D);
                } else {
                    // 周围无任何固体表面（跳崖/飞行），平滑抬起收回空中蓄势姿态
                    g.stepping = true;
                    g.stepStartTick = nowTick;
                    g.stepDurationTicks = Math.max(dynamicStepTicks, 2.8D);
                    g.stepFrom = g.anchorPos;
                    g.stepTo = airIdle;
                    g.stepNormal = new Vec3(0.0D, 1.0D, 0.0D);
                    g.stepToAnchored = false;
                }
            }
        }

        // 4. 求值本帧 6 条节肢的平滑足端坐标、吸附强度与表面法线
        for (int i = 0; i < LIMB_COUNT; i++) {
            LimbGaitState g = st.limbs[i];
            Vec3 footW;
            Vec3 surfN;
            float anchorVal;
            if (g.stepping) {
                float u = Mth.clamp((float) ((nowTick - g.stepStartTick) / Math.max(0.5D, g.stepDurationTicks)), 0.0F, 1.0F);
                footW = evaluateStepPos(g, ownerPos, bodyYawRad, heightScale, nowTick, i);
                surfN = g.stepNormal;
                anchorVal = g.stepToAnchored ? smoothstep(0.75F, 1.0F, u) : (1.0F - smoothstep(0.0F, 0.30F, u));
            } else if (g.anchored) {
                footW = g.anchorPos;
                surfN = g.anchorNormal;
                anchorVal = 1.0F;
            } else {
                Vec3 targetAir = airborneIdleFootWorld(ownerPos, bodyYawRad, heightScale, i);
                if (g.anchorPos.distanceTo(targetAir) > maxReaches[i] * LIMB_SNAP_RESET_FACTOR) {
                    g.anchorPos = targetAir;
                } else {
                    g.anchorPos = g.anchorPos.lerp(targetAir, 0.28D);
                }
                footW = g.anchorPos;
                surfN = new Vec3(0.0D, 1.0D, 0.0D);
                anchorVal = 0.0F;
            }

            st.lastLimbFootWorld[i] = footW;
            st.lastLimbAnchor[i] = anchorVal;
            st.lastLimbNorm[i] = surfN;
            outFootRel[i] = footW.subtract(camera);
            outAnchor[i] = anchorVal;
            outNorm[i] = surfN;
        }
    }

    /** 超远瞬移 / 击飞脱节时将单条节肢原地瞬间重锁到当前玩家附近表面或空中蓄势位，彻底杜绝百米拉丝蜘蛛腿！ */
    private static void snapResetLimb(
            ClientLevel level,
            LivingEntity owner,
            Vec3 ownerPos,
            float bodyYawRad,
            float heightScale,
            Vec3 hipWorld,
            Vec3 homeWorld,
            int limbIdx,
            double maxReach,
            LimbGaitState g) {
        SurfaceHit localHit = findBestFoothold(level, owner, ownerPos, bodyYawRad, hipWorld, homeWorld, limbIdx, maxReach);
        g.initialized = true;
        g.stepping = false;
        if (localHit != null) {
            g.anchored = true;
            g.anchorPos = localHit.pos;
            g.anchorNormal = localHit.normal;
        } else {
            g.anchored = false;
            g.anchorPos = airborneIdleFootWorld(ownerPos, bodyYawRad, heightScale, limbIdx);
            g.anchorNormal = new Vec3(0.0D, 1.0D, 0.0D);
        }
    }

    /** 二次贝塞尔抬爪跨步轨迹：起脚利落、弧顶清晰、落爪干脆贴合表面法线。 */
    private static Vec3 evaluateStepPos(
            LimbGaitState g,
            Vec3 ownerPos,
            float bodyYawRad,
            float heightScale,
            double nowTick,
            int idx) {
        float u = Mth.clamp((float) ((nowTick - g.stepStartTick) / Math.max(0.5D, g.stepDurationTicks)), 0.0F, 1.0F);
        float t = smoothstep(0.0F, 1.0F, u);
        Vec3 dst = g.stepToAnchored ? g.stepTo : airborneIdleFootWorld(ownerPos, bodyYawRad, heightScale, idx);
        double stepDist = g.stepFrom.distanceTo(dst);
        double liftHeight = Mth.clamp(0.24D + stepDist * 0.14D, 0.24D, 0.56D);
        Vec3 liftDir = g.stepNormal.add(0.0D, 0.85D, 0.0D);
        liftDir = liftDir.lengthSqr() > 1e-4D ? liftDir.normalize() : new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 mid = g.stepFrom.lerp(dst, 0.5D).add(liftDir.scale(liftHeight));
        // Quadratic Bezier: (1-t)^2 * P0 + 2(1-t)t * P1 + t^2 * P2
        double omt = 1.0D - t;
        return g.stepFrom.scale(omt * omt).add(mid.scale(2.0D * omt * t)).add(dst.scale(t * t));
    }

    /**
     * 4 级多向包裹表面探测（参考 PhilS94 IKStepper）：
     *   1) 侧外竖直墙面 / 立柱吸附（若存在合理可达墙面优先抓墙）；
     *   2) 从预测落点上方 1.55 格垂直向下探测地面/台阶（100% 保证站立不按 Shift 稳吸脚下地面！）；
     *   3) 悬崖/窄桥内收补救（向玩家脚中心收 50% 再向下探测）；
     *   4) 从球窝朝落点斜下射线兜底。
     */
    private static SurfaceHit findBestFoothold(
            ClientLevel level,
            LivingEntity owner,
            Vec3 ownerPos,
            float bodyYawRad,
            Vec3 hipW,
            Vec3 predictedHome,
            int limbIdx,
            double maxReach) {

        double safeMax = maxReach * 0.96D;
        double minDist = 0.48D;
        double side = (limbIdx == 0 || limbIdx == 2 || limbIdx == 4) ? 1.0D : -1.0D;

        // 第 1 级：侧后竖直墙面 / 石柱探测（外低对探低墙，中/后对可探中高墙/石柱）
        double[] wallHeights = limbIdx < 2 ? new double[]{0.55D, 0.95D}
                : (limbIdx < 4 ? new double[]{0.95D, 1.45D} : new double[]{1.10D, 1.65D});
        for (double wy : wallHeights) {
            Vec3 wallGoal = new Vec3(predictedHome.x, ownerPos.y + wy, predictedHome.z);
            Vec3 dir = wallGoal.subtract(hipW);
            if (dir.lengthSqr() < 1e-4D) continue;
            Vec3 end = hipW.add(dir.normalize().scale(safeMax));
            BlockHitResult hit = level.clip(new ClipContext(hipW, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
            if (hit.getType() == HitResult.Type.BLOCK) {
                Direction face = hit.getDirection();
                if (face.getAxis() != Direction.Axis.Y) {
                    Vec3 loc = hit.getLocation();
                    double d = loc.distanceTo(hipW);
                    if (d >= minDist && d <= safeMax) {
                        return new SurfaceHit(loc, new Vec3(face.getStepX(), face.getStepY(), face.getStepZ()));
                    }
                }
            }
        }

        // 第 2 级：从预测落点正上方垂直向下探测地面 / 高低台阶（站立不按 Shift 100% 必达地面！）
        SurfaceHit groundHit = probeVerticalColumn(level, owner, hipW, predictedHome, minDist, safeMax);
        if (groundHit != null) return groundHit;

        // 第 3 级：悬崖边缘 / 窄桥内收补救（向玩家脚底中心内收 45%）
        Vec3 inwardHome = ownerPos.lerp(predictedHome, 0.55D);
        SurfaceHit inwardHit = probeVerticalColumn(level, owner, hipW, inwardHome, minDist, safeMax);
        if (inwardHit != null) return inwardHit;

        // 第 4 级：从球窝斜向朝后下方兜底射线
        double backZ = limbIdx < 2 ? -0.45D : (limbIdx < 4 ? -1.15D : -1.75D);
        Vec3[] fallbacks = {
                predictedHome.add(0.0D, -0.45D, 0.0D),
                ownerPos.add(bodyToWorld(new Vec3(side * 1.25D, -0.55D, backZ), bodyYawRad))
        };
        for (Vec3 target : fallbacks) {
            Vec3 dir = target.subtract(hipW);
            if (dir.lengthSqr() < 1e-4D) continue;
            Vec3 end = hipW.add(dir.normalize().scale(safeMax));
            BlockHitResult hit = level.clip(new ClipContext(hipW, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
            if (hit.getType() == HitResult.Type.BLOCK) {
                Vec3 loc = hit.getLocation();
                double d = loc.distanceTo(hipW);
                if (d >= minDist && d <= safeMax) {
                    Direction face = hit.getDirection();
                    return new SurfaceHit(loc, new Vec3(face.getStepX(), face.getStepY(), face.getStepZ()));
                }
            }
        }
        return null;
    }

    private static SurfaceHit probeVerticalColumn(
            ClientLevel level,
            LivingEntity owner,
            Vec3 hipW,
            Vec3 columnBase,
            double minDist,
            double maxReach) {
        // 先检查从球窝到探测柱顶是否有实心墙挡路，若被墙挡住直接吸附该墙面
        Vec3 colTop = new Vec3(columnBase.x, Math.max(columnBase.y + 1.45D, hipW.y + 0.35D), columnBase.z);
        BlockHitResult sideBlock = level.clip(new ClipContext(hipW, colTop, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        if (sideBlock.getType() == HitResult.Type.BLOCK) {
            Vec3 loc = sideBlock.getLocation();
            double d = loc.distanceTo(hipW);
            if (d >= minDist && d <= maxReach) {
                Direction f = sideBlock.getDirection();
                return new SurfaceHit(loc, new Vec3(f.getStepX(), f.getStepY(), f.getStepZ()));
            }
            // 若在墙内/墙前被挡，把垂直柱起点退到碰撞点略前侧再向下探测地面
            colTop = loc.add(hipW.subtract(loc).normalize().scale(0.18D));
        }

        Vec3 colBottom = new Vec3(colTop.x, columnBase.y - 2.10D, colTop.z);
        BlockHitResult downHit = level.clip(new ClipContext(colTop, colBottom, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        if (downHit.getType() == HitResult.Type.BLOCK) {
            Vec3 loc = downHit.getLocation();
            double d = loc.distanceTo(hipW);
            if (d >= minDist && d <= maxReach) {
                Direction f = downHit.getDirection();
                return new SurfaceHit(loc, new Vec3(f.getStepX(), f.getStepY(), f.getStepZ()));
            }
        }
        return null;
    }

    /** 6 条全后置压低姿态节肢的静止理想落足点（全部在玩家后方呈三层后掠扇形展开）。 */
    private static Vec3 limbHomeWorld(Vec3 ownerPos, float bodyYawRad, int idx) {
        double side = (idx == 0 || idx == 2 || idx == 4) ? 1.0D : -1.0D;
        Vec3 local = idx < 2
                ? new Vec3(side * 1.55D, 0.0D, -0.45D)
                : (idx < 4
                        ? new Vec3(side * 1.68D, 0.0D, -1.18D)
                        : new Vec3(side * 1.05D, 0.0D, -1.85D));
        return ownerPos.add(bodyToWorld(local, bodyYawRad));
    }

    private static Vec3 limbHipWorld(Vec3 ownerPos, float bodyYawRad, float heightScale, int idx) {
        double dH = (Math.max(0.4D, heightScale) - 1.0D) * 1.80D;
        double side = (idx == 0 || idx == 2 || idx == 4) ? 1.0D : -1.0D;
        Vec3 local = idx < 2
                ? new Vec3(side * 0.215D, 0.96D + dH * 0.75D, -0.275D)
                : (idx < 4
                        ? new Vec3(side * 0.200D, 1.14D + dH * 0.75D, -0.325D)
                        : new Vec3(side * 0.155D, 1.30D + dH * 0.75D, -0.355D));
        return ownerPos.add(bodyToWorld(local, bodyYawRad));
    }

    private static Vec3 airborneIdleFootWorld(Vec3 ownerPos, float bodyYawRad, float heightScale, int idx) {
        double dH = (Math.max(0.4D, heightScale) - 1.0D) * 1.80D;
        double side = (idx == 0 || idx == 2 || idx == 4) ? 1.0D : -1.0D;
        Vec3 local = idx < 2
                ? new Vec3(side * 1.18D, 0.40D + dH * 0.75D, -0.68D)
                : (idx < 4
                        ? new Vec3(side * 1.32D, 0.68D + dH * 0.75D, -1.18D)
                        : new Vec3(side * 0.88D, 0.86D + dH * 0.75D, -1.52D));
        return ownerPos.add(bodyToWorld(local, bodyYawRad));
    }

    private static Vec3 bodyToWorld(Vec3 local, float bodyYawRad) {
        return SmartPistolRigMath.bodyToWorld(local, bodyYawRad);
    }

    /** 单位方向向量的球面平滑插值（大角度 180° 反向转身也永不退化为零向量！）。 */
    private static Vec3 slerpDirection(Vec3 current, Vec3 target, double alpha) {
        Vec3 a = SmartPistolRigMath.safeNormalize(current, target);
        Vec3 b = SmartPistolRigMath.safeNormalize(target, a);
        double t = Mth.clamp(alpha, 0.0D, 1.0D);
        double dot = Mth.clamp(a.dot(b), -1.0D, 1.0D);
        if (dot > 0.9995D) {
            return SmartPistolRigMath.safeNormalize(a.lerp(b, t), b);
        }
        if (dot < -0.995D) {
            // 近 180° 反向时绕世界 Y 轴构造切向量平顺旋转，绝不瞬跳或出现零向量
            Vec3 axis = Math.abs(a.y) < 0.9D ? new Vec3(0.0D, 1.0D, 0.0D) : new Vec3(1.0D, 0.0D, 0.0D);
            Vec3 ortho = SmartPistolRigMath.safeNormalize(axis.cross(a), new Vec3(1.0D, 0.0D, 0.0D));
            double ang = Math.PI * t;
            return a.scale(Math.cos(ang)).add(ortho.scale(Math.sin(ang))).normalize();
        }
        double theta = Math.acos(dot);
        double sinTheta = Math.sin(theta);
        double wA = Math.sin((1.0D - t) * theta) / sinTheta;
        double wB = Math.sin(t * theta) / sinTheta;
        return SmartPistolRigMath.safeNormalize(a.scale(wA).add(b.scale(wB)), b);
    }

    private static float computeDeployCurve(float t) {
        if (t <= 0.0F) return 0.0F;
        if (t >= 1.0F) return 1.0F;
        if (t < 0.16F) return 0.14F * smoothstep(0.0F, 0.16F, t);
        if (t < 0.24F) return 0.14F + 0.02F * ((t - 0.16F) / 0.08F);
        return 0.16F + 0.84F * smoothstep(0.24F, 1.0F, t);
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / Math.max(e1 - e0, 1e-5F), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static void drawFrame(DeferredFrame frame, boolean bindMainTarget) {
        ShaderInstance chassisShader = FDShaderHandler.getSmartPistolChassisShader();
        ShaderInstance fxShader = FDShaderHandler.getSmartPistolFxShader();
        if (chassisShader == null || fxShader == null) return;

        Minecraft mc = Minecraft.getInstance();
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            if (bindMainTarget) {
                mc.getMainRenderTarget().bindWrite(true);
            }

            ensureTextures(mc);
            ensureGeometry(mc.getResourceManager());
            if (exoMeshes == null) return;

            int chassisTexId = mc.getTextureManager().getTexture(CHASSIS_TEX).getId();
            int gunAlbedoTexId = mc.getTextureManager().getTexture(GUN_ALBEDO_TEX).getId();
            int gunMaskTexId = mc.getTextureManager().getTexture(GUN_MASK_TEX).getId();
            int hudTexId = mc.getTextureManager().getTexture(HUD_TEX).getId();
            int muzzleTexId = mc.getTextureManager().getTexture(MUZZLE_TEX).getId();

            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();

            try {
                // =============================================================
                // 桶 A · 写深度实心几何（外骨骼支架 + 4 条平面吸附动力节肢 + 4 把实装手枪）
                // =============================================================
                RenderSystem.depthMask(true);
                chassisShader.setSampler("ChassisSampler", chassisTexId);
                chassisShader.setSampler("GunAlbedoSampler", gunAlbedoTexId);
                chassisShader.setSampler("GunMaskSampler", gunMaskTexId);
                chassisShader.safeGetUniform("ModelViewMat").set(frame.view);
                chassisShader.safeGetUniform("ProjMat").set(frame.projection);
                chassisShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
                chassisShader.safeGetUniform("VertsPerGun").set(exoMeshes.vertsPerGun);
                chassisShader.safeGetUniform("VertsPerLimb").set(exoMeshes.vertsPerLimb);

                for (RigDraw r : frame.rigs) {
                    if (r.dissolveProgress <= 0.005F || r.deployProgress <= 0.001F) continue;
                    uploadChassisUniforms(chassisShader, r, 0);
                    drawBuffer(exoMeshes.chassis, chassisShader);

                    uploadChassisUniforms(chassisShader, r, 2);
                    drawBuffer(exoMeshes.limbsBatch, chassisShader);

                    uploadChassisUniforms(chassisShader, r, 1);
                    drawBuffer(exoMeshes.gunsBatch, chassisShader);
                }

                // =============================================================
                // 桶 B · 预乘半透明 + 纯加色统一特效桶（只读深度不写深度）
                // =============================================================
                RenderSystem.depthMask(false);
                fxShader.setSampler("HudSampler", hudTexId);
                fxShader.setSampler("MuzzleSampler", muzzleTexId);
                fxShader.safeGetUniform("ModelViewMat").set(frame.view);
                fxShader.safeGetUniform("ProjMat").set(frame.projection);
                fxShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);

                for (RigDraw r : frame.rigs) {
                    uploadFxCommonUniforms(fxShader, r);

                    // 1) 紧贴方块表面的 6 枚电磁吸附接触环（配合 PolygonOffset + 距离自适应法线抬升彻底防 Z-fighting！）
                    boolean anyAnchor = false;
                    for (int i = 0; i < LIMB_COUNT; i++) {
                        if (r.limbAnchor[i] > 0.02F) { anyAnchor = true; break; }
                    }
                    if (anyAnchor) {
                        fxShader.safeGetUniform("SubMode").set(4);
                        fxShader.safeGetUniform("VertsPerCopy").set(exoMeshes.vertsPerAnchorPad);
                        RenderSystem.enablePolygonOffset();
                        RenderSystem.polygonOffset(-1.0F, -2.0F);
                        try {
                            drawBuffer(exoMeshes.anchorPadBatch, fxShader);
                        } finally {
                            RenderSystem.polygonOffset(0.0F, 0.0F);
                            RenderSystem.disablePolygonOffset();
                        }
                    }

                    // 2) 战术全息 HUD（第一人称保留四枪侧 HUD，自动隐藏背核圆盘）
                    if (r.deployProgress > 0.15F) {
                        fxShader.safeGetUniform("SubMode").set(0);
                        fxShader.safeGetUniform("VertsPerCopy").set(36);
                        drawBuffer(exoMeshes.holoHud, fxShader);
                    }

                    // 3) 4 条贴臂供能微脉冲总线（不画冗余弹道激光）
                    if (r.deployProgress > 0.65F) {
                        fxShader.safeGetUniform("SubMode").set(2);
                        fxShader.safeGetUniform("VertsPerCopy").set(exoMeshes.vertsPerBeam);
                        drawBuffer(exoMeshes.beamBatch, fxShader);
                    }

                    // 4) 三维制退器枪口爆焰与马赫推进环
                    if (r.slotMuzzle[0] > 0.001F || r.slotMuzzle[1] > 0.001F
                            || r.slotMuzzle[2] > 0.001F || r.slotMuzzle[3] > 0.001F) {
                        fxShader.safeGetUniform("SubMode").set(1);
                        fxShader.safeGetUniform("VertsPerCopy").set(exoMeshes.vertsPerMuzzle);
                        drawBuffer(exoMeshes.muzzleBatch, fxShader);
                    }

                    // 5) 赛博全息协议展开/过载/解除脉冲扫描场
                    if (r.surgeProgress > 0.001F && r.surgeProgress < 0.999F) {
                        fxShader.safeGetUniform("SubMode").set(3);
                        fxShader.safeGetUniform("VertsPerCopy").set(exoMeshes.vertsPerSurgeRing);
                        drawBuffer(exoMeshes.surgeRing, fxShader);
                    }
                }
            } finally {
                VertexBuffer.unbind();
            }
        }
    }

    private static void uploadLimbUniforms(ShaderInstance shader, RigDraw r) {
        for (int i = 0; i < LIMB_COUNT; i++) {
            Vec3 fp = r.limbFootRel[i];
            Vec3 fn = r.limbNorm[i];
            shader.safeGetUniform("LimbFoot" + i).set((float) fp.x, (float) fp.y, (float) fp.z, r.limbAnchor[i]);
            shader.safeGetUniform("LimbNorm" + i).set((float) fn.x, (float) fn.y, (float) fn.z);
        }
    }

    private static void uploadChassisUniforms(ShaderInstance shader, RigDraw r, int subMode) {
        shader.safeGetUniform("SubMode").set(subMode);
        shader.safeGetUniform("Origin").set((float) r.originRel.x, (float) r.originRel.y, (float) r.originRel.z);
        shader.safeGetUniform("BodyYaw").set(r.bodyYawRad);
        shader.safeGetUniform("HeightScale").set(r.heightScale);
        shader.safeGetUniform("TimeSeconds").set(r.timeSeconds);
        shader.safeGetUniform("DeployProgress").set(r.deployProgress);
        shader.safeGetUniform("DissolveProgress").set(r.dissolveProgress);
        shader.safeGetUniform("OverclockHeat").set(r.overclockHeat);
        shader.safeGetUniform("FirstPersonMask").set(r.firstPersonMask);
        shader.safeGetUniform("SlotModes").set(r.slotModes[0], r.slotModes[1], r.slotModes[2], r.slotModes[3]);
        shader.safeGetUniform("SlotAmmo").set(r.slotAmmo[0], r.slotAmmo[1], r.slotAmmo[2], r.slotAmmo[3]);
        shader.safeGetUniform("SlotRecoil").set(r.slotRecoil[0], r.slotRecoil[1], r.slotRecoil[2], r.slotRecoil[3]);
        shader.safeGetUniform("SlotMorph").set(r.slotMorph[0], r.slotMorph[1], r.slotMorph[2], r.slotMorph[3]);
        shader.safeGetUniform("GunDir0").set((float) r.gunDirs[0].x, (float) r.gunDirs[0].y, (float) r.gunDirs[0].z);
        shader.safeGetUniform("GunDir1").set((float) r.gunDirs[1].x, (float) r.gunDirs[1].y, (float) r.gunDirs[1].z);
        shader.safeGetUniform("GunDir2").set((float) r.gunDirs[2].x, (float) r.gunDirs[2].y, (float) r.gunDirs[2].z);
        shader.safeGetUniform("GunDir3").set((float) r.gunDirs[3].x, (float) r.gunDirs[3].y, (float) r.gunDirs[3].z);
        uploadLimbUniforms(shader, r);
    }

    private static void uploadFxCommonUniforms(ShaderInstance shader, RigDraw r) {
        shader.safeGetUniform("Origin").set((float) r.originRel.x, (float) r.originRel.y, (float) r.originRel.z);
        shader.safeGetUniform("BodyYaw").set(r.bodyYawRad);
        shader.safeGetUniform("HeightScale").set(r.heightScale);
        shader.safeGetUniform("TimeSeconds").set(r.timeSeconds);
        shader.safeGetUniform("DeployProgress").set(r.deployProgress);
        shader.safeGetUniform("OverclockHeat").set(r.overclockHeat);
        shader.safeGetUniform("SurgeProgress").set(r.surgeProgress);
        shader.safeGetUniform("SurgeMode").set(r.surgeMode);
        shader.safeGetUniform("FirstPersonMask").set(r.firstPersonMask);
        shader.safeGetUniform("SlotModes").set(r.slotModes[0], r.slotModes[1], r.slotModes[2], r.slotModes[3]);
        shader.safeGetUniform("SlotAmmo").set(r.slotAmmo[0], r.slotAmmo[1], r.slotAmmo[2], r.slotAmmo[3]);
        shader.safeGetUniform("SlotMuzzle").set(r.slotMuzzle[0], r.slotMuzzle[1], r.slotMuzzle[2], r.slotMuzzle[3]);
        shader.safeGetUniform("SlotMorph").set(r.slotMorph[0], r.slotMorph[1], r.slotMorph[2], r.slotMorph[3]);
        shader.safeGetUniform("GunDir0").set((float) r.gunDirs[0].x, (float) r.gunDirs[0].y, (float) r.gunDirs[0].z);
        shader.safeGetUniform("GunDir1").set((float) r.gunDirs[1].x, (float) r.gunDirs[1].y, (float) r.gunDirs[1].z);
        shader.safeGetUniform("GunDir2").set((float) r.gunDirs[2].x, (float) r.gunDirs[2].y, (float) r.gunDirs[2].z);
        shader.safeGetUniform("GunDir3").set((float) r.gunDirs[3].x, (float) r.gunDirs[3].y, (float) r.gunDirs[3].z);
        uploadLimbUniforms(shader, r);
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

    private static void ensureTextures(Minecraft mc) {
        if (texturesPrepared) return;
        mc.getTextureManager().bindForSetup(CHASSIS_TEX);
        mc.getTextureManager().bindForSetup(GUN_ALBEDO_TEX);
        mc.getTextureManager().bindForSetup(GUN_MASK_TEX);
        mc.getTextureManager().bindForSetup(HUD_TEX);
        mc.getTextureManager().bindForSetup(MUZZLE_TEX);
        texturesPrepared = true;
    }

    private static void ensureGeometry(ResourceManager resources) {
        if (meshLoadFailed || exoMeshes != null) return;
        try {
            exoMeshes = loadExoRigObj(resources, EXO_RIG_OBJ);
        } catch (IOException | RuntimeException error) {
            meshLoadFailed = true;
            System.err.println("[FantasyDesire] SmartPistol 外骨骼 3D 网格加载失败: " + error.getMessage());
        }
    }

    private static ExoMeshes loadExoRigObj(ResourceManager resources, ResourceLocation location) throws IOException {
        List<float[]> positions = new ArrayList<>();
        List<int[]> colors = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        Map<String, List<ObjVert>> groups = new HashMap<>();
        String[] required = {
                "exo_chassis", "exo_limb", "phantom_gun", "holo_hud",
                "anchor_pad", "muzzle_cone", "beam_unit", "surge_ring"
        };
        for (String name : required) groups.put(name, new ArrayList<>());

        String currentGroup = "";
        try (BufferedReader reader = resources.openAsReader(location)) {
            for (String raw; (raw = reader.readLine()) != null;) {
                String line = raw.split("#", 2)[0].trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+");
                switch (parts[0]) {
                    case "v" -> {
                        positions.add(new float[]{
                                Float.parseFloat(parts[1]),
                                Float.parseFloat(parts[2]),
                                Float.parseFloat(parts[3])
                        });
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
                    case "vt" -> uvs.add(new float[]{
                            Float.parseFloat(parts[1]),
                            1.0F - Float.parseFloat(parts[2])
                    });
                    case "vn" -> normals.add(new float[]{
                            Float.parseFloat(parts[1]),
                            Float.parseFloat(parts[2]),
                            Float.parseFloat(parts[3])
                    });
                    case "g", "o" -> currentGroup = parts.length > 1 ? parts[1] : "";
                    case "f" -> {
                        List<ObjVert> target = groups.get(currentGroup);
                        if (target == null) continue;
                        if (parts.length != 4) throw new IOException("exo_rig.obj 面片必须为三角形");
                        for (int k = 1; k <= 3; k++) {
                            String[] idx = parts[k].split("/");
                            int vi = Integer.parseInt(idx[0]) - 1;
                            int ti = Integer.parseInt(idx[1]) - 1;
                            float[] nrm = idx.length > 2 && !idx[2].isEmpty()
                                    ? normals.get(Integer.parseInt(idx[2]) - 1)
                                    : new float[]{0.0F, 1.0F, 0.0F};
                            target.add(new ObjVert(positions.get(vi), colors.get(vi), uvs.get(ti), nrm));
                        }
                    }
                    default -> { }
                }
            }
        }

        for (String name : required) {
            if (groups.get(name).isEmpty()) {
                throw new IOException("exo_rig.obj 缺少必要子模型组: " + name);
            }
        }

        List<VertexBuffer> allocated = new ArrayList<>();
        try {
            List<ObjVert> limbVerts = groups.get("exo_limb");
            List<ObjVert> gunVerts = groups.get("phantom_gun");
            List<ObjVert> padVerts = groups.get("anchor_pad");
            List<ObjVert> muzzleVerts = groups.get("muzzle_cone");
            List<ObjVert> beamVerts = groups.get("beam_unit");
            List<ObjVert> surgeVerts = groups.get("surge_ring");

            VertexBuffer chassisVbo = uploadObjVerts(groups.get("exo_chassis"), 1); allocated.add(chassisVbo);
            VertexBuffer limbsVbo = uploadObjVerts(limbVerts, LIMB_COUNT); allocated.add(limbsVbo);
            VertexBuffer gunsVbo = uploadObjVerts(gunVerts, 4); allocated.add(gunsVbo);
            VertexBuffer hudVbo = uploadObjVerts(groups.get("holo_hud"), 1); allocated.add(hudVbo);
            VertexBuffer padVbo = uploadObjVerts(padVerts, LIMB_COUNT); allocated.add(padVbo);
            VertexBuffer muzzleVbo = uploadObjVerts(muzzleVerts, 4); allocated.add(muzzleVbo);
            VertexBuffer beamVbo = uploadObjVerts(beamVerts, 4); allocated.add(beamVbo);
            VertexBuffer surgeVbo = uploadObjVerts(surgeVerts, 1); allocated.add(surgeVbo);

            return new ExoMeshes(
                    chassisVbo,
                    limbsVbo,
                    limbVerts.size(),
                    gunsVbo,
                    gunVerts.size(),
                    hudVbo,
                    padVbo,
                    padVerts.size(),
                    muzzleVbo,
                    muzzleVerts.size(),
                    beamVbo,
                    beamVerts.size(),
                    surgeVbo,
                    surgeVerts.size());
        } catch (RuntimeException error) {
            for (VertexBuffer vbo : allocated) vbo.close();
            throw error;
        }
    }

    private static VertexBuffer uploadObjVerts(List<ObjVert> verts, int copies) {
        BufferBuilder builder = new BufferBuilder(verts.size() * copies * 28);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        for (int c = 0; c < copies; c++) {
            for (ObjVert v : verts) {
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
        return vbo;
    }
}
