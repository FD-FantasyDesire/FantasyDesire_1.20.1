package tennouboshiuzume.mods.FantasyDesire.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CosmicCleaveRenderer;
import tennouboshiuzume.mods.FantasyDesire.particle.CosmicCleaveParticleOptions;

public final class CosmicCleaveParticleProvider implements ParticleProvider<CosmicCleaveParticleOptions> {
    @Override
    public Particle createParticle(CosmicCleaveParticleOptions options, ClientLevel level,
            double x, double y, double z, double vx, double vy, double vz) {
        CosmicCleaveParticle particle = new CosmicCleaveParticle(level, options);
        CosmicCleaveRenderer.add(particle, level);
        return particle;
    }
}
