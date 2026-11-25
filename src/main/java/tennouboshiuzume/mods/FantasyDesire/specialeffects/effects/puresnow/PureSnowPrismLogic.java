package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow;

import java.util.List;
import java.util.UUID;

import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource;

/** 七槽目标映射与共享伤害时钟；时间单位均为游戏刻。 */
public final class PureSnowPrismLogic {
    public static final int PRISM_COUNT = 7;
    public static final int DURATION = 600;
    public static final int RANGE = 32;
    public static final int TARGET_SCAN_INTERVAL = 10;
    public static final int TARGET_ROTATION_INTERVAL = 40;
    public static final int DAMAGE_INTERVAL = 10;
    public static final int MAX_HITS_PER_PRISM = 16;
    public static final double BEAM_RADIUS = .25;
    public static final double PRISM_ORBIT_RADIUS = 2.65;
    public static final double PRISM_ORBIT_SPEED = 1.05;
    public static final double PRISM_HEIGHT_ABOVE_HEAD = 2.8;
    public static final float PRISM_SCALE = 1.75F;
    public static final double CONVERGENCE_DISTANCE = 4.5;
    // 单色和不足七色的合束按每通道 0.2 倍；完整虹彩公共段按七种各 0.25 倍。
    public static final float DAMAGE_RATIO = .2F;
    public static final float RAINBOW_DAMAGE_RATIO = .25F;
    public static final List<net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType>> SINS = List
            .of(
                    FDDamageSource.WRATH, FDDamageSource.LUST, FDDamageSource.SLOTH, FDDamageSource.GLUTTONY,
                    FDDamageSource.GLOOM, FDDamageSource.PRIDE, FDDamageSource.ENVY);

    private PureSnowPrismLogic() {
    }

    public static Vec3 orbitCenter(AABB playerBounds) {
        return new Vec3((playerBounds.minX + playerBounds.maxX) * .5,
                playerBounds.maxY + PRISM_HEIGHT_ABOVE_HEAD, (playerBounds.minZ + playerBounds.maxZ) * .5);
    }

    public static Vec3 source(Vec3 center, UUID castId, int slot, double ageSeconds) {
        return center.add(orbitNormal(castId, slot, ageSeconds).scale(PRISM_ORBIT_RADIUS));
    }

    /**
     * 倾角进动七曜星冕浑仪轨：七枚棱镜共享同一倾角星盘平面并按 2π/7 光谱顺序同向匀速公转，
     * 辅以缓慢浑仪进动与三阶谐波微起伏，彻底消除随机轨道结团、互穿与光束乱麻交叉。
     */
    public static Vec3 orbitNormal(UUID castId, int slot, double ageSeconds) {
        if (castId == null || slot < 0 || slot >= PRISM_COUNT || !Double.isFinite(ageSeconds))
            throw new IllegalArgumentException("棱镜球面运动参数无效");
        long castSeed = castId.getMostSignificantBits() ^ Long.rotateLeft(castId.getLeastSignificantBits(), 23);
        double time = Math.max(0.0, Math.min(DURATION / 20.0, ageSeconds));
        double baseAzimuth = randomSigned(castSeed + 11) * Math.PI;
        double basePhase = randomSigned(castSeed + 29) * Math.PI;
        double spinSign = randomSigned(castSeed + 53) < 0 ? -1.0 : 1.0;

        double azimuth = baseAzimuth + spinSign * time * 0.16;
        double tilt = 0.288;
        Vec3 ringAxis = new Vec3(Math.sin(tilt) * Math.cos(azimuth), Math.cos(tilt), Math.sin(tilt) * Math.sin(azimuth));
        Vec3 right = new Vec3(-Math.sin(azimuth), 0.0, Math.cos(azimuth));
        Vec3 forward = ringAxis.cross(right);

        double theta = basePhase + slot * (Math.PI * 2.0 / PRISM_COUNT)
                + spinSign * time * (PRISM_ORBIT_SPEED / PRISM_ORBIT_RADIUS);
        double wave = 0.085 * Math.sin(theta * 3.0 - time * 1.35);
        double ringRadius = Math.sqrt(1.0 - wave * wave);
        return ringAxis.scale(wave)
                .add(right.scale(Math.cos(theta) * ringRadius))
                .add(forward.scale(Math.sin(theta) * ringRadius));
    }

    private static double randomSigned(long value) {
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        value ^= value >>> 31;
        return (value >>> 11) * 0x1.0p-53 * 2 - 1;
    }

    public static Vec3 convergence(Vec3 center, Vec3 endpoint) {
        Vec3 offset = endpoint.subtract(center);
        double length = offset.length();
        // 近距目标不在五格以内强行合束；其各颜色通道仍直接照射目标。
        if (length <= CONVERGENCE_DISTANCE)
            return null;
        return center.add(offset.scale(CONVERGENCE_DISTANCE / length));
    }

    public static boolean damaging(long skillAge) {
        return skillAge > 0 && skillAge < DURATION && skillAge % DAMAGE_INTERVAL == 0;
    }
}
