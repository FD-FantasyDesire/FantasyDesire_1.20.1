package tennouboshiuzume.mods.FantasyDesire.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.TechExplosionRenderer;
import tennouboshiuzume.mods.FantasyDesire.particle.TechExplosionParticleOptions;

/** 一个 Minecraft 粒子承载一次完整冲击；由粒子引擎计龄，独立渲染器负责五个源组件。 */
public final class TechExplosionParticle extends Particle {
    public final TechExplosionParticleOptions options;
    public final Vec3 center;
    public final float[] variation;

    private TechExplosionParticle(ClientLevel level, double x, double y, double z, TechExplosionParticleOptions options) {
        super(level, x, y, z);
        this.options = options;
        variation = options.variation();
        center = new Vec3(x, y, z);
        lifetime = options.lifetime();
        hasPhysics = false;
        setBoundingBox(new AABB(center, center).inflate(options.radius()));
    }

    public boolean belongsTo(ClientLevel current) { return level == current; }
    public float progress(float partialTick) { return Math.min(1, Math.max(0, (age + partialTick) / lifetime)); }
    @Override public void tick() { if (++age >= lifetime) remove(); }
    @Override public void render(VertexConsumer consumer, Camera camera, float partialTick) { }
    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.NO_RENDER; }

    public static final class Provider implements ParticleProvider<TechExplosionParticleOptions> {
        @Override public Particle createParticle(TechExplosionParticleOptions options, ClientLevel level,
                double x, double y, double z, double vx, double vy, double vz) {
            if (level == null || options == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || Math.abs(x) > 3.0E7 || Math.abs(y) > 3.0E7 || Math.abs(z) > 3.0E7) return null;
            TechExplosionParticle particle = new TechExplosionParticle(level, x, y, z, options);
            TechExplosionRenderer.add(particle, level);
            return particle;
        }
    }
}
