package tennouboshiuzume.mods.FantasyDesire.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.particle.CosmicCleaveParticleOptions;

/** 仅负责游戏 tick 生命周期；几何、星海和溢出星屑由统一渲染器一次绘制。 */
public final class CosmicCleaveParticle extends Particle {
    // 原型第一道裂口的半长、半宽、半厚；端点距离只改变整体尺度。
    private static final float WIDTH_RATIO = 0.47F / 3.1F;
    private static final float THICKNESS_RATIO = 0.28F / 3.1F;
    public final CosmicCleaveParticleOptions options;
    public final Vec3 center, axis;
    public final float halfLength, halfWidth, halfThickness, seed;
    public final Vec3 normal;

    public CosmicCleaveParticle(ClientLevel level, CosmicCleaveParticleOptions options) {
        super(level, options.start.x * 0.5 + options.end.x * 0.5,
                options.start.y * 0.5 + options.end.y * 0.5, options.start.z * 0.5 + options.end.z * 0.5);
        this.options = options;
        center = options.start.scale(0.5).add(options.end.scale(0.5));
        Vec3 segment = options.end.subtract(options.start);
        // Vec3.normalize 会把长度小于 1e-4 的向量归零；有效短切痕也需要真实长轴。
        axis = segment.scale(1.0 / segment.length());
        halfLength = (float) (segment.length() * 0.5);
        halfWidth = halfLength * WIDTH_RATIO;
        halfThickness = halfLength * THICKNESS_RATIO;
        // 两端无法指定绕长轴的旋转；固定选择世界 Z 轴在长轴垂面上的投影，退化时使用 Y 轴。
        Vec3 reference = Math.abs(axis.z) < 0.9 ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
        normal = reference.subtract(axis.scale(reference.dot(axis))).normalize();
        seed = options.shaderSeed();
        lifetime = options.lifetime;
        hasPhysics = false;
        // 包含楔体和向外飘移的星屑，不能只用中心粒子的默认小包围盒。
        setBoundingBox(new AABB(options.start, options.end).inflate(halfWidth * 1.5 + halfThickness + 2.5));
    }

    public boolean belongsTo(ClientLevel current) {
        return level == current;
    }

    public float elapsedSeconds(float partialTick) {
        return (age + partialTick) * 0.05F;
    }

    public float lifetimeSeconds() {
        return lifetime * 0.05F;
    }

    @Override
    public boolean shouldCull() {
        return false;
    }

    @Override
    public void tick() {
        if (++age >= lifetime) remove();
    }

    @Override
    public void render(VertexConsumer consumer, Camera camera, float partialTick) {
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.NO_RENDER;
    }
}
