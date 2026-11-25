package tennouboshiuzume.mods.FantasyDesire.client.renderer.entity;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDBFG;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.LivingEntity;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;

@SuppressWarnings("removal")
@OnlyIn(Dist.CLIENT)
public class FDBFGRender<T extends EntityFDBFG> extends EntityRenderer<T> {
        private static final ResourceLocation textureLocation = new ResourceLocation("slashblade",
                        "model/util/slashdim.png");
        // 对应球体 shader 的 13 条束；每个可见连锁占用一个槽，不能另长出一条游离束。
        private static final int STRAND_COUNT = 13;
        private final Map<T, int[]> strandSlots = new WeakHashMap<>();
        private static final ResourceLocation ENERGY_TEX = new ResourceLocation("minecraft",
                        "textures/entity/creeper/creeper_armor.png");

        private static final RenderType BFG_CORONA_RENDER_TYPE = RenderType.create(
                        "fd_bfg_corona_plasma",
                        DefaultVertexFormat.POSITION_COLOR_TEX,
                        VertexFormat.Mode.QUADS,
                        512,
                        false,
                        false,
                        RenderType.CompositeState.builder()
                                        .setShaderState(new RenderStateShard.ShaderStateShard(
                                                        FDShaderHandler::getBfgCoronaShader))
                                        .setTextureState(new RenderStateShard.TextureStateShard(
                                                        TextureManager.INTENTIONAL_MISSING_TEXTURE, false, false))
                                        .setTransparencyState(new RenderStateShard.TransparencyStateShard(
                                                        "fd_bfg_corona_additive_transparency",
                                                        () -> {
                                                                RenderSystem.enableBlend();
                                                                RenderSystem.blendFunc(
                                                                                GlStateManager.SourceFactor.SRC_ALPHA,
                                                                                GlStateManager.DestFactor.ONE);
                                                        },
                                                        () -> {
                                                                RenderSystem.disableBlend();
                                                                RenderSystem.defaultBlendFunc();
                                                        }))
                                        .setCullState(new RenderStateShard.CullStateShard(false))
                                        .setLightmapState(new RenderStateShard.LightmapStateShard(false))
                                        .setOverlayState(new RenderStateShard.OverlayStateShard(false))
                                        .setWriteMaskState(new RenderStateShard.WriteMaskStateShard(true, false))
                                        .createCompositeState(false));

        private static final RenderType BFG_BRIDGE_RENDER_TYPE = RenderType.create(
                        "fd_bfg_bridge_plasma",
                        DefaultVertexFormat.POSITION_COLOR_TEX,
                        VertexFormat.Mode.QUADS,
                        1024,
                        false,
                        true,
                        RenderType.CompositeState.builder()
                                        .setShaderState(new RenderStateShard.ShaderStateShard(
                                                        FDShaderHandler::getBfgBridgeShader))
                                        .setTextureState(new RenderStateShard.TextureStateShard(
                                                        TextureManager.INTENTIONAL_MISSING_TEXTURE, false, false))
                                        .setTransparencyState(new RenderStateShard.TransparencyStateShard(
                                                        "fd_bfg_bridge_additive_transparency",
                                                        () -> {
                                                                RenderSystem.enableBlend();
                                                                RenderSystem.blendFunc(
                                                                                GlStateManager.SourceFactor.SRC_ALPHA,
                                                                                GlStateManager.DestFactor.ONE);
                                                        },
                                                        () -> {
                                                                RenderSystem.disableBlend();
                                                                RenderSystem.defaultBlendFunc();
                                                        }))
                                        .setCullState(new RenderStateShard.CullStateShard(false))
                                        .setLightmapState(new RenderStateShard.LightmapStateShard(false))
                                        .setOverlayState(new RenderStateShard.OverlayStateShard(false))
                                        .setWriteMaskState(new RenderStateShard.WriteMaskStateShard(true, false))
                                        .createCompositeState(false));

        @Override
        public @NotNull ResourceLocation getTextureLocation(@NotNull T entity) {
                return textureLocation;
        }

        public FDBFGRender(EntityRendererProvider.Context context) {
                super(context);
        }

        @Override
        public void render(T entity, float entityYaw, float partialTicks, PoseStack matrixStackIn,
                        @NotNull MultiBufferSource bufferIn, int packedLightIn) {

                if (entity.getFired() && entity.getHasTail()) {
                        renderTrail(entity, partialTicks, matrixStackIn, bufferIn, packedLightIn);
                }

                float scale = entity.getScale();
                if (!Float.isFinite(scale) || scale <= 0.0f) return;
                float time = (entity.tickCount + partialTicks) / 20.0f;
                float phase = pseudoRandom(entity.getId() * 37) * Mth.TWO_PI;
                Vec3 source = entity.getPosition(partialTicks);
                StrandLink[] links = entity.getFired() && entity.getChaining()
                        ? collectLinks(entity, source, partialTicks, time, phase) : null;
                if (links == null) strandSlots.remove(entity);
                int mask = 0;
                if (links != null) {
                        for (int slot = 0; slot < STRAND_COUNT; ++slot) {
                                if (links[slot] != null) mask |= 1 << slot;
                        }
                }
                renderCoronaPlasmaCore(entity, time, phase, mask, matrixStackIn, bufferIn, packedLightIn);
                if (mask == 0) return;

                Vec3 camera = this.entityRenderDispatcher.camera.getPosition();
                for (int slot = 0; slot < STRAND_COUNT; ++slot) {
                        StrandLink link = links[slot];
                        if (link != null) renderConnectedStrand(entity, link, slot, time, phase, matrixStackIn,
                                bufferIn, camera, source);
                }
        }

        private StrandLink[] collectLinks(T entity, Vec3 source, float partialTick, float time, float phase) {
                List<StrandLink> candidates = new ArrayList<>();
                for (LivingEntity target : entity.clientTargets) {
                        if (!target.isAlive() || target.isRemoved() || target.level() != entity.level()) continue;
                        Vec3 end = target.getPosition(partialTick).add(0, target.getBbHeight() / 2.0, 0);
                        double distance = end.distanceTo(source);
                        if (Double.isFinite(distance) && distance > 1e-4) {
                                candidates.add(new StrandLink(target.getId(), end, distance));
                        }
                }
                if (candidates.isEmpty()) return null;

                int[] slots = strandSlots.computeIfAbsent(entity, key -> {
                        int[] empty = new int[STRAND_COUNT];
                        Arrays.fill(empty, -1);
                        return empty;
                });
                // 目标移动或列表顺序变化时保留已连接的槽，只为新目标选择最顺向的游离束。
                StrandLink[] links = new StrandLink[STRAND_COUNT];
                for (int slot = 0; slot < STRAND_COUNT; ++slot) {
                        int targetId = slots[slot];
                        if (targetId < 0) continue;
                        for (int i = 0; i < candidates.size(); ++i) {
                                if (candidates.get(i).targetId == targetId) {
                                        links[slot] = candidates.remove(i);
                                        break;
                                }
                        }
                        if (links[slot] == null) slots[slot] = -1;
                }
                candidates.sort(Comparator.comparingDouble(StrandLink::distance).thenComparingInt(StrandLink::targetId));
                for (StrandLink link : candidates) {
                        Vec3 direction = link.end.subtract(source).scale(1.0 / link.distance);
                        int best = -1;
                        double alignment = -2.0;
                        for (int slot = 0; slot < STRAND_COUNT; ++slot) {
                                if (slots[slot] >= 0) continue;
                                double dot = idleDirection(slot, time, phase).dot(direction);
                                if (dot > alignment) { best = slot; alignment = dot; }
                        }
                        if (best < 0) break;
                        slots[best] = link.targetId;
                        links[best] = link;
                }
                return links;
        }

        // 与 fd_bfg_corona 的游离方向对应；每束的转向速度、垂直摆动和相位独立。
        private static Vec3 idleDirection(int slot, float seconds, float phase) {
                double time = seconds * 1.1;
                double stream = phase + slot * 4.53;
                double height = 1.0 - 2.0 * (slot + 0.5) / STRAND_COUNT;
                height += (1.0 - Math.abs(height)) * 0.32 * Math.sin(time * 1.37 + stream);
                double azimuth = slot * 2.3999632 + phase + time * 0.43
                        + 0.41 * Math.sin(time * (0.91 + 0.27 * Math.cos(stream)) + stream);
                double ring = Math.sqrt(1.0 - height * height);
                return new Vec3(Math.cos(azimuth) * ring, height, Math.sin(azimuth) * ring);
        }

        private void renderConnectedStrand(T entity, StrandLink link, int slot, float time, float phase, PoseStack pose,
                        MultiBufferSource buffers, Vec3 camera, Vec3 source) {
                Vec3 end = link.end;
                double distance = link.distance;
                Vec3 direction = end.subtract(source).scale(1.0 / distance);
                Vec3 axis = stablePerpendicular(direction);
                Vec3 binormal = direction.cross(axis);
                float scale = entity.getScale();
                float strandPhase = phase + slot * 4.53f;
                float seed = pseudoRandom(31 * link.targetId + entity.getId() * 17) * Mth.TWO_PI;
                int segments = Mth.clamp(Mth.ceil(distance * 4.0), 16, 96);
                Vec3[] spine = new Vec3[segments + 1];
                Vec3[] arcA = new Vec3[segments + 1];
                Vec3[] arcB = new Vec3[segments + 1];
                float[] orbit = new float[segments + 1];
                // 用被占用的游离束相位驱动主束；继承近芯的摆向，远端收束到敌人。
                Vec3 idle = idleDirection(slot, time, phase);
                Vec3 rootBend = idle.subtract(direction.scale(idle.dot(direction)))
                        .scale(Math.min(scale * 0.37, distance * 0.25));
                float bend = (float) Math.min(distance * 0.15, scale * 0.56);
                for (int i = 0; i <= segments; ++i) {
                        float u = i / (float) segments;
                        float along = (float) (distance * u);
                        float envelope = Mth.sin(Mth.PI * u);
                        float departure = u * 13.0f * (float) Math.exp(-along / Math.max(0.12f, scale * 0.95f));
                        float wave = Mth.sin(along * 1.22f - time * 3.0f + strandPhase);
                        float ripple = Mth.sin(along * 3.24f + time * 5.1f - strandPhase);
                        spine[i] = source.lerp(end, u).add(rootBend.scale(departure * (1.0f - u)))
                                .add(axis.scale(bend * envelope * (0.79f * wave + 0.21f * ripple)))
                                .add(binormal.scale(bend * envelope
                                        * Mth.cos(along * 1.51f - time * 3.8f + strandPhase + seed) * 0.69f));
                        orbit[i] = (float) Math.min(scale * 0.096f, distance * 0.24) * Mth.sqrt(Math.max(0, envelope));
                }
                spine[0] = source; spine[segments] = end;
                for (int i = 0; i <= segments; ++i) {
                        float u = i / (float) segments;
                        float along = (float) distance * u;
                        Vec3 tangent = pathTangent(spine, i).normalize();
                        Vec3 normal = axis.subtract(tangent.scale(tangent.dot(axis)));
                        normal = normal.lengthSqr() < 1e-9 ? stablePerpendicular(tangent) : normal.normalize();
                        Vec3 up = tangent.cross(normal);
                        // 两支桥状细弧贴着同一条主束转动，带可连续重放的抖动，不逐帧抽随机数。
                        float turn = along * 3.85f - time * 11.5f + strandPhase;
                        float jag = Mth.sin(along * 15.6f - time * 14.8f + seed) * 0.44f;
                        float a = turn + jag;
                        float b = -turn * 0.83f + seed + 1.9f - jag * 0.91f;
                        arcA[i] = spine[i].add(normal.scale(Mth.cos(a) * orbit[i]))
                                .add(up.scale(Mth.sin(a) * orbit[i]));
                        arcB[i] = spine[i].add(normal.scale(Mth.cos(b) * orbit[i] * 0.81f))
                                .add(up.scale(Mth.sin(b) * orbit[i] * 0.81f));
                }
                arcA[0] = arcB[0] = source;
                arcA[segments] = arcB[segments] = end;

                Matrix4f matrix = pose.last().pose();
                ShaderInstance shader = FDShaderHandler.getBfgBridgeShader();
                if (shader == null || !FDShaderHandler.isBfgBridgeShaderLoaded()
                                || !(buffers instanceof MultiBufferSource.BufferSource batch)) {
                        int[] color = getBfgEffectChannels(entity, 0.35f);
                        VertexConsumer fallback = buffers.getBuffer(RenderType.lightning());
                        for (int i = 0; i < segments; ++i) {
                                Vec3 side = ribbonSide(camera, spine[i], pathTangent(spine, i), axis);
                                emitFlowQuad(fallback, matrix, source, spine[i], spine[i + 1], side,
                                        scale * 0.023f, scale * 0.023f, color[0], color[1], color[2], 190, 190);
                        }
                        return;
                }

                VertexConsumer ribbon = batch.getBuffer(BFG_BRIDGE_RENDER_TYPE);
                emitStrandRibbon(ribbon, matrix, camera, source, spine, axis, scale, 0);
                emitStrandRibbon(ribbon, matrix, camera, source, arcA, axis, scale, 1);
                emitStrandRibbon(ribbon, matrix, camera, source, arcB, axis, scale, 2);
                float[] color = getBfgEffectColor(entity);
                setUniform(shader, "Time", time);
                setUniform(shader, "Phase", strandPhase + seed);
                setUniform(shader, "Distance", (float) distance);
                setUniform(shader, "FlowColor", color[0], color[1], color[2], 1.0f);
                batch.endBatch(BFG_BRIDGE_RENDER_TYPE);
        }

        private static Vec3 pathTangent(Vec3[] points, int i) {
                Vec3 tangent = points[Math.min(i + 1, points.length - 1)].subtract(points[Math.max(0, i - 1)]);
                return tangent.lengthSqr() > 1e-10 ? tangent : points[points.length - 1].subtract(points[0]);
        }

        private void emitStrandRibbon(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, Vec3 source,
                        Vec3[] points, Vec3 axis, float scale, int layer) {
                int segments = points.length - 1;
                float vOffset = layer * 2.0f; // UV.y 的不同区间区分主电浆束和两支伴随电弧，仍是同一批。
                Vec3 side = ribbonSide(camera, points[0], pathTangent(points, 0), axis);
                for (int i = 0; i < segments; ++i) {
                        float u0 = i / (float) segments;
                        float u1 = (i + 1) / (float) segments;
                        Vec3 nextSide = ribbonSide(camera, points[i + 1], pathTangent(points, i + 1), axis);
                        if (side.dot(nextSide) < 0) nextSide = nextSide.scale(-1);
                        emitBridgeRibbonQuad(consumer, matrix, source, points[i], points[i + 1], side, nextSide,
                                strandWidth(scale, u0, layer), strandWidth(scale, u1, layer), 255, 255, 255, 255, 255,
                                u0, u1, vOffset, vOffset + 1.0f);
                        side = nextSide;
                }
        }

        private static float strandWidth(float scale, float u, int layer) {
                if (layer != 0) return scale * (layer == 1 ? 0.029f : 0.021f);
                float root = Math.max(0, 1.0f - u * 10.0f);
                float tip = Mth.clamp((u - 0.90f) * 10.0f, 0, 1);
                return scale * (0.063f + 0.045f * root + 0.050f * tip * tip);
        }

        private record StrandLink(int targetId, Vec3 end, double distance) { }

        private static Vec3 ribbonSide(Vec3 camera, Vec3 point, Vec3 tangent, Vec3 fallback) {
                Vec3 side = camera.subtract(point).cross(tangent);
                return side.lengthSqr() < 1e-10 ? fallback : side.normalize();
        }

        private Vec3 stablePerpendicular(Vec3 dir) {
                Vec3 axis = dir.cross(new Vec3(0.0, 1.0, 0.0));
                if (axis.length() <= 1e-6) {
                        axis = dir.cross(new Vec3(1.0, 0.0, 0.0));
                }
                return axis.normalize();
        }

        private void emitFlowQuad(VertexConsumer builder, Matrix4f mat, Vec3 entityPos, Vec3 p0, Vec3 p1, Vec3 right,
                        float halfWidth0, float halfWidth1, int r, int g, int b, int alpha0, int alpha1) {
                Vec3 r0 = right.scale(halfWidth0);
                Vec3 r1 = right.scale(halfWidth1);
                Vec3 v0 = p0.subtract(entityPos).add(r0);
                Vec3 v1 = p0.subtract(entityPos).subtract(r0);
                Vec3 v2 = p1.subtract(entityPos).subtract(r1);
                Vec3 v3 = p1.subtract(entityPos).add(r1);
                builder.vertex(mat, (float) v0.x, (float) v0.y, (float) v0.z).color(r, g, b, Mth.clamp(alpha0, 0, 255))
                                .endVertex();
                builder.vertex(mat, (float) v1.x, (float) v1.y, (float) v1.z).color(r, g, b, Mth.clamp(alpha0, 0, 255))
                                .endVertex();
                builder.vertex(mat, (float) v2.x, (float) v2.y, (float) v2.z).color(r, g, b, Mth.clamp(alpha1, 0, 255))
                                .endVertex();
                builder.vertex(mat, (float) v3.x, (float) v3.y, (float) v3.z).color(r, g, b, Mth.clamp(alpha1, 0, 255))
                                .endVertex();
        }

        private void emitBridgeRibbonQuad(VertexConsumer builder, Matrix4f mat, Vec3 entityPos, Vec3 p0, Vec3 p1,
                        Vec3 right0, Vec3 right1, float halfWidth0, float halfWidth1, int r, int g, int b, int alpha0,
                        int alpha1, float u0, float u1, float vMin, float vMax) {
                Vec3 r0 = right0.scale(halfWidth0);
                Vec3 r1 = right1.scale(halfWidth1);
                Vec3 v0 = p0.subtract(entityPos).add(r0);
                Vec3 v1 = p0.subtract(entityPos).subtract(r0);
                Vec3 v2 = p1.subtract(entityPos).subtract(r1);
                Vec3 v3 = p1.subtract(entityPos).add(r1);
                builder.vertex(mat, (float) v0.x, (float) v0.y, (float) v0.z).color(r, g, b, Mth.clamp(alpha0, 0, 255))
                                .uv(u0, vMax).endVertex();
                builder.vertex(mat, (float) v1.x, (float) v1.y, (float) v1.z).color(r, g, b, Mth.clamp(alpha0, 0, 255))
                                .uv(u0, vMin).endVertex();
                builder.vertex(mat, (float) v2.x, (float) v2.y, (float) v2.z).color(r, g, b, Mth.clamp(alpha1, 0, 255))
                                .uv(u1, vMin).endVertex();
                builder.vertex(mat, (float) v3.x, (float) v3.y, (float) v3.z).color(r, g, b, Mth.clamp(alpha1, 0, 255))
                                .uv(u1, vMax).endVertex();
        }

        private static float pseudoRandom(float seed) {
                return Mth.frac(Mth.sin(seed) * 43758.5453f);
        }

        private float[] getBfgEffectColor(T entity) {
                int hexColor = entity.getColor() & 0xFFFFFF;
                float r = ((hexColor >> 16) & 0xFF) / 255.0f;
                float g = ((hexColor >> 8) & 0xFF) / 255.0f;
                float b = (hexColor & 0xFF) / 255.0f;
                float max = Math.max(r, Math.max(g, b));
                if (max < 0.08f) {
                        return new float[] { 0.18f, 1.0f, 0.18f };
                }
                r /= max;
                g /= max;
                b /= max;
                return new float[] { Mth.clamp(r, 0.0f, 1.0f), Mth.clamp(g, 0.0f, 1.0f),
                                Mth.clamp(b, 0.0f, 1.0f) };
        }

        private int[] getBfgEffectChannels(T entity, float whiteMix) {
                float[] color = getBfgEffectColor(entity);
                return new int[] {
                                toColorChannel(mixColor(color[0], 1.0f, whiteMix)),
                                toColorChannel(mixColor(color[1], 1.0f, whiteMix)),
                                toColorChannel(mixColor(color[2], 1.0f, whiteMix))
                };
        }

        private static float mixColor(float from, float to, float amount) {
                return Mth.lerp(amount, from, to);
        }

        private static int toColorChannel(float value) {
                return Mth.clamp((int) (Mth.clamp(value, 0.0f, 1.0f) * 255.0f), 0, 255);
        }

        private void renderCoronaPlasmaCore(T entity, float time, float phase, int mask, PoseStack pose,
                        MultiBufferSource buffers, int packedLight) {
                ShaderInstance shader = FDShaderHandler.getBfgCoronaShader();
                if (shader == null || !FDShaderHandler.isBfgCoronaShaderLoaded()
                                || !(buffers instanceof MultiBufferSource.BufferSource batch)) {
                        renderLegacyPlasmaCore(entity, time * 20.0f, pose, buffers, packedLight);
                        return;
                }

                float[] tint = getBfgEffectColor(entity);
                VertexConsumer proxy = batch.getBuffer(BFG_CORONA_RENDER_TYPE);
                proxy.vertex(-1, -1, 0).color(255, 255, 255, 255).uv(0, 0).endVertex();
                proxy.vertex( 1, -1, 0).color(255, 255, 255, 255).uv(1, 0).endVertex();
                proxy.vertex( 1,  1, 0).color(255, 255, 255, 255).uv(1, 1).endVertex();
                proxy.vertex(-1,  1, 0).color(255, 255, 255, 255).uv(0, 1).endVertex();
                // 代理四边形仅确定屏幕覆盖，片元内以实际视线积分三维发光密度。
                Uniform volumePose = shader.getUniform("VolumePose");
                if (volumePose != null) volumePose.set(pose.last().pose());
                setUniform(shader, "Time", time);
                setUniform(shader, "Phase", phase);
                Uniform connected = shader.getUniform("ConnectedMask");
                if (connected != null) connected.set(mask);
                setUniform(shader, "Radius", entity.getScale() * 0.76f);
                setUniform(shader, "PlasmaColor", tint[0], tint[1], tint[2], 1.0f);
                batch.endBatch(BFG_CORONA_RENDER_TYPE);
        }

        private void renderLegacyPlasmaCore(T entity, float time, PoseStack matrixStack, MultiBufferSource bufferIn,
                        int packedLightIn) {
                matrixStack.pushPose();
                float coreScale = entity.getScale() * 0.35f;
                matrixStack.scale(coreScale, coreScale, coreScale);
                matrixStack.mulPose(Axis.YP.rotationDegrees(time * 10f));
                matrixStack.mulPose(Axis.XP.rotationDegrees(time * 10f));

                Matrix4f mat = matrixStack.last().pose();
                Matrix3f normal = matrixStack.last().normal();
                VertexConsumer builder = bufferIn
                                .getBuffer(RenderType.energySwirl(ENERGY_TEX, time * 0.01f, time * 0.01f));

                int[] fallbackColor = getBfgEffectChannels(entity, 0.12f);
                int r = fallbackColor[0], g = fallbackColor[1], b = fallbackColor[2];
                renderFace(builder, mat, normal, r, g, b, packedLightIn, -0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f,
                                0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f, 0, 0, 1);
                renderFace(builder, mat, normal, r, g, b, packedLightIn, 0.5f, -0.5f, -0.5f, -0.5f, -0.5f, -0.5f,
                                -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0, 0, -1);
                renderFace(builder, mat, normal, r, g, b, packedLightIn, -0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f,
                                0.5f, 0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0, 1, 0);
                renderFace(builder, mat, normal, r, g, b, packedLightIn, -0.5f, -0.5f, -0.5f, 0.5f, -0.5f, -0.5f,
                                0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0, -1, 0);
                renderFace(builder, mat, normal, r, g, b, packedLightIn, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, -0.5f,
                                0.5f, 0.5f, -0.5f, 0.5f, 0.5f, 0.5f, 1, 0, 0);
                renderFace(builder, mat, normal, r, g, b, packedLightIn, -0.5f, -0.5f, -0.5f, -0.5f, -0.5f, 0.5f,
                                -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, -0.5f, -1, 0, 0);
                matrixStack.popPose();
        }

        private static void setUniform(ShaderInstance shader, String name, float value) {
                if (shader == null) {
                        return;
                }
                Uniform uniform = shader.getUniform(name);
                if (uniform != null) {
                        uniform.set(value);
                }
        }

        private static void setUniform(ShaderInstance shader, String name, float x, float y, float z, float w) {
                if (shader == null) {
                        return;
                }
                Uniform uniform = shader.getUniform(name);
                if (uniform != null) {
                        uniform.set(x, y, z, w);
                }
        }

        private void renderFace(VertexConsumer builder, Matrix4f mat, Matrix3f normal, int r, int g, int b, int light,
                        float x0, float y0, float z0,
                        float x1, float y1, float z1,
                        float x2, float y2, float z2,
                        float x3, float y3, float z3,
                        float nx, float ny, float nz) {
                builder.vertex(mat, x0, y0, z0).color(r, g, b, 255).uv(0, 1).overlayCoords(OverlayTexture.NO_OVERLAY)
                                .uv2(light).normal(normal, nx, ny, nz).endVertex();
                builder.vertex(mat, x1, y1, z1).color(r, g, b, 255).uv(1, 1).overlayCoords(OverlayTexture.NO_OVERLAY)
                                .uv2(light).normal(normal, nx, ny, nz).endVertex();
                builder.vertex(mat, x2, y2, z2).color(r, g, b, 255).uv(1, 0).overlayCoords(OverlayTexture.NO_OVERLAY)
                                .uv2(light).normal(normal, nx, ny, nz).endVertex();
                builder.vertex(mat, x3, y3, z3).color(r, g, b, 255).uv(0, 0).overlayCoords(OverlayTexture.NO_OVERLAY)
                                .uv2(light).normal(normal, nx, ny, nz).endVertex();
        }

        private void renderTrail(T entity, float partialTicks, PoseStack matrixStack, MultiBufferSource bufferIn,
                        int packedLightIn) {
                List<Vec3> trail = entity.getTrailPositions(partialTicks);
                if (trail == null || trail.size() < 2)
                        return;

                ResourceLocation tex = getTextureLocation(entity);
                // Ensure we get a VertexConsumer to draw the trail and core highlight
                VertexConsumer builder = bufferIn.getBuffer(RenderType.entityTranslucent(tex));
                // Use eyes() render type for additive/emissive (glow) effect for the inner core
                VertexConsumer coreBuilder = bufferIn.getBuffer(RenderType.eyes(tex));

                Vec3 camPos = this.entityRenderDispatcher.camera.getPosition();
                double lerpX = Mth.lerp(partialTicks, entity.xo, entity.getX());
                double lerpY = Mth.lerp(partialTicks, entity.yo, entity.getY());
                double lerpZ = Mth.lerp(partialTicks, entity.zo, entity.getZ());
                Vec3 entityPos = new Vec3(lerpX, lerpY, lerpZ);

                List<Vec3> points = new java.util.ArrayList<>();
                points.add(entityPos);
                if (trail.size() > 1) {
                        points.addAll(trail.subList(1, trail.size()));
                }

                int count = points.size();
                float baseSize = 0.2f * entity.getScale(); // 基础宽度（full width）

                int hexColor = entity.getColor();
                int colorR = (hexColor >> 16) & 0xFF;
                int colorG = (hexColor >> 8) & 0xFF;
                int colorB = hexColor & 0xFF;

                final float sharpenStart = 0.75f; // 尾端从 75% 开始尖化

                // 预计算每个点的平滑切向（tangent），使用前后点平均
                Vec3[] tangents = new Vec3[count];
                for (int i = 0; i < count; i++) {
                        Vec3 prev = points.get(Math.max(0, i - 1));
                        Vec3 next = points.get(Math.min(count - 1, i + 1));
                        Vec3 t = next.subtract(prev);
                        double tlen = t.length();
                        if (tlen <= 1e-6) {
                                // fallback to forward direction
                                if (i < count - 1)
                                        t = points.get(i + 1).subtract(points.get(i));
                                else
                                        t = points.get(i).subtract(points.get(i - 1));
                        }
                        tangents[i] = t.normalize();
                }

                // 绘制每段：外层 + 内层高亮
                double offsetDist = 0.5 * entity.getScale();

                for (int i = 0; i < count - 1; i++) {
                        Vec3 p0 = points.get(i);
                        Vec3 p1 = points.get(i + 1);

                        p0 = p0.add(tangents[i].scale(offsetDist));
                        p1 = p1.add(tangents[i + 1].scale(offsetDist));

                        Vec3 r0 = p0.subtract(entityPos);
                        Vec3 r1 = p1.subtract(entityPos);

                        // 使用两端的切向平均以获得段切向（更平滑）
                        Vec3 tan0 = tangents[i];
                        Vec3 tan1 = tangents[i + 1];
                        Vec3 segTan = tan0.add(tan1).scale(0.5);
                        if (segTan.length() <= 1e-6)
                                segTan = p1.subtract(p0).normalize();
                        else
                                segTan = segTan.normalize();

                        // 计算右向量 = (cameraPos - point) x tangent
                        Vec3 viewDir = camPos.subtract(entityPos).subtract(r0);
                        Vec3 right = viewDir.cross(segTan);
                        if (right.length() <= 1e-6) {
                                // fallback to camera orientation right vector
                                Quaternionf camOrient = this.entityRenderDispatcher.cameraOrientation();
                                org.joml.Vector3f tmp = new org.joml.Vector3f(1f, 0f, 0f);
                                camOrient.transform(tmp);
                                right = new Vec3(tmp.x(), tmp.y(), tmp.z());
                        }
                        right = right.normalize();

                        // t along trail (0 newest -> 1 oldest)
                        float t0 = (float) i / (float) Math.max(1, count - 1);
                        float t1 = (float) (i + 1) / (float) Math.max(1, count - 1);

                        // widths
                        float outerHalf0 = baseSize * (1.0f - t0 * 0.7f) * 0.5f;
                        float outerHalf1 = baseSize * (1.0f - t1 * 0.7f) * 0.5f;
                        float innerHalf0 = outerHalf0 * 0.4f; // highlight is narrower
                        float innerHalf1 = outerHalf1 * 0.4f;

                        // sharpening at tail
                        if (t1 >= sharpenStart) {
                                float s = (t1 - sharpenStart) / (1f - sharpenStart);
                                s = Mth.clamp(s, 0f, 1f);
                                outerHalf1 *= (1f - s);
                                innerHalf1 *= (1f - s);
                        }
                        if (t0 >= sharpenStart) {
                                float s = (t0 - sharpenStart) / (1f - sharpenStart);
                                s = Mth.clamp(s, 0f, 1f);
                                outerHalf0 *= (1f - s);
                                innerHalf0 *= (1f - s);
                        }

                        // compute vertex positions
                        Vec3 o0a = r0.add(right.scale(outerHalf0));
                        Vec3 o0b = r0.subtract(right.scale(outerHalf0));
                        Vec3 o1a = r1.add(right.scale(outerHalf1));
                        Vec3 o1b = r1.subtract(right.scale(outerHalf1));

                        Vec3 c0a = r0.add(right.scale(innerHalf0));
                        Vec3 c0b = r0.subtract(right.scale(innerHalf0));
                        Vec3 c1a = r1.add(right.scale(innerHalf1));
                        Vec3 c1b = r1.subtract(right.scale(innerHalf1));

                        Matrix4f mat = matrixStack.last().pose();
                        Matrix3f normal = matrixStack.last().normal();

                        // colors: high-energy trail desaturates toward white while alpha drops.
                        float lerpOuter0 = 0.42f + t0 * 0.46f;
                        float lerpOuter1 = 0.42f + t1 * 0.46f;
                        float or0 = (colorR / 255f) * (1f - lerpOuter0) + lerpOuter0;
                        float og0 = (colorG / 255f) * (1f - lerpOuter0) + lerpOuter0;
                        float ob0 = (colorB / 255f) * (1f - lerpOuter0) + lerpOuter0;
                        float or1 = (colorR / 255f) * (1f - lerpOuter1) + lerpOuter1;
                        float og1 = (colorG / 255f) * (1f - lerpOuter1) + lerpOuter1;
                        float ob1 = (colorB / 255f) * (1f - lerpOuter1) + lerpOuter1;
                        float oAlpha0 = (1f - t0) * 0.85f;
                        float oAlpha1 = (1f - t1) * 0.65f;
                        oAlpha0 *= 1f;
                        oAlpha1 *= 1f;

                        float lerpInner0 = 0.64f + t0 * 0.28f;
                        float lerpInner1 = 0.64f + t1 * 0.28f;
                        float ir0 = (colorR / 255f) * (1f - lerpInner0) + lerpInner0;
                        float ig0 = (colorG / 255f) * (1f - lerpInner0) + lerpInner0;
                        float ib0 = (colorB / 255f) * (1f - lerpInner0) + lerpInner0;
                        float ir1 = (colorR / 255f) * (1f - lerpInner1) + lerpInner1;
                        float ig1 = (colorG / 255f) * (1f - lerpInner1) + lerpInner1;
                        float ib1 = (colorB / 255f) * (1f - lerpInner1) + lerpInner1;
                        float iAlpha0 = (1f - t0) * 0.95f;
                        float iAlpha1 = (1f - t1) * 0.75f;
                        // Boost inner color to make it glow (then clamp to [0,1])
                        final float glowBoost = 1.18f;
                        ir0 = Mth.clamp(ir0 * glowBoost, 0f, 1f);
                        ig0 = Mth.clamp(ig0 * glowBoost, 0f, 1f);
                        ib0 = Mth.clamp(ib0 * glowBoost, 0f, 1f);
                        ir1 = Mth.clamp(ir1 * glowBoost, 0f, 1f);
                        ig1 = Mth.clamp(ig1 * glowBoost, 0f, 1f);
                        ib1 = Mth.clamp(ib1 * glowBoost, 0f, 1f);
                        // Optionally increase alpha a bit for inner core
                        iAlpha0 = Mth.clamp(iAlpha0 * 1.1f, 0f, 1f);
                        iAlpha1 = Mth.clamp(iAlpha1 * 1.1f, 0f, 1f);

                        // draw outer quad (two triangles) v0a v0b v1b v1a
                        // To prevent Z-fighting or culling, we will render double-sided quads
                        builder.vertex(mat, (float) o0a.x, (float) o0a.y, (float) o0a.z)
                                        .color((int) (or0 * 255), (int) (og0 * 255), (int) (ob0 * 255),
                                                        (int) (oAlpha0 * 255))
                                        .uv(0f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, 1f)
                                        .endVertex();
                        builder.vertex(mat, (float) o0b.x, (float) o0b.y, (float) o0b.z)
                                        .color((int) (or0 * 255), (int) (og0 * 255), (int) (ob0 * 255),
                                                        (int) (oAlpha0 * 255))
                                        .uv(0f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, 1f)
                                        .endVertex();
                        builder.vertex(mat, (float) o1b.x, (float) o1b.y, (float) o1b.z)
                                        .color((int) (or1 * 255), (int) (og1 * 255), (int) (ob1 * 255),
                                                        (int) (oAlpha1 * 255))
                                        .uv(1f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, 1f)
                                        .endVertex();
                        builder.vertex(mat, (float) o1a.x, (float) o1a.y, (float) o1a.z)
                                        .color((int) (or1 * 255), (int) (og1 * 255), (int) (ob1 * 255),
                                                        (int) (oAlpha1 * 255))
                                        .uv(1f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, 1f)
                                        .endVertex();

                        // backface outer
                        builder.vertex(mat, (float) o1a.x, (float) o1a.y, (float) o1a.z)
                                        .color((int) (or1 * 255), (int) (og1 * 255), (int) (ob1 * 255),
                                                        (int) (oAlpha1 * 255))
                                        .uv(1f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, -1f)
                                        .endVertex();
                        builder.vertex(mat, (float) o1b.x, (float) o1b.y, (float) o1b.z)
                                        .color((int) (or1 * 255), (int) (og1 * 255), (int) (ob1 * 255),
                                                        (int) (oAlpha1 * 255))
                                        .uv(1f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, -1f)
                                        .endVertex();
                        builder.vertex(mat, (float) o0b.x, (float) o0b.y, (float) o0b.z)
                                        .color((int) (or0 * 255), (int) (og0 * 255), (int) (ob0 * 255),
                                                        (int) (oAlpha0 * 255))
                                        .uv(0f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, -1f)
                                        .endVertex();
                        builder.vertex(mat, (float) o0a.x, (float) o0a.y, (float) o0a.z)
                                        .color((int) (or0 * 255), (int) (og0 * 255), (int) (ob0 * 255),
                                                        (int) (oAlpha0 * 255))
                                        .uv(0f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, -1f)
                                        .endVertex();

                        // draw inner highlight quad (narrower)
                        coreBuilder.vertex(mat, (float) c0a.x, (float) c0a.y, (float) c0a.z)
                                        .color((int) (ir0 * 255), (int) (ig0 * 255), (int) (ib0 * 255),
                                                        (int) (iAlpha0 * 255))
                                        .uv(0f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, 1f)
                                        .endVertex();
                        coreBuilder.vertex(mat, (float) c0b.x, (float) c0b.y, (float) c0b.z)
                                        .color((int) (ir0 * 255), (int) (ig0 * 255), (int) (ib0 * 255),
                                                        (int) (iAlpha0 * 255))
                                        .uv(0f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, 1f)
                                        .endVertex();
                        coreBuilder.vertex(mat, (float) c1b.x, (float) c1b.y, (float) c1b.z)
                                        .color((int) (ir1 * 255), (int) (ig1 * 255), (int) (ib1 * 255),
                                                        (int) (iAlpha1 * 255))
                                        .uv(1f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, 1f)
                                        .endVertex();
                        coreBuilder.vertex(mat, (float) c1a.x, (float) c1a.y, (float) c1a.z)
                                        .color((int) (ir1 * 255), (int) (ig1 * 255), (int) (ib1 * 255),
                                                        (int) (iAlpha1 * 255))
                                        .uv(1f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, 1f)
                                        .endVertex();

                        // backface inner
                        coreBuilder.vertex(mat, (float) c1a.x, (float) c1a.y, (float) c1a.z)
                                        .color((int) (ir1 * 255), (int) (ig1 * 255), (int) (ib1 * 255),
                                                        (int) (iAlpha1 * 255))
                                        .uv(1f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, -1f)
                                        .endVertex();
                        coreBuilder.vertex(mat, (float) c1b.x, (float) c1b.y, (float) c1b.z)
                                        .color((int) (ir1 * 255), (int) (ig1 * 255), (int) (ib1 * 255),
                                                        (int) (iAlpha1 * 255))
                                        .uv(1f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, -1f)
                                        .endVertex();
                        coreBuilder.vertex(mat, (float) c0b.x, (float) c0b.y, (float) c0b.z)
                                        .color((int) (ir0 * 255), (int) (ig0 * 255), (int) (ib0 * 255),
                                                        (int) (iAlpha0 * 255))
                                        .uv(0f, 1f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, -1f)
                                        .endVertex();
                        coreBuilder.vertex(mat, (float) c0a.x, (float) c0a.y, (float) c0a.z)
                                        .color((int) (ir0 * 255), (int) (ig0 * 255), (int) (ib0 * 255),
                                                        (int) (iAlpha0 * 255))
                                        .uv(0f, 0f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packedLightIn)
                                        .normal(normal, 0f, 0f, -1f)
                                        .endVertex();
                }
        }

        @Override
        public boolean shouldRender(T p_114491_, Frustum p_114492_, double p_114493_, double p_114494_,
                        double p_114495_) {
                return true;
        }
}
