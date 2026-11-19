package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.gunblade;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.entity.phantomsword.PhantomSwordBehaviors;

/** 服务端发射作用域：复用原弹种，只替换枪口、瞄准、颜色与最终伤害缩放。 */
public record GunShotContext(Player player, Vec3 muzzle, Vec3 direction, int color, boolean radial) {
    private static final ThreadLocal<GunShotContext> CURRENT = new ThreadLocal<>();

    public void run(Runnable action) {
        GunShotContext previous = CURRENT.get();
        CURRENT.set(this);
        try { action.run(); } finally {
            if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
        }
    }

    public static boolean isDerived() { return CURRENT.get() != null; }

    public static void apply(EntityFDPhantomSword sword) {
        GunShotContext shot = CURRENT.get();
        if (shot == null) return;
        Vec3 origin = shot.muzzle;
        float[] spread = sword.getStandbyYawPitch();
        if (shot.radial) origin = origin.add(sword.position().subtract(shot.player.position()
                .add(0, shot.player.getBbHeight() / 2.0, 0)));
        else {
            Vec3 d = shot.direction.normalize();
            sword.setStandbyYawPitch(-(float) Math.toDegrees(Math.atan2(d.x, d.z)) + spread[0],
                    -(float) Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())) + spread[1]);
        }
        Vec3 local = origin.subtract(shot.player.position()).yRot((float) Math.toRadians(shot.player.yBodyRot));
        sword.setOffset(local);
        sword.setCenterOffset(Vec3.ZERO);
        sword.setBindingType(PhantomSwordBehaviors.GUN);
        sword.setPos(origin);
        sword.setColor(shot.color);
        sword.setOutputDamageScale(0.5f);
        sword.tryInit();
    }
}
