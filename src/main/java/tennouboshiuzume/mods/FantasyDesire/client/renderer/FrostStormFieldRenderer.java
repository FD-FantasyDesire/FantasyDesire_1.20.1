package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderPackCompat;
import tennouboshiuzume.mods.FantasyDesire.client.compat.ShaderRenderScope;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.init.FDAttributes;
import tennouboshiuzume.mods.FantasyDesire.potioneffect.FrostStormEffect;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 寒霜风暴极夜永冻领域：深度重建黑冰冻土、六芒星盘、折射暴风雪球壳与六向附着冰晶簇。
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FrostStormFieldRenderer {
    static final ResourceLocation ICE_SHEET_TEX = FantasyDesire.prefix("textures/vfx/overcold/ice_sheet.png");
    private static final ResourceLocation FROST_RIBBON_TEX = FantasyDesire.prefix("textures/vfx/overcold/frost_ribbon.png");
    private static final ResourceLocation SIGIL_TEX = FantasyDesire.prefix("textures/vfx/overcold/permafrost_sigil.png");

    private static RenderTarget sceneDepthCopy;
    private static RenderTarget blockDepthCopy;
    private static VertexBuffer screenQuad;
    private static VertexBuffer crystalBuffer;
    private static boolean blockDepthReady;
    private static boolean texturesPrepared;
    private static ClientLevel visualLevel;
    private static final Map<UUID, FieldVisual> FIELD_VISUALS = new HashMap<>();

    private FrostStormFieldRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (ShaderPackCompat.isRenderingShadowPass()) {
            return;
        }
        var stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        if (stage == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            blockDepthReady = false;
        }
        if (!FDShaderHandler.isFrostFieldShaderLoaded()) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            return;
        }
        if (visualLevel != level) {
            FIELD_VISUALS.clear();
            blockDepthReady = false;
            visualLevel = level;
        }

        RenderTarget mainTarget = minecraft.getMainRenderTarget();
        Camera camera = event.getCamera();
        Vec3 cameraPosition = camera.getPosition();

        if (stage == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            if (collectVisibleFields(level, event, cameraPosition).isEmpty()) {
                return;
            }
            try (ShaderRenderScope ignored = new ShaderRenderScope()) {
                RenderSystem.disableScissor();
                blockDepthCopy = ensureDepthCopy(blockDepthCopy, mainTarget);
                blockDepthCopy.copyDepthFrom(mainTarget);
                blockDepthReady = true;
            }
            return;
        }

        List<Field> fields = collectVisibleFields(level, event, cameraPosition);
        if (fields.isEmpty()) {
            blockDepthReady = false;
            return;
        }

        try (ShaderRenderScope ignored = new ShaderRenderScope()) {
            RenderSystem.disableScissor();
            mainTarget.bindWrite(true);

            ensureTextures(minecraft);
            int iceSheetId = minecraft.getTextureManager().getTexture(ICE_SHEET_TEX).getId();
            int ribbonId = minecraft.getTextureManager().getTexture(FROST_RIBBON_TEX).getId();
            int sigilId = minecraft.getTextureManager().getTexture(SIGIL_TEX).getId();

            Matrix3f viewRotation = new Matrix3f(RenderSystem.getInverseViewRotationMatrix()).invert();
            Matrix4f viewProjection = new Matrix4f(event.getProjectionMatrix()).mul(new Matrix4f(viewRotation));
            Matrix4f inverseViewProjection = new Matrix4f(viewProjection).invert();
            float fieldTime = (float) (level.getGameTime() % 2400L) + event.getPartialTick();
            float depthScaleX = (float) mainTarget.viewWidth / mainTarget.width;
            float depthScaleY = (float) mainTarget.viewHeight / mainTarget.height;

            // 1. 先以真实硬件深度写入绘制超 SA 同款六棱封闭冰晶簇，使晶簇前后遮挡严丝合缝，
            //    且后续采集的 sceneDepthCopy 包含冰晶深度，保证地面永冻层绕开晶根、前层球壳自然罩住内部晶簇。
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc( org.lwjgl.opengl.GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            if (crystalBuffer == null) {
                crystalBuffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            }
            try {
                for (Field field : fields) {
                    field.visual().crystals.render(crystalBuffer, iceSheetId, ribbonId, viewProjection, cameraPosition,
                            field.centerRelativeToCamera(), field.radius(), field.age(), field.pulseRadius(),
                            level.getGameTime(), event.getPartialTick());
                }
            } finally {
                VertexBuffer.unbind();
            }

            // 2. 采集含实体与内部冰晶的完整场景深度，再叠加黑冰冻土与暴风雪折射球壳
            sceneDepthCopy = ensureDepthCopy(sceneDepthCopy, mainTarget);
            sceneDepthCopy.copyDepthFrom(mainTarget);
            RenderTarget blockSource = blockDepthReady && blockDepthCopy != null ? blockDepthCopy : sceneDepthCopy;
            mainTarget.bindWrite(true);

            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);

            ensureScreenQuad();
            for (Field field : fields) {
                ShaderInstance shader = FDShaderHandler.getFrostFieldShader();
                if (shader == null) {
                    break;
                }
                shader.setSampler("DepthSampler", sceneDepthCopy.getDepthTextureId());
                shader.setSampler("BlockDepthSampler", blockSource.getDepthTextureId());
                shader.setSampler("IceSheetSampler", iceSheetId);
                shader.setSampler("FrostRibbonSampler", ribbonId);
                shader.setSampler("SigilSampler", sigilId);
                shader.safeGetUniform("InvViewProj").set(inverseViewProjection);
                shader.safeGetUniform("PatternOrigin").set((float) cameraPosition.x, (float) cameraPosition.y, (float) cameraPosition.z);
                Vec3 rel = field.centerRelativeToCamera();
                shader.safeGetUniform("FieldCenter").set((float) rel.x, (float) rel.y, (float) rel.z);
                shader.safeGetUniform("FieldRadius").set(field.radius());
                shader.safeGetUniform("FieldTime").set(fieldTime);
                shader.safeGetUniform("FieldAge").set(field.age());
                shader.safeGetUniform("PulseRadius").set(field.pulseRadius());
                shader.safeGetUniform("StormStrength").set(field.strength());
                shader.safeGetUniform("DepthUvScale").set(depthScaleX, depthScaleY);

                screenQuad.bind();
                shader.apply();
                try {
                    screenQuad.draw();
                } finally {
                    shader.clear();
                }
            }
        } finally {
            blockDepthReady = false;
        }
    }

    private static void ensureTextures(Minecraft minecraft) {
        if (texturesPrepared) return;
        minecraft.getTextureManager().bindForSetup(ICE_SHEET_TEX);
        minecraft.getTextureManager().bindForSetup(FROST_RIBBON_TEX);
        minecraft.getTextureManager().bindForSetup(SIGIL_TEX);
        texturesPrepared = true;
    }

    private static void ensureScreenQuad() {
        if (screenQuad != null) return;
        BufferBuilder builder = new BufferBuilder(256);
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        builder.vertex(-1.0, -1.0, 0.0).uv(0.0F, 0.0F).endVertex();
        builder.vertex(1.0, -1.0, 0.0).uv(1.0F, 0.0F).endVertex();
        builder.vertex(1.0, 1.0, 0.0).uv(1.0F, 1.0F).endVertex();
        builder.vertex(-1.0, 1.0, 0.0).uv(0.0F, 1.0F).endVertex();
        screenQuad = new VertexBuffer(VertexBuffer.Usage.STATIC);
        screenQuad.bind();
        screenQuad.upload(builder.end());
        VertexBuffer.unbind();
    }

    private static List<Field> collectVisibleFields(ClientLevel level, RenderLevelStageEvent event,
            Vec3 cameraPosition) {
        List<Field> fields = new ArrayList<>();
        Set<UUID> active = new HashSet<>();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !living.isAlive()) {
                continue;
            }

            float radius = Math.min(FDAttributes.getStormRadius(living), FDConfig.FROST_STORM.radiusCap());
            float strength = FDAttributes.getStormStrength(living);
            if (!Float.isFinite(radius) || radius <= 0.01F || !Float.isFinite(strength) || strength <= 0.01F) {
                continue;
            }

            Vec3 center = FrostStormEffect.getFieldCenter(living, event.getPartialTick());
            active.add(living.getUUID());
            FieldVisual visual = FIELD_VISUALS.computeIfAbsent(living.getUUID(),
                    ignored -> new FieldVisual(level.getGameTime(), living.getUUID()));
            float pulseRadius = visual.pulse.advance(level.getGameTime() + (double) event.getPartialTick(), radius);
            AABB bounds = new AABB(center.x - radius, center.y - radius, center.z - radius,
                    center.x + radius, center.y + radius, center.z + radius);
            if (!event.getFrustum().isVisible(bounds)) {
                continue;
            }

            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                visual.crystals.update(level, living, center, radius);
            }
            float age = Math.min(240.0F, level.getGameTime() - visual.startedAt + event.getPartialTick());
            fields.add(new Field(center.subtract(cameraPosition), radius, age, pulseRadius, strength, visual));
        }
        FIELD_VISUALS.keySet().retainAll(active);
        fields.sort(Comparator.comparingDouble((Field field) -> field.centerRelativeToCamera().lengthSqr()).reversed());
        return fields;
    }

    private static RenderTarget ensureDepthCopy(RenderTarget depthCopy, RenderTarget mainTarget) {
        boolean stencilChanged = depthCopy != null
                && depthCopy.isStencilEnabled() != mainTarget.isStencilEnabled();
        if (depthCopy == null || stencilChanged) {
            if (depthCopy != null) {
                depthCopy.destroyBuffers();
            }
            depthCopy = new TextureTarget(mainTarget.width, mainTarget.height, true, Minecraft.ON_OSX);
            if (mainTarget.isStencilEnabled()) {
                depthCopy.enableStencil();
            }
        } else if (depthCopy.width != mainTarget.width || depthCopy.height != mainTarget.height) {
            depthCopy.resize(mainTarget.width, mainTarget.height, Minecraft.ON_OSX);
        }
        return depthCopy;
    }

    public static void onShaderReload() {
        texturesPrepared = false;
        blockDepthReady = false;
        RenderTarget sceneTarget = sceneDepthCopy;
        RenderTarget blockTarget = blockDepthCopy;
        VertexBuffer quad = screenQuad;
        VertexBuffer crystals = crystalBuffer;
        sceneDepthCopy = null;
        blockDepthCopy = null;
        screenQuad = null;
        crystalBuffer = null;
        Runnable release = () -> {
            if (sceneTarget != null) sceneTarget.destroyBuffers();
            if (blockTarget != null) blockTarget.destroyBuffers();
            if (quad != null) quad.close();
            if (crystals != null) crystals.close();
        };
        if (RenderSystem.isOnRenderThread()) {
            release.run();
        } else {
            RenderSystem.recordRenderCall(release::run);
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        FIELD_VISUALS.clear();
        visualLevel = null;
        onShaderReload();
    }

    private static final class FieldVisual {
        private final long startedAt;
        private final FrostFieldCrystals crystals;
        private final FrostFieldPulse pulse = new FrostFieldPulse();

        private FieldVisual(long startedAt, UUID owner) {
            this.startedAt = startedAt;
            this.crystals = new FrostFieldCrystals(owner.getMostSignificantBits() ^ owner.getLeastSignificantBits() ^ startedAt);
        }
    }

    private record Field(Vec3 centerRelativeToCamera, float radius, float age, float pulseRadius, float strength, FieldVisual visual) {
    }
}
