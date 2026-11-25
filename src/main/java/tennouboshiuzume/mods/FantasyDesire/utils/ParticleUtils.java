package tennouboshiuzume.mods.FantasyDesire.utils;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.particle.BladeRiftParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.particle.CosmicCleaveParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.particle.GlowingLineParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.particle.AstraLightningParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.particle.AstraStarParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.particle.TechExplosionParticleOptions;

import java.util.Random;

public class ParticleUtils {
    /** 一个参数包对应一个完整 Tech 冲击；只在调用方选定的一侧生成。范围单位为格半径。 */
    public static void spawnTechExplosion(Level level, Vec3 center, TechExplosionParticleOptions options) {
        spawnExplosionVisual(level, center, options);
    }

    public static void spawnExplosionVisual(Level level, Vec3 center, TechExplosionParticleOptions options) {
        if (level == null || center == null || options == null || !Double.isFinite(center.x) || !Double.isFinite(center.y)
                || !Double.isFinite(center.z) || Math.abs(center.x) > 3.0E7 || Math.abs(center.y) > 3.0E7
                || Math.abs(center.z) > 3.0E7) throw new IllegalArgumentException("无效的爆炸粒子中心");
        if (level instanceof ServerLevel server) {
            sendForceParticles(server, options, center.x, center.y, center.z, 1, 0, 0, 0, 0, 64 + options.radius());
        } else if (level.isClientSide()) level.addParticle(options, true, center.x, center.y, center.z, 0, 0, 0);
    }

    /** 生成一颗有精确初速度的星芒，速度单位为格/tick；调用方选择服务端或客户端其中一侧。 */
    public static void spawnAstraStar(Level level, Vec3 position, Vec3 velocity, AstraStarParticleOptions options,
            float speed) {
        if (position == null || velocity == null
                || !Double.isFinite(position.x) || !Double.isFinite(position.y) || !Double.isFinite(position.z)
                || Math.abs(position.x) > 3.0E7 || Math.abs(position.y) > 3.0E7 || Math.abs(position.z) > 3.0E7
                || !Float.isFinite((float) velocity.x) || !Float.isFinite((float) velocity.y)
                || !Float.isFinite((float) velocity.z)) {
            throw new IllegalArgumentException("星芒位置必须在世界范围内，速度必须可表示为有限浮点数");
        }
        if (level instanceof ServerLevel serverLevel) {
            sendForceParticles(serverLevel, options, position.x, position.y, position.z, 0,
                    velocity.x, velocity.y, velocity.z, speed, 64.0);
        }
    }

    // 强制向范围内玩家发送结构化粒子数据包，避免客户端限流破坏分段特效。
    public static <T extends ParticleOptions> int sendForceParticles(ServerLevel level, T particle, double x, double y,
            double z, int count, double deltaX, double deltaY, double deltaZ, double speed, double radius) {
        net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket packet = new net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket(
                particle, true, x, y, z, (float) deltaX, (float) deltaY, (float) deltaZ, (float) speed, count);
        int j = 0;
        for (net.minecraft.server.level.ServerPlayer serverplayer : level.players()) {
            if (serverplayer.distanceToSqr(x, y, z) <= radius * radius) {
                serverplayer.connection.send(packet);
                ++j;
            }
        }
        return j;
    }

    /** 在目标中心生成一道随机朝向的刃裂粒子。 */
    public static void spawnRandomBladeRift(Entity entity, float halfLength, int lifetime, float length, float width,
            int innerColor, int outerColor) {
        if (entity == null || entity.level().isClientSide()) {
            return;
        }
        RandomSource random = entity.level().random;
        Vec3 base = new Vec3(0, 0, halfLength)
                .yRot((float) Math.toRadians(random.nextInt(360)))
                .xRot((float) Math.toRadians(random.nextInt(360)));
        Vec3 center = entity.position().add(0, entity.getBbHeight() * 0.5, 0);
        spwanBladeRiftParticles(entity.level(), center.add(base), center.subtract(base), lifetime, length, width,
                innerColor, outerColor);
    }

    /** 生成链式的闪电，已经是很old的实现了，未来换掉 */
    public static void LightBoltParticles(Level level, Vec3 start, Vec3 end, int color, float thickness, int lifetime,
            float alpha, boolean fade, double randomness, int maxSegments) {
        if (level instanceof ServerLevel serverLevel) {
            spawnSegment(serverLevel, start, end, color, thickness, lifetime, alpha, fade, randomness,
                    Mth.clamp(maxSegments, 1, 32));
        }
    }

    private static void spawnSegment(ServerLevel serverLevel, Vec3 start, Vec3 end,
            int color, float thickness, int lifetime, float alpha,
            boolean fade, double randomness, int remainingPoints) {
        // 递归终止条件：只剩一个端点
        if (remainingPoints <= 1) {
            Vec3 midPoint = start.add(end).scale(0.5);
            GlowingLineParticleOptions opts = new GlowingLineParticleOptions(start, end, color, thickness, alpha, fade,
                    lifetime);
            sendForceParticles(serverLevel, opts, midPoint.x, midPoint.y, midPoint.z, 1, 0, 0, 0, 0, 64.0);
            return;
        }
        // 计算中点并加入随机偏移
        Vec3 mid = start.add(end).scale(0.5);
        double distance = start.distanceTo(end);
        double maxOffset = Math.min(randomness, distance * 0.5);
        Vec3 midWithRandom = mid.add(new Vec3(
                (Math.random() - 0.5) * maxOffset,
                (Math.random() - 0.5) * maxOffset,
                (Math.random() - 0.5) * maxOffset));
        // 将剩余端点数分配给左右两条子线段
        int leftPoints = remainingPoints / 2;
        int rightPoints = remainingPoints - leftPoints;
        spawnSegment(serverLevel, start, midWithRandom, color, thickness, lifetime, alpha, fade, randomness,
                leftPoints);
        spawnSegment(serverLevel, midWithRandom, end, color, thickness, lifetime, alpha, fade, randomness, rightPoints);
    }

    /** 兼容旧调用：旧线段数换成含首尾的节点数，旧圆环半径改为星芒尺寸。 */
    public static void AstraLightningParticles(Level level, Vec3 start, Vec3 end, int color, float thickness,
            int lifetime, float alpha, boolean fade, double randomness, int maxSegments, float ringRadius) {
        AstraLightningParticles(level, start, end, color, thickness, lifetime, alpha, fade, randomness,
                Mth.clamp(maxSegments, 1, 32) + 1, Math.abs(ringRadius), level.random.nextLong());
    }

    /** 服务端出生；显式指定种子时，每个客户端生成完全相同的整条折线。 */
    public static void AstraLightningParticles(Level level, Vec3 start, Vec3 end, int color, float thickness,
            int lifetime, float alpha, boolean fade, double randomness, int maxEndpoints, float starRadius, long seed) {
        if (level instanceof ServerLevel) {
            spawnAstraLightning(level, new AstraLightningParticleOptions(start, end, color, thickness, lifetime,
                    alpha, fade, randomness, maxEndpoints, starRadius, seed));
        }
    }

    /** 在起点生成一个粒子；服务端只发送一份参数，客户端也可直接调用。 */
    public static void spawnAstraLightning(Level level, AstraLightningParticleOptions options) {
        Vec3 start = options.start;
        if (level instanceof ServerLevel serverLevel) {
            // 以起点发送，额外覆盖整条闪电的距离，避免原来的中点发送约定遗漏远端观察者。
            double radius = 64.0 + start.distanceTo(options.end);
            sendForceParticles(serverLevel, options, start.x, start.y, start.z, 1, 0, 0, 0, 0, radius);
        } else if (level.isClientSide()) {
            level.addParticle(options, true, start.x, start.y, start.z, 0, 0, 0);
        }
    }

    /** 空间斩痕；只在服务端或客户端其中一侧调用，避免重复生成。颜色仅染边缘。 */
    public static void spawnCosmicCleaveParticles(Level level, Vec3 start, Vec3 end, int lifetime,
            int edgeColor) {
        spawnCosmicCleaveParticles(level, start, end, lifetime, edgeColor, level.random.nextLong());
    }

    /** 显式种子由发送端决定；所有客户端复现同一道裂口的曲折和余屑轨迹。 */
    public static void spawnCosmicCleaveParticles(Level level, Vec3 start, Vec3 end, int lifetime,
            int edgeColor, long seed) {
        CosmicCleaveParticleOptions options = new CosmicCleaveParticleOptions(start, end, lifetime, edgeColor, seed);
        Vec3 center = start.scale(0.5).add(end.scale(0.5));
        if (level instanceof ServerLevel serverLevel) {
            // 包含完整长轴、同比宽厚与余屑，避免长切痕远端观察者收不到参数。
            double radius = 96.0 + start.distanceTo(end) + 5.0;
            sendForceParticles(serverLevel, options, center.x, center.y, center.z, 1, 0, 0, 0, 0, radius);
        } else if (level.isClientSide()) {
            level.addParticle(options, true, center.x, center.y, center.z, 0, 0, 0);
        }
    }

    /** 剑痕粒子 */
    public static void spwanBladeRiftParticles(Level level, Vec3 start, Vec3 end, int lifetime, float length,
            float width,
            int innerColor, int outerColor) {
        if (level instanceof ServerLevel serverLevel) {
            Vec3 midPoint = start.add(end).scale(0.5);
            BladeRiftParticleOptions opts = new BladeRiftParticleOptions(start, end, lifetime, length, width,
                    innerColor, outerColor);
            sendForceParticles(serverLevel, opts, midPoint.x, midPoint.y, midPoint.z, 1, 0, 0, 0, 0, 64.0);
        }
    }
}
