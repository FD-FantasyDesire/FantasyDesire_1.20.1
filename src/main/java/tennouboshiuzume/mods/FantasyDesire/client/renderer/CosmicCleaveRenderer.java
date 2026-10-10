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
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.BufferUtils;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.client.particle.CosmicCleaveParticle;

import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.nio.ByteBuffer;

/** 屏幕射线求所有裂口的并集，玩家视点揭示唯一星海，避免交叉处重复叠加。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CosmicCleaveRenderer {
    // 只限制单次 uniform 上传，不限制存活数量或同一画面的并集实例数。
    private static final int UPLOAD_BATCH_SIZE = 32;
    static final int TILE_SIZE = 64;
    private static final int DATA_WIDTH = 99;
    private static final BufferBuilder QUAD_BUILDER = new BufferBuilder(256);
    private static final List<CosmicCleaveParticle> LIVE = new ArrayList<>();
    private static final long SKY_START = System.nanoTime();
    /** 各种空间裂口共用单调星海动画时钟，单位秒。 */
    public static float skyTimeSeconds() { return (float) ((System.nanoTime() - SKY_START) * 1.0E-9); }
    private static ClientLevel currentLevel;
    private static RenderTarget depthCopy, colorCopy, leakData, riftMask;
    private static VertexBuffer screenQuad;
    private static int[] tileMasks;
    private static ByteBuffer tilePixels;
    private static Frame pending;

    private CosmicCleaveRenderer() {
    }

    /** ParticleEngine 重载会直接清空粒子队列，因此同步释放独立实例引用。 */
    public static void onShaderReload() {
        LIVE.forEach(CosmicCleaveParticle::remove);
        LIVE.clear();
        pending = null;
        releaseTargets();
    }

    public static void add(CosmicCleaveParticle particle, ClientLevel level) {
        changeLevel(level);
        LIVE.removeIf(p -> !p.isAlive());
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
        if (level == null || !FDShaderHandler.isCosmicCleaveShaderLoaded()
                || !FDShaderHandler.isCosmicCleaveDataShaderLoaded()) {
            pending = null;
            return;
        }
        RenderTarget main = minecraft.getMainRenderTarget();
        boolean shaderPack = ShaderPackCompat.isShaderPackInUse();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            pending = null;
            if (LIVE.isEmpty())
                return;
            // AFTER_LEVEL 的 pose stack 是投影栈；在世界阶段保存真正的视图，避免晚期全局状态变化。
            View view = captureView(event.getProjectionMatrix(), event.getPoseStack().last().pose());
            if (view == null)
                return;
            List<Rift> rifts = collect(event, level, view.origin);
            if (rifts.isEmpty())
                return;
            ScreenBounds bounds = screenBounds(view.inverse, rifts, main.width, main.height);
            if (bounds.empty())
                return;
            // Fabulous 最终透明合成可能清空主深度，原版提前保留；光影在最终合成后采集。
            if (!shaderPack) {
                try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                    captureDepth(main);
                }
            }
            pending = new Frame(level, main.width, main.height,
                    view.inverse, rifts, bounds);
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL)
            return;
        Frame frame = pending;
        pending = null;
        if (frame == null || frame.level != level || frame.width != main.width || frame.height != main.height)
            return;
        // 数量较少时保持无分页寻址的原有程序；32 是性能分支阈值，不是渲染上限。
        ShaderInstance shader = frame.rifts.size() <= UPLOAD_BATCH_SIZE
                && FDShaderHandler.isCosmicCleaveFastShaderLoaded()
                        ? FDShaderHandler.getCosmicCleaveFastShader()
                        : FDShaderHandler.getCosmicCleaveShader();
        if (shader == null)
            return;
        renderFrame(main, frame, shader, shaderPack);
    }

    private static void renderFrame(RenderTarget main, Frame frame, ShaderInstance shader, boolean shaderPack) {
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            if (shaderPack)
                captureDepth(main);
            RenderSystem.colorMask(true, true, true, true);
            colorCopy = ensureColor(colorCopy, main);
            copyColor(main, colorCopy);
            renderLeakData(frame, shader);
            boolean masked = uploadRiftMask(frame);
            main.bindWrite(true);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setShader(() -> shader);
            shader.setSampler("SceneSampler", colorCopy.getColorTextureId());
            shader.setSampler("DepthSampler", depthCopy.getDepthTextureId());
            shader.setSampler("LeakSampler", leakData.getColorTextureId());
            shader.setSampler("RiftMaskSampler", masked ? riftMask.getColorTextureId() : colorCopy.getColorTextureId());
            shader.safeGetUniform("UseRiftMask").set(masked ? 1 : 0);
            shader.safeGetUniform("InvViewProj").set(frame.inverse);
            shader.safeGetUniform("CameraPosition").set(0F, 0F, 0F);
            shader.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
            // 实际游戏秒数：几何阶段单独限时，星屑按 20 Hz 出生，EffectTime 固定为零。
            shader.safeGetUniform("EffectTime").set(0F);
            // 公共单调秒时钟，生成技能、切维度及 F3+T 都不重置天空动画。
            shader.safeGetUniform("SkyTime").set(skyTimeSeconds());
            shader.safeGetUniform("RepeatPreview").set(0);
            shader.safeGetUniform("ReverseOrder").set(0);
            shader.safeGetUniform("InstanceCount").set(frame.rifts.size());
            ScreenBounds bounds = frame.bounds;
            RenderSystem.enableScissor(bounds.x, bounds.y, bounds.width, bounds.height);
            draw(shader);
        }
    }

    private static void renderLeakData(Frame frame, ShaderInstance mainShader) {
        ShaderInstance shader = FDShaderHandler.getCosmicCleaveDataShader();
        int count = frame.rifts.size();
        int maxSize = RenderSystem.maxSupportedTextureSize();
        int rows = UPLOAD_BATCH_SIZE;
        while (rows < count && rows < maxSize)
            rows = Math.min(rows * 2, maxSize);
        // 一页填满设备支持的行数后横向继续；没有软件实例上限。
        int pages = (count - 1) / rows + 1;
        int width = Math.multiplyExact(DATA_WIDTH, pages);
        if (leakData == null || leakData.width < width || leakData.height < rows) {
            if (leakData != null)
                leakData.destroyBuffers();
            leakData = new TextureTarget(width, rows, false, Minecraft.ON_OSX);
            RenderSystem.bindTexture(leakData.getColorTextureId());
            // 不用半精度：相机相对坐标和短尾迹仍须保持完整 float 精度。
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, width, rows, 0,
                    GL11.GL_RGBA, GL11.GL_FLOAT, (java.nio.ByteBuffer) null);
        }
        leakData.bindWrite(true);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.setShader(() -> shader);
        shader.safeGetUniform("CameraPosition").set(0F, 0F, 0F);
        shader.safeGetUniform("EffectTime").set(0F);
        shader.safeGetUniform("RepeatPreview").set(0);
        shader.safeGetUniform("DataRows").set(leakData.height);
        // 主 shader 的资源包参数同时应用到数据预计算，避免强度开关不一致。
        var strength = mainShader.getUniform("LeakStrength");
        shader.safeGetUniform("LeakStrength").set(strength == null ? 1F : strength.getFloatBuffer().get(0));
        var skySeed = mainShader.getUniform("Seed");
        shader.safeGetUniform("Seed").set(skySeed == null ? 17F : skySeed.getFloatBuffer().get(0));
        for (int offset = 0; offset < count;) {
            int page = offset / leakData.height;
            int row = offset % leakData.height;
            int batchSize = Math.min(Math.min(UPLOAD_BATCH_SIZE, count - offset), leakData.height - row);
            shader.safeGetUniform("InstanceOffset").set(offset);
            shader.safeGetUniform("InstanceCount").set(batchSize);
            for (int i = 0; i < batchSize; i++) {
                Rift rift = frame.rifts.get(offset + i);
                shader.safeGetUniform("Rift" + i).set(rift.shape);
                int color = rift.color;
                shader.safeGetUniform("RiftColor" + i).set(((color >> 16) & 255) / 255F,
                        ((color >> 8) & 255) / 255F, (color & 255) / 255F);
            }
            RenderSystem.viewport(page * DATA_WIDTH, row, DATA_WIDTH, batchSize);
            draw(shader);
            offset += batchSize;
        }
    }

    /** 每 32 道增加一层位掩码；总数增长不改变每个字的编码，也不截断新增实例。 */
    private static boolean uploadRiftMask(Frame frame) {
        int columns = (frame.width + TILE_SIZE - 1) / TILE_SIZE;
        int rows = Math.multiplyExact((frame.height + TILE_SIZE - 1) / TILE_SIZE,
                (frame.rifts.size() - 1) / 32 + 1);
        // 极大量实例超出掩码纹理尺寸时使用全候选路径，仍绘制所有实例。
        int maxSize = RenderSystem.maxSupportedTextureSize();
        if (columns > maxSize || rows > maxSize)
            return false;
        if (riftMask == null || riftMask.width != columns || riftMask.height != rows) {
            if (riftMask != null)
                riftMask.destroyBuffers();
            riftMask = new TextureTarget(columns, rows, false, Minecraft.ON_OSX);
            tileMasks = new int[columns * rows];
            tilePixels = BufferUtils.createByteBuffer(tileMasks.length * 4);
        }
        fillTileMasks(tileMasks, frame.inverse, frame.rifts, frame.width, frame.height);
        tilePixels.clear();
        for (int bits : tileMasks) {
            tilePixels.put((byte) bits).put((byte) (bits >>> 8))
                    .put((byte) (bits >>> 16)).put((byte) (bits >>> 24));
        }
        tilePixels.flip();
        uploadMaskPixels(riftMask, tilePixels);
        return true;
    }

    /** NativeImage 部分纹理上传会保留 row/skip 状态，不能将其套到紧密排列的掩码上。 */
    static void uploadMaskPixels(RenderTarget target, ByteBuffer pixels) {
        int alignment = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        int rowLength = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        int skipRows = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
        int skipPixels = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
        int unpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        try {
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            RenderSystem.bindTexture(target.getColorTextureId());
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, target.width, target.height,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        } finally {
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, alignment);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, rowLength);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, skipRows);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, skipPixels);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
        }
    }

    static void fillTileMasks(int[] masks, Matrix4f inverse, List<Rift> rifts, int width, int height) {
        Arrays.fill(masks, 0);
        int columns = (width + TILE_SIZE - 1) / TILE_SIZE;
        int tilesPerWord = columns * ((height + TILE_SIZE - 1) / TILE_SIZE);
        Matrix4f projection = new Matrix4f(inverse).invert();
        for (int i = 0; i < rifts.size(); i++) {
            ScreenBounds bounds = projectedBounds(projection, List.of(rifts.get(i)), width, height);
            if (bounds.empty())
                continue;
            int right = (bounds.x + bounds.width - 1) / TILE_SIZE;
            int top = (bounds.y + bounds.height - 1) / TILE_SIZE;
            for (int y = bounds.y / TILE_SIZE; y <= top; y++)
                for (int x = bounds.x / TILE_SIZE; x <= right; x++)
                    masks[(i / 32) * tilesPerWord + y * columns + x] |= 1 << (i % 32);
        }
    }

    /** 保守投影包围范围；跨近裁面或镜头在范围内时回退全屏，避免裁掉近景。 */
    static ScreenBounds screenBounds(Matrix4f inverse, List<Rift> rifts, int width, int height) {
        Matrix4f projection = new Matrix4f(inverse).invert();
        return projectedBounds(projection, rifts, width, height);
    }

    private static ScreenBounds projectedBounds(Matrix4f projection, List<Rift> rifts, int width, int height) {
        float minX = 1, minY = 1, maxX = -1, maxY = -1;
        for (Rift rift : rifts) {
            Matrix4f shape = rift.shape;
            float age = -shape.m03();
            float duration = shape.m32() > 0 ? shape.m32() : 2.9F;
            if (age <= 0 || age >= duration)
                continue;
            // 与 shader 星屑整簇粗剔除球相同；覆盖完整光晕及三维裂口包围体。
            float radius = shape.m13() + 2F;
            for (int corner = 0; corner < 8; corner++) {
                Vector4f clip = projection.transform(new Vector4f(shape.m00() + ((corner & 1) == 0 ? -radius : radius),
                        shape.m01() + ((corner & 2) == 0 ? -radius : radius),
                        shape.m02() + ((corner & 4) == 0 ? -radius : radius), 1));
                if (!Float.isFinite(clip.w) || clip.w <= 1.0E-5F || clip.z < -clip.w)
                    return new ScreenBounds(0, 0, width, height);
                float x = clip.x / clip.w, y = clip.y / clip.w;
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
            }
        }
        // 对齐像素并外扩两像素，保留导数 quad 与轮廓抗锯齿。
        int x = Math.max(0, (int) Math.floor((minX * .5F + .5F) * width) - 2);
        int y = Math.max(0, (int) Math.floor((minY * .5F + .5F) * height) - 2);
        int right = Math.min(width, (int) Math.ceil((maxX * .5F + .5F) * width) + 2);
        int top = Math.min(height, (int) Math.ceil((maxY * .5F + .5F) * height) + 2);
        return new ScreenBounds(x, y, Math.max(0, right - x), Math.max(0, top - y));
    }

    /** 从完整投影视图中求实际透视原点，将行走晃动引入的平移一并计入。 */
    static View captureView(Matrix4f projection, Matrix4f worldView) {
        Matrix4f inverse = new Matrix4f(projection).mul(worldView).invert();
        if (!inverse.isFinite())
            return null;
        // 透视中心的裁剪坐标满足 x=y=w=0；逆变换得到相机相对世界坐标中的有效眼点。
        Vector4f eye = inverse.transform(new Vector4f(0, 0, 1, 0));
        if (!Float.isFinite(eye.w) || Math.abs(eye.w) < 1.0E-6F)
            return null;
        Vec3 origin = new Vec3(eye.x / eye.w, eye.y / eye.w, eye.z / eye.w);
        // shader 仍从零点追踪：逆矩阵与裂口中心必须一起减去同一个有效眼点。
        inverse = new Matrix4f().translation((float) -origin.x, (float) -origin.y, (float) -origin.z).mul(inverse);
        return inverse.isFinite() ? new View(inverse, origin) : null;
    }

    private static void captureDepth(RenderTarget main) {
        RenderSystem.disableScissor();
        depthCopy = ensureDepth(depthCopy, main);
        depthCopy.copyDepthFrom(main);
    }

    private static List<Rift> collect(RenderLevelStageEvent event, ClientLevel level, Vec3 rayOrigin) {
        LIVE.removeIf(p -> !p.isAlive() || !p.belongsTo(level));
        Vec3 camera = event.getCamera().getPosition();
        List<Rift> rifts = new ArrayList<>();
        for (CosmicCleaveParticle p : LIVE) {
            Vec3 relative = p.center.subtract(camera);
            relative = relative.subtract(rayOrigin);
            Vec3 normal = p.normal;
            // 世界 double 先减相机，再转 float，接近世界边界也不会损失裂口的细节精度。
            Matrix4f shape = new Matrix4f().zero()
                    .m00((float) relative.x).m01((float) relative.y).m02((float) relative.z)
                    .m03(-p.elapsedSeconds(event.getPartialTick()))
                    .m10((float) p.axis.x).m11((float) p.axis.y).m12((float) p.axis.z).m13(p.halfLength)
                    .m20((float) normal.x).m21((float) normal.y).m22((float) normal.z).m23(p.halfWidth)
                    .m30(p.halfThickness).m31(p.seed).m32(p.options.lifetime * 0.05F);
            rifts.add(new Rift(shape, p.options.edgeColor));
        }
        return rifts;
    }

    private static RenderTarget ensureDepth(RenderTarget target, RenderTarget main) {
        if (target == null || target.isStencilEnabled() != main.isStencilEnabled()) {
            if (target != null)
                target.destroyBuffers();
            target = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled())
                target.enableStencil();
        } else if (target.width != main.width || target.height != main.height) {
            target.resize(main.width, main.height, Minecraft.ON_OSX);
        }
        return target;
    }

    private static RenderTarget ensureColor(RenderTarget target, RenderTarget main) {
        if (target == null)
            target = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        else if (target.width != main.width || target.height != main.height)
            target.resize(main.width, main.height, Minecraft.ON_OSX);
        return target;
    }

    private static void copyColor(RenderTarget main, RenderTarget copy) {
        // 读取独立颜色快照，绝不采样正在写入的主目标；blit 显式处理 scissor。
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        try {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
            GL30.glBlitFramebuffer(0, 0, main.width, main.height, 0, 0, copy.width, copy.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        } finally {
            if (scissor)
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
        }
    }

    /** POST_WORLD 使用独立且不再改写的网格，不借用原版即时缓冲或自动 uniform 上传。 */
    private static void draw(ShaderInstance shader) {
        if (screenQuad == null) {
            screenQuad = new VertexBuffer(VertexBuffer.Usage.STATIC);
            BufferBuilder builder = QUAD_BUILDER;
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            builder.vertex(-1, -1, 0).uv(0, 0).endVertex();
            builder.vertex(1, -1, 0).uv(1, 0).endVertex();
            builder.vertex(1, 1, 0).uv(1, 1).endVertex();
            builder.vertex(-1, 1, 0).uv(0, 1).endVertex();
            screenQuad.bind();
            screenQuad.upload(builder.end());
        } else {
            screenQuad.bind();
        }
        try {
            // ScreenSize、viewport 和采样器完全由当前 pass 决定，不能被窗口尺寸覆盖。
            shader.apply();
            screenQuad.draw();
        } finally {
            shader.clear();
        }
    }

    private static void changeLevel(ClientLevel level) {
        if (currentLevel == level)
            return;
        currentLevel = level;
        LIVE.clear();
        pending = null;
        releaseTargets();
    }

    private static void releaseTargets() {
        RenderTarget depth = depthCopy, color = colorCopy, data = leakData, mask = riftMask;
        VertexBuffer quad = screenQuad;
        depthCopy = null;
        colorCopy = null;
        leakData = null;
        riftMask = null;
        screenQuad = null;
        tileMasks = null;
        tilePixels = null;
        Runnable release = () -> {
            if (depth != null)
                depth.destroyBuffers();
            if (color != null)
                color.destroyBuffers();
            if (data != null)
                data.destroyBuffers();
            if (mask != null)
                mask.destroyBuffers();
            if (quad != null)
                quad.close();
        };
        if (RenderSystem.isOnRenderThread())
            release.run();
        else
            RenderSystem.recordRenderCall(release::run);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        currentLevel = null;
        LIVE.clear();
        pending = null;
        releaseTargets();
    }

    record Rift(Matrix4f shape, int color) {
    }

    record ScreenBounds(int x, int y, int width, int height) {
        boolean empty() {
            return width == 0 || height == 0;
        }
    }

    record View(Matrix4f inverse, Vec3 origin) {
    }

    private record Frame(ClientLevel level, int width, int height, Matrix4f inverse, List<Rift> rifts,
            ScreenBounds bounds) {
    }
}
