package tennouboshiuzume.mods.FantasyDesire.utils;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

public class VecMathUtils {

    /**
     * 绕任意轴旋转一个向量
     *
     * @param vec     要旋转的向量
     * @param axis    旋转轴向量（会自动归一化）
     * @param degrees 旋转角度（单位：度）
     * @return 旋转后的向量
     */
    public static Vec3 rotateAroundAxis(Vec3 vec, Vec3 axis, float degrees) {
        axis = axis.normalize();
        double radians = Math.toRadians(degrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double dot = vec.dot(axis);
        Vec3 cross = axis.cross(vec);
        return new Vec3(
                vec.x * cos + cross.x * sin + axis.x * dot * (1 - cos),
                vec.y * cos + cross.y * sin + axis.y * dot * (1 - cos),
                vec.z * cos + cross.z * sin + axis.z * dot * (1 - cos));
    }

    /**
     * 从方向向量推算出 Yaw 和 Pitch
     *
     * @param vec 方向向量
     * @return float[2]，下标 0 是 Yaw，下标 1 是 Pitch
     */
    public static float[] getYawPitchFromVec(Vec3 vec) {
        vec = vec.normalize();
        float yaw = (float) (Math.atan2(-vec.x, vec.z) * (180F / Math.PI));
        float pitch = (float) (Math.asin(-vec.y) * (180F / Math.PI));
        return new float[] { yaw, pitch };
    }

    public static Vec3 calculateDirectionVec(LivingEntity player, Entity target) {
        if (player == null || target == null) {
            return Vec3.ZERO;
        }
        Vec3 delta = target.position().subtract(player.position());
        return delta.lengthSqr() > 1.0E-12 ? delta.normalize() : Vec3.ZERO;
    }
}
