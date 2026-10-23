package tennouboshiuzume.mods.FantasyDesire.slasharts;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public record StarlessStar(Vec3 start, Vec3 end, long birthTick, long landTick, long expireTick, int seed) {
    public static final int MAX_STARS = 12;
    public static final float STORED_DAMAGE_RATIO = 1.0F;
    public static final int VOID_STRIKE_STACKS = 5;
    public static final String BLADE_ID_TAG = "FDStarlessBladeId";
    /** 未激活星辰的小外圈半径，格；不随激活后的五倍外观或观察距离放大。 */
    public static final double SELECT_RADIUS = 1.5f;

    public StarlessStar {
        if (!valid(start) || !valid(end) || birthTick < 0 || landTick <= birthTick || expireTick <= landTick
                || seed < 0 || seed >= 10000
                || landTick - birthTick > 100 || expireTick - landTick > 600) {
            throw new IllegalArgumentException("无效的星辰轨迹或生命周期");
        }
    }

    public Vec3 position(double tick) {
        double progress = Mth.clamp((tick - birthTick) / (landTick - birthTick), 0, 1);
        // 加速坠落，位置不依赖客户端帧率，也不随 owner 移动。
        return start.lerp(end, progress * progress);
    }

    public boolean armed(double tick) {
        return tick >= landTick && tick < expireTick;
    }

    public static boolean valid(Vec3 position) {
        return position != null && Double.isFinite(position.x) && Double.isFinite(position.y)
                && Double.isFinite(position.z) && Math.abs(position.x) <= 3.0E7
                && Math.abs(position.z) <= 3.0E7 && Math.abs(position.y) <= 4096;
    }

    /** 只选择准星附近的一颗待斩星辰；不检查方块，允许隔墙远程斩星。 */
    public static int select(List<StarlessStar> stars, int activeMask, Vec3 eye, Vec3 look,
            double tick, double range) {
        if (!valid(eye) || look == null || !Double.isFinite(look.lengthSqr())
                || look.lengthSqr() < 1.0E-8 || !Double.isFinite(range) || range <= 0) {
            return -1;
        }
        Vec3 direction = look.normalize();
        int selected = -1;
        double bestScore = Double.MAX_VALUE;
        for (int i = 0; i < Math.min(stars.size(), MAX_STARS); i++) {
            StarlessStar star = stars.get(i);
            if ((activeMask & (1 << i)) == 0 || !star.armed(tick))
                continue;
            Vec3 delta = star.end.subtract(eye);
            double distance = delta.length();
            double along = delta.dot(direction);
            if (distance > range || along < 0)
                continue;
            double perpendicularSq = Math.max(0, delta.lengthSqr() - along * along);
            double tolerance = SELECT_RADIUS;
            if (perpendicularSq > tolerance * tolerance)
                continue;
            // 角度优先，微小距离项与固定编号保证遮挡重叠时的稳定选择。
            double score = perpendicularSq / Math.max(1, distance * distance) + distance * 1.0E-7;
            if (score < bestScore) {
                bestScore = score;
                selected = i;
            }
        }
        return selected;
    }

    public static float damageWeight(double distance, double radius) {
        if (!Double.isFinite(distance) || !Double.isFinite(radius) || radius <= 0 || distance > radius)
            return 0;
        double t = Mth.clamp(distance / radius, 0, 1);
        return (float) (1 - 0.65 * t * t * (3 - 2 * t));
    }
}
