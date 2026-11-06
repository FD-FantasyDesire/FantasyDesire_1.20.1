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
import net.minecraft.util.Mth;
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
import tennouboshiuzume.mods.FantasyDesire.network.PureSnowPrismMessage;
import static tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.PureSnowPrismLogic.*;

/** 七曜棱镜：每施放者一次七路解析绘制，使用独立场景深度并直接合成发光。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class PureSnowPrismRenderer {
    private static final Map<UUID, Playback> LATEST = new HashMap<>();
    private static ClientLevel currentLevel;
    private static RenderTarget depthCopy;
    private static RenderTarget sceneCopy;
    private static VertexBuffer screen;
    private static RenderTarget rainbowGeometry;
    private static VertexBuffer filaments;
    private static Frame pending;
    private static final boolean DIAGNOSTICS = Boolean.getBoolean("fantasydesire.prismDiagnostics");
    private static long lastCaptureDiagnostic = Long.MIN_VALUE;
    private static long lastDrawDiagnostic = Long.MIN_VALUE;
    private record Rainbow(float age, float seed, Vec3 source, Vec3 target) { }
    private record Cast(float age, float focus, Vec3[] sources, Vec3[] normals,
            Vec3[] entries, Vec3[] endpoints, Vec3[] meetings, int[] masks, Rainbow rainbow) { }
    private record Frame(ClientLevel level, int width, int height, Matrix4f inverse, Vec3 origin, List<Cast> casts) { }

    private static final class Playback {
        PureSnowPrismMessage message;
        final Follow[] paths = new Follow[PRISM_COUNT];
        final Follow[] entries = new Follow[PRISM_COUNT];
        final Map<UUID, Follow> meetings = new HashMap<>();
        float focusFrom;
        double focusTime;
        UUID rainbowTarget;
        double rainbowSince;
        Playback(PureSnowPrismMessage message, double now) { update(message, now); }
        float focus(double now) {
            float goal = message.focusTarget() == null ? 0 : 1;
            return Mth.lerp((float) Math.min(1, Math.max(0, now - focusTime) / 5), focusFrom, goal);
        }
        void update(PureSnowPrismMessage next, double now) {
            float previous = message == null ? 0 : focus(now);
            if (message == null || !Objects.equals(message.focusTarget(), next.focusTarget())) {
                focusFrom = previous; focusTime = now;
            }
            Map<UUID, Vec3> groupMeetings = new HashMap<>();
            for (var prism : next.prisms()) if (prism.convergence() != null)
                groupMeetings.put(prism.target(), prism.convergence());
            meetings.keySet().retainAll(groupMeetings.keySet());
            groupMeetings.forEach((target, point) -> {
                Follow follow = meetings.get(target);
                if (follow == null) meetings.put(target, new Follow(point, now));
                else follow.retarget(point, now);
            });
            for (var prism : next.prisms()) {
                int slot = prism.slot(); Vec3 endpoint = prism.endpoint();
                UUID previousTarget = message == null ? null : message.prisms().stream()
                        .filter(p -> p.slot() == slot).map(PureSnowPrismMessage.PrismTarget::target)
                        .filter(Objects::nonNull).findFirst().orElse(null);
                if (!Objects.equals(previousTarget, prism.target())) { paths[slot] = null; entries[slot] = null; }
                if (endpoint == null) { paths[slot] = null; entries[slot] = null; }
                else if (paths[slot] == null) paths[slot] = new Follow(endpoint, now);
                else paths[slot].retarget(endpoint, now);
                if (prism.entryEnd() != null) {
                    if (entries[slot] == null) entries[slot] = new Follow(prism.entryEnd(), now);
                    else entries[slot].retarget(prism.entryEnd(), now);
                }
            }
            message = next;
        }
    }
    /** 按游戏刻求临界阻尼解析解，收包与绘制频率不改变轨迹。 */
    private static final class Follow {
        Vec3 point, goal, velocity = Vec3.ZERO;
        double time;
        Follow(Vec3 point, double now) { this.point = point; goal = point; time = now; }
        Vec3 sample(double now) {
            double dt = Math.min(100, Math.max(0, now - time));
            if (dt > 0) {
                Vec3 offset = point.subtract(goal), c = velocity.add(offset.scale(1.2));
                double decay = Math.exp(-1.2 * dt);
                point = goal.add(offset.add(c.scale(dt)).scale(decay));
                velocity = velocity.subtract(c.scale(1.2 * dt)).scale(decay); time = now;
            }
            return point;
        }
        void retarget(Vec3 target, double now) { sample(now); goal = target; }
    }
    private PureSnowPrismRenderer() { }

    public static void accept(PureSnowPrismMessage message) {
        ClientLevel level = Minecraft.getInstance().level; changeLevel(level);
        if (level == null || !message.dimension().equals(level.dimension().location())) return;
        long now = level.getGameTime();
        if (message.tick() > now + 40 || now >= message.start() + DURATION + 40
                || !message.cancelled() && now >= message.start() + DURATION) return;
        Playback playback = LATEST.get(message.owner());
        if (playback != null) {
            var old = playback.message;
            if (message.generation() < old.generation() || message.generation() == old.generation()
                    && (!message.castId().equals(old.castId()) || old.cancelled()
                    || message.revision() <= old.revision() || message.tick() < old.tick())) return;
        } else if (LATEST.size() >= 128) return;
        double received = now + Minecraft.getInstance().getFrameTime();
        boolean newCast = playback == null || playback.message.generation() != message.generation();
        if (newCast)
            LATEST.put(message.owner(), new Playback(message, received));
        else playback.update(message, received);
        if (DIAGNOSTICS && (newCast || message.cancelled())) {
            long targeted = message.prisms().stream().filter(prism -> prism.endpoint() != null).count();
            System.out.println("[PureSnowPrism] snapshot accepted cast=" + message.castId()
                    + " revision=" + message.revision() + " targets=" + targeted + "/" + PRISM_COUNT
                    + " focus=" + (message.focusTarget() != null) + " cancelled=" + message.cancelled());
        }
    }
    private static void changeLevel(ClientLevel level) {
        if (level == currentLevel) return;
        currentLevel = level; LATEST.clear(); onShaderReload();
    }
    public static void onShaderReload() {
        pending = null;
        RenderTarget oldDepth = depthCopy, oldScene = sceneCopy, oldGeometry = rainbowGeometry;
        VertexBuffer oldScreen = screen, oldFilaments = filaments;
        depthCopy = null; sceneCopy = null; screen = null; rainbowGeometry = null; filaments = null;
        Runnable close = () -> {
            if (oldDepth != null) oldDepth.destroyBuffers();
            if (oldScene != null) oldScene.destroyBuffers();
            if (oldScreen != null) oldScreen.close();
            if (oldGeometry != null) oldGeometry.destroyBuffers();
            if (oldFilaments != null) oldFilaments.close();
        };
        if (RenderSystem.isOnRenderThread()) close.run(); else RenderSystem.recordRenderCall(close::run);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { changeLevel(null); }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        changeLevel(Minecraft.getInstance().level);
        if (currentLevel != null) LATEST.values().removeIf(p -> currentLevel.getGameTime() >= p.message.start() + DURATION + 40);
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (ShaderPackCompat.isRenderingShadowPass()) return;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Minecraft mc = Minecraft.getInstance(); changeLevel(mc.level);
        if (currentLevel == null || !FDShaderHandler.isPureSnowPrismShaderLoaded()) { pending = null; return; }
        RenderTarget main = mc.getMainRenderTarget();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            pending = null;
            var view = CosmicCleaveRenderer.captureView(event.getProjectionMatrix(), event.getPoseStack().last().pose());
            if (view == null) return;
            double now = currentLevel.getGameTime() + event.getPartialTick();
            Vec3 camera = event.getCamera().getPosition(), origin = camera.add(view.origin());
            List<Cast> casts = new ArrayList<>();
            for (Playback playback : LATEST.values()) {
                var message = playback.message;
                double age = now - message.start();
                if (message.cancelled() || age < 0 || age >= DURATION) continue;
                var player = currentLevel.getPlayerByUUID(message.owner());
                if (player == null) continue;
                Vec3 owner = player.getPosition(event.getPartialTick());
                if (owner.distanceToSqr(camera) > 128 * 128) continue;
                double ageSeconds = age / 20;
                // 两种视角共用真实球心；姿态变化使用当前碰撞箱，位移按部分刻插值。
                Vec3 center = orbitCenter(player.getBoundingBox()).add(owner.subtract(player.position()));
                Vec3[] sources = new Vec3[PRISM_COUNT];
                Vec3[] normals = new Vec3[PRISM_COUNT];
                Vec3[] entries = new Vec3[PRISM_COUNT];
                Vec3[] endpoints = new Vec3[PRISM_COUNT];
                Vec3[] meetings = new Vec3[PRISM_COUNT];
                int[] masks = new int[PRISM_COUNT];
                Map<UUID, Integer> transmitted = new HashMap<>();
                for (int slot = 0; slot < PRISM_COUNT; slot++) {
                    Vec3 normal = orbitNormal(message.castId(), slot, ageSeconds);
                    Vec3 start = source(center, message.castId(), slot, ageSeconds);
                    sources[slot] = start.subtract(origin);
                    normals[slot] = normal;
                    Follow follow = playback.paths[slot]; if (follow == null) continue;
                    Vec3 target = follow.sample(now);
                    final int slotIndex = slot;
                    var prism = message.prisms().stream().filter(p -> p.slot() == slotIndex).findFirst().orElseThrow();
                    Follow group = playback.meetings.get(prism.target());
                    Vec3 meeting = group == null ? null : group.sample(now);
                    boolean joined = meeting != null && prism.entryEnd().distanceToSqr(prism.convergence()) < 1E-6;
                    Vec3 entryGoal = joined ? meeting : playback.entries[slot].sample(now);
                    Vec3 entryEnd = clip(start, entryGoal);
                    entries[slot] = entryEnd.subtract(origin);
                    if (joined && entryEnd.distanceToSqr(meeting) < 1E-6) {
                        Vec3 end = clip(meeting, target);
                        endpoints[slot] = end.subtract(origin);
                        meetings[slot] = meeting.subtract(origin);
                        transmitted.merge(prism.target(), 1 << slot, (a, b) -> a | b);
                    } else {
                        endpoints[slot] = entries[slot];
                    }
                }
                for (var prism : message.prisms()) if (meetings[prism.slot()] != null)
                    masks[prism.slot()] = transmitted.getOrDefault(prism.target(), 0);
                UUID rainbowTarget = masks[0] == 127 ? message.prisms().stream()
                        .filter(p -> p.slot() == 0).findFirst().orElseThrow().target() : null;
                if (!Objects.equals(playback.rainbowTarget, rainbowTarget)) {
                    playback.rainbowTarget = rainbowTarget; playback.rainbowSince = now;
                }
                Rainbow rainbow = rainbowTarget == null ? null : new Rainbow((float) (now - playback.rainbowSince) / 20,
                        (message.castId().hashCode() & 65535) * .01F, meetings[0], endpoints[0]);
                casts.add(new Cast((float) age / 20, playback.focus(now), sources, normals,
                        entries, endpoints, meetings, masks, rainbow));
            }
            if (casts.isEmpty()) return;
            casts.sort(Comparator.comparingDouble(cast -> Arrays.stream(cast.sources).mapToDouble(Vec3::lengthSqr).average().orElse(0)));
            casts = List.copyOf(casts.subList(0, Math.min(8, casts.size())));
            if (!ShaderPackCompat.isShaderPackInUse()) try (ShaderRenderScope ignored = new ShaderRenderScope()) { captureDepth(main); }
            long diagnosticSecond = currentLevel.getGameTime() / 20;
            if (DIAGNOSTICS && diagnosticSecond != lastCaptureDiagnostic) {
                lastCaptureDiagnostic = diagnosticSecond;
                long endpoints = casts.stream().flatMap(cast -> Arrays.stream(cast.endpoints))
                        .filter(Objects::nonNull).count();
                System.out.println("[PureSnowPrism] capture casts=" + casts.size() + " endpoints=" + endpoints
                        + "/" + (casts.size() * PRISM_COUNT) + " size=" + main.width + "x" + main.height
                        + " shaderPack=" + ShaderPackCompat.isShaderPackInUse());
            }
            pending = new Frame(currentLevel, main.width, main.height, view.inverse(), origin, casts); return;
        }
        Frame frame = pending; pending = null;
        if (frame == null || frame.level != mc.level || frame.width != main.width || frame.height != main.height) {
            long diagnosticSecond = currentLevel.getGameTime() / 20;
            if (DIAGNOSTICS && !LATEST.isEmpty() && diagnosticSecond != lastDrawDiagnostic) {
                lastDrawDiagnostic = diagnosticSecond;
                System.out.println("[PureSnowPrism] submit skipped frame=" + (frame != null)
                        + " sameLevel=" + (frame != null && frame.level == mc.level)
                        + " dimensions=" + (frame != null && frame.width == main.width && frame.height == main.height));
            }
            return;
        }
        int drawError = GL11.GL_NO_ERROR;
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            if (ShaderPackCompat.isShaderPackInUse()) captureDepth(main);
            if (depthCopy == null) return;
            ensureMesh();
            if (frame.casts.stream().anyMatch(cast -> cast.rainbow != null)) captureScene(main);
            main.bindWrite(true);
            RenderSystem.colorMask(true, true, true, true); RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false); RenderSystem.disableCull(); RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            for (Cast cast : frame.casts) {
                boolean geometryDrawn = drawRainbowGeometry(frame, cast);
                main.bindWrite(true);
                RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR,
                        GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
                ShaderInstance shader = FDShaderHandler.getPureSnowPrismShader();
                rainbowUniforms(shader, frame, cast, frame.width, frame.height);
                shader.safeGetUniform("RainbowActive").set(cast.rainbow == null ? 0 : 1);
                shader.safeGetUniform("GeometryEnabled").set(geometryDrawn ? 1 : 0);
                shader.setSampler("GeometrySampler", geometryDrawn ? rainbowGeometry.getColorTextureId() : depthCopy.getColorTextureId());
                shader.setSampler("SceneSampler", cast.rainbow == null ? depthCopy.getColorTextureId() : sceneCopy.getColorTextureId());
                shader.safeGetUniform("InverseViewProjection").set(frame.inverse);
                shader.safeGetUniform("CameraPosition").set(0F, 0F, 0F);
                shader.safeGetUniform("Age").set(cast.age);
                shader.safeGetUniform("Time").set(cast.age);
                shader.safeGetUniform("Duration").set(DURATION / 20F);
                shader.safeGetUniform("Focus").set(cast.focus);
                shader.safeGetUniform("PrismScale").set(PRISM_SCALE);
                for (int slot = 0; slot < PRISM_COUNT; slot++) {
                    Vec3 endpoint = cast.endpoints[slot];
                    Vec3 source = cast.sources[slot];
                    Vec3 entry = cast.entries[slot];
                    if (entry == null) entry = source;
                    shader.safeGetUniform("Entry" + slot).set((float) entry.x, (float) entry.y, (float) entry.z);
                    Vec3 meeting = cast.meetings[slot];
                    shader.safeGetUniform("Meeting" + slot).set(meeting == null ? 0F : (float) meeting.x,
                            meeting == null ? 0F : (float) meeting.y, meeting == null ? 0F : (float) meeting.z,
                            (float) cast.masks[slot]);
                    shader.safeGetUniform("Target" + slot).set(endpoint == null ? 0F : (float) endpoint.x,
                            endpoint == null ? 0F : (float) endpoint.y, endpoint == null ? 0F : (float) endpoint.z,
                            endpoint == null ? 0F : 1F);
                    shader.safeGetUniform("Source" + slot).set(source == null ? 0F : (float) source.x,
                            source == null ? 0F : (float) source.y, source == null ? 0F : (float) source.z);
                    Vec3 normal = cast.normals[slot];
                    shader.safeGetUniform("Normal" + slot).set(normal == null ? 0F : (float) normal.x,
                            normal == null ? 1F : (float) normal.y, normal == null ? 0F : (float) normal.z);
                }
                shader.setSampler("DepthSampler", depthCopy.getDepthTextureId());
                draw(shader);
            }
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
    /** 完整七色才提交现有 2048 条真实虹彩线带，写入独立半分辨率 HDR 附件。 */
    private static boolean drawRainbowGeometry(Frame frame, Cast cast) {
        if (cast.rainbow == null || !FDShaderHandler.isRainbowFilamentsShaderLoaded()) return false;
        int width = Math.max(1, frame.width / 2), height = Math.max(1, frame.height / 2);
        if (rainbowGeometry == null || rainbowGeometry.width != width || rainbowGeometry.height != height) {
            if (rainbowGeometry != null) rainbowGeometry.destroyBuffers();
            rainbowGeometry = new TextureTarget(width, height, false, Minecraft.ON_OSX);
            RenderSystem.bindTexture(rainbowGeometry.getColorTextureId());
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, width, height, 0,
                    GL11.GL_RGBA, GL11.GL_FLOAT, (java.nio.ByteBuffer) null);
            rainbowGeometry.setFilterMode(GL11.GL_LINEAR);
        }
        rainbowGeometry.setClearColor(0, 0, 0, 0);
        rainbowGeometry.clear(Minecraft.ON_OSX); rainbowGeometry.bindWrite(true);
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE,
                GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        if (filaments == null) {
            BufferBuilder buffer = new BufferBuilder(2048 * 6 * 20);
            buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
            float[][] uv = { { 0, 0 }, { 1, 0 }, { 1, 1 }, { 0, 0 }, { 1, 1 }, { 0, 1 } };
            for (int i = 0; i < 2048; i++) for (float[] vertex : uv)
                buffer.vertex(0, 0, 0).uv(vertex[0], vertex[1]).endVertex();
            filaments = new VertexBuffer(VertexBuffer.Usage.STATIC);
            filaments.bind(); filaments.upload(buffer.end()); VertexBuffer.unbind();
        }
        ShaderInstance shader = FDShaderHandler.getRainbowFilamentsShader();
        rainbowUniforms(shader, frame, cast, width, height);
        shader.setSampler("DepthSampler", depthCopy.getDepthTextureId());
        filaments.bind(); shader.apply();
        try { filaments.draw(); } finally { shader.clear(); }
        return true;
    }

    /** 两个通道每帧取最新 ShaderInstance，公共时钟以本次完整合束的出生秒计。 */
    private static void rainbowUniforms(ShaderInstance shader, Frame frame, Cast cast, int width, int height) {
        Rainbow rainbow = cast.rainbow;
        Vec3 source = rainbow == null ? Vec3.ZERO : rainbow.source;
        Vec3 target = rainbow == null ? Vec3.ZERO : rainbow.target;
        shader.safeGetUniform("InverseViewProjection").set(frame.inverse);
        shader.safeGetUniform("CameraPosition").set(0F, 0F, 0F);
        shader.safeGetUniform("ScreenSize").set((float) width, (float) height);
        shader.safeGetUniform("Source").set((float) source.x, (float) source.y, (float) source.z);
        shader.safeGetUniform("Target").set((float) target.x, (float) target.y, (float) target.z);
        shader.safeGetUniform("SkillAge").set(rainbow == null ? 0F : rainbow.age);
        // 动画从原型命中时刻开始，生命周期仍从本次合束出生计秒。
        shader.safeGetUniform("AnimationTime").set(rainbow == null ? 0F : rainbow.age + 1.48F);
        shader.safeGetUniform("Seed").set(rainbow == null ? 0F : rainbow.seed);
        shader.safeGetUniform("EffectScale").set(1F);
        shader.safeGetUniform("Intensity").set(1F);
        shader.safeGetUniform("ContinuousBeam").set(1);
        shader.safeGetUniform("RepeatPreview").set(0);
        shader.safeGetUniform("InstanceCount").set(1);
        shader.safeGetUniform("RaySteps").set(80);
    }
    private static Vec3 clip(Vec3 start, Vec3 target) {
        if (!currentLevel.hasChunksAt(net.minecraft.core.BlockPos.containing(start), net.minecraft.core.BlockPos.containing(target))) return start;
        var hit = currentLevel.clip(new ClipContext(start, target, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, Minecraft.getInstance().player));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : target;
    }
    private static void draw(ShaderInstance shader) {
        screen.bind(); shader.apply();
        try {
            screen.draw();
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
    /** 世界版落点照明只采样独立颜色快照，禁止读取正在合成的主颜色附件。 */
    private static void captureScene(RenderTarget main) {
        if (sceneCopy == null)
            sceneCopy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        else if (sceneCopy.width != main.width || sceneCopy.height != main.height)
            sceneCopy.resize(main.width, main.height, Minecraft.ON_OSX);
        int readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, sceneCopy.frameBufferId);
            GL30.glBlitFramebuffer(0, 0, main.width, main.height, 0, 0, sceneCopy.width, sceneCopy.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
        }
    }
    private static void ensureMesh() {
        if (screen != null) return;
        BufferBuilder buffer = new BufferBuilder(256);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buffer.vertex(-1, -1, 0).uv(0, 0).endVertex(); buffer.vertex(1, -1, 0).uv(1, 0).endVertex();
        buffer.vertex(1, 1, 0).uv(1, 1).endVertex(); buffer.vertex(-1, 1, 0).uv(0, 1).endVertex();
        screen = new VertexBuffer(VertexBuffer.Usage.STATIC); screen.bind(); screen.upload(buffer.end());
    }
}
