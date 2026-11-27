package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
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
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDBFG;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;
import tennouboshiuzume.mods.FantasyDesire.network.OrdnanceVfxMessages;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * DOOM (2016) / Eternal 风格 BFG-9000（沸腾亚金电浆球、球周电弧、电浆尾流、核爆穹球与 64 帧受光暗烟）
 * 及 YRM-67 {@code RefinedMissile} 科幻战术聚能微导弹爆炸的统一零拷贝世界渲染器（POST_WORLD）：
 * <ul>
 *   <li>零离屏 FBO、零全屏 Blit；无光影在 {@code AFTER_ENTITIES} 直接绘制，开启光影延后至 {@code AFTER_LEVEL}；</li>
 *   <li>统一预乘混合 {@code ONE / 1-SRC_ALPHA}，同时承载深墨绿/深炭暗烟遮盖层与高能发光电弧/弹片层。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class BfgAndMissileVfxRenderer {
    private static final double MAX_RENDER_DIST_SQR = 128.0D * 128.0D;
    private static final int MAX_ACTIVE_BURSTS = 64;
    private static final int BFG_PLUME_COPIES = 36;
    private static final int MISSILE_SHRAPNEL_COPIES = 24;
    private static final int MISSILE_SMOKE_COPIES = 18;

    private static final float BFG_BLAST_DURATION = 1.62F;
    private static final float BFG_TENDRIL_HIT_DURATION = 0.42F;
    private static final float MISSILE_BLAST_DURATION = 0.88F;

    private static final ResourceLocation BFG_OBJ = FantasyDesire.prefix("models/vfx/bfg/bfg_9000.obj");
    private static final ResourceLocation BFG_PLASMA_TEX = FantasyDesire.prefix("textures/vfx/bfg/bfg_plasma_atlas.png");
    private static final ResourceLocation BFG_TENDRIL_TEX = FantasyDesire.prefix("textures/vfx/bfg/bfg_tendril_atlas.png");
    private static final ResourceLocation BFG_PLUME_TEX = FantasyDesire.prefix("textures/vfx/bfg/bfg_plume_flipbook.png");
    private static final ResourceLocation BFG_PLUME_NORM_TEX = FantasyDesire.prefix("textures/vfx/bfg/bfg_plume_normal.png");

    private static final ResourceLocation MISSILE_OBJ = FantasyDesire.prefix("models/vfx/missile/missile_blast.obj");
    private static final ResourceLocation MISSILE_TEX = FantasyDesire.prefix("textures/vfx/missile/missile_ordnance_atlas.png");

    private static final List<BurstInstance> BURSTS = new ArrayList<>();
    private static ClientLevel currentLevel;
    private static BfgMeshes bfgMeshes;
    private static MissileMeshes missileMeshes;
    private static boolean bfgMeshFailed;
    private static boolean missileMeshFailed;
    private static boolean texturesPrepared;
    private static DeferredFrame pendingShaderPackFrame;

    private BfgAndMissileVfxRenderer() {
    }

    /** 供 FDBFGRender 查询：仅当新版 BFG 着色器与三维网格就绪时接管球体绘制，否则自动回退旧版渲染。 */
    public static boolean isBfgCoronaTakingOver() {
        return FDShaderHandler.isBfgCoronaShaderLoaded() && !bfgMeshFailed;
    }

    private record BurstInstance(
            int kind,
            Vec3 center,
            float radius,
            float r,
            float g,
            float b,
            float seed,
            double startTick,
            float durationSec) {
    }

    private record BfgOrbDraw(
            Vec3 centerRel,
            Vec3 forwardDir,
            boolean hasWake,
            float radius,
            float timeSeconds,
            float seed,
            float chaining,
            float r,
            float g,
            float b) {
    }

    private record BurstDraw(
            int kind,
            Vec3 centerRel,
            float radius,
            float timeSeconds,
            float ageSeconds,
            float durationSec,
            float seed,
            float r,
            float g,
            float b) {
    }

    private record DeferredFrame(
            ClientLevel level,
            Matrix4f view,
            Matrix4f projection,
            List<BfgOrbDraw> orbs,
            List<BurstDraw> bursts) {
    }

    private record ObjVert(float[] pos, int[] col, float[] uv, float[] normal) {
    }

    private record BfgMeshes(
            VertexBuffer plasmaCore,
            VertexBuffer coronaArcs,
            VertexBuffer orbWake,
            VertexBuffer blastDome,
            VertexBuffer plumeBatch,
            int vertsPerPlume) {
        void closeAll() {
            plasmaCore.close();
            coronaArcs.close();
            orbWake.close();
            blastDome.close();
            plumeBatch.close();
        }
    }

    private record MissileMeshes(
            VertexBuffer blastShell,
            VertexBuffer shockDisc,
            VertexBuffer shrapnelBatch,
            int vertsPerShrapnel,
            VertexBuffer smokeBatch,
            int vertsPerSmoke) {
        void closeAll() {
            blastShell.close();
            shockDisc.close();
            shrapnelBatch.close();
            smokeBatch.close();
        }
    }

    public static void accept(OrdnanceVfxMessages.Spawn msg) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        changeLevel(level);
        if (level == null || !msg.dimension().equals(level.dimension().location())) return;

        long now = level.getGameTime();
        double startTick = Math.abs(now - msg.serverTick()) <= 20L ? msg.serverTick() : now;
        float duration = switch (msg.kind()) {
            case OrdnanceVfxMessages.KIND_BFG_DETONATION -> BFG_BLAST_DURATION;
            case OrdnanceVfxMessages.KIND_BFG_TENDRIL_HIT -> BFG_TENDRIL_HIT_DURATION;
            default -> MISSILE_BLAST_DURATION;
        };
        float r = ((msg.colorRgb() >> 16) & 0xFF) / 255.0F;
        float g = ((msg.colorRgb() >> 8) & 0xFF) / 255.0F;
        float b = (msg.colorRgb() & 0xFF) / 255.0F;
        float seed = (float) ((Math.abs(Long.hashCode(msg.seed())) % 4096) / 64.0D);

        if (BURSTS.size() >= MAX_ACTIVE_BURSTS) {
            BURSTS.remove(0);
        }
        BURSTS.add(new BurstInstance(msg.kind(), msg.center(), msg.radius(), r, g, b, seed, startTick, duration));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ClientLevel level = Minecraft.getInstance().level;
        changeLevel(level);
        if (level == null) return;
        double now = level.getGameTime();
        BURSTS.removeIf(b -> (now - b.startTick) / 20.0D > b.durationSec + 0.15D);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        changeLevel(null);
    }

    private static void changeLevel(ClientLevel level) {
        if (currentLevel != level) {
            currentLevel = level;
            pendingShaderPackFrame = null;
            BURSTS.clear();
            if (level == null) {
                releaseGpuResources();
            }
        }
    }

    public static void onShaderReload() {
        pendingShaderPackFrame = null;
        texturesPrepared = false;
        bfgMeshFailed = false;
        missileMeshFailed = false;
        releaseGpuResources();
    }

    private static void releaseGpuResources() {
        BfgMeshes oldBfg = bfgMeshes;
        MissileMeshes oldMissile = missileMeshes;
        bfgMeshes = null;
        missileMeshes = null;
        if (oldBfg == null && oldMissile == null) return;
        Runnable cleanup = () -> {
            if (oldBfg != null) oldBfg.closeAll();
            if (oldMissile != null) oldMissile.closeAll();
        };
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
        if (level == null) {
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
        Vec3 camera = event.getCamera().getPosition();
        float partial = event.getPartialTick();
        double nowTick = level.getGameTime() + partial;
        float timeSeconds = (float) ((nowTick % 24000.0D) / 20.0D);

        List<BfgOrbDraw> orbs = collectBfgOrbs(level, camera, partial, timeSeconds);
        List<BurstDraw> bursts = collectBursts(camera, nowTick, timeSeconds);
        if (orbs.isEmpty() && bursts.isEmpty()) return;

        Matrix4f view = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f projection = new Matrix4f(event.getProjectionMatrix());
        if (!view.isFinite() || !projection.isFinite()) return;

        DeferredFrame frame = new DeferredFrame(level, view, projection, orbs, bursts);
        if (ShaderPackCompat.isShaderPackInUse()) {
            pendingShaderPackFrame = frame;
        } else {
            drawFrame(frame, false);
        }
    }

    private static List<BfgOrbDraw> collectBfgOrbs(ClientLevel level, Vec3 camera, float partial, float timeSec) {
        List<BfgOrbDraw> list = new ArrayList<>();
        if (!FDShaderHandler.isBfgCoronaShaderLoaded() || bfgMeshFailed) return list;

        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof EntityFDBFG bfg) || bfg.isRemoved()) continue;
            float scale = bfg.getScale();
            if (!Float.isFinite(scale) || scale <= 0.0F) continue;
            Vec3 pos = bfg.getPosition(partial);
            if (pos.distanceToSqr(camera) > MAX_RENDER_DIST_SQR) continue;

            Vec3 vel = bfg.getDeltaMovement();
            boolean hasWake = bfg.getFired() && vel.lengthSqr() > 0.0025D;
            Vec3 fwd = hasWake ? vel.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
            int hex = bfg.getColor() & 0xFFFFFF;
            float r = ((hex >> 16) & 0xFF) / 255.0F;
            float g = ((hex >> 8) & 0xFF) / 255.0F;
            float b = (hex & 0xFF) / 255.0F;
            float seed = (float) ((Math.abs(bfg.getId() * 37) % 1024) / 32.0D);

            list.add(new BfgOrbDraw(
                    pos.subtract(camera),
                    fwd,
                    hasWake,
                    scale * 0.62F,
                    timeSec,
                    seed,
                    bfg.getChaining() ? 1.0F : 0.35F,
                    r, g, b));
        }
        if (list.size() > 1) {
            list.sort(Comparator.comparingDouble((BfgOrbDraw o) -> o.centerRel.lengthSqr()).reversed());
        }
        return list;
    }

    private static List<BurstDraw> collectBursts(Vec3 camera, double nowTick, float timeSec) {
        List<BurstDraw> list = new ArrayList<>();
        for (BurstInstance b : BURSTS) {
            float ageSec = (float) ((nowTick - b.startTick) / 20.0D);
            if (ageSec < 0.0F || ageSec >= b.durationSec) continue;
            if (b.center.distanceToSqr(camera) > MAX_RENDER_DIST_SQR) continue;
            list.add(new BurstDraw(
                    b.kind,
                    b.center.subtract(camera),
                    b.radius,
                    timeSec,
                    ageSec,
                    b.durationSec,
                    b.seed,
                    b.r, b.g, b.b));
        }
        if (list.size() > 1) {
            list.sort(Comparator.comparingDouble((BurstDraw b) -> b.centerRel.lengthSqr()).reversed());
        }
        return list;
    }

    private static void drawFrame(DeferredFrame frame, boolean bindMainTarget) {
        Minecraft mc = Minecraft.getInstance();
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            if (bindMainTarget) {
                mc.getMainRenderTarget().bindWrite(true);
            }

            ensureTextures(mc);
            ensureGeometry(mc.getResourceManager());

            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();

            try {
                // =============================================================
                // 1. DOOM BFG-9000 飞行电浆球、电弧触须、尾流与亚金核爆
                // =============================================================
                ShaderInstance bfgShader = FDShaderHandler.getBfgCoronaShader();
                if (bfgShader != null && FDShaderHandler.isBfgCoronaShaderLoaded() && bfgMeshes != null) {
                    int plasmaTex = mc.getTextureManager().getTexture(BFG_PLASMA_TEX).getId();
                    int tendrilTex = mc.getTextureManager().getTexture(BFG_TENDRIL_TEX).getId();
                    int plumeTex = mc.getTextureManager().getTexture(BFG_PLUME_TEX).getId();
                    int plumeNormTex = mc.getTextureManager().getTexture(BFG_PLUME_NORM_TEX).getId();

                    bfgShader.setSampler("PlasmaSampler", plasmaTex);
                    bfgShader.setSampler("TendrilSampler", tendrilTex);
                    bfgShader.setSampler("PlumeSampler", plumeTex);
                    bfgShader.setSampler("PlumeNormalSampler", plumeNormTex);
                    bfgShader.safeGetUniform("ModelViewMat").set(frame.view);
                    bfgShader.safeGetUniform("ProjMat").set(frame.projection);
                    bfgShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
                    bfgShader.safeGetUniform("VertsPerCopy").set(bfgMeshes.vertsPerPlume);

                    // 1A. 活跃飞行中的 BFG 亚金电浆球
                    for (BfgOrbDraw orb : frame.orbs) {
                        bfgShader.safeGetUniform("Center").set((float) orb.centerRel.x, (float) orb.centerRel.y, (float) orb.centerRel.z);
                        bfgShader.safeGetUniform("ForwardDir").set((float) orb.forwardDir.x, (float) orb.forwardDir.y, (float) orb.forwardDir.z);
                        bfgShader.safeGetUniform("Radius").set(orb.radius);
                        bfgShader.safeGetUniform("TimeSeconds").set(orb.timeSeconds);
                        bfgShader.safeGetUniform("AgeSeconds").set(0.25F);
                        bfgShader.safeGetUniform("Duration").set(1.50F);
                        bfgShader.safeGetUniform("Seed").set(orb.seed);
                        bfgShader.safeGetUniform("Chaining").set(orb.chaining);
                        bfgShader.safeGetUniform("TintColor").set(orb.r, orb.g, orb.b, 1.0F);

                        if (orb.hasWake) {
                            bfgShader.safeGetUniform("SubMode").set(2);
                            drawBuffer(bfgMeshes.orbWake, bfgShader);
                        }
                        bfgShader.safeGetUniform("SubMode").set(0);
                        drawBuffer(bfgMeshes.plasmaCore, bfgShader);

                        bfgShader.safeGetUniform("SubMode").set(1);
                        drawBuffer(bfgMeshes.coronaArcs, bfgShader);
                    }

                    // 1B. BFG 终极撞击核爆与触须命中过载爆闪
                    for (BurstDraw burst : frame.bursts) {
                        if (burst.kind != OrdnanceVfxMessages.KIND_BFG_DETONATION
                                && burst.kind != OrdnanceVfxMessages.KIND_BFG_TENDRIL_HIT) {
                            continue;
                        }
                        bfgShader.safeGetUniform("Center").set((float) burst.centerRel.x, (float) burst.centerRel.y, (float) burst.centerRel.z);
                        bfgShader.safeGetUniform("ForwardDir").set(0.0F, 0.0F, 1.0F);
                        bfgShader.safeGetUniform("Radius").set(burst.radius);
                        bfgShader.safeGetUniform("TimeSeconds").set(burst.timeSeconds);
                        bfgShader.safeGetUniform("AgeSeconds").set(burst.ageSeconds);
                        bfgShader.safeGetUniform("Duration").set(burst.durationSec);
                        bfgShader.safeGetUniform("Seed").set(burst.seed);
                        bfgShader.safeGetUniform("Chaining").set(1.0F);
                        bfgShader.safeGetUniform("TintColor").set(burst.r, burst.g, burst.b, 1.0F);

                        if (burst.kind == OrdnanceVfxMessages.KIND_BFG_DETONATION) {
                            bfgShader.safeGetUniform("SubMode").set(4);
                            drawBuffer(bfgMeshes.plumeBatch, bfgShader);
                        }
                        bfgShader.safeGetUniform("SubMode").set(3);
                        drawBuffer(bfgMeshes.blastDome, bfgShader);
                    }
                }

                // =============================================================
                // 2. YRM-67 RefinedMissile 科幻战术聚能微导弹爆炸
                // =============================================================
                ShaderInstance missileShader = FDShaderHandler.getMissileBlastShader();
                if (missileShader != null && FDShaderHandler.isMissileBlastShaderLoaded() && missileMeshes != null) {
                    boolean anyMissile = false;
                    for (BurstDraw b : frame.bursts) {
                        if (b.kind == OrdnanceVfxMessages.KIND_MISSILE_BLAST) { anyMissile = true; break; }
                    }
                    if (anyMissile) {
                        int ordTex = mc.getTextureManager().getTexture(MISSILE_TEX).getId();
                        missileShader.setSampler("OrdnanceSampler", ordTex);
                        missileShader.safeGetUniform("ModelViewMat").set(frame.view);
                        missileShader.safeGetUniform("ProjMat").set(frame.projection);
                        missileShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);

                        for (BurstDraw burst : frame.bursts) {
                            if (burst.kind != OrdnanceVfxMessages.KIND_MISSILE_BLAST) continue;
                            missileShader.safeGetUniform("Center").set((float) burst.centerRel.x, (float) burst.centerRel.y, (float) burst.centerRel.z);
                            missileShader.safeGetUniform("Radius").set(burst.radius);
                            missileShader.safeGetUniform("AgeSeconds").set(burst.ageSeconds);
                            missileShader.safeGetUniform("Duration").set(burst.durationSec);
                            missileShader.safeGetUniform("Seed").set(burst.seed);
                            missileShader.safeGetUniform("TintColor").set(burst.r, burst.g, burst.b, 1.0F);

                            // 按深度/遮盖顺序：深炭战术硝烟 -> 切角六角冲击壳 -> 双层八角超压盘 -> 24 枚高速棱锥弹片
                            missileShader.safeGetUniform("SubMode").set(3);
                            missileShader.safeGetUniform("VertsPerCopy").set(missileMeshes.vertsPerSmoke);
                            drawBuffer(missileMeshes.smokeBatch, missileShader);

                            missileShader.safeGetUniform("SubMode").set(0);
                            missileShader.safeGetUniform("VertsPerCopy").set(1200);
                            drawBuffer(missileMeshes.blastShell, missileShader);

                            missileShader.safeGetUniform("SubMode").set(1);
                            missileShader.safeGetUniform("VertsPerCopy").set(96);
                            drawBuffer(missileMeshes.shockDisc, missileShader);

                            missileShader.safeGetUniform("SubMode").set(2);
                            missileShader.safeGetUniform("VertsPerCopy").set(missileMeshes.vertsPerShrapnel);
                            drawBuffer(missileMeshes.shrapnelBatch, missileShader);
                        }
                    }
                }
            } finally {
                VertexBuffer.unbind();
            }
        }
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
        mc.getTextureManager().bindForSetup(BFG_PLASMA_TEX);
        mc.getTextureManager().bindForSetup(BFG_TENDRIL_TEX);
        mc.getTextureManager().bindForSetup(BFG_PLUME_TEX);
        mc.getTextureManager().bindForSetup(BFG_PLUME_NORM_TEX);
        mc.getTextureManager().bindForSetup(MISSILE_TEX);
        texturesPrepared = true;
    }

    private static void ensureGeometry(ResourceManager resources) {
        if (!bfgMeshFailed && bfgMeshes == null) {
            try {
                bfgMeshes = loadBfgMeshes(resources);
            } catch (IOException | RuntimeException error) {
                bfgMeshFailed = true;
                System.err.println("[FantasyDesire] BFG-9000 三维网格加载失败: " + error.getMessage());
            }
        }
        if (!missileMeshFailed && missileMeshes == null) {
            try {
                missileMeshes = loadMissileMeshes(resources);
            } catch (IOException | RuntimeException error) {
                missileMeshFailed = true;
                System.err.println("[FantasyDesire] RefinedMissile 聚能爆炸三维网格加载失败: " + error.getMessage());
            }
        }
    }

    private static BfgMeshes loadBfgMeshes(ResourceManager resources) throws IOException {
        String[] req = {"plasma_core", "corona_arcs", "orb_wake", "blast_dome", "plume_quad"};
        Map<String, List<ObjVert>> groups = readObjGroups(resources, BFG_OBJ, req);
        List<VertexBuffer> allocated = new ArrayList<>();
        try {
            List<ObjVert> plumeVerts = groups.get("plume_quad");
            VertexBuffer b0 = uploadObjVerts(groups.get("plasma_core"), 1); allocated.add(b0);
            VertexBuffer b1 = uploadObjVerts(groups.get("corona_arcs"), 1); allocated.add(b1);
            VertexBuffer b2 = uploadObjVerts(groups.get("orb_wake"), 1); allocated.add(b2);
            VertexBuffer b3 = uploadObjVerts(groups.get("blast_dome"), 1); allocated.add(b3);
            VertexBuffer b4 = uploadObjVerts(plumeVerts, BFG_PLUME_COPIES); allocated.add(b4);
            return new BfgMeshes(b0, b1, b2, b3, b4, plumeVerts.size());
        } catch (RuntimeException err) {
            for (VertexBuffer vbo : allocated) vbo.close();
            throw err;
        }
    }

    private static MissileMeshes loadMissileMeshes(ResourceManager resources) throws IOException {
        String[] req = {"blast_shell", "shock_disc", "shrapnel_unit", "smoke_quad"};
        Map<String, List<ObjVert>> groups = readObjGroups(resources, MISSILE_OBJ, req);
        List<VertexBuffer> allocated = new ArrayList<>();
        try {
            List<ObjVert> shrapVerts = groups.get("shrapnel_unit");
            List<ObjVert> smokeVerts = groups.get("smoke_quad");
            VertexBuffer b0 = uploadObjVerts(groups.get("blast_shell"), 1); allocated.add(b0);
            VertexBuffer b1 = uploadObjVerts(groups.get("shock_disc"), 1); allocated.add(b1);
            VertexBuffer b2 = uploadObjVerts(shrapVerts, MISSILE_SHRAPNEL_COPIES); allocated.add(b2);
            VertexBuffer b3 = uploadObjVerts(smokeVerts, MISSILE_SMOKE_COPIES); allocated.add(b3);
            return new MissileMeshes(b0, b1, b2, shrapVerts.size(), b3, smokeVerts.size());
        } catch (RuntimeException err) {
            for (VertexBuffer vbo : allocated) vbo.close();
            throw err;
        }
    }

    private static Map<String, List<ObjVert>> readObjGroups(
            ResourceManager resources, ResourceLocation location, String[] required) throws IOException {
        List<float[]> positions = new ArrayList<>();
        List<int[]> colors = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        Map<String, List<ObjVert>> groups = new HashMap<>();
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
                        if (parts.length != 4) throw new IOException(location + " 面片必须为三角形");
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
                throw new IOException(location + " 缺少必要子模型组: " + name);
            }
        }
        return groups;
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
