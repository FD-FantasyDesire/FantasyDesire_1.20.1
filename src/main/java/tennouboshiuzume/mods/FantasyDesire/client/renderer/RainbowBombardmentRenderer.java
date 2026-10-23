package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import java.util.*;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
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
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.network.RainbowBombardmentMessage;
import tennouboshiuzume.mods.FantasyDesire.network.RainbowBombardmentMessage.Strike;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.RainbowBombardmentTiming;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.RainbowBeamMotion;

/** 原型的有限体积与六顶点线带，共用半分辨率 HDR 发光附件，最终只合成一次。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class RainbowBombardmentRenderer {
    private static final Map<UUID, RainbowBombardmentMessage> LATEST = new HashMap<>();
    private static final Map<UUID, Map<Integer, RainbowBeamMotion.Follower>> MOTIONS = new HashMap<>();
    private static ClientLevel currentLevel;
    private static RenderTarget depthCopy, light;
    private static VertexBuffer screen, filaments;
    private static Frame pending;
    private record Beam(Strike strike, float seconds, float animationSeconds) { }
    private record Frame(ClientLevel level, int width, int height, Matrix4f inverse, Vec3 origin, List<Beam> beams) { }
    private RainbowBombardmentRenderer() { }

    public static void accept(RainbowBombardmentMessage m) {
        ClientLevel level = Minecraft.getInstance().level; changeLevel(level);
        if (level == null || !m.dimension().equals(level.dimension().location())) return;
        long now = level.getGameTime();
        if (m.tick() > now + 40 || now >= m.start() + 240
                || !m.cancelled() && now >= m.start() + RainbowBombardmentTiming.DURATION) return;
        RainbowBombardmentMessage old = LATEST.get(m.owner());
        if (old != null && (m.generation() < old.generation()
                || m.generation() == old.generation() && (!m.castId().equals(old.castId())
                        || old.cancelled() || m.revision() <= old.revision() || m.tick() < old.tick()))) return;
        if (LATEST.size() >= 128 && old == null) return;
        if (old == null || old.generation() != m.generation() || m.cancelled()) MOTIONS.remove(m.owner());
        if (!m.cancelled()) {
            double received = now + Minecraft.getInstance().getFrameTime();
            Map<Integer, RainbowBeamMotion.Follower> motions = MOTIONS.computeIfAbsent(m.owner(), ignored -> new HashMap<>());
            Set<Integer> live = new HashSet<>();
            for (Strike strike : m.strikes()) {
                live.add(strike.id());
                var motion = motions.computeIfAbsent(strike.id(), ignored -> new RainbowBeamMotion.Follower(strike.target(), received));
                motion.retarget(strike.target(), received);
            }
            motions.keySet().retainAll(live);
        }
        LATEST.put(m.owner(), m);
    }
    private static void changeLevel(ClientLevel level) {
        if (level == currentLevel) return;
        currentLevel = level; MOTIONS.clear(); LATEST.clear(); onShaderReload();
    }
    public static void onShaderReload() {
        pending = null;
        RenderTarget oldDepth = depthCopy, oldLight = light; VertexBuffer oldScreen = screen, oldFilaments = filaments;
        depthCopy = null; light = null; screen = null; filaments = null;
        Runnable close = () -> {
            if (oldDepth != null) oldDepth.destroyBuffers(); if (oldLight != null) oldLight.destroyBuffers();
            if (oldScreen != null) oldScreen.close(); if (oldFilaments != null) oldFilaments.close();
        };
        if (RenderSystem.isOnRenderThread()) close.run(); else RenderSystem.recordRenderCall(close::run);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e) { changeLevel(null); }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        changeLevel(Minecraft.getInstance().level); if (currentLevel == null) return;
        long now = currentLevel.getGameTime();
        LATEST.values().removeIf(m -> now >= m.start() + 240);
        MOTIONS.keySet().retainAll(LATEST.keySet());
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e) {
        if (ShaderPackCompat.isRenderingShadowPass()) return;
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Minecraft mc = Minecraft.getInstance(); changeLevel(mc.level);
        if (currentLevel == null || !FDShaderHandler.isRainbowBombardmentShaderLoaded()) { pending = null; return; }
        RenderTarget main = mc.getMainRenderTarget();
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            pending = null;
            var view = CosmicCleaveRenderer.captureView(e.getProjectionMatrix(), e.getPoseStack().last().pose());
            if (view == null) return;
            double now = currentLevel.getGameTime() + e.getPartialTick();
            Vec3 camera = e.getCamera().getPosition(), origin = camera.add(view.origin());
            List<Beam> beams = new ArrayList<>();
            for (RainbowBombardmentMessage m : LATEST.values()) {
                if (m.cancelled() || now >= m.start() + RainbowBombardmentTiming.DURATION) continue;
                Map<Integer, RainbowBeamMotion.Follower> motions = MOTIONS.get(m.owner());
                for (Strike s : m.strikes()) {
                    double age = now - s.born();
                    if (age < 0 || now >= s.end() || s.target().distanceToSqr(camera) > 128 * 128) continue;
                    var motion = motions == null ? null : motions.get(s.id());
                    Vec3 target = motion == null ? s.target() : motion.sample(now);
                    var hit = currentLevel.clip(new ClipContext(s.source(), target, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, mc.player));
                    if (hit.getType() == HitResult.Type.BLOCK) target = hit.getLocation();
                    beams.add(new Beam(s.withTarget(target), RainbowBombardmentTiming.shaderSeconds(age, s.end() - s.born()),
                            RainbowBombardmentTiming.animationSeconds(age)));
                }
            }
            beams.sort(Comparator.comparingDouble(b -> b.strike.target().distanceToSqr(camera)));
            if (beams.isEmpty()) return;
            // 覆盖单施放的二十四束；避免扫射时因最近十六束筛选而交替闪断。
            beams = List.copyOf(beams.subList(0, Math.min(32, beams.size())));
            if (!ShaderPackCompat.isShaderPackInUse()) try (ShaderRenderScope ignored = new ShaderRenderScope()) { captureDepth(main); }
            pending = new Frame(currentLevel, main.width, main.height, view.inverse(), origin, beams);
            return;
        }
        Frame frame = pending; pending = null;
        if (frame == null || frame.level != mc.level || frame.width != main.width || frame.height != main.height) return;
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            if (ShaderPackCompat.isShaderPackInUse()) captureDepth(main);
            if (depthCopy == null) return;
            ensureLight(main); ensureMeshes();
            light.setClearColor(0, 0, 0, 0); light.clear(Minecraft.ON_OSX); light.bindWrite(true);
            RenderSystem.colorMask(true, true, true, true); RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false); RenderSystem.disableCull(); RenderSystem.enableBlend();
            Matrix4f projection = new Matrix4f(frame.inverse).invert();
            for (Beam beam : frame.beams) {
                Vec3 a = beam.strike.source().subtract(frame.origin), b = beam.strike.target().subtract(frame.origin);
                if (!scissor(a, b, projection, light.width, light.height)) continue;
                ShaderInstance geometry = FDShaderHandler.getRainbowFilamentsShader();
                configure(geometry, frame, beam, a, b); draw(geometry, filaments, false);
                ShaderInstance volume = FDShaderHandler.getRainbowBombardmentShader();
                configure(volume, frame, beam, a, b); draw(volume, screen, false);
            }
            RenderSystem.disableScissor(); main.bindWrite(true);
            ShaderInstance resolve = FDShaderHandler.getRainbowResolveShader();
            resolve.setSampler("LightSampler", light.getColorTextureId());
            resolve.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
            draw(resolve, screen, true);
        }
    }
    private static void configure(ShaderInstance shader, Frame frame, Beam beam, Vec3 a, Vec3 b) {
        shader.safeGetUniform("InverseViewProjection").set(frame.inverse);
        shader.safeGetUniform("CameraPosition").set(0F, 0F, 0F);
        shader.safeGetUniform("ScreenSize").set((float) light.width, (float) light.height);
        shader.safeGetUniform("Source").set((float) a.x, (float) a.y, (float) a.z);
        shader.safeGetUniform("Target").set((float) b.x, (float) b.y, (float) b.z);
        shader.safeGetUniform("SkillAge").set(beam.seconds);
        shader.safeGetUniform("AnimationTime").set(beam.animationSeconds);
        shader.safeGetUniform("Seed").set((float) beam.strike.seed());
        shader.safeGetUniform("EffectScale").set(.75F); shader.safeGetUniform("Intensity").set(.9F);
        shader.safeGetUniform("InstanceCount").set(1); shader.safeGetUniform("RepeatPreview").set(0);
        shader.safeGetUniform("PreviewComposite").set(0);
        shader.safeGetUniform("RaySteps").set(48);
        shader.setSampler("DepthSampler", depthCopy.getDepthTextureId());
        // 即使预览分支关闭，也不给活动采样器绑定正在写入的发光附件。
        shader.setSampler("SceneSampler", depthCopy.getDepthTextureId());
        shader.setSampler("GeometrySampler", depthCopy.getDepthTextureId());
    }
    private static void draw(ShaderInstance shader, VertexBuffer mesh, boolean resolve) {
        mesh.bind(); shader.apply();
        try {
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE,
                    resolve ? GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR : GlStateManager.DestFactor.ONE,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            mesh.draw();
        } finally { shader.clear(); }
    }
    private static void captureDepth(RenderTarget main) {
        RenderSystem.disableScissor();
        if (depthCopy == null || depthCopy.isStencilEnabled() != main.isStencilEnabled()) {
            if (depthCopy != null) depthCopy.destroyBuffers();
            depthCopy = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled()) depthCopy.enableStencil();
        } else if (depthCopy.width != main.width || depthCopy.height != main.height)
            depthCopy.resize(main.width, main.height, Minecraft.ON_OSX);
        depthCopy.copyDepthFrom(main);
    }
    private static void ensureLight(RenderTarget main) {
        int width = Math.max(1, (main.width + 1) / 2), height = Math.max(1, (main.height + 1) / 2);
        if (light != null && light.width == width && light.height == height) return;
        if (light != null) light.destroyBuffers();
        light = new TextureTarget(width, height, false, Minecraft.ON_OSX);
        RenderSystem.bindTexture(light.getColorTextureId());
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, width, height, 0,
                GL11.GL_RGBA, GL11.GL_FLOAT, (java.nio.ByteBuffer) null);
        light.setFilterMode(GL11.GL_LINEAR);
    }
    private static void ensureMeshes() {
        if (screen == null) {
            BufferBuilder b = new BufferBuilder(256); b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            vertex(b, -1, -1, 0, 0); vertex(b, 1, -1, 1, 0); vertex(b, 1, 1, 1, 1); vertex(b, -1, 1, 0, 1);
            screen = new VertexBuffer(VertexBuffer.Usage.STATIC); screen.bind(); screen.upload(b.end());
        }
        if (filaments == null) {
            BufferBuilder b = new BufferBuilder(262144); b.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            // 原型按 gl_VertexID/6 寻址，必须使用真正的六顶点三角形，不能改为索引四边形。
            for (int i = 0; i < 2048; i++) {
                vertex(b, 0, 0, 0, 0); vertex(b, 0, 0, 1, 0); vertex(b, 0, 0, 1, 1);
                vertex(b, 0, 0, 0, 0); vertex(b, 0, 0, 1, 1); vertex(b, 0, 0, 0, 1);
            }
            filaments = new VertexBuffer(VertexBuffer.Usage.STATIC); filaments.bind(); filaments.upload(b.end());
        }
    }
    private static void vertex(BufferBuilder b, float x, float y, float u, float v) { b.vertex(x, y, 0).uv(u, v).endVertex(); }
    private static boolean scissor(Vec3 a, Vec3 b, Matrix4f projection, int width, int height) {
        // 十二格包围整个原型的环和弹道碎光；穿近裁面时回退全屏，避免可见裁断。
        double radius = 12;
        Vec3 min = new Vec3(Math.min(a.x, b.x) - radius, Math.min(a.y, b.y) - radius, Math.min(a.z, b.z) - radius);
        Vec3 max = new Vec3(Math.max(a.x, b.x) + radius, Math.max(a.y, b.y) + radius, Math.max(a.z, b.z) + radius);
        float left = 1, bottom = 1, right = -1, top = -1;
        for (int i = 0; i < 8; i++) {
            Vector4f p = projection.transform(new Vector4f((float) ((i & 1) == 0 ? min.x : max.x),
                    (float) ((i & 2) == 0 ? min.y : max.y), (float) ((i & 4) == 0 ? min.z : max.z), 1));
            if (p.w <= .01F || p.z <= -p.w) { RenderSystem.disableScissor(); return true; }
            float x = p.x / p.w, y = p.y / p.w;
            left = Math.min(left, x); right = Math.max(right, x); bottom = Math.min(bottom, y); top = Math.max(top, y);
        }
        if (right <= -1 || left >= 1 || top <= -1 || bottom >= 1) return false;
        int x = Math.max(0, (int) Math.floor((left + 1) * .5 * width)), y = Math.max(0, (int) Math.floor((bottom + 1) * .5 * height));
        int endX = Math.min(width, (int) Math.ceil((right + 1) * .5 * width)), endY = Math.min(height, (int) Math.ceil((top + 1) * .5 * height));
        RenderSystem.enableScissor(x, y, Math.max(0, endX - x), Math.max(0, endY - y)); return endX > x && endY > y;
    }
}
