package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow;

import net.minecraft.world.phys.Vec3;

/** 游戏刻驱动的光束运动；换向保留切线，客户端使用解析阻尼而非到包后停等。 */
public final class RainbowBeamMotion {
    private RainbowBeamMotion() { }

    /** 水平八字轨迹：每半圈穿过中心一次，越过八格，下一趟以另一条切线交叉扫回。 */
    public static Vec3 crossSweep(Vec3 center, Vec3 axis, double elapsed) {
        double angle = Math.PI * elapsed / RainbowBombardmentTiming.SWEEP_TIME;
        Vec3 side = new Vec3(-axis.z, 0, axis.x);
        double reach = RainbowBombardmentTiming.SWEEP_REACH;
        return center.add(axis.scale(reach * Math.cos(angle))).add(side.scale(reach * .5 * Math.sin(2 * angle)));
    }

    public static Vec3 crossVelocity(Vec3 axis, double elapsed) {
        double speed = Math.PI / RainbowBombardmentTiming.SWEEP_TIME, angle = speed * elapsed;
        Vec3 side = new Vec3(-axis.z, 0, axis.x);
        double reach = RainbowBombardmentTiming.SWEEP_REACH;
        return axis.scale(-reach * speed * Math.sin(angle)).add(side.scale(reach * speed * Math.cos(2 * angle)));
    }

    /** 首次或改变中心时，在半趟内接入八字轨迹；起点、速度及第一次穿心均精确连续。 */
    public static Vec3 sweep(Vec3 from, Vec3 center, Vec3 axis, Vec3 velocity, double elapsed) {
        double duration = RainbowBombardmentTiming.SWEEP_TIME * .5;
        double t = Math.max(0, Math.min(1, elapsed / duration)), t2 = t * t, t3 = t2 * t;
        Vec3 offset = from.subtract(crossSweep(center, axis, 0));
        Vec3 tangent = velocity.subtract(crossVelocity(axis, 0));
        return crossSweep(center, axis, elapsed).add(offset.scale(2 * t3 - 3 * t2 + 1))
                .add(tangent.scale(duration * (t3 - 2 * t2 + t)));
    }

    public static Vec3 sweepVelocity(Vec3 from, Vec3 center, Vec3 axis, Vec3 velocity, double elapsed) {
        double duration = RainbowBombardmentTiming.SWEEP_TIME * .5;
        double t = Math.max(0, Math.min(1, elapsed / duration));
        Vec3 offset = from.subtract(crossSweep(center, axis, 0));
        Vec3 tangent = velocity.subtract(crossVelocity(axis, 0));
        return crossVelocity(axis, elapsed).add(offset.scale(6 * t * (t - 1) / duration))
                .add(tangent.scale(3 * t * t - 4 * t + 1));
    }

    /** 精确求解临界阻尼运动；按游戏时间采样，与帧率无关，更新目标时位置和速度均连续。 */
    public static final class Follower {
        private static final double OMEGA = 1.2;
        private Vec3 position, velocity = Vec3.ZERO, target;
        private double time;

        public Follower(Vec3 initial, double now) { position = initial; target = initial; time = now; }

        public void retarget(Vec3 goal, double now) {
            sample(now); target = goal;
        }

        public Vec3 sample(double now) {
            double dt = Math.min(100, Math.max(0, now - time));
            if (dt > 0) {
                Vec3 offset = position.subtract(target), c = velocity.add(offset.scale(OMEGA));
                double decay = Math.exp(-OMEGA * dt);
                position = target.add(offset.add(c.scale(dt)).scale(decay));
                velocity = velocity.subtract(c.scale(OMEGA * dt)).scale(decay);
                time = now;
            }
            return position;
        }
    }
}
