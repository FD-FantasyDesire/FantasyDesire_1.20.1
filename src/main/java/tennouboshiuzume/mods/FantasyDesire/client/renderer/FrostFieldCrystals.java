package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.mixin.client.BlendModeAccessor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 寒霜风暴领域内部附着冰晶簇：
 * 采用与超 SA (fd_glacier_wave) 完全一致的 18 面全封闭六棱带肩尖塔造型、地下破面弹出动画与深海蓝宝石折射材质。
 */
final class FrostFieldCrystals {
    private static final int MAX_CLUSTERS = 112;
    private static final int TERRAIN_REFRESH_TICKS = 10;
    private static final int HEX_SIDES = 6;

    private final Map<SurfaceKey, Crystal> roots = new HashMap<>();
    private final long fieldSeed;
    private long lastUpdate = Long.MIN_VALUE;
    private Vec3 lastCenter = Vec3.ZERO;
    private float lastRadius;

    FrostFieldCrystals(long fieldSeed) {
        this.fieldSeed = fieldSeed;
    }

    void update(ClientLevel level, LivingEntity owner, Vec3 center, float radius) {
        long now = level.getGameTime();
        if (lastUpdate != Long.MIN_VALUE && now - lastUpdate < TERRAIN_REFRESH_TICKS
                && (now - lastUpdate < 2 || (lastCenter.distanceToSqr(center) < 1.0 && lastRadius == radius))) {
            return;
        }
        lastUpdate = now;
        lastCenter = center;
        lastRadius = radius;

        double spacing = Math.max(2.6, radius / 5.5);
        double reachRadius = Math.max(0.0, radius - 0.30);
        List<Candidate> candidates = new ArrayList<>();
        for (Direction face : Direction.values()) {
            Vec3 normal = Vec3.atLowerCornerOf(face.getNormal());
            Vec3 tangent = face.getAxis() == Direction.Axis.Y ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
            Vec3 bitangent = tangent.cross(normal);
            double centerU = center.dot(tangent);
            double centerV = center.dot(bitangent);
            int minU = Mth.floor((centerU - radius) / spacing);
            int maxU = Mth.floor((centerU + radius) / spacing);
            int minV = Mth.floor((centerV - radius) / spacing);
            int maxV = Mth.floor((centerV + radius) / spacing);
            for (int u = minU; u <= maxU; ++u) {
                for (int v = minV; v <= maxV; ++v) {
                    SurfaceKey key = new SurfaceKey(face, u, v);
                    long seed = fieldSeed ^ (long) u * 0x632BE59BD9B4E019L
                            ^ (long) v * 0x9E3779B97F4A7C15L ^ (long) face.ordinal() * 0x94D049BB133111EBL;
                    if (random(seed + 19) < 0.20F) continue;
                    double du = (u + 0.14 + random(seed + 31) * 0.72) * spacing - centerU;
                    double dv = (v + 0.14 + random(seed + 47) * 0.72) * spacing - centerV;
                    double reachSquared = reachRadius * reachRadius - du * du - dv * dv;
                    if (reachSquared <= 0.0) continue;
                    Vec3 from = center.add(tangent.scale(du)).add(bitangent.scale(dv));
                    Vec3 to = from.subtract(normal.scale(Math.sqrt(reachSquared)));
                    if (from.y < level.getMinBuildHeight() || from.y >= level.getMaxBuildHeight()
                            || !level.hasChunkAt(BlockPos.containing(from))
                            || !level.hasChunkAt(BlockPos.containing(to))) continue;
                    BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, owner));
                    if (hit.getType() != HitResult.Type.BLOCK || hit.isInside() || hit.getDirection() != face
                            || hit.getLocation().distanceToSqr(center) >= reachRadius * reachRadius) continue;
                    // 根部略微沉入附着面内部 0.06 格，配合底部六棱基锥封口，彻底杜绝任何视角下的底部悬空镂空
                    Vec3 root = hit.getLocation().subtract(normal.scale(0.06));
                    candidates.add(new Candidate(key, root, seed));
                }
            }
        }
        candidates.sort(Comparator.comparingDouble(c -> random(c.seed + 73)));
        Map<SurfaceKey, Crystal> next = new HashMap<>();
        for (Candidate candidate : candidates) {
            Crystal previous = roots.get(candidate.key);
            Crystal crystal = previous != null && previous.root.distanceToSqr(candidate.root) < 0.002
                    ? previous : createCrystal(candidate.root, candidate.key.face, candidate.seed, now);
            next.put(candidate.key, crystal);
            if (next.size() >= MAX_CLUSTERS) break;
        }
        roots.clear();
        roots.putAll(next);
    }

    void render(VertexBuffer vbo, int iceSheetTextureId, int frostRibbonTextureId,
            Matrix4f viewProjection, Vec3 camera, Vec3 fieldCenter, float radius,
            float fieldAge, float pulseRadius, long now, float partialTick) {
        if (roots.isEmpty() || !FDShaderHandler.isFrostCrystalShaderLoaded()) return;
        ShaderInstance shader = FDShaderHandler.getFrostCrystalShader();
        if (shader == null) return;

        shader.setSampler("IceSheetSampler", iceSheetTextureId);
        shader.setSampler("FrostRibbonSampler", frostRibbonTextureId);
        shader.safeGetUniform("ViewProj").set(viewProjection);
        shader.safeGetUniform("CameraPosition").set(0.0F, 0.0F, 0.0F);
        shader.safeGetUniform("FieldCenter").set((float) fieldCenter.x, (float) fieldCenter.y, (float) fieldCenter.z);
        shader.safeGetUniform("FieldRadius").set(radius);
        shader.safeGetUniform("PulseRadius").set(pulseRadius);

        RenderSystem.disableCull();
        List<Crystal> sorted = new ArrayList<>(roots.values());
        sorted.sort(Comparator.comparingDouble((Crystal c) -> c.root.distanceToSqr(camera)).reversed());

        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        int count = 0;
        for (Crystal crystal : sorted) {
            Vec3 root = crystal.root.subtract(camera);
            float distance = (float) root.distanceTo(fieldCenter);
            float bornAge = (float) Math.min(200.0, now - crystal.born + partialTick);
            float availableAge = Math.min(bornAge, fieldAge - distance / 10.5F * 20.0F);
            float boundaryVis = smooth((radius - distance) / 0.75F) * smooth((distance - 0.85F) / 0.55F);
            if (boundaryVis <= 0.002F) continue;

            for (Shard shard : crystal.shards) {
                float localTicks = availableAge - shard.delayTicks;
                if (localTicks <= 0.0F) continue;
                float growT = smooth(localTicks / shard.durationTicks);
                // 与超 SA 相同的三次爆发弹出与地下冲出位移
                float burst = 1.0F - (1.0F - growT) * (1.0F - growT) * (1.0F - growT);
                float scale = 0.06F + 0.94F * burst;
                float launchOffset = (1.0F - burst) * (shard.height * 0.52F + 0.32F);
                float birthFlash = (float) Math.exp(-localTicks * 0.42F);

                Vec3 origin = root.subtract(shard.growAxis.scale(launchOffset));
                for (CrystalVertex vertex : shard.vertices) {
                    emitVertex(builder, origin, vertex, scale, shard.seedNorm, birthFlash, boundaryVis);
                }
                ++count;
            }
        }
        BufferBuilder.RenderedBuffer built = builder.end();
        if (count == 0) {
            built.release();
        } else {
            vbo.bind();
            vbo.upload(built);
            BlendModeAccessor.fantasydesire$setLastApplied(null);
            shader.apply();
            try {
                vbo.draw();
            } finally {
                shader.clear();
            }
        }
    }

    private static Crystal createCrystal(Vec3 root, Direction face, long seed, long born) {
        Vec3 surfaceNormal = Vec3.atLowerCornerOf(face.getNormal());
        Vec3 tangent = face.getAxis() == Direction.Axis.Y ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 bitangent = tangent.cross(surfaceNormal);

        // 1 枚主尖塔 + 2~3 枚外张副晶刺，构成与超 SA 同风格的六棱冰晶簇
        int shardCount = 2 + (int) (random(seed + 101) * 3.0F);
        List<Shard> shards = new ArrayList<>(shardCount);
        float clusterDelay = random(seed + 113) * 6.0F;

        for (int i = 0; i < shardCount; ++i) {
            long shardSeed = seed + (i + 1L) * 0x9E3779B97F4A7C15L;
            boolean primary = (i == 0);
            float height = primary
                    ? 1.05F + random(shardSeed + 3) * 0.85F
                    : 0.52F + random(shardSeed + 3) * 0.68F;
            float radius = height * (0.16F + random(shardSeed + 5) * 0.07F);
            float shoulderRatio = 0.50F + random(shardSeed + 17) * 0.18F;
            float shoulderScale = 0.56F + random(shardSeed + 23) * 0.24F;
            float angleOffset = random(shardSeed + 7) * 0.52F;

            float leanAz = (i * 2.3999632F) + random(shardSeed + 11) * 0.9F;
            double leanAmt = primary
                    ? 0.08 + random(shardSeed + 13) * 0.18
                    : 0.34 + random(shardSeed + 13) * 0.38;
            Vec3 radialTangent = tangent.scale(Math.cos(leanAz)).add(bitangent.scale(Math.sin(leanAz)));
            Vec3 growAxis = surfaceNormal.add(radialTangent.scale(leanAmt)).normalize();
            Vec3 basisA = growAxis.cross(radialTangent.lengthSqr() > 1e-4 ? radialTangent : tangent).normalize();
            Vec3 basisB = growAxis.cross(basisA).normalize();

            // 簇内微偏移，让副晶围绕主晶根部错落排布
            Vec3 localRoot = primary ? Vec3.ZERO : radialTangent.scale(radius * 0.65);

            Vec3[] lower = new Vec3[HEX_SIDES];
            Vec3[] shoulder = new Vec3[HEX_SIDES];
            for (int s = 0; s < HEX_SIDES; ++s) {
                double ringAngle = (Math.PI * 2.0 * s / HEX_SIDES) + angleOffset;
                double cornerScale = 0.74 + random(shardSeed * 7 + s * 31L + 41) * 0.46;
                Vec3 ringDir = basisA.scale(Math.cos(ringAngle)).add(basisB.scale(Math.sin(ringAngle)));
                Vec3 lowPt = localRoot.add(ringDir.scale(radius * cornerScale));
                // 底座贴齐附着面切平面并向下延伸基锥封底
                lowPt = lowPt.subtract(surfaceNormal.scale(lowPt.dot(surfaceNormal)));
                lower[s] = lowPt;
                shoulder[s] = localRoot.add(growAxis.scale(height * shoulderRatio))
                        .add(ringDir.scale(radius * shoulderScale * cornerScale));
            }
            Vec3 tip = localRoot.add(growAxis.scale(height));
            Vec3 baseApex = localRoot.subtract(growAxis.scale(radius * 0.65));

            // 18 个面（6 下柱四边形 = 12 三角 + 6 尖锥三角 + 6 封底基锥三角 = 24 三角 = 72 顶点）
            List<CrystalVertex> mesh = new ArrayList<>(HEX_SIDES * 12);
            for (int s = 0; s < HEX_SIDES; ++s) {
                int next = (s + 1) % HEX_SIDES;
                Vec3 a = lower[s], b = lower[next], c = shoulder[next], d = shoulder[s];
                Vec3 lowerNormal = b.subtract(a).cross(d.subtract(a)).normalize();
                addTri(mesh, a, 0.0F, 0.0F, b, 1.0F, 0.0F, c, 1.0F, shoulderRatio, lowerNormal);
                addTri(mesh, a, 0.0F, 0.0F, c, 1.0F, shoulderRatio, d, 0.0F, shoulderRatio, lowerNormal);

                Vec3 upperNormal = c.subtract(d).cross(tip.subtract(d)).normalize();
                addTri(mesh, d, 0.0F, shoulderRatio, c, 1.0F, shoulderRatio, tip, 0.5F, 1.0F, upperNormal);

                Vec3 capNormal = a.subtract(b).cross(baseApex.subtract(b)).normalize();
                addTri(mesh, b, 1.0F, 0.0F, a, 0.0F, 0.0F, baseApex, 0.5F, 0.0F, capNormal);
            }

            shards.add(new Shard(
                    mesh.toArray(CrystalVertex[]::new),
                    growAxis,
                    height,
                    random(shardSeed + 71),
                    clusterDelay + (primary ? 0.0F : 1.5F + random(shardSeed + 53) * 4.5F),
                    5.5F + random(shardSeed + 59) * 4.0F));
        }
        return new Crystal(root, born, shards);
    }

    private static void addTri(List<CrystalVertex> mesh,
            Vec3 p0, float u0, float v0,
            Vec3 p1, float u1, float v1,
            Vec3 p2, float u2, float v2,
            Vec3 normal) {
        mesh.add(new CrystalVertex(p0, u0, v0, normal));
        mesh.add(new CrystalVertex(p1, u1, v1, normal));
        mesh.add(new CrystalVertex(p2, u2, v2, normal));
    }

    private static void emitVertex(BufferBuilder builder, Vec3 origin, CrystalVertex v,
            float scale, float seedNorm, float birthFlash, float visibility) {
        builder.vertex(
                        origin.x + v.offset.x * scale,
                        origin.y + v.offset.y * scale,
                        origin.z + v.offset.z * scale)
                .uv(v.u, v.v)
                .color(seedNorm, birthFlash, visibility, 1.0F)
                .normal((float) v.normal.x, (float) v.normal.y, (float) v.normal.z)
                .endVertex();
    }

    private static float smooth(float value) {
        float t = Mth.clamp(value, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static float random(long key) {
        key = (key ^ (key >>> 30)) * 0xBF58476D1CE4E5B9L;
        key = (key ^ (key >>> 27)) * 0x94D049BB133111EBL;
        return ((key ^ (key >>> 31)) & 0xFFFFFFL) / 16777216.0F;
    }

    private record SurfaceKey(Direction face, int u, int v) {}
    private record Candidate(SurfaceKey key, Vec3 root, long seed) {}
    private record Crystal(Vec3 root, long born, List<Shard> shards) {}
    private record Shard(CrystalVertex[] vertices, Vec3 growAxis, float height, float seedNorm,
                         float delayTicks, float durationTicks) {}
    private record CrystalVertex(Vec3 offset, float u, float v, Vec3 normal) {}
}
