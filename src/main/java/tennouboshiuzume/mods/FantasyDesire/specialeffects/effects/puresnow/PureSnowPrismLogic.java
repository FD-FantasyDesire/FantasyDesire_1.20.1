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
    public static final double PRISM_ORBIT_RADIUS = 3;
    public static final double PRISM_ORBIT_SPEED = .9;
    public static final double PRISM_HEIGHT_ABOVE_HEAD = 5;
    public static final float PRISM_SCALE = 1.75F;
    public static final double CONVERGENCE_DISTANCE = 5;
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

    /** 施放时固定圆轨道的倾角、平面偏移和相位；时间为游戏秒，线速度为格/游戏秒。 */
    public static Vec3 orbitNormal(UUID castId, int slot, double ageSeconds) {
        if (castId == null || slot < 0 || slot >= PRISM_COUNT || !Double.isFinite(ageSeconds))
            throw new IllegalArgumentException("棱镜球面运动参数无效");
        long seed = castId.getMostSignificantBits() ^ Long.rotateLeft(castId.getLeastSignificantBits(), 23)
                ^ (0x9E3779B97F4A7C15L * (slot + 1));
        double time = Math.max(0, Math.min(DURATION / 20.0, ageSeconds));
        double azimuth = randomSigned(seed + 11) * Math.PI;
        double tilt = .30 + Math.abs(randomSigned(seed + 23)) * .75;
        Vec3 axis = new Vec3(Math.sin(tilt) * Math.cos(azimuth), Math.cos(tilt), Math.sin(tilt) * Math.sin(azimuth));
        Vec3 right = new Vec3(-Math.sin(azimuth), 0, Math.cos(azimuth));
        Vec3 up = axis.cross(right);
        double offset = randomSigned(seed + 37) * .28;
        double radius = Math.sqrt(1 - offset * offset);
        double direction = randomSigned(seed + 53) < 0 ? -1 : 1;
        double angle = slot * Math.PI * 2 / PRISM_COUNT + randomSigned(seed) * Math.PI
                + direction * time * PRISM_ORBIT_SPEED / (PRISM_ORBIT_RADIUS * radius);
        // 圆半径按球面交线求解，距头顶上方球心始终为 3 格。
        return axis.scale(offset).add(right.scale(Math.cos(angle) * radius)).add(up.scale(Math.sin(angle) * radius));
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
