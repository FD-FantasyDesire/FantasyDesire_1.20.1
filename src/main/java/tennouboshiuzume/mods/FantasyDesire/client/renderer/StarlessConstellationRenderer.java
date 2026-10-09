package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.network.StarlessMessages;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessStar;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;

import java.util.*;

/** AFTER_LEVEL 独立合成；普通星辰按深度遮挡，owner 的墙后交互提示单独显示。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT)
public final class StarlessConstellationRenderer {
    private static final Map<UUID, StarlessMessages.Snapshot> SESSIONS = new HashMap<>();
    private static final List<Burst> BURSTS = new ArrayList<>();
    private static ClientLevel currentLevel;
    private static RenderTarget depthCopy;
    private static RenderTarget cloudTarget;
    private static VertexBuffer quad;
    private static Frame pending;
    private static UUID selectedCast;
    private static int selectedStar = -1;
    private static long lastHint;

    private StarlessConstellationRenderer() { }

    public static void accept(StarlessMessages.Snapshot message) {
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null || !mc.level.dimension().location().equals(message.dimension()))
            return;
        long now = mc.level.getGameTime();
        if (message.stars().stream().allMatch(star -> now >= star.expireTick()))
            return;
        var previous = SESSIONS.get(message.owner());
        if (previous != null) {
            if (previous.castId().equals(message.castId()) && previous.revision() > message.revision())
                return;
            if (!previous.castId().equals(message.castId())
                    && previous.stars().get(0).birthTick() > message.stars().get(0).birthTick())
                return;
        }
        SESSIONS.put(message.owner(), message);
    }

    public static void accept(StarlessMessages.Burst message) {
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null || !mc.level.dimension().location().equals(message.dimension()))
            return;
        long now = mc.level.getGameTime();
        if (now - message.tick() > 36 || message.tick() - now > 40)
            return;
        for (int i = 0; i < message.centers().size(); i++) {
            Burst burst = new Burst(message.castId(), message.centers().get(i), message.seeds().get(i),
                    message.tick(), message.radius());
            if (!BURSTS.contains(burst))
                BURSTS.add(burst);
        }
        // 仅约束极端情况下的视觉缓存，不影响服务端伤害；正常六星全爆保留全部节点。
        while (BURSTS.size() > 512)
            BURSTS.remove(0);
    }

    @SubscribeEvent
    public static void onEmptySlash(PlayerInteractEvent.LeftClickEmpty event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && event.getEntity() == mc.player && currentSession() != null
                && selected(mc.level.getGameTime()) >= 0)
            FDNetwork.CHANNEL.sendToServer(new StarlessMessages.AirSlash());
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END)
            return;
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null || mc.player == null)
            return;
        long now = mc.level.getGameTime();
        SESSIONS.values().removeIf(session -> session.stars().stream().allMatch(star -> now >= star.expireTick()));
        BURSTS.removeIf(burst -> now - burst.tick >= 36);
        var session = currentSession();
        int next = selected(now);
        UUID cast = session == null ? null : session.castId();
        if (next >= 0 && (next != selectedStar || !Objects.equals(cast, selectedCast)) && now - lastHint >= 4) {
            mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.25F, 1.8F);
            lastHint = now;
        }
        selectedStar = next;
        selectedCast = cast;
    }

    private static StarlessMessages.Snapshot currentSession() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !StarlessConstellation.isBlade(mc.player.getMainHandItem()))
            return null;
        var session = SESSIONS.get(mc.player.getUUID());
        ItemStack blade = mc.player.getMainHandItem();
        return session != null && blade.getTag() != null && blade.getTag().hasUUID(StarlessStar.BLADE_ID_TAG)
                && session.bladeId().equals(blade.getTag().getUUID(StarlessStar.BLADE_ID_TAG)) ? session : null;
    }

    private static int selected(double tick) {
        var session = currentSession();
        var player = Minecraft.getInstance().player;
        return session == null || player == null ? -1 : StarlessStar.select(session.stars(), session.activeMask(),
                player.getEyePosition(), player.getLookAngle(), tick, session.selectRange());
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || ShaderPackCompat.isRenderingShadowPass())
            return;
        Minecraft mc = Minecraft.getInstance();
        changeLevel(mc.level);
        if (mc.level == null || !FDShaderHandler.isStarlessEffectShaderLoaded()) {
            pending = null;
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        boolean shaderPack = ShaderPackCompat.isShaderPackInUse();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            pending = null;
            var view = CosmicCleaveRenderer.captureView(event.getProjectionMatrix(), event.getPoseStack().last().pose());
            if (view == null)
                return;
            double tick = mc.level.getGameTime() + event.getPartialTick();
            Vec3 camera = event.getCamera().getPosition();
            Vec3 origin = camera.add(view.origin());
            List<Effect> effects = collect(tick, camera, origin);
            if (effects.isEmpty())
                return;
            Vec3 right = new Vec3(new Vector3f(1, 0, 0).rotate(event.getCamera().rotation()));
            Vec3 up = new Vec3(new Vector3f(0, 1, 0).rotate(event.getCamera().rotation()));
            if (!shaderPack) {
                try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                    captureDepth(main);
                }
            }
            pending = new Frame(mc.level, main.width, main.height, view.inverse(), right, up, effects);
            return;
        }
        Frame frame = pending;
        pending = null;
        if (frame == null || frame.level != mc.level || frame.width != main.width || frame.height != main.height)
            return;
        ShaderInstance shader = FDShaderHandler.getStarlessEffectShader();
        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            if (shaderPack)
                captureDepth(main);
            main.bindWrite(true);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            shader.setSampler("DepthSampler", depthCopy.getDepthTextureId());
            shader.setSampler("AuraSampler", depthCopy.getDepthTextureId());
            shader.safeGetUniform("InvViewProj").set(frame.inverse);
            shader.safeGetUniform("ScreenSize").set((float) main.width, (float) main.height);
            Vec3 forward = frame.right.cross(frame.up);
            shader.safeGetUniform("IViewRotMat").set(new Matrix3f()
                    .setColumn(0, new Vector3f((float) frame.right.x, (float) frame.right.y, (float) frame.right.z))
                    .setColumn(1, new Vector3f((float) frame.up.x, (float) frame.up.y, (float) frame.up.z))
                    .setColumn(2, new Vector3f((float) forward.x, (float) forward.y, (float) forward.z)));
            Matrix4f projection = new Matrix4f(frame.inverse).invert();
            for (Effect effect : frame.effects) {
                if (!scissor(effect, projection, main.width, main.height))
                    continue;
                shader.safeGetUniform("EffectCenter").set((float) effect.center.x, (float) effect.center.y, (float) effect.center.z);
                shader.safeGetUniform("TailOffset").set((float) effect.tail.x, (float) effect.tail.y, (float) effect.tail.z);
                shader.safeGetUniform("EffectAge").set(effect.age);
                shader.safeGetUniform("EffectRadius").set(effect.radius);
                shader.safeGetUniform("EffectSeed").set(effect.seed);
                shader.safeGetUniform("LifeOpacity").set(effect.opacity);
                shader.safeGetUniform("Selected").set(effect.selected ? 1 : 0);
                shader.safeGetUniform("OwnerMarker").set(effect.owner ? 1 : 0);
                shader.safeGetUniform("EffectMode").set(effect.explosion ? 1 : 0);
                if (effect.explosion) {
                    int width = Math.max(1, (main.width + 1) / 2), height = Math.max(1, (main.height + 1) / 2);
                    boolean allocateCloud = cloudTarget == null || cloudTarget.width != width || cloudTarget.height != height;
                    if (cloudTarget == null)
                        cloudTarget = new TextureTarget(width, height, false, Minecraft.ON_OSX);
                    else if (cloudTarget.width != width || cloudTarget.height != height)
                        cloudTarget.resize(width, height, Minecraft.ON_OSX);
                    if (allocateCloud) {
                        RenderSystem.bindTexture(cloudTarget.getColorTextureId());
                        org.lwjgl.opengl.GL11.glTexImage2D(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0,
                                org.lwjgl.opengl.GL30.GL_RGBA16F, width, height, 0,
                                org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_FLOAT, (java.nio.ByteBuffer) null);
                    }
                    RenderSystem.disableScissor();
                    cloudTarget.setClearColor(0, 0, 0, 0);
                    cloudTarget.clear(Minecraft.ON_OSX);
                    cloudTarget.bindWrite(true);
                    scissor(effect, projection, width, height);
                    shader.safeGetUniform("ResolvePass").set(0);
                    shader.safeGetUniform("RenderSize").set((float) width, (float) height);
                    // 绘制中间附件时不能绑定它自身作为采样器，即使当前分支不读取。
                    shader.setSampler("AuraSampler", depthCopy.getDepthTextureId());
                    draw(shader);
                    main.bindWrite(true);
                    scissor(effect, projection, main.width, main.height);
                    shader.safeGetUniform("ResolvePass").set(1);
                    shader.safeGetUniform("RenderSize").set((float) main.width, (float) main.height);
                    shader.setSampler("AuraSampler", cloudTarget.getColorTextureId());
                    draw(shader);
                } else {
                    main.bindWrite(true);
                    shader.safeGetUniform("ResolvePass").set(-1);
                    shader.safeGetUniform("RenderSize").set((float) main.width, (float) main.height);
                    draw(shader);
                }
            }
        }
    }

    private static List<Effect> collect(double tick, Vec3 camera, Vec3 origin) {
        Minecraft mc = Minecraft.getInstance();
        List<Effect> effects = new ArrayList<>();
        var current = currentSession();
        int selected = selected(tick);
        for (var session : SESSIONS.values()) {
            boolean owner = mc.player != null && session.owner().equals(mc.player.getUUID());
            for (int i = 0; i < session.stars().size(); i++) {
                StarlessStar star = session.stars().get(i);
                if ((session.activeMask() & (1 << i)) == 0 || tick < star.birthTick() || tick >= star.expireTick())
                    continue;
                Vec3 position = star.position(tick);
                if (position.distanceToSqr(camera) > 128 * 128)
                    continue;
                Vec3 tail = star.position(Math.max(star.birthTick(), tick - 5)).subtract(position);
                float fade = (float) Math.min(1, (star.expireTick() - tick) / 20);
                if (star.expireTick() - tick < 40)
                    fade *= 0.6F + 0.4F * (float) Math.sin(tick * 0.8);
                effects.add(new Effect(position.subtract(origin), tail, (float) ((tick - star.birthTick()) / 20),
                        1.6F, star.seed(), fade, current == session && selected == i, owner, false));
            }
        }
        for (Burst burst : BURSTS) {
            if (tick >= burst.tick && tick - burst.tick < 36 && burst.center.distanceToSqr(camera) <= 160 * 160)
                effects.add(new Effect(burst.center.subtract(origin), Vec3.ZERO, (float) ((tick - burst.tick) / 20),
                        burst.radius, burst.seed, 1, false, false, true));
        }
        return effects;
    }

    /** 按世界包围域裁剪片元覆盖面积；穿过近裁面或镜头进入体积时使用全屏，避免截断。 */
    private static boolean scissor(Effect effect, Matrix4f projection, int width, int height) {
        double radius = effect.explosion ? effect.radius * 1.25 : effect.radius * 1.8;
        Vec3 min = effect.center.add(-radius, -radius, -radius);
        Vec3 max = effect.center.add(radius, radius, radius).add(effect.tail);
        if (effect.tail.y < 0)
            min = min.add(0, effect.tail.y, 0);
        float left = 1, bottom = 1, right = -1, top = -1;
        for (int i = 0; i < 8; i++) {
            Vector4f point = projection.transform(new Vector4f((float) ((i & 1) == 0 ? min.x : max.x),
                    (float) ((i & 2) == 0 ? min.y : max.y), (float) ((i & 4) == 0 ? min.z : max.z), 1));
            if (point.w <= 0.01F) {
                RenderSystem.disableScissor();
                return true;
            }
            left = Math.min(left, point.x / point.w);
            right = Math.max(right, point.x / point.w);
            bottom = Math.min(bottom, point.y / point.w);
            top = Math.max(top, point.y / point.w);
        }
        int x0 = Math.max(0, (int) Math.floor((left * 0.5 + 0.5) * width) - 2);
        int x1 = Math.min(width, (int) Math.ceil((right * 0.5 + 0.5) * width) + 2);
        int y0 = Math.max(0, (int) Math.floor((bottom * 0.5 + 0.5) * height) - 2);
        int y1 = Math.min(height, (int) Math.ceil((top * 0.5 + 0.5) * height) + 2);
        if (x1 <= x0 || y1 <= y0)
            return false;
        RenderSystem.enableScissor(x0, y0, x1 - x0, y1 - y0);
        return true;
    }

    private static void captureDepth(RenderTarget main) {
        RenderSystem.disableScissor();
        if (depthCopy == null || depthCopy.isStencilEnabled() != main.isStencilEnabled()) {
            if (depthCopy != null)
                depthCopy.destroyBuffers();
            depthCopy = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled())
                depthCopy.enableStencil();
        } else if (depthCopy.width != main.width || depthCopy.height != main.height)
            depthCopy.resize(main.width, main.height, Minecraft.ON_OSX);
        depthCopy.copyDepthFrom(main);
    }

    private static void draw(ShaderInstance shader) {
        if (quad == null) {
            quad = new VertexBuffer(VertexBuffer.Usage.STATIC);
            BufferBuilder builder = new BufferBuilder(256);
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            builder.vertex(-1, -1, 0).endVertex();
            builder.vertex(1, -1, 0).endVertex();
            builder.vertex(1, 1, 0).endVertex();
            builder.vertex(-1, 1, 0).endVertex();
            quad.bind();
            quad.upload(builder.end());
        } else
            quad.bind();
        try {
            shader.apply();
            quad.draw();
        } finally {
            shader.clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        changeLevel(null);
    }

    public static void onShaderReload() {
        pending = null;
        release();
    }

    private static void changeLevel(ClientLevel level) {
        if (currentLevel == level)
            return;
        currentLevel = level;
        SESSIONS.clear();
        BURSTS.clear();
        pending = null;
        selectedStar = -1;
        selectedCast = null;
        lastHint = Long.MIN_VALUE / 2;
        release();
    }

    private static void release() {
        RenderTarget oldDepth = depthCopy;
        RenderTarget oldCloud = cloudTarget;
        VertexBuffer oldQuad = quad;
        depthCopy = null;
        cloudTarget = null;
        quad = null;
        Runnable dispose = () -> {
            if (oldDepth != null)
                oldDepth.destroyBuffers();
            if (oldCloud != null)
                oldCloud.destroyBuffers();
            if (oldQuad != null)
                oldQuad.close();
        };
        if (RenderSystem.isOnRenderThread())
            dispose.run();
        else
            RenderSystem.recordRenderCall(dispose::run);
    }

    private record Burst(UUID castId, Vec3 center, int seed, long tick, float radius) { }
    private record Effect(Vec3 center, Vec3 tail, float age, float radius, float seed, float opacity,
            boolean selected, boolean owner, boolean explosion) { }
    private record Frame(ClientLevel level, int width, int height, Matrix4f inverse, Vec3 right, Vec3 up,
            List<Effect> effects) { }
}
