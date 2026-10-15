package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** 客户端虚影和服务端刀光共用的三维点反射，不限制或归一化玩家与目标的距离。 */
public final class TwinBladeMirror {
    private TwinBladeMirror() { }

    public static Vec3 reflect(Vec3 point, Vec3 center) {
        return center.scale(2.0D).subtract(point);
    }

    /** 玩家和虚影使用相同姿态高度；用包围盒中心反射，再还原模型脚部原点。 */
    public static Vec3 feet(Entity owner, Vec3 ownerPosition, Vec3 targetCenter) {
        Vec3 centerOffset = owner.getBoundingBox().getCenter().subtract(owner.position());
        return feet(ownerPosition, centerOffset, targetCenter);
    }

    public static Vec3 feet(Vec3 ownerPosition, Vec3 centerOffset, Vec3 targetCenter) {
        return reflect(ownerPosition.add(centerOffset), targetCenter).subtract(centerOffset);
    }

    /** 无敌人时在玩家前方建立决斗中心；仰视或俯视仍保持虚影与玩家同高。 */
    public static Vec3 idleCenter(Entity owner, Vec3 ownerPosition, float partialTick) {
        Vec3 offset = owner.getBoundingBox().getCenter().subtract(owner.position());
        return idleCenter(ownerPosition.add(offset), owner.getViewVector(partialTick), owner.getYRot());
    }

    public static Vec3 idleCenter(Vec3 ownerCenter, Vec3 look, float yaw) {
        Vec3 horizontal = new Vec3(look.x, 0, look.z);
        if (horizontal.lengthSqr() < 1.0E-6) {
            double angle = Math.toRadians(yaw);
            horizontal = new Vec3(-Math.sin(angle), 0, Math.cos(angle));
        }
        return ownerCenter.add(horizontal.normalize().scale(2.0D));
    }

    public static boolean valid(Vec3 position) {
        return position != null && Double.isFinite(position.x) && Double.isFinite(position.y)
                && Double.isFinite(position.z) && Math.abs(position.x) <= 6.0E7D
                && Math.abs(position.y) <= 3.0E7D && Math.abs(position.z) <= 6.0E7D;
    }
}
