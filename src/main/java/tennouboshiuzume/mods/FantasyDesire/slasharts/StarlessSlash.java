package tennouboshiuzume.mods.FantasyDesire.slasharts;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 定向 EnderSlash 扫过弧线的弦方向，用于在星辰中心生成 cosmic_cleave 的两端。 */
public record StarlessSlash(Vec3 start, Vec3 end) {
    public static final int LIFETIME_TICKS = 120;
    public static final float SWEEP_DEGREES = 135;

    public static StarlessSlash fromPose(Vec3 center, float yaw, float pitch, float roll,
            float rotationOffset, float halfLength) {
        if (!StarlessStar.valid(center) || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                || !Float.isFinite(roll) || !Float.isFinite(rotationOffset)
                || !Float.isFinite(halfLength) || halfLength <= 0 || halfLength > 64)
            throw new IllegalArgumentException("无效的星辰斩击姿态");
        // 以星辰处的命中方向为扫弧中心；直接用 0 至 -135° 会把切痕错误旋入视线深度轴。
        double middle = Math.toRadians(rotationOffset % 360F);
        double first = middle + Math.toRadians(SWEEP_DEGREES * 0.5);
        double last = middle - Math.toRadians(SWEEP_DEGREES * 0.5);
        Vector3f chord = new Vector3f((float) (Math.cos(last) - Math.cos(first)), 0,
                (float) (Math.sin(first) - Math.sin(last))).normalize();
        // 与 EnderSlashEffectRender 的 Y / Z / X 旋转顺序一致；只反转定向模型俯仰。
        new Quaternionf().rotationY((float) Math.toRadians(-yaw - 90))
                .rotateZ((float) Math.toRadians(-pitch))
                .rotateX((float) Math.toRadians(roll)).transform(chord);
        Vec3 offset = new Vec3(chord.x, chord.y, chord.z).normalize().scale(halfLength);
        return new StarlessSlash(center.subtract(offset), center.add(offset));
    }
}
