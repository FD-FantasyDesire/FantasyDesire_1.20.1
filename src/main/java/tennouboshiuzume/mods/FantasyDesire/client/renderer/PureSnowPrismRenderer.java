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
    private static VertexBuffer screen;
    private static Frame pending;
    private static final boolean DIAGNOSTICS = Boolean.getBoolean("fantasydesire.prismDiagnostics");
    private static long lastCaptureDiagnostic = Long.MIN_VALUE;
    private static long lastDrawDiagnostic = Long.MIN_VALUE;
    private record Cast(float age, float focus, Vec3 convergence, float transmission, Vec3 trunkEnd,
            Vec3[] sources, Vec3[] normals, Vec3[] entries, Vec3[] endpoints) { }
    private record Frame(ClientLevel level, int width, int height, Matrix4f inverse, Vec3 origin, List<Cast> casts) { }

    private static final class Playback {
        PureSnowPrismMessage message;
        final Follow[] paths = new Follow[PRISM_COUNT];
        final Follow[] entries = new Follow[PRISM_COUNT];
        Follow meeting;
        float focusFrom;
        double focusTime;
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
            message = next;
            if (next.convergence() == null) meeting = null;
            else if (meeting == null) meeting = new Follow(next.convergence(), now);
            else meeting.retarget(next.convergence(), now);
            for (var prism : next.prisms()) {
                int slot = prism.slot(); Vec3 endpoint = prism.endpoint();
                if (endpoint == null) { paths[slot] = null; entries[slot] = null; }
                else if (paths[slot] == null) paths[slot] = new Follow(endpoint, now);
                else paths[slot].retarget(endpoint, now);
                if (prism.entryEnd() != null) {
                    if (entries[slot] == null) entries[slot] = new Follow(prism.entryEnd(), now);
                    else entries[slot].retarget(prism.entryEnd(), now);
                }
            }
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
        RenderTarget oldDepth = depthCopy; VertexBuffer oldScreen = screen;
        depthCopy = null; screen = null;
        Runnable close = () -> {
            if (oldDepth != null) oldDepth.destroyBuffers();
            if (oldScreen != null) oldScreen.close();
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
                Vec3 playerCenter = player.getBoundingBox().getCenter().add(owner.subtract(player.position()));
                Vec3[] sources = new Vec3[PRISM_COUNT];
                Vec3[] normals = new Vec3[PRISM_COUNT];
                Vec3[] entries = new Vec3[PRISM_COUNT];
                Vec3[] endpoints = new Vec3[PRISM_COUNT];
                Vec3 meeting = playback.meeting == null ? null : playback.meeting.sample(now);
                Vec3 trunkEnd = null;
                int transmitted = 0;
                for (int slot = 0; slot < PRISM_COUNT; slot++) {
                    Vec3 normal = orbitNormal(message.castId(), slot, ageSeconds);
                    Vec3 start = source(playerCenter, message.castId(), slot, ageSeconds);
                    sources[slot] = start.subtract(origin);
                    normals[slot] = normal;
                    Follow follow = playback.paths[slot]; if (follow == null) continue;
                    Vec3 target = follow.sample(now);
                    final int slotIndex = slot;
                    var prism = message.prisms().stream().filter(p -> p.slot() == slotIndex).findFirst().orElseThrow();
                    boolean joined = meeting != null && prism.entryEnd().distanceToSqr(message.convergence()) < 1E-6;
                    Vec3 entryGoal = joined ? meeting : playback.entries[slot].sample(now);
                    Vec3 entryEnd = clip(start, entryGoal);
                    entries[slot] = entryEnd.subtract(origin);
                    if (joined && entryEnd.distanceToSqr(meeting) < 1E-6) {
                        Vec3 end = clip(meeting, target);
                        endpoints[slot] = end.subtract(origin);
                        if (trunkEnd == null || end.distanceToSqr(meeting) < trunkEnd.distanceToSqr(meeting)) trunkEnd = end;
                        transmitted++;
                    } else {
                        endpoints[slot] = entries[slot];
                    }
                }
                casts.add(new Cast((float) age / 20, playback.focus(now),
                        meeting == null ? Vec3.ZERO : meeting.subtract(origin), transmitted / (float) PRISM_COUNT,
                        trunkEnd == null ? Vec3.ZERO : trunkEnd.subtract(origin), sources, normals, entries, endpoints));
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
            main.bindWrite(true);
            RenderSystem.colorMask(true, true, true, true); RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false); RenderSystem.disableCull(); RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            for (Cast cast : frame.casts) {
                ShaderInstance shader = FDShaderHandler.getPureSnowPrismShader();
                shader.safeGetUniform("InverseViewProjection").set(frame.inverse);
                shader.safeGetUniform("CameraPosition").set(0F, 0F, 0F);
                shader.safeGetUniform("Age").set(cast.age);
                shader.safeGetUniform("Time").set(cast.age);
                shader.safeGetUniform("Focus").set(cast.focus);
                shader.safeGetUniform("PrismScale").set(1F);
                shader.safeGetUniform("Convergence").set((float) cast.convergence.x, (float) cast.convergence.y,
                        (float) cast.convergence.z, cast.transmission);
                shader.safeGetUniform("TrunkEnd").set((float) cast.trunkEnd.x, (float) cast.trunkEnd.y,
                        (float) cast.trunkEnd.z);
                for (int slot = 0; slot < PRISM_COUNT; slot++) {
                    Vec3 endpoint = cast.endpoints[slot];
                    Vec3 source = cast.sources[slot];
                    Vec3 entry = cast.entries[slot];
                    shader.safeGetUniform("Entry" + slot).set(entry == null ? 0F : (float) entry.x,
                            entry == null ? 0F : (float) entry.y, entry == null ? 0F : (float) entry.z);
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
    private static void ensureMesh() {
        if (screen != null) return;
        BufferBuilder buffer = new BufferBuilder(256);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buffer.vertex(-1, -1, 0).uv(0, 0).endVertex(); buffer.vertex(1, -1, 0).uv(1, 0).endVertex();
        buffer.vertex(1, 1, 0).uv(1, 1).endVertex(); buffer.vertex(-1, 1, 0).uv(0, 1).endVertex();
        screen = new VertexBuffer(VertexBuffer.Usage.STATIC); screen.bind(); screen.upload(buffer.end());
    }
}
