package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.gunblade;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/**
 * SmartPistol 超 SA「终焉裁决协议」服务端与客户端双端同源几何与瞄准工具。
 * <p>
 * 零客户端类依赖，确保服务端弹体出膛点、延迟待命绑定、客户端外骨骼支架与 4 把手枪模型在任意转向、
 * 潜行身高缩放与高频射击下共享完全一致的坐标系与数值公式。
 */
public final class SmartPistolRigMath {
    public static final double AIM_MAX_RANGE = 35.0D;
    public static final double MUZZLE_FORWARD = 0.58D;
    public static final double MUZZLE_UP = 0.015D;

    public static final int COLOR_MODE_A = 0x00FFFF;
    public static final int COLOR_MODE_B = 0x99FF00;
    public static final int COLOR_SENTRY = 0xFF8800;
    public static final int COLOR_SENTRY_OVERCLOCK = 0xFF0000;

    private SmartPistolRigMath() {
    }

    public record AimPoint(Vec3 point, Vec3 direction) {
        public Vec3 directionFrom(Vec3 origin) {
            if (point == null || origin == null) return direction;
            Vec3 delta = point.subtract(origin);
            double lenSqr = delta.lengthSqr();
            return lenSqr < 1e-10D ? direction : delta.scale(1.0D / Math.sqrt(lenSqr));
        }
    }

    /**
     * 双端同源外骨骼基座水平偏航角（度）：
     * 采用实时网络同步的玩家视角水平偏航 {@code yRot}（而非存在 ±45°~75° 死区且双端独立演算易漂移的 {@code yBodyRot}），
     * 彻底根治原地左右转头时支架滞后、合击枪横穿肩膀与弹道错位问题。
     */
    public static float rigYawDeg(LivingEntity owner) {
        return owner.getYRot();
    }

    public static float rigYawDeg(LivingEntity owner, float partialTick) {
        return Mth.rotLerp(partialTick, owner.yRotO, owner.getYRot());
    }

    public static float rigYawRad(LivingEntity owner) {
        return (float) Math.toRadians(rigYawDeg(owner));
    }

    public static float rigYawRad(LivingEntity owner, float partialTick) {
        return (float) Math.toRadians(rigYawDeg(owner, partialTick));
    }

    /** 玩家归一化身高缩放系数，与 {@code fd_smartpistol_common.glsl} 严格同源。 */
    public static float heightScale(LivingEntity owner) {
        return Mth.clamp(owner.getBbHeight() / 1.80F, 0.50F, 1.40F);
    }

    /** 局部躯干坐标（+X 左侧、+Y 向上、+Z 前方）旋转到世界偏移，与 GLSL {@code spBodyToWorld} 同源。 */
    public static Vec3 bodyToWorld(Vec3 local, float rigYawRad) {
        return local.yRot(-rigYawRad);
    }

    /** 世界偏移旋转回局部躯干坐标。 */
    public static Vec3 worldToBody(Vec3 worldDelta, float rigYawRad) {
        return worldDelta.yRot(rigYawRad);
    }

    /** 四枪局部枢轴坐标，与 GLSL {@code spSlotAnchorLocal} 严格一致。 */
    public static Vec3 slotAnchorLocal(int slot, float heightScale) {
        double bbH = 1.80D * Math.max(0.4D, heightScale);
        double side = ((slot == 0 || slot == 2) ? 1.0D : -1.0D) * (slot < 2 ? 0.85D : 0.65D);
        double h = slot < 2 ? (bbH * 0.75D) : (bbH + 0.35D);
        return new Vec3(side, h, -0.15D);
    }

    public static Vec3 slotAnchorWorld(Vec3 ownerPos, float rigYawRad, float heightScale, int slot) {
        return ownerPos.add(bodyToWorld(slotAnchorLocal(slot, heightScale), rigYawRad));
    }

    public static Vec3 slotAnchorWorld(LivingEntity owner, int slot) {
        return slotAnchorWorld(owner.position(), rigYawRad(owner), heightScale(owner), slot);
    }

    /**
     * 基于与 GLSL {@code spBuildBasis} 严格一致的正交基计算枪口世界坐标，
     * 保证服务端弹体出膛点、客户端模型枪口与枪口爆焰毫米级重合。
     */
    public static Vec3 muzzleWorld(Vec3 anchorWorld, Vec3 direction) {
        Vec3 fwd = safeNormalize(direction, new Vec3(0.0D, 0.0D, 1.0D));
        Vec3 refUp = Math.abs(fwd.y) < 0.96D ? new Vec3(0.0D, 1.0D, 0.0D) : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 right = safeNormalize(refUp.cross(fwd), new Vec3(1.0D, 0.0D, 0.0D));
        Vec3 up = fwd.cross(right);
        return anchorWorld.add(fwd.scale(MUZZLE_FORWARD)).add(up.scale(MUZZLE_UP));
    }

    /** 将单位方向向量转为 Minecraft 实体偏航/俯仰角（度），与 {@code EntityFDPhantomSword} 发射角约定一致。 */
    public static float[] directionToYawPitch(Vec3 direction) {
        Vec3 dir = safeNormalize(direction, new Vec3(0.0D, 0.0D, 1.0D));
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-dir.y, dir.horizontalDistance()));
        return new float[]{yaw, pitch};
    }

    /**
     * 将期望瞄准方向限制在参考方向 {@code refDir} 的 {@code maxAngleRad} 圆锥内，
     * 防止极近贴脸目标导致左右合击枪过度内折穿进角色肩膀。
     */
    public static Vec3 clampAngleToCone(Vec3 desiredDir, Vec3 refDir, double maxAngleRad) {
        Vec3 d = safeNormalize(desiredDir, refDir);
        Vec3 r = safeNormalize(refDir, new Vec3(0.0D, 0.0D, 1.0D));
        double cosTheta = Mth.clamp(d.dot(r), -1.0D, 1.0D);
        double minCos = Math.cos(maxAngleRad);
        if (cosTheta >= minCos) return d;

        Vec3 tangent = d.subtract(r.scale(cosTheta));
        double tanLenSqr = tangent.lengthSqr();
        if (tanLenSqr < 1e-10D) return r;
        Vec3 tanUnit = tangent.scale(1.0D / Math.sqrt(tanLenSqr));
        return r.scale(minCos).add(tanUnit.scale(Math.sin(maxAngleRad))).normalize();
    }

    /** 双端同源 35 格共同视线落点射线检测（最近有效敌对实体或前方阻挡方块）。 */
    public static AimPoint raycastAim(
            Level level,
            LivingEntity owner,
            Vec3 eye,
            Vec3 view,
            Predicate<LivingEntity> enemyPredicate) {
        Vec3 safeView = safeNormalize(view, new Vec3(0.0D, 0.0D, 1.0D));
        Vec3 end = eye.add(safeView.scale(AIM_MAX_RANGE));
        var block = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        Vec3 limit = block.getType() == HitResult.Type.MISS ? end : block.getLocation();
        var hit = ProjectileUtil.getEntityHitResult(
                level,
                owner,
                eye,
                limit,
                owner.getBoundingBox().expandTowards(safeView.scale(AIM_MAX_RANGE)).inflate(1.0D),
                e -> e instanceof LivingEntity living && enemyPredicate.test(living));
        Vec3 contact = hit == null ? null : hit.getEntity().getBoundingBox().inflate(0.3D)
                .clip(eye, limit).orElse(hit.getLocation());
        Vec3 point = contact != null ? contact : (block.getType() == HitResult.Type.MISS ? null : block.getLocation());
        return new AimPoint(point, safeView);
    }

    public static int slotColor(int slot, boolean modeB, boolean overclocked) {
        if (slot >= 2) return overclocked ? COLOR_SENTRY_OVERCLOCK : COLOR_SENTRY;
        return modeB ? COLOR_MODE_B : COLOR_MODE_A;
    }

    public static Vec3 safeNormalize(Vec3 v, Vec3 fallback) {
        if (v == null) return fallback;
        double lenSqr = v.lengthSqr();
        if (!Double.isFinite(lenSqr) || lenSqr < 1e-10D) return fallback;
        return v.scale(1.0D / Math.sqrt(lenSqr));
    }
}
