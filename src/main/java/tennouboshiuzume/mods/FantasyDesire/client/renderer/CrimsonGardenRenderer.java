package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;
import tennouboshiuzume.mods.FantasyDesire.network.CrimsonGardenMessages.Pulse;
import tennouboshiuzume.mods.FantasyDesire.network.CrimsonGardenMessages.Snapshot;
import tennouboshiuzume.mods.FantasyDesire.network.CrimsonGardenMessages.Tether;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Node;

/**
 * 永恒庭院三桶管线渲染器（对齐 Overcold 工程管线、状态恢复与预乘混合纪律）：
 *   1) 桶 C1（fd_crimson_ground）：块/场景双深度重建，绘制锯齿泼墨虚无侵蚀、活体血管网与深红恶魔棘刃母印；
 *   2) 桶 A （fd_crimson_solid，depthMask=true）：绘制暗血泼墨肉萼、中心纯黑吞光虚无核、上升黑墨刺背衬、
 *      克利弗魔树荆棘根须外皮与终幕纯黑湮灭奇点球/黑核，靠硬件深度彻底消除前后互穿；
 *   3) 桶 B （fd_crimson_garden，depthMask=false，预乘 ONE/1-SRC_ALPHA）：绘制荧光猩红倒钩血丝冠、
 *      根须高压血浆流、紧绷猩红缚灵细绳+痉挛黑影触须+胸口死印、百合星归流、终幕日冕/倒钩裂痕罩/血浪激波环；
 *   4) 桶 C2（fd_crimson_finale，AFTER_LEVEL）：复制主颜色至独立快照，沿扩散冲击波环带与高梯度轮廓触发
 *      空间撕裂折射、RGB 色散与局部黑红反影闪击，绝不把暗场景一刀切死黑。
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class CrimsonGardenRenderer {
    private static final ResourceLocation VOID_BLOOD_FLOW_TEX = FantasyDesire.prefix("textures/vfx/crimson_garden/void_blood_flow.png");
    private static final ResourceLocation SCYTHE_CREST_TEX = FantasyDesire.prefix("textures/vfx/crimson_garden/scythe_crest.png");
    private static final ResourceLocation CALYX_INK_TEX = FantasyDesire.prefix("textures/vfx/crimson_garden/calyx_ink_stripes.png");
    private static final ResourceLocation LILY_STAR_TEX = FantasyDesire.prefix("textures/vfx/crimson_garden/lily_star_sigil.png");
    private static final ResourceLocation ANNIHILATION_DOME_OBJ = FantasyDesire.prefix("models/vfx/crimson_garden/annihilation_dome.obj");

    private static final Map<UUID, Snapshot> SESSIONS = new HashMap<>();
    private static final Map<UUID, Surface> SURFACES = new HashMap<>();
    private static final List<Pulse> PULSES = new ArrayList<>();
    private static ClientLevel currentLevel;
    private static Filter pendingFilter;

    /**
     * 复用单一 BufferBuilder 避免每帧 new BufferBuilder(...) 触发 MemoryTracker 堆外 native malloc 持续泄漏导致 OOM 崩溃！
     * 仅在渲染线程调用；上传后由 VertexBuffer.upload 释放 RenderedBuffer 引用，绝不重复分配堆外缓冲。
     */
    private static final BufferBuilder SHARED_BUILDER = new BufferBuilder(65536);

    private static VertexBuffer screenQuad;
    private static VertexBuffer dynamicVbo;
    private static VertexBuffer annihilationSolidVbo;
    private static VertexBuffer annihilationEnergyVbo;
    private static boolean domeLoadFailed;
    private static boolean texturesPrepared;

    private static RenderTarget sceneCopy;
    private static RenderTarget blockDepthCopy;
    private static RenderTarget sceneDepthCopy;
    private static RenderTarget effectTarget;
    private static RenderTarget bloomA;
    private static RenderTarget bloomB;
    private static boolean blockDepthReady;

    private static final CrimsonGardenGeometry.Mesh EMPTY_MESH = new CrimsonGardenGeometry.Mesh(new float[0]);
    private static final long SURFACE_BUDGET_NS = 2_000_000L; // 所有可见庭院共享每帧约 2 ms 的缓存维护预算。

    private record Filter(float age, float strength, float x, float y, float radius) { }
    private record ObjVert(float[] pos, int[] col, float[] uv, float[] normal) { }
    private record DomeBuffers(VertexBuffer solid, VertexBuffer energy) { }

    private CrimsonGardenRenderer() { }

    public static void accept(Snapshot m) {
        ClientLevel level = Minecraft.getInstance().level;
        changeLevel(level);
        if (level == null || !m.dimension().equals(level.dimension().location())
                || m.start() > level.getGameTime() + 40
                || level.getGameTime() >= m.hardEnd() + 80) return;
        Snapshot old = SESSIONS.get(m.owner());
        if (old != null && !m.newerThan(old)) return;
        if (old != null && !old.castId().equals(m.castId())) {
            SURFACES.remove(old.castId());
            PULSES.removeIf(p -> p.castId().equals(old.castId()));
        }
        if (SESSIONS.size() >= 128 && !SESSIONS.containsKey(m.owner())) return;
        SESSIONS.put(m.owner(), m);
        if (m.phase() == Snapshot.CANCELLED) PULSES.removeIf(p -> p.castId().equals(m.castId()));
    }

    public static void accept(Pulse m) {
        ClientLevel level = Minecraft.getInstance().level;
        changeLevel(level);
        if (level == null || !m.dimension().equals(level.dimension().location())
                || m.tick() > level.getGameTime() + 40
                || level.getGameTime() >= m.tick() + 24) return;
        Snapshot s = SESSIONS.get(m.owner());
        if (s == null || !s.castId().equals(m.castId()) || s.phase() == Snapshot.CANCELLED
                || s.phase() == Snapshot.FINISHED && m.mode() != Pulse.FINALE) return;
        if (PULSES.stream().anyMatch(p -> p.castId().equals(m.castId()) && p.revision() == m.revision())) return;
        if (PULSES.size() >= 128) PULSES.remove(0);
        PULSES.add(m);
    }

    private static void changeLevel(ClientLevel level) {
        if (currentLevel != level) {
            SESSIONS.clear();
            SURFACES.clear();
            PULSES.clear();
            currentLevel = level;
            pendingFilter = null;
            releaseAllGpuResources();
        }
    }

    private static void releaseAllGpuResources() {
        texturesPrepared = false;
        domeLoadFailed = false;
        blockDepthReady = false;
        VertexBuffer oldQuad = screenQuad;
        VertexBuffer oldDyn = dynamicVbo;
        VertexBuffer oldSolid = annihilationSolidVbo;
        VertexBuffer oldEnergy = annihilationEnergyVbo;
        RenderTarget oldScene = sceneCopy;
        RenderTarget oldBlockDepth = blockDepthCopy;
        RenderTarget oldSceneDepth = sceneDepthCopy;
        RenderTarget oldEffect = effectTarget;
        RenderTarget oldBloomA = bloomA;
        RenderTarget oldBloomB = bloomB;
        screenQuad = null;
        dynamicVbo = null;
        annihilationSolidVbo = null;
        annihilationEnergyVbo = null;
        sceneCopy = null;
        blockDepthCopy = null;
        sceneDepthCopy = null;
        effectTarget = null;
        bloomA = null;
        bloomB = null;
        Runnable dispose = () -> {
            if (oldQuad != null) oldQuad.close();
            if (oldDyn != null) oldDyn.close();
            if (oldSolid != null) oldSolid.close();
            if (oldEnergy != null) oldEnergy.close();
            if (oldScene != null) oldScene.destroyBuffers();
            if (oldBlockDepth != null) oldBlockDepth.destroyBuffers();
            if (oldSceneDepth != null) oldSceneDepth.destroyBuffers();
            if (oldEffect != null) oldEffect.destroyBuffers();
            if (oldBloomA != null) oldBloomA.destroyBuffers();
            if (oldBloomB != null) oldBloomB.destroyBuffers();
        };
        if (RenderSystem.isOnRenderThread()) dispose.run();
        else RenderSystem.recordRenderCall(dispose::run);
    }

    public static void onShaderReload() {
        pendingFilter = null;
        releaseAllGpuResources();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut e) {
        changeLevel(null);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        changeLevel(Minecraft.getInstance().level);
        if (currentLevel == null) return;
        long now = currentLevel.getGameTime();
        // 保留终态墓碑到硬截止之后，避免迟到的旧 ACTIVE 消息复活已结束的网络。
        SESSIONS.values().removeIf(s -> now >= s.hardEnd() + 80);
        Set<UUID> live = new HashSet<>();
        for (Snapshot s : SESSIONS.values()) if (now < stop(s) + 40) live.add(s.castId());
        SURFACES.keySet().retainAll(live);
        PULSES.removeIf(p -> now >= p.tick() + 24);
    }

    private static long stop(Snapshot s) {
        return s.phase() == Snapshot.ACTIVE ? s.end() : s.stopTick();
    }

    private static List<Snapshot> visible(double now, Vec3 camera) {
        return SESSIONS.values().stream()
                .filter(s -> now < stop(s) + 40 && camera.distanceToSqr(s.center()) <= 128.0 * 128.0)
                .sorted(Comparator.comparingDouble(s -> s.center().distanceToSqr(camera)))
                .limit(8)
                .toList();
    }

    /**
     * 主三桶世界渲染管线：
     *   - AFTER_CUTOUT_BLOCKS：采集纯净地形块深度；
     *   - 无光影在 AFTER_ENTITIES、开启光影在 AFTER_LEVEL（先于 filter）按
     *     「桶 C1 深度投影地表 -> 桶 A 写深度黑核肉萼 -> 桶 B 预乘猩红血丝/星流/爆破罩」严格顺序绘制。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void renderWorld(RenderLevelStageEvent e) {
        if (ShaderPackCompat.isRenderingShadowPass()) return;
        var stage = e.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS
                && stage != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (stage == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            blockDepthReady = false;
        }
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (currentLevel == null) return;

        double now = currentLevel.getGameTime() + e.getPartialTick();
        Vec3 camera = e.getCamera().getPosition();
        List<Snapshot> fields = visible(now, camera);
        if (fields.isEmpty()) {
            if (stage != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) pendingFilter = null;
            return;
        }

        if (stage == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            if (!FDShaderHandler.isCrimsonGroundShaderLoaded()) return;
            try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                RenderSystem.disableScissor();
                RenderTarget main = mc.getMainRenderTarget();
                blockDepthCopy = ensureDepth(blockDepthCopy, main);
                blockDepthCopy.copyDepthFrom(main);
                blockDepthReady = true;
            }
            return;
        }

        boolean pack = ShaderPackCompat.isShaderPackInUse();
        if (stage != (pack ? RenderLevelStageEvent.Stage.AFTER_LEVEL : RenderLevelStageEvent.Stage.AFTER_ENTITIES)) return;

        pendingFilter = null;
        ShaderInstance skyShader = FDShaderHandler.getCrimsonSkyShader();
        ShaderInstance groundShader = FDShaderHandler.getCrimsonGroundShader();
        ShaderInstance solidShader = FDShaderHandler.getCrimsonSolidShader();
        ShaderInstance energyShader = FDShaderHandler.getCrimsonGardenShader();
        ShaderInstance bloomShader = FDShaderHandler.getCrimsonBloomShader();
        if (skyShader == null && groundShader == null && solidShader == null && energyShader == null) return;

        Matrix3f viewRotation = new Matrix3f(RenderSystem.getInverseViewRotationMatrix()).invert();
        Matrix4f modelView = new Matrix4f().set(viewRotation);
        Matrix4f projection = new Matrix4f(e.getProjectionMatrix());
        Matrix4f inverseViewProj = new Matrix4f(projection).mul(modelView).invert();

        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            RenderTarget main = mc.getMainRenderTarget();
            ensureTextures(mc);
            ensureDomeMeshes(mc.getResourceManager());
            int flowTexId = mc.getTextureManager().getTexture(VOID_BLOOD_FLOW_TEX).getId();
            int crestTexId = mc.getTextureManager().getTexture(SCYTHE_CREST_TEX).getId();
            int calyxTexId = mc.getTextureManager().getTexture(CALYX_INK_TEX).getId();
            int starTexId = mc.getTextureManager().getTexture(LILY_STAR_TEX).getId();

            // 提前采集含实体的场景深度，供天空盒血雾与地面深度投影共用。
            if (skyShader != null || groundShader != null) {
                sceneDepthCopy = ensureDepth(sceneDepthCopy, main);
                sceneDepthCopy.copyDepthFrom(main);
            }

            // 若可用 fd_crimson_bloom，则将天空盒 + 地面 + 实体 + 能量单次绘制到独立 effectTarget，
            // 再执行 1/4 分辨率分离高斯 Bloom 一次性回写主目标（新月、三角星、花体、自发光根系与爆炸球共享真实 Bloom）。
            boolean useBloom = bloomShader != null;
            RenderTarget drawTarget = main;
            if (useBloom) {
                effectTarget = ensureColorTarget(effectTarget, main.width, main.height, true, main.isStencilEnabled());
                effectTarget.copyDepthFrom(main);
                effectTarget.bindWrite(true);
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.clearColor(0.0F, 0.0F, 0.0F, 0.0F);
                RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
                drawTarget = effectTarget;
            }

            float depthScaleX = (float) main.viewWidth / main.width;
            float depthScaleY = (float) main.viewHeight / main.height;

            // ----------------------------------------------------------------
            // 0. 领域天空盒与四周血红迷雾（仅当本地玩家站在庭院影响范围内时平滑渲染）
            // ----------------------------------------------------------------
            if (skyShader != null && sceneDepthCopy != null) {
                Vec3 viewerPos = mc.player != null ? mc.player.getPosition(e.getPartialTick()) : camera;
                Snapshot bestSkyGarden = null;
                float bestSkyStrength = 0.0F;
                for (Snapshot s : fields) {
                    float opacity = s.phase() == Snapshot.CANCELLED
                            ? (float) (1.0 - Mth.clamp((now - s.stopTick()) / 10.0, 0.0, 1.0)) : 1.0F;
                    float strength = computePlayerSkyStrength(s, viewerPos, now, opacity);
                    if (strength > bestSkyStrength) {
                        bestSkyStrength = strength;
                        bestSkyGarden = s;
                    }
                }
                if (bestSkyGarden != null && bestSkyStrength > 0.002F) {
                    drawTarget.bindWrite(true);
                    RenderSystem.colorMask(true, true, true, true);
                    RenderSystem.disableDepthTest();
                    RenderSystem.depthMask(false);
                    RenderSystem.disableCull();
                    RenderSystem.enableBlend();
                    double skyFinale = bestSkyGarden.phase() == Snapshot.ACTIVE ? -1.0 : now - bestSkyGarden.stopTick();
                    skyShader.setSampler("DepthSampler", sceneDepthCopy.getDepthTextureId());
                    skyShader.setSampler("VoidBloodFlow", flowTexId);
                    skyShader.safeGetUniform("InvViewProj").set(inverseViewProj);
                    skyShader.safeGetUniform("DepthUvScale").set(depthScaleX, depthScaleY);
                    skyShader.safeGetUniform("TimeSeconds").set((float) ((now - bestSkyGarden.start()) / 20.0));
                    skyShader.safeGetUniform("SkyStrength").set(bestSkyStrength);
                    skyShader.safeGetUniform("Charge").set(bestSkyGarden.charge());
                    skyShader.safeGetUniform("FinaleAge").set((float) skyFinale);
                    skyShader.safeGetUniform("MoonDir").set(-0.36F, 0.52F, -0.77F);
                    bindScreen();
                    BlendModeAccessor.fantasydesire$setLastApplied(null);
                    skyShader.apply();
                    if (useBloom) applyOffscreenPremulBlend();
                    try {
                        screenQuad.draw();
                    } finally {
                        skyShader.clear();
                    }
                }
            }

            // ----------------------------------------------------------------
            // 1. 桶 C1：深度重建暗色地表、地下自发光根系、血墨根径与中心恶魔棘刃母印
            // ----------------------------------------------------------------
            if (groundShader != null) {
                RenderTarget blockSource = (blockDepthReady && blockDepthCopy != null) ? blockDepthCopy : sceneDepthCopy;
                drawTarget.bindWrite(true);
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.disableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.disableCull();
                RenderSystem.enableBlend();

                for (Snapshot s : fields) {
                    float opacity = s.phase() == Snapshot.CANCELLED ? (float) (1.0 - Mth.clamp((now - s.stopTick()) / 10.0, 0.0, 1.0)) : 1.0F;
                    if (opacity <= 0.001F) continue;
                    configureShared(groundShader, s, now, opacity, false);
                    Vec3 relative = s.center().subtract(camera);
                    groundShader.safeGetUniform("FieldCenter").set((float) relative.x, (float) relative.y, (float) relative.z);
                    groundShader.safeGetUniform("InvViewProj").set(inverseViewProj);
                    groundShader.safeGetUniform("DepthUvScale").set(depthScaleX, depthScaleY);
                    groundShader.setSampler("DepthSampler", sceneDepthCopy.getDepthTextureId());
                    groundShader.setSampler("BlockDepthSampler", blockSource.getDepthTextureId());
                    groundShader.setSampler("VoidBloodFlow", flowTexId);
                    groundShader.setSampler("ScytheCrest", crestTexId);
                    bindScreen();
                    BlendModeAccessor.fantasydesire$setLastApplied(null);
                    groundShader.apply();
                    if (useBloom) applyOffscreenPremulBlend();
                    try {
                        screenQuad.draw();
                    } finally {
                        groundShader.clear();
                    }
                }
            }
            blockDepthReady = false;

            // 准备所有可见庭院的分帧缓存与本帧动态网格（链接、星流、终幕星屑）
            int budget = 560_000 / fields.size();
            List<PreparedGarden> prepared = new ArrayList<>(fields.size());
            float explosionBloomBoost = 0.0F;
            for (Snapshot s : fields) {
                boolean detailed = fields.size() <= 2 && camera.distanceToSqr(s.center()) < 48.0 * 48.0;
                Surface surface = SURFACES.computeIfAbsent(s.castId(), ignoredId -> new Surface());
                surface.update(s, currentLevel.getGameTime(), detailed);
                surface.advance(System.nanoTime() + SURFACE_BUDGET_NS / Math.max(1, fields.size()));

                Matrix4f fieldMat = new Matrix4f().translate(
                        (float) (s.center().x - camera.x),
                        (float) (s.center().y - camera.y),
                        (float) (s.center().z - camera.z));
                double finale = s.phase() == Snapshot.ACTIVE ? -1.0 : now - s.stopTick();
                if (s.phase() == Snapshot.FINISHED && finale >= 0.0 && finale < 40.0) {
                    if (finale >= 19.5 && finale < 34.0) {
                        float bWave = (float) Math.exp(-Math.max(0.0, finale - 20.0) * 0.22);
                        explosionBloomBoost = Math.max(explosionBloomBoost, bWave);
                    }
                    float strength = (float) (1.0 - Mth.clamp((camera.distanceTo(s.center()) - 24.0) / 40.0, 0.0, 1.0));
                    if (pendingFilter == null || strength > pendingFilter.strength()) {
                        var crown = CrimsonGardenGeometry.nodeCrown(s.nodes().get(0));
                        Vector4f clip = new Vector4f((float) crown.x(), (float) crown.y(), (float) crown.z(), 1.0F)
                                .mul(fieldMat).mul(modelView).mul(projection);
                        float fx = clip.w > 0.01F ? Mth.clamp(clip.x / clip.w * 0.5F + 0.5F, 0.05F, 0.95F) : 0.5F;
                        float fy = clip.w > 0.01F ? Mth.clamp(clip.y / clip.w * 0.5F + 0.5F, 0.05F, 0.95F) : 0.5F;
                        double extent = CrimsonGardenState.radius(s.nodes().get(0), s.shape());
                        float rad = Mth.clamp((float) (extent * projection.m11() / Math.max(0.1F, clip.w) * 0.5F), 0.12F, 2.2F);
                        pendingFilter = new Filter((float) finale, strength, fx, fy, rad);
                    }
                }
                float opacity = s.phase() == Snapshot.CANCELLED ? (float) (1.0 - Mth.clamp(finale / 10.0, 0.0, 1.0)) : 1.0F;
                if (opacity <= 0.001F) continue;

                CrimsonGardenGeometry.Builder dynamic = new CrimsonGardenGeometry.Builder();
                dynamic.camera(local(camera, s));
                for (Tether t : s.tethers()) {
                    var entity = currentLevel.getEntity(t.id());
                    Vec3 target = (entity != null && entity.getUUID().equals(t.uuid()))
                            ? entity.getPosition(e.getPartialTick())
                            : t.position();
                    Node n = s.nodes().get(t.node());
                    dynamic.node(t.node());
                    CrimsonGardenGeometry.networkTether(dynamic, CrimsonGardenGeometry.nodeCrown(n),
                            local(target.add(0.0, t.height() * 0.48, 0.0), s), t.width(), now - t.start(), detailed);
                }
                if (s.phase() == Snapshot.FINISHED) {
                    CrimsonGardenGeometry.gathering(dynamic, s.nodes(), finale, detailed);
                    CrimsonGardenGeometry.rupture(dynamic, s.nodes(), s.shape(), finale, detailed);
                }
                for (Pulse p : PULSES) {
                    if (p.castId().equals(s.castId()) && p.mode() == Pulse.GROW) {
                        double age = now - p.tick();
                        if (age >= 0.0 && age < 24.0) {
                            CrimsonGardenGeometry.soul(dynamic, local(p.position(), s), local(p.destination(), s), age, p.revision());
                        }
                    }
                }
                var movingSplit = CrimsonGardenGeometry.splitByBucket(dynamic.finish());
                prepared.add(new PreparedGarden(s, surface, movingSplit, fieldMat, opacity, finale));
            }

            if (!prepared.isEmpty()) {
                drawTarget.bindWrite(true);
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.disableCull();
                RenderSystem.enableBlend();
                if (dynamicVbo == null) dynamicVbo = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);

                try {
                    // 2. 桶 A：写深度四层彼岸花实体 + 单层魔树根须 + 终幕湮灭奇点球/内核
                    if (solidShader != null) {
                        RenderSystem.depthMask(true);
                        solidShader.setSampler("CalyxInkSampler", calyxTexId);
                        solidShader.setSampler("VoidBloodFlow", flowTexId);
                        solidShader.safeGetUniform("ModelViewMat").set(modelView);
                        solidShader.safeGetUniform("ProjMat").set(projection);
                        for (PreparedGarden pg : prepared) {
                            solidShader.safeGetUniform("FieldMat").set(pg.fieldMat);
                            configureShared(solidShader, pg.snapshot, now, pg.opacity, true);
                            drawMergedBucket(pg, budget, true, solidShader, useBloom);
                            if (annihilationSolidVbo != null && pg.snapshot.phase() == Snapshot.FINISHED
                                    && pg.finale >= 0.0 && pg.finale < 35.5) {
                                drawStaticVbo(annihilationSolidVbo, solidShader, useBloom);
                            }
                        }
                    }

                    // 3. 桶 B：统一预乘半透明 + 发光能量层（中心花蕊 + 红绳死印 + 百合星 + 裂痕罩 + 血浪环）
                    if (energyShader != null) {
                        RenderSystem.depthMask(false);
                        energyShader.setSampler("CalyxInkSampler", calyxTexId);
                        energyShader.setSampler("VoidBloodFlow", flowTexId);
                        energyShader.setSampler("LilyStarSampler", starTexId);
                        energyShader.safeGetUniform("ModelViewMat").set(modelView);
                        energyShader.safeGetUniform("ProjMat").set(projection);
                        for (PreparedGarden pg : prepared) {
                            energyShader.safeGetUniform("FieldMat").set(pg.fieldMat);
                            configureShared(energyShader, pg.snapshot, now, pg.opacity, true);
                            drawMergedBucket(pg, budget, false, energyShader, useBloom);
                            if (annihilationEnergyVbo != null && pg.snapshot.phase() == Snapshot.FINISHED
                                    && pg.finale >= 0.0 && pg.finale < 40.0) {
                                drawStaticVbo(annihilationEnergyVbo, energyShader, useBloom);
                            }
                        }
                    }
                } finally {
                    VertexBuffer.unbind();
                }
            }

            // ----------------------------------------------------------------
            // 4. 选择性分离高斯 Bloom（仅对花体、地下自发光根系与终幕爆炸球产生宽域红晕，零主目标 alpha 破坏）
            // ----------------------------------------------------------------
            if (useBloom) {
                int bw = Math.max(16, main.width / 4);
                int bh = Math.max(16, main.height / 4);
                bloomA = ensureColorTarget(bloomA, bw, bh, false, false);
                bloomB = ensureColorTarget(bloomB, bw, bh, false, false);

                RenderSystem.disableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.disableCull();
                RenderSystem.colorMask(true, true, true, true);
                bindScreen();

                // Pass 0: 降采样 + 猩红自发光提取 -> bloomA
                bloomA.bindWrite(true);
                RenderSystem.disableBlend();
                bloomShader.setSampler("SourceSampler", effectTarget.getColorTextureId());
                bloomShader.setSampler("BloomSampler", effectTarget.getColorTextureId());
                bloomShader.safeGetUniform("Pass").set(0);
                bloomShader.safeGetUniform("TexelSize").set(1.0F / main.width, 1.0F / main.height);
                bloomShader.safeGetUniform("BloomGain").set(1.0F);
                BlendModeAccessor.fantasydesire$setLastApplied(null);
                bloomShader.apply();
                RenderSystem.disableBlend();
                try { screenQuad.draw(); } finally { bloomShader.clear(); }

                // Pass 1: 水平 13-tap 宽核高斯模糊 -> bloomB
                bloomB.bindWrite(true);
                bloomShader.setSampler("SourceSampler", bloomA.getColorTextureId());
                bloomShader.safeGetUniform("Pass").set(1);
                bloomShader.safeGetUniform("TexelSize").set(1.0F / bw, 1.0F / bh);
                BlendModeAccessor.fantasydesire$setLastApplied(null);
                bloomShader.apply();
                RenderSystem.disableBlend();
                try { screenQuad.draw(); } finally { bloomShader.clear(); }

                // Pass 2: 垂直 13-tap 宽核高斯模糊 -> bloomA
                bloomA.bindWrite(true);
                bloomShader.setSampler("SourceSampler", bloomB.getColorTextureId());
                bloomShader.safeGetUniform("Pass").set(2);
                bloomShader.safeGetUniform("TexelSize").set(1.0F / bw, 1.0F / bh);
                BlendModeAccessor.fantasydesire$setLastApplied(null);
                bloomShader.apply();
                RenderSystem.disableBlend();
                try { screenQuad.draw(); } finally { bloomShader.clear(); }

                // Pass 3: 将锐利特效 + 宽域猩红 Bloom 一次性预乘合成回 mainTarget（保护主目标 alpha）
                main.bindWrite(true);
                bloomShader.setSampler("SourceSampler", effectTarget.getColorTextureId());
                bloomShader.setSampler("BloomSampler", bloomA.getColorTextureId());
                bloomShader.safeGetUniform("Pass").set(3);
                bloomShader.safeGetUniform("TexelSize").set(1.0F / main.width, 1.0F / main.height);
                bloomShader.safeGetUniform("BloomGain").set(0.88F + 0.52F * explosionBloomBoost);
                BlendModeAccessor.fantasydesire$setLastApplied(null);
                bloomShader.apply();
                try { screenQuad.draw(); } finally { bloomShader.clear(); }
                VertexBuffer.unbind();
            }
        }
    }

    /** 桶 C2：AFTER_LEVEL 独立场景拷贝，仅沿扩散冲击波环带与高梯度轮廓触发空间撕裂折射与局部反影闪击。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void filter(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || ShaderPackCompat.isRenderingShadowPass()) return;
        Filter f = pendingFilter;
        pendingFilter = null;
        if (f == null || f.strength() <= 0.0F || !FDShaderHandler.isCrimsonFinaleShaderLoaded()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != currentLevel) return;
        ShaderInstance shader = FDShaderHandler.getCrimsonFinaleShader();
        if (shader == null) return;

        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderTarget main = mc.getMainRenderTarget();
            RenderSystem.disableScissor();
            if (sceneCopy == null) sceneCopy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            else if (sceneCopy.width != main.width || sceneCopy.height != main.height) {
                sceneCopy.resize(main.width, main.height, Minecraft.ON_OSX);
            }
            // 输入、输出附件始终独立，禁止附件反馈。
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, sceneCopy.frameBufferId);
            GL30.glBlitFramebuffer(0, 0, main.width, main.height, 0, 0, main.width, main.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            main.bindWrite(true);

            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO,
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);

            shader.setSampler("SceneSampler", sceneCopy.getColorTextureId());
            shader.safeGetUniform("FinaleAge").set(f.age());
            shader.safeGetUniform("Strength").set(f.strength());
            shader.safeGetUniform("Focus").set(f.x(), f.y());
            shader.safeGetUniform("ShockRadius").set(f.radius());
            shader.safeGetUniform("DistortionStrength").set(1.0F);
            shader.safeGetUniform("BloomStrength").set(0.0F);
            shader.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
            bindScreen();
            BlendModeAccessor.fantasydesire$setLastApplied(null);
            shader.apply();
            try {
                screenQuad.draw();
            } finally {
                shader.clear();
            }
        }
    }

    private static float computePlayerSkyStrength(Snapshot s, Vec3 viewerPos, double now, float opacity) {
        if (opacity <= 0.001F) return 0.0F;
        double finale = s.phase() == Snapshot.ACTIVE ? -1.0 : now - s.stopTick();
        if (s.phase() == Snapshot.FINISHED && finale >= 40.0) return 0.0F;
        CrimsonGardenState.Point localP = new CrimsonGardenState.Point(
                viewerPos.x - s.center().x, viewerPos.y - s.center().y, viewerPos.z - s.center().z);
        float inside = 0.0F;
        for (Node n : s.nodes()) {
            double d = Math.sqrt(CrimsonGardenState.distanceSquared(localP, n.position()));
            double innerR = CrimsonGardenState.captureRadius(n, s.shape());
            double outerR = innerR + 5.0;
            float f = (float) (1.0 - Mth.clamp((d - innerR) / Math.max(0.1, outerR - innerR), 0.0, 1.0));
            f = f * f * (3.0F - 2.0F * f);
            inside = Math.max(inside, f);
        }
        if (inside <= 0.001F) return 0.0F;
        float reveal = (float) Mth.clamp((now - s.start()) / (double) (s.activeStart() - s.start()), 0.0, 1.0);
        float life = reveal * reveal * (3.0F - 2.0F * reveal);
        if (s.phase() == Snapshot.FINISHED && finale >= 20.0) {
            float fadeOut = (float) Mth.clamp((finale - 23.0) / 16.0, 0.0, 1.0);
            life *= 1.0F - fadeOut * fadeOut * (3.0F - 2.0F * fadeOut);
        }
        return inside * life * opacity;
    }

    private static void applyOffscreenPremulBlend() {
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
    }

    private static RenderTarget ensureColorTarget(RenderTarget target, int width, int height, boolean depth, boolean stencil) {
        boolean needNew = target == null || (depth && target.isStencilEnabled() != stencil);
        if (needNew) {
            if (target != null) target.destroyBuffers();
            target = new TextureTarget(width, height, depth, Minecraft.ON_OSX);
            if (depth && stencil) target.enableStencil();
            target.setFilterMode(GL11.GL_LINEAR);
        } else if (target.width != width || target.height != height) {
            target.resize(width, height, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        }
        return target;
    }

    private static void drawMergedBucket(PreparedGarden pg, int budget, boolean solid, ShaderInstance shader, boolean offscreenAlpha) {
        int remaining = budget - pg.moving.totalVertices() - pg.surface.center.vertices();
        List<float[]> chunks = new ArrayList<>();
        int totalFloats = 0;

        float[] centerArr = solid ? pg.surface.centerSplit.solid() : pg.surface.centerSplit.energy();
        if (centerArr.length > 0) {
            chunks.add(centerArr);
            totalFloats += centerArr.length;
        }
        float[] movingArr = solid ? pg.moving.solid() : pg.moving.energy();
        if (movingArr.length > 0) {
            chunks.add(movingArr);
            totalFloats += movingArr.length;
        }
        for (int i = 0; i < pg.surface.branches.size(); i++) {
            int verts = pg.surface.branches.get(i).vertices();
            if (verts > remaining) continue;
            remaining -= verts;
            if (i < pg.surface.branchSplits.size()) {
                float[] bArr = solid ? pg.surface.branchSplits.get(i).solid() : pg.surface.branchSplits.get(i).energy();
                if (bArr.length > 0) {
                    chunks.add(bArr);
                    totalFloats += bArr.length;
                }
            }
        }
        if (totalFloats == 0) return;

        if (SHARED_BUILDER.building()) SHARED_BUILDER.discard();
        SHARED_BUILDER.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        try {
            for (float[] v : chunks) {
                for (int i = 0; i + 8 < v.length; i += 9) {
                    int color = Float.floatToRawIntBits(v[i + 8]);
                    SHARED_BUILDER.vertex(v[i], v[i + 1], v[i + 2])
                            .uv(v[i + 6], v[i + 7])
                            .color((color >> 16) & 255, (color >> 8) & 255, color & 255, color >>> 24)
                            .normal(v[i + 3], v[i + 4], v[i + 5])
                            .endVertex();
                }
            }
            dynamicVbo.bind();
            dynamicVbo.upload(SHARED_BUILDER.end());
        } catch (RuntimeException | Error error) {
            if (SHARED_BUILDER.building()) SHARED_BUILDER.discard();
            throw error;
        }
        BlendModeAccessor.fantasydesire$setLastApplied(null);
        shader.apply();
        if (offscreenAlpha) applyOffscreenPremulBlend();
        try {
            dynamicVbo.draw();
        } finally {
            shader.clear();
        }
    }

    private static void drawStaticVbo(VertexBuffer vbo, ShaderInstance shader, boolean offscreenAlpha) {
        vbo.bind();
        BlendModeAccessor.fantasydesire$setLastApplied(null);
        shader.apply();
        if (offscreenAlpha) applyOffscreenPremulBlend();
        try {
            vbo.draw();
        } finally {
            shader.clear();
        }
    }

    private static void ensureTextures(Minecraft minecraft) {
        if (texturesPrepared) return;
        minecraft.getTextureManager().bindForSetup(VOID_BLOOD_FLOW_TEX);
        minecraft.getTextureManager().bindForSetup(SCYTHE_CREST_TEX);
        minecraft.getTextureManager().bindForSetup(CALYX_INK_TEX);
        minecraft.getTextureManager().bindForSetup(LILY_STAR_TEX);
        texturesPrepared = true;
    }

    private static void ensureDomeMeshes(ResourceManager resources) {
        if (domeLoadFailed || (annihilationSolidVbo != null && annihilationEnergyVbo != null)) return;
        try {
            DomeBuffers loaded = loadAnnihilationObj(resources, ANNIHILATION_DOME_OBJ);
            annihilationSolidVbo = loaded.solid();
            annihilationEnergyVbo = loaded.energy();
        } catch (IOException | RuntimeException error) {
            domeLoadFailed = true;
            System.err.println("[FantasyDesire] 永恒庭院终幕奇点冲击罩网格加载失败: " + error.getMessage());
        }
    }

    private static DomeBuffers loadAnnihilationObj(ResourceManager resources, ResourceLocation location) throws IOException {
        List<float[]> positions = new ArrayList<>();
        List<int[]> colors = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        List<ObjVert> solidVerts = new ArrayList<>();
        List<ObjVert> energyVerts = new ArrayList<>();
        String group = "";
        try (BufferedReader reader = resources.openAsReader(location)) {
            for (String raw; (raw = reader.readLine()) != null; ) {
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
                            int a = parts.length >= 8 ? Math.round(Mth.clamp(Float.parseFloat(parts[7]), 0.0F, 1.0F) * 255.0F) : 255;
                            colors.add(new int[]{r, g, b, a});
                        } else {
                            colors.add(new int[]{255, 255, 255, 255});
                        }
                    }
                    case "vt" -> uvs.add(new float[]{Float.parseFloat(parts[1]), 1.0F - Float.parseFloat(parts[2])});
                    case "vn" -> normals.add(new float[]{Float.parseFloat(parts[1]), Float.parseFloat(parts[2]), Float.parseFloat(parts[3])});
                    case "g", "o" -> group = parts.length > 1 ? parts[1] : "";
                    case "f" -> {
                        if (parts.length != 4) throw new IOException("终幕 OBJ 面片必须为三角形");
                        boolean isSolidGroup = "annihilation_sphere".equals(group) || "annihilation_core".equals(group);
                        boolean isEnergyGroup = "annihilation_corona".equals(group) || "rupture_dome".equals(group) || "shock_ring".equals(group);
                        if (!isSolidGroup && !isEnergyGroup) continue;
                        List<ObjVert> target = isSolidGroup ? solidVerts : energyVerts;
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
        if (solidVerts.isEmpty() || energyVerts.isEmpty()) {
            throw new IOException("annihilation_dome.obj 缺少实体或能量分组");
        }
        VertexBuffer solidVbo = uploadObjVerts(solidVerts);
        try {
            VertexBuffer energyVbo = uploadObjVerts(energyVerts);
            return new DomeBuffers(solidVbo, energyVbo);
        } catch (RuntimeException error) {
            solidVbo.close();
            throw error;
        }
    }

    private static VertexBuffer uploadObjVerts(List<ObjVert> verts) {
        if (SHARED_BUILDER.building()) SHARED_BUILDER.discard();
        SHARED_BUILDER.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            for (ObjVert v : verts) {
                SHARED_BUILDER.vertex(v.pos[0], v.pos[1], v.pos[2])
                        .uv(v.uv[0], v.uv[1])
                        .color(v.col[0], v.col[1], v.col[2], v.col[3])
                        .normal(v.normal[0], v.normal[1], v.normal[2])
                        .endVertex();
            }
            vbo.bind();
            vbo.upload(SHARED_BUILDER.end());
        } catch (RuntimeException | Error error) {
            if (SHARED_BUILDER.building()) SHARED_BUILDER.discard();
            vbo.close();
            throw error;
        } finally {
            VertexBuffer.unbind();
        }
        return vbo;
    }

    private static RenderTarget ensureDepth(RenderTarget target, RenderTarget main) {
        if (target == null || target.isStencilEnabled() != main.isStencilEnabled()) {
            if (target != null) target.destroyBuffers();
            target = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled()) target.enableStencil();
        } else if (target.width != main.width || target.height != main.height) {
            target.resize(main.width, main.height, Minecraft.ON_OSX);
        }
        return target;
    }

    private static void bindScreen() {
        if (screenQuad == null) {
            if (SHARED_BUILDER.building()) SHARED_BUILDER.discard();
            SHARED_BUILDER.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            SHARED_BUILDER.vertex(-1, -1, 0).uv(0, 0).endVertex();
            SHARED_BUILDER.vertex(1, -1, 0).uv(1, 0).endVertex();
            SHARED_BUILDER.vertex(1, 1, 0).uv(1, 1).endVertex();
            SHARED_BUILDER.vertex(-1, 1, 0).uv(0, 1).endVertex();
            screenQuad = new VertexBuffer(VertexBuffer.Usage.STATIC);
            try {
                screenQuad.bind();
                screenQuad.upload(SHARED_BUILDER.end());
            } catch (RuntimeException | Error error) {
                if (SHARED_BUILDER.building()) SHARED_BUILDER.discard();
                screenQuad.close();
                screenQuad = null;
                throw error;
            }
        } else {
            screenQuad.bind();
        }
    }

    private static CrimsonGardenGeometry.P local(Vec3 p, Snapshot s) {
        Vec3 d = p.subtract(s.center());
        return new CrimsonGardenGeometry.P(d.x, d.y, d.z);
    }

    private static void configureShared(ShaderInstance shader, Snapshot s, double now, float opacity, boolean withCrown) {
        if (withCrown) {
            var crown = CrimsonGardenGeometry.nodeCrown(s.nodes().get(0));
            shader.safeGetUniform("Crown").set((float) crown.x(), (float) crown.y(), (float) crown.z());
        }
        shader.safeGetUniform("TimeSeconds").set((float) ((now - s.start()) / 20.0));
        shader.safeGetUniform("Radius").set(s.radius());
        shader.safeGetUniform("GrowthStep").set((float) s.shape().growth());
        shader.safeGetUniform("CaptureScale").set((float) s.shape().captureScale());
        shader.safeGetUniform("CenterRangeScale").set((float) CrimsonGardenState.CENTER_RANGE_SCALE);
        shader.safeGetUniform("NodeCount").set((float) s.nodes().size());
        shader.safeGetUniform("Reveal").set((float) Mth.clamp((now - s.start()) / (double) (s.activeStart() - s.start()), 0.0, 1.0));
        shader.safeGetUniform("Opacity").set(opacity);
        shader.safeGetUniform("Charge").set(s.charge());
        shader.safeGetUniform("FinaleAge").set(s.phase() == Snapshot.ACTIVE ? -1.0F : (float) (now - s.stopTick()));
        shader.safeGetUniform("Cancelled").set(s.phase() == Snapshot.CANCELLED ? 1.0F : 0.0F);
        shader.safeGetUniform("PulseSeconds").set(s.pulseInterval() / 20.0F);
        float growthAge = 1000.0F;
        for (Pulse p : PULSES) {
            if (p.castId().equals(s.castId()) && p.mode() == Pulse.GROW) {
                growthAge = Math.min(growthAge, (float) Math.max(0.0, now - p.tick()));
            }
        }
        shader.safeGetUniform("GrowthAge").set(growthAge);

        float[] x = new float[25], y = new float[25], z = new float[25];
        float[] stages = new float[25], ages = new float[25], parents = new float[25], seeds = new float[25];
        for (Node n : s.nodes()) {
            int i = n.id();
            x[i] = (float) n.position().x();
            y[i] = (float) n.position().y();
            z[i] = (float) n.position().z();
            stages[i] = n.stage();
            ages[i] = (float) (now - n.birth());
            parents[i] = n.parent();
            seeds[i] = (float) CrimsonGardenGeometry.nodeSeed(n);
        }
        shader.safeGetUniform("NodeX").set(x);
        shader.safeGetUniform("NodeY").set(y);
        shader.safeGetUniform("NodeZ").set(z);
        shader.safeGetUniform("NodeStages").set(stages);
        shader.safeGetUniform("NodeAges").set(ages);
        shader.safeGetUniform("NodeParents").set(parents);
        shader.safeGetUniform("NodeSeeds").set(seeds);
    }

    private record PreparedGarden(
            Snapshot snapshot,
            Surface surface,
            CrimsonGardenGeometry.SplitMesh moving,
            Matrix4f fieldMat,
            float opacity,
            double finale
    ) { }

    /** 仅缓存花体与空间克利弗根须并同步预切分双桶数组；地形覆盖始终由深度投影完成。 */
    private static final class Surface {
        boolean detailed;
        List<Node> nodes = List.of();
        final List<Node> flowerNodes = new ArrayList<>();
        CrimsonGardenGeometry.Mesh center = EMPTY_MESH;
        CrimsonGardenGeometry.SplitMesh centerSplit = CrimsonGardenGeometry.SplitMesh.EMPTY;
        final List<CrimsonGardenGeometry.Mesh> branches = new ArrayList<>();
        final List<CrimsonGardenGeometry.SplitMesh> branchSplits = new ArrayList<>();

        void update(Snapshot s, long now, boolean detail) {
            if (nodes.isEmpty() || detailed != detail) {
                flowerNodes.clear();
                branches.clear();
                branchSplits.clear();
                center = EMPTY_MESH;
                centerSplit = CrimsonGardenGeometry.SplitMesh.EMPTY;
            }
            detailed = detail;
            nodes = s.nodes();
        }

        void advance(long deadline) {
            for (int i = 0; i < nodes.size() && System.nanoTime() < deadline; i++) {
                Node n = nodes.get(i);
                if (i < flowerNodes.size() && flowerNodes.get(i).equals(n)) continue;
                CrimsonGardenGeometry.Builder b = new CrimsonGardenGeometry.Builder();
                CrimsonGardenGeometry.nodeFlower(b, n, 12, -1, false, detailed);
                if (i > 0) CrimsonGardenGeometry.networkRoot(b, n, nodes.get(n.parent()), detailed);
                CrimsonGardenGeometry.Mesh built = b.finish();
                CrimsonGardenGeometry.SplitMesh split = CrimsonGardenGeometry.splitByBucket(built);
                if (i == 0) {
                    center = built;
                    centerSplit = split;
                } else if (i - 1 < branches.size()) {
                    branches.set(i - 1, built);
                    branchSplits.set(i - 1, split);
                } else {
                    branches.add(built);
                    branchSplits.add(split);
                }
                if (i < flowerNodes.size()) flowerNodes.set(i, n);
                else flowerNodes.add(n);
            }
        }
    }
}
