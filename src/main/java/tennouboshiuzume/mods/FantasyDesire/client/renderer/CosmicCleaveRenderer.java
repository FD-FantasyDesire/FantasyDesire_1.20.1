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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.client.particle.CosmicCleaveParticle;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;

import java.util.ArrayList;
import java.util.List;

/** 先用深度测试生成可见投影并集，再在其外轮廓合成星海与边光。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CosmicCleaveRenderer {
    private static final ResourceLocation NEBULA_TEX =
            FantasyDesire.prefix("textures/vfx/starless/starless_nebula_flow.png");
    private static final List<CosmicCleaveParticle> LIVE = new ArrayList<>();
    private static final BufferBuilder MESH = new BufferBuilder(4096);
    private static final CosmicCleaveGeometry GEOMETRY = new CosmicCleaveGeometry();
    private static final long SKY_START = System.nanoTime();
    private static ClientLevel currentLevel;
    private static RenderTarget coverage;
    private static VertexBuffer screenQuad, batch;
    private static boolean nebulaPrepared;
    private static Frame pending;

    private CosmicCleaveRenderer() {
    }

    /** 各种空间裂口共用单调星海动画时钟，单位秒。 */
    public static float skyTimeSeconds() {
        return (float) ((System.nanoTime() - SKY_START) * 1.0E-9);
    }

    /** ParticleEngine 重载会清空粒子队列，同步放弃独立引用与离屏附件。 */
    public static void onShaderReload() {
        LIVE.forEach(CosmicCleaveParticle::remove);
        LIVE.clear();
        pending = null;
        nebulaPrepared = false;
        releaseTargets();
    }

    public static void add(CosmicCleaveParticle particle, ClientLevel level) {
        changeLevel(level);
        LIVE.add(particle);
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL)
            return;
        if (ShaderPackCompat.isRenderingShadowPass())
            return;
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        changeLevel(level);
        ShaderInstance composite = FDShaderHandler.getCosmicCleaveShader();
        ShaderInstance mask = FDShaderHandler.getCosmicCleaveCoverageShader();
        ShaderInstance sparks = FDShaderHandler.getCosmicCleaveSparkShader();
        if (level == null || composite == null || mask == null || sparks == null) {
            pending = null;
            return;
        }
        RenderTarget main = minecraft.getMainRenderTarget();
        boolean shaderPack = ShaderPackCompat.isShaderPackInUse();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            pending = null;
            LIVE.removeIf(p -> !p.isAlive() || !p.belongsTo(level));
            if (LIVE.isEmpty())
                return;
            // AFTER_LEVEL 的 pose stack 是投影栈；在世界阶段保留带晃动的完整视图。
            View view = captureView(event.getProjectionMatrix(), event.getPoseStack().last().pose());
            if (view == null)
                return;
            pending = collect(event, main, view);
            if (pending != null && !shaderPack) {
                // Fabulous 最终透明合成可能清空主深度；原版路径在这里采集。
                try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                    captureDepth(main, pending.bounds);
                }
            }
            return;
        }
        Frame frame = pending;
        pending = null;
        if (frame == null || frame.width != main.width || frame.height != main.height)
            return;
        renderFrame(main, frame, mask, composite, sparks, shaderPack);
    }

    private static void renderFrame(RenderTarget main, Frame frame, ShaderInstance mask,
            ShaderInstance composite, ShaderInstance sparks, boolean shaderPack) {
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            if (shaderPack)
                captureDepth(main, frame.bounds);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.disableCull();
            RenderSystem.disablePolygonOffset();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            ScreenBounds bounds = frame.bounds;
            RenderSystem.enableScissor(bounds.x, bounds.y, bounds.width(), bounds.height());
            boolean hasSurface = false;
            MESH.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (Rift rift : frame.rifts)
                hasSurface |= GEOMETRY.emitSurface(MESH, rift);
            BufferBuilder.RenderedBuffer surface = MESH.end();
            if (hasSurface) {
                coverage.bindWrite(true);
                RenderSystem.clearColor(0, 0, 0, 0);
                RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                // Pass 1A：对世界场景深度只读测试（depthMask=false）+ GL_MAX 并集混合，
                // 彻底消除近处低透明旧切痕啃穿远处满亮度新切痕的合并破洞 P0 Bug！
                RenderSystem.depthMask(false);
                mask.safeGetUniform("ViewProj").set(frame.projection);
                uploadAndDraw(surface, mask);
                // Pass 1B：复用同一已上传 VBO 仅写 24-bit 深度（colorMask=false, depthMask=true），
                // 使外晕与星屑依然享有精准的前景方块与裂口深度遮挡！
                RenderSystem.colorMask(false, false, false, false);
                RenderSystem.depthMask(true);
                draw(batch, mask);
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.depthMask(false);
            } else {
                surface.release();
            }

            main.bindWrite(true);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            if (hasSurface) {
                Minecraft mc = Minecraft.getInstance();
                if (!nebulaPrepared) {
                    mc.getTextureManager().bindForSetup(NEBULA_TEX);
                    nebulaPrepared = true;
                }
                composite.setSampler("CoverageSampler", coverage.getColorTextureId());
                composite.setSampler("VisibilityDepthSampler", coverage.getDepthTextureId());
                composite.setSampler("NebulaSampler", mc.getTextureManager().getTexture(NEBULA_TEX).getId());
                composite.safeGetUniform("CoverageRect").set((float) bounds.x, (float) bounds.y,
                        (float) bounds.right, (float) bounds.top);
                composite.safeGetUniform("InvViewProj").set(frame.inverse);
                composite.safeGetUniform("SkyTime").set(skyTimeSeconds());
                drawQuad(composite);
            }

            MESH.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR_TEX);
            for (Rift rift : frame.rifts)
                GEOMETRY.emitSparks(MESH, rift, frame.projection, frame.width, frame.height);
            BufferBuilder.RenderedBuffer trails = MESH.end();
            if (trails.isEmpty()) {
                trails.release();
            } else {
                // 离屏深度同时包含场景和最近裂口；星屑不会穿过墙或浮在裂口背面。
                sparks.setSampler("VisibilityDepthSampler", coverage.getDepthTextureId());
                uploadAndDraw(trails, sparks);
            }
        }
    }

    private static Frame collect(RenderLevelStageEvent event, RenderTarget main, View view) {
        Vec3 camera = event.getCamera().getPosition().add(view.origin);
        Matrix4f projection = new Matrix4f(view.inverse).invert();
        FrustumIntersection frustum = new FrustumIntersection(projection);
        ScreenBounds all = null;
        List<Rift> rifts = new ArrayList<>();
        for (CosmicCleaveParticle p : LIVE) {
            // 先在 double 世界坐标减去相机，再转 float 给 GPU。
            Vec3 center = p.center.subtract(camera);
            float seconds = p.elapsedSeconds(event.getPartialTick());
            if (!(seconds > 0 && seconds < p.lifetimeSeconds()))
                continue;
            float x = (float) center.x, y = (float) center.y, z = (float) center.z;
            float radius = p.halfLength * 1.25F + 2.6F;
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z))
                continue;
            if (!frustum.testAab(x - radius, y - radius, z - radius, x + radius, y + radius, z + radius))
                continue;
            ScreenBounds bounds = projectedBounds(projection, x, y, z, radius, main.width, main.height);
            if (bounds.width() <= 0 || bounds.height() <= 0)
                continue;
            all = all == null ? bounds : all.union(bounds);
            rifts.add(new Rift(p, center, seconds));
        }
        return all == null ? null : new Frame(main.width, main.height, view.inverse, projection, rifts, all);
    }

    private static ScreenBounds projectedBounds(Matrix4f projection, float x, float y, float z,
            float radius, int width, int height) {
        float minX = 1, minY = 1, maxX = -1, maxY = -1;
        Vector4f clip = new Vector4f();
        for (int corner = 0; corner < 8; corner++) {
            projection.transform(clip.set(x + ((corner & 1) == 0 ? -radius : radius),
                    y + ((corner & 2) == 0 ? -radius : radius), z + ((corner & 4) == 0 ? -radius : radius), 1));
            if (!clip.isFinite() || clip.w <= 1.0E-5F || clip.z < -clip.w)
                return new ScreenBounds(0, 0, width, height);
            minX = Math.min(minX, clip.x / clip.w);
            maxX = Math.max(maxX, clip.x / clip.w);
            minY = Math.min(minY, clip.y / clip.w);
            maxY = Math.max(maxY, clip.y / clip.w);
        }
        // 外扩像素包含合并边界外晕与向外撕扯的不规则裂隙电弧丝留边。
        int pad = 12;
        return new ScreenBounds(Math.max(0, (int) Math.floor((minX * .5F + .5F) * width) - pad),
                Math.max(0, (int) Math.floor((minY * .5F + .5F) * height) - pad),
                Math.min(width, (int) Math.ceil((maxX * .5F + .5F) * width) + pad),
                Math.min(height, (int) Math.ceil((maxY * .5F + .5F) * height) + pad));
    }

    /** 从完整投影视图中求实际透视原点，将行走晃动引入的平移一并计入。 */
    static View captureView(Matrix4f projection, Matrix4f worldView) {
        Matrix4f inverse = new Matrix4f(projection).mul(worldView).invert();
        if (!inverse.isFinite())
            return null;
        Vector4f eye = inverse.transform(new Vector4f(0, 0, 1, 0));
        if (!Float.isFinite(eye.w) || Math.abs(eye.w) < 1.0E-6F)
            return null;
        Vec3 origin = new Vec3(eye.x / eye.w, eye.y / eye.w, eye.z / eye.w);
        inverse = new Matrix4f().translation((float) -origin.x, (float) -origin.y, (float) -origin.z).mul(inverse);
        return inverse.isFinite() ? new View(inverse, origin) : null;
    }

    private static void captureDepth(RenderTarget main, ScreenBounds bounds) {
        RenderSystem.disableScissor();
        if (coverage == null || coverage.isStencilEnabled() != main.isStencilEnabled()) {
            if (coverage != null)
                coverage.destroyBuffers();
            coverage = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            coverage.setFilterMode(GL11.GL_LINEAR);
            if (main.isStencilEnabled())
                coverage.enableStencil();
        } else if (coverage.width != main.width || coverage.height != main.height) {
            coverage.resize(main.width, main.height, Minecraft.ON_OSX);
            coverage.setFilterMode(GL11.GL_LINEAR);
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, coverage.frameBufferId);
        GL30.glBlitFramebuffer(bounds.x, bounds.y, bounds.right, bounds.top,
                bounds.x, bounds.y, bounds.right, bounds.top, GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
    }

    private static void uploadAndDraw(BufferBuilder.RenderedBuffer mesh, ShaderInstance shader) {
        if (batch == null)
            batch = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        batch.bind();
        batch.upload(mesh);
        draw(batch, shader);
    }

    private static void drawQuad(ShaderInstance shader) {
        if (screenQuad == null) {
            screenQuad = new VertexBuffer(VertexBuffer.Usage.STATIC);
            MESH.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            MESH.vertex(-1, -1, 0).uv(0, 0).endVertex();
            MESH.vertex(1, -1, 0).uv(1, 0).endVertex();
            MESH.vertex(1, 1, 0).uv(1, 1).endVertex();
            MESH.vertex(-1, 1, 0).uv(0, 1).endVertex();
            screenQuad.bind();
            screenQuad.upload(MESH.end());
        } else {
            screenQuad.bind();
        }
        draw(screenQuad, shader);
    }

    private static void draw(VertexBuffer mesh, ShaderInstance shader) {
        RenderSystem.setShader(() -> shader);
        try {
            // RenderType 等可改变实际混合状态而不更新缓存，尤其是只剩星屑、跳过遮罩的帧。
            // 让三个 pass 各自应用 JSON 混合；ShaderRenderScope 会恢复调用方缓存和 GL 状态。
            BlendModeAccessor.fantasydesire$setLastApplied(null);
            shader.apply();
            mesh.draw();
        } finally {
            shader.clear();
        }
    }

    private static void changeLevel(ClientLevel level) {
        if (currentLevel != level) {
            currentLevel = level;
            LIVE.clear();
            pending = null;
            releaseTargets();
        }
    }

    private static void releaseTargets() {
        RenderTarget target = coverage;
        VertexBuffer quad = screenQuad, dynamic = batch;
        coverage = null;
        screenQuad = null;
        batch = null;
        Runnable release = () -> {
            if (target != null)
                target.destroyBuffers();
            if (quad != null)
                quad.close();
            if (dynamic != null)
                dynamic.close();
        };
        if (RenderSystem.isOnRenderThread())
            release.run();
        else
            RenderSystem.recordRenderCall(release::run);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        changeLevel(null);
    }

    record Rift(CosmicCleaveParticle particle, Vec3 center, float seconds) {
    }

    private record ScreenBounds(int x, int y, int right, int top) {
        int width() { return right - x; }
        int height() { return top - y; }

        ScreenBounds union(ScreenBounds other) {
            return new ScreenBounds(Math.min(x, other.x), Math.min(y, other.y),
                    Math.max(right, other.right), Math.max(top, other.top));
        }
    }

    record View(Matrix4f inverse, Vec3 origin) {
    }

    private record Frame(int width, int height, Matrix4f inverse, Matrix4f projection, List<Rift> rifts,
                         ScreenBounds bounds) {
    }
}
