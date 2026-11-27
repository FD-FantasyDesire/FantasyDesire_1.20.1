package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.init.FDAttributes;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 虚空强袭实体双层渲染器：
 * <ol>
 *   <li>表面侵蚀层（{@code fd_void_flame}）：保留原有实体皮肤表面的末地虚空侵蚀与回响裂隙，
 *       采集时立即上传至受控池化 {@link VertexBuffer} 消除跨阶段共享 {@code RenderedBuffer} 风险；</li>
 *   <li>全身环绕虚空火焰包裹层（{@code fd_void_flame_aura}）：共享静态烘焙网格 {@code void_flame_wrap.obj}
 *       与 {@code void_flame_wrap.png}，按实体包围盒缩放呈现紫+洋红双色升腾烈焰与飘散火星。</li>
 * </ol>
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class VoidFlameRenderer {
    private static final int MAX_SURFACES_PER_FRAME = 128;
    private static final int MAX_POOLED_VBOS = 64;
    private static final double MAX_AURA_DIST_SQR = 96.0D * 96.0D;

    private static final ResourceLocation WRAP_OBJ =
            FantasyDesire.prefix("models/vfx/starless/void_flame_wrap.obj");
    private static final ResourceLocation WRAP_TEX =
            FantasyDesire.prefix("textures/vfx/starless/void_flame_wrap.png");

    private static final BufferBuilder BUILDER = new BufferBuilder(4096);
    private static final ArrayDeque<Surface> SURFACES = new ArrayDeque<>();
    private static final ArrayDeque<VertexBuffer> VBO_POOL = new ArrayDeque<>();
    private static final Map<Integer, AuraTarget> AURAS = new HashMap<>();
    private static final Map<LivingEntity, VisualState> STATES = new WeakHashMap<>();

    private static ClientLevel currentLevel;
    private static VertexBuffer wrapVbo;
    private static boolean wrapMeshFailed;
    private static boolean wrapTexPrepared;
    private static boolean collecting;
    private static Matrix4f deferredView;
    private static Matrix4f deferredProj;
    private static Vec3 deferredCamera;

    private VoidFlameRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (ShaderPackCompat.isRenderingShadowPass()) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            recycleSurfaces();
            AURAS.clear();
            deferredView = null;
            deferredProj = null;
            deferredCamera = null;
            ClientLevel level = Minecraft.getInstance().level;
            if (currentLevel != level) {
                STATES.clear();
                currentLevel = level;
            }
            collecting = level != null && (FDShaderHandler.isVoidFlameShaderLoaded()
                    || FDShaderHandler.isVoidFlameAuraShaderLoaded());
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            collecting = false;
            if (SURFACES.isEmpty() && AURAS.isEmpty()) return;
            Matrix4f view = new Matrix4f(event.getPoseStack().last().pose());
            Matrix4f proj = new Matrix4f(event.getProjectionMatrix());
            Vec3 camera = event.getCamera().getPosition();
            if (!ShaderPackCompat.isShaderPackInUse()) {
                renderAll(view, proj, camera, false);
            } else {
                deferredView = view;
                deferredProj = proj;
                deferredCamera = camera;
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            collecting = false;
            if (ShaderPackCompat.isShaderPackInUse()
                    && (!SURFACES.isEmpty() || !AURAS.isEmpty())
                    && deferredView != null && deferredProj != null && deferredCamera != null) {
                renderAll(deferredView, deferredProj, deferredCamera, true);
            } else {
                recycleSurfaces();
                AURAS.clear();
            }
            deferredView = null;
            deferredProj = null;
            deferredCamera = null;
        }
    }

    public static <T extends LivingEntity> void capture(T entity, EntityModel<T> model, ResourceLocation texture,
            PoseStack poseStack, int packedLight, float partialTick) {
        if (!collecting || ShaderPackCompat.isRenderingShadowPass()
                || entity.isInvisible() || entity.isRemoved() || entity.level() != currentLevel) {
            return;
        }
        float stacks = positive(FDAttributes.getVoidStrikeStack(entity));
        float damage = positive(FDAttributes.getTotalEchoDamage(entity));
        if (stacks == 0.0F && damage == 0.0F) {
            STATES.remove(entity);
            return;
        }

        double now = entity.tickCount + (double) partialTick;
        VisualState state = STATES.computeIfAbsent(entity, ignored -> new VisualState());
        state.update(stacks, damage, now);

        float timeSec = (float) ((now / 20.0) % 4096.0);
        float seed = (entity.getUUID().hashCode() & 0xFFFF) / 65535.0F;
        Vector4f pulseAges = state.pulseAges(now);
        Vector4f pulses = new Vector4f(state.pulses[0], state.pulses[1], state.pulses[2], state.pulses[3]);

        // 记录全身环绕虚空火焰包裹目标（按实体 ID 去重；死亡侧倒时 8 tick 内平滑熄灭并跳过，避免尸体躺地竖直火柱烧空气）
        float deathFade = (entity.deathTime > 0 || !entity.isAlive())
                ? (1.0F - Mth.clamp((entity.deathTime + partialTick) / 8.0F, 0.0F, 1.0F))
                : 1.0F;
        if (deathFade > 0.01F && FDShaderHandler.isVoidFlameAuraShaderLoaded() && !wrapMeshFailed
                && AURAS.size() < MAX_SURFACES_PER_FRAME) {
            AURAS.putIfAbsent(entity.getId(), new AuraTarget(
                    entity.getPosition(partialTick),
                    Math.max(0.45F, entity.getBbWidth()),
                    Math.max(0.60F, entity.getBbHeight()),
                    timeSec, seed, state.voidStrength * deathFade, state.echoStrength * deathFade, pulseAges, pulses));
        }

        // 采集实体表面虚空侵蚀网格（立即上传池化 VBO 消费 CPU 缓冲）
        if (!FDShaderHandler.isVoidFlameShaderLoaded() || SURFACES.size() >= MAX_SURFACES_PER_FRAME) {
            return;
        }
        Matrix4f root = poseStack.last().pose();
        float determinant = root.determinant();
        if (!Float.isFinite(determinant) || Math.abs(determinant) < 1.0E-8F) {
            return;
        }

        BUILDER.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        BufferBuilder.RenderedBuffer mesh;
        try {
            model.renderToBuffer(poseStack, BUILDER, packedLight, OverlayTexture.NO_OVERLAY,
                    1.0F, 1.0F, 1.0F, 1.0F);
        } catch (RuntimeException exception) {
            mesh = BUILDER.endOrDiscardIfEmpty();
            if (mesh != null) {
                mesh.release();
            }
            throw exception;
        }
        mesh = BUILDER.endOrDiscardIfEmpty();
        if (mesh == null) {
            return;
        }

        int oldVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int oldArrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        VertexBuffer vbo = VBO_POOL.pollFirst();
        if (vbo == null) {
            vbo = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        }
        try {
            vbo.bind();
            vbo.upload(mesh);
            SURFACES.addLast(new Surface(vbo, texture, new Matrix4f(root).invert(),
                    new Matrix4f(RenderSystem.getModelViewMatrix()), new Matrix4f(RenderSystem.getProjectionMatrix()),
                    timeSec, seed, state.voidStrength, state.echoStrength, pulseAges, pulses));
        } catch (RuntimeException | Error error) {
            vbo.close();
            throw error;
        } finally {
            BufferUploader.invalidate();
            GlStateManager._glBindVertexArray(oldVao);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, oldArrayBuffer);
        }
    }

    private static void renderAll(Matrix4f view, Matrix4f proj, Vec3 camera, boolean bindMainViewport) {
        Minecraft minecraft = Minecraft.getInstance();
        // 统一冲刷原版延迟提交的实体与盔甲批次，保证实体表面侵蚀与环绕火焰深度准确。
        minecraft.renderBuffers().bufferSource().endBatch();

        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            minecraft.getMainRenderTarget().bindWrite(bindMainViewport);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            // 1. 保留原有的实体表面虚空侵蚀与回响裂隙（fd_void_flame）
            renderSurfacesPass();

            // 2. 全身环绕升腾紫+洋红双色虚空火焰包裹（fd_void_flame_aura）
            renderAuraWrapPass(minecraft, view, proj, camera);
        } finally {
            recycleSurfaces();
            AURAS.clear();
            VertexBuffer.unbind();
        }
    }

    private static void renderSurfacesPass() {
        if (SURFACES.isEmpty()) return;
        ShaderInstance shader = FDShaderHandler.getVoidFlameShader();
        if (!FDShaderHandler.isVoidFlameShaderLoaded() || shader == null) {
            recycleSurfaces();
            return;
        }
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(-1.0F, -1.0F);
        try {
            while (!SURFACES.isEmpty()) {
                Surface surface = SURFACES.removeFirst();
                try {
                    RenderSystem.setShaderTexture(0, surface.texture());
                    shader.safeGetUniform("EffectLocalMat").set(surface.localMatrix());
                    shader.safeGetUniform("EffectTime").set(surface.time());
                    shader.safeGetUniform("EffectSeed").set(surface.seed());
                    shader.safeGetUniform("VoidStrength").set(surface.voidStrength());
                    shader.safeGetUniform("EchoStrength").set(surface.echoStrength());
                    shader.safeGetUniform("EchoPulseAges").set(surface.pulseAges());
                    shader.safeGetUniform("EchoPulses").set(surface.pulses());
                    BlendModeAccessor.fantasydesire$setLastApplied(null);
                    surface.vbo().bind();
                    surface.vbo().drawWithShader(surface.modelView(), surface.projection(), shader);
                } finally {
                    returnVbo(surface.vbo());
                }
            }
        } finally {
            RenderSystem.polygonOffset(0.0F, 0.0F);
            RenderSystem.disablePolygonOffset();
        }
    }

    private static void renderAuraWrapPass(Minecraft mc, Matrix4f view, Matrix4f proj, Vec3 camera) {
        if (AURAS.isEmpty() || !FDShaderHandler.isVoidFlameAuraShaderLoaded() || wrapMeshFailed) return;
        if (!view.isFinite() || !proj.isFinite()) return;
        ShaderInstance auraShader = FDShaderHandler.getVoidFlameAuraShader();
        if (auraShader == null) return;

        ensureWrapResources(mc);
        if (wrapVbo == null) return;

        List<AuraTarget> sorted = new ArrayList<>(AURAS.size());
        for (AuraTarget t : AURAS.values()) {
            if (t.feetPos.distanceToSqr(camera) <= MAX_AURA_DIST_SQR) {
                sorted.add(t);
            }
        }
        if (sorted.isEmpty()) return;
        if (sorted.size() > 1) {
            sorted.sort(Comparator.comparingDouble((AuraTarget t) -> t.feetPos.distanceToSqr(camera)).reversed());
        }

        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();

        int flameTexId = mc.getTextureManager().getTexture(WRAP_TEX).getId();
        auraShader.setSampler("FlameSampler", flameTexId);
        auraShader.safeGetUniform("ModelViewMat").set(view);
        auraShader.safeGetUniform("ProjMat").set(proj);
        auraShader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);

        wrapVbo.bind();
        for (AuraTarget target : sorted) {
            Vec3 rel = target.feetPos.subtract(camera);
            auraShader.safeGetUniform("Center").set((float) rel.x, (float) rel.y, (float) rel.z);
            auraShader.safeGetUniform("EntitySize").set(target.width, target.height);
            auraShader.safeGetUniform("EffectTime").set(target.time);
            auraShader.safeGetUniform("EffectSeed").set(target.seed);
            auraShader.safeGetUniform("VoidStrength").set(target.voidStrength);
            auraShader.safeGetUniform("EchoStrength").set(target.echoStrength);
            auraShader.safeGetUniform("EchoPulseAges").set(target.pulseAges);
            auraShader.safeGetUniform("EchoPulses").set(target.pulses);
            BlendModeAccessor.fantasydesire$setLastApplied(null);
            auraShader.apply();
            try {
                wrapVbo.draw();
            } finally {
                auraShader.clear();
            }
        }
    }

    private static void ensureWrapResources(Minecraft mc) {
        if (!wrapTexPrepared) {
            mc.getTextureManager().bindForSetup(WRAP_TEX);
            wrapTexPrepared = true;
        }
        if (wrapVbo == null && !wrapMeshFailed) {
            try {
                wrapVbo = loadWrapObj(mc.getResourceManager());
            } catch (IOException | RuntimeException error) {
                wrapMeshFailed = true;
                System.err.println("[FantasyDesire] 虚空火焰包裹三维网格加载失败: " + error.getMessage());
            }
        }
    }

    private static VertexBuffer loadWrapObj(ResourceManager resources) throws IOException {
        List<float[]> positions = new ArrayList<>();
        List<int[]> colors = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        List<int[]> faceIndices = new ArrayList<>();

        try (BufferedReader reader = resources.openAsReader(WRAP_OBJ)) {
            for (String raw; (raw = reader.readLine()) != null; ) {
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
                    case "f" -> {
                        if (parts.length != 4) throw new IOException(WRAP_OBJ + " 面片必须为三角形");
                        for (int k = 1; k <= 3; k++) {
                            String[] idx = parts[k].split("/");
                            int vi = Integer.parseInt(idx[0]) - 1;
                            int ti = Integer.parseInt(idx[1]) - 1;
                            int ni = idx.length > 2 && !idx[2].isEmpty() ? Integer.parseInt(idx[2]) - 1 : -1;
                            faceIndices.add(new int[]{vi, ti, ni});
                        }
                    }
                    default -> { }
                }
            }
        }
        if (faceIndices.isEmpty()) {
            throw new IOException(WRAP_OBJ + " 未包含任何三角形");
        }
        BufferBuilder builder = new BufferBuilder(faceIndices.size() * 28);
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        for (int[] idx : faceIndices) {
            float[] p = positions.get(idx[0]);
            int[] c = colors.get(idx[0]);
            float[] uv = uvs.get(idx[1]);
            float[] n = idx[2] >= 0 ? normals.get(idx[2]) : new float[]{0.0F, 1.0F, 0.0F};
            builder.vertex(p[0], p[1], p[2])
                    .uv(uv[0], uv[1])
                    .color(c[0], c[1], c[2], c[3])
                    .normal(n[0], n[1], n[2])
                    .endVertex();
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

    private static float positive(float value) {
        return Float.isFinite(value) ? Math.max(0.0F, value) : 0.0F;
    }

    private static void returnVbo(VertexBuffer vbo) {
        if (vbo == null) return;
        if (VBO_POOL.size() < MAX_POOLED_VBOS) {
            VBO_POOL.addLast(vbo);
        } else {
            vbo.close();
        }
    }

    private static void recycleSurfaces() {
        while (!SURFACES.isEmpty()) {
            returnVbo(SURFACES.removeFirst().vbo());
        }
    }

    /** 资源重载（F3+T）时安全释放池化 VBO 与火焰包裹网格。 */
    public static void onShaderReload() {
        collecting = false;
        wrapTexPrepared = false;
        wrapMeshFailed = false;
        deferredView = null;
        deferredProj = null;
        deferredCamera = null;
        AURAS.clear();
        disposeAllBuffers(false);
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        collecting = false;
        wrapTexPrepared = false;
        wrapMeshFailed = false;
        deferredView = null;
        deferredProj = null;
        deferredCamera = null;
        AURAS.clear();
        disposeAllBuffers(true);
    }

    private static void disposeAllBuffers(boolean clearStates) {
        ArrayDeque<VertexBuffer> toClose = new ArrayDeque<>();
        while (!SURFACES.isEmpty()) {
            toClose.addLast(SURFACES.removeFirst().vbo());
        }
        while (!VBO_POOL.isEmpty()) {
            toClose.addLast(VBO_POOL.removeFirst());
        }
        VertexBuffer oldWrap = wrapVbo;
        wrapVbo = null;
        if (oldWrap != null) {
            toClose.addLast(oldWrap);
        }
        if (clearStates) {
            STATES.clear();
            currentLevel = null;
        }
        if (toClose.isEmpty()) return;
        Runnable cleanup = () -> {
            while (!toClose.isEmpty()) {
                toClose.removeFirst().close();
            }
        };
        if (RenderSystem.isOnRenderThread()) {
            cleanup.run();
        } else {
            RenderSystem.recordRenderCall(cleanup::run);
        }
    }

    private record Surface(VertexBuffer vbo, ResourceLocation texture, Matrix4f localMatrix,
            Matrix4f modelView, Matrix4f projection, float time, float seed, float voidStrength, float echoStrength,
            Vector4f pulseAges, Vector4f pulses) {
    }

    private record AuraTarget(Vec3 feetPos, float width, float height, float time, float seed,
            float voidStrength, float echoStrength, Vector4f pulseAges, Vector4f pulses) {
    }

    private static final class VisualState {
        private double previousTime = -1.0;
        private final double[] pulseTimes = { -100.0, -100.0, -100.0, -100.0 };
        private final float[] pulses = new float[4];
        private int nextPulse;
        private float previousDamage;
        private float voidStrength;
        private float echoStrength;

        private void update(float stacks, float damage, double now) {
            // 时间用实体 tick + partialTick；平滑与帧率无关，暂停时不推进。
            float elapsed = previousTime < 0.0 ? 1.0F : (float) Math.max(0.0, now - previousTime);
            float blend = 1.0F - (float) Math.exp(-elapsed / 2.5F);
            float targetVoid = (float) Math.sqrt(Math.min(stacks / 50.0F, 1.0F));
            // 低伤害也可见，超过 1000 后仍能增长；不修改服务端伤害值。
            float targetEcho = damage / (damage + 120.0F);
            voidStrength = stacks == 0.0F ? 0.0F : Mth.lerp(blend, voidStrength, targetVoid);
            echoStrength = damage == 0.0F ? 0.0F : Mth.lerp(blend, echoStrength, targetEcho);
            if (damage > previousDamage) {
                float pulse = 0.35F + 0.65F * (float) Math.sqrt((damage - previousDamage) / (damage + 16.0F));
                int previousPulse = (nextPulse + 3) % 4;
                // 高频命中合并进最近的波，不重置传播位置；四道波最多同时覆盖 1.2 秒。
                if (now - pulseTimes[previousPulse] < 6.0) {
                    pulses[previousPulse] = Math.min(1.0F, pulses[previousPulse] + pulse * 0.5F);
                } else {
                    pulseTimes[nextPulse] = now;
                    pulses[nextPulse] = pulse;
                    nextPulse = (nextPulse + 1) % 4;
                }
            } else if (damage == 0.0F) {
                for (int i = 0; i < 4; ++i) {
                    pulses[i] = 0.0F;
                    pulseTimes[i] = -100.0;
                }
            }
            previousTime = now;
            previousDamage = damage;
        }

        private Vector4f pulseAges(double now) {
            // 每道波的年龄以秒上传，着色器在 1.2 秒后严格清除贡献。
            return new Vector4f(pulseAge(now, 0), pulseAge(now, 1), pulseAge(now, 2), pulseAge(now, 3));
        }

        private float pulseAge(double now, int index) {
            return (float) Math.min(2.0, Math.max(0.0, (now - pulseTimes[index]) / 20.0));
        }
    }
}
