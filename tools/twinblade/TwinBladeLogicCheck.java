import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.network.TwinBladeMessages;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade.TwinBladeMirror;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade.TwinBladeDuel;

import java.util.Random;
import java.util.UUID;

/** 独立镜像与协议回归，不启动客户端、不加入模组源码集。 */
public final class TwinBladeLogicCheck {
    private static int checks;

    public static void main(String[] args) {
        Vec3 enemy = new Vec3(15, 70, -12);
        Vec3 offset = new Vec3(0, 0.9, 0);
        for (Vec3 delta : new Vec3[] { new Vec3(8, 0, 0), new Vec3(-8, 0, 0),
                new Vec3(0, 12, 0), new Vec3(0, -12, 0), new Vec3(0, 0, 20), new Vec3(0, 0, -20),
                new Vec3(12, 24, -3), Vec3.ZERO }) {
            Vec3 center = enemy.add(delta), feet = center.subtract(offset);
            Vec3 ghostCenter = TwinBladeMirror.feet(feet, offset, enemy).add(offset);
            check(close(center.add(ghostCenter).scale(0.5), enemy), "敌人始终是两者中心");
            check(close(center.distanceToSqr(enemy), ghostCenter.distanceToSqr(enemy)), "三维距离对称");
            check(close(center.subtract(enemy).add(ghostCenter.subtract(enemy)), Vec3.ZERO), "上下左右前后相反");
        }
        Random random = new Random(20261013);
        for (int i = 0; i < 100; i++) {
            Vec3 target = new Vec3(random.nextDouble() * 40, random.nextDouble() * 200 - 64,
                    random.nextDouble() * 40);
            Vec3 owner = target.add(random.nextDouble() * 100 - 50, random.nextDouble() * 80 - 40,
                    random.nextDouble() * 100 - 50);
            Vec3 height = new Vec3(0, 0.2 + random.nextDouble() * 1.1, 0);
            Vec3 mirrored = TwinBladeMirror.feet(owner, height, target);
            check(close(owner.add(height).distanceToSqr(target), mirrored.add(height).distanceToSqr(target)),
                    "不同玩家姿态高度与不固定距离");
            check(close(TwinBladeMirror.feet(mirrored, height, target), owner), "两次镜像回到原坐标");
            Vec3 movedOwner = owner.add(7, 9, 2), movedTarget = target.add(4, -3, 8);
            double partial = random.nextDouble();
            Vec3 interpolated = TwinBladeMirror.feet(owner.lerp(movedOwner, partial), height,
                    target.lerp(movedTarget, partial));
            Vec3 expected = mirrored.lerp(TwinBladeMirror.feet(movedOwner, height, movedTarget), partial);
            check(close(interpolated, expected), "玩家与敌人同时移动的每帧插值仍对称");
            Vec3 slash = owner.add(0.7, 1.2, -0.6);
            Vec3 mirroredSlash = TwinBladeMirror.reflect(slash, target);
            check(close(slash.distanceToSqr(target), mirroredSlash.distanceToSqr(target)), "刀光原点也三维等距");
            check(close(TwinBladeMirror.reflect(mirroredSlash, target), slash), "刀光反射可逆");
        }
        check(TwinBladeMirror.valid(new Vec3(2, -1000, 3)), "高度不截断到地面");
        check(!TwinBladeMirror.valid(new Vec3(Double.NaN, 0, 0)), "拒绝非有限坐标");
        check(!TwinBladeMirror.valid(new Vec3(0, Double.POSITIVE_INFINITY, 0)), "拒绝无穷坐标");
        check(!TwinBladeMirror.valid(new Vec3(6.0E7 + 1, 0, 0)), "拒绝世界外坐标");
        check(!TwinBladeMirror.valid(null), "拒绝空坐标");

        ResourceLocation dimension = new ResourceLocation("minecraft", "overworld");
        UUID owner = UUID.randomUUID(), cast = UUID.randomUUID(), targetA = UUID.randomUUID(), targetB = UUID.randomUUID();
        var first = new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 300, true, 42, targetA, enemy, 0);
        var changed = new TwinBladeMessages.Snapshot(dimension, owner, cast, 1, 100, 300, true, 77, targetB, enemy, 0.25F);
        var waiting = new TwinBladeMessages.Snapshot(dimension, owner, cast, 2, 100, 300, true, -1, null, enemy, 0.5F);
        var resumed = new TwinBladeMessages.Snapshot(dimension, owner, cast, 3, 100, 300, true, 77, targetB, enemy, 1);
        var stopped = new TwinBladeMessages.Snapshot(dimension, owner, cast, 4, 100, 300, false, -1, null, enemy, 0);
        var recast = new TwinBladeMessages.Snapshot(dimension, owner, UUID.randomUUID(), 0, 180, 1380, true, 42, targetA, enemy, 0);
        for (var snapshot : new TwinBladeMessages.Snapshot[] { first, changed, waiting, resumed, stopped, recast }) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                TwinBladeMessages.Snapshot.encode(snapshot, buffer);
                check(snapshot.equals(TwinBladeMessages.Snapshot.decode(buffer)), "有目标、换目标、空场决斗、蓄能与停止协议往返");
                check(buffer.readableBytes() == 0, "完整消费消息且没有残留字段");
                check(buffer.writerIndex() <= 144, "快照固定大小有界");
            } finally { buffer.release(); }
        }
        check(changed.newerThan(first) && !first.newerThan(changed), "同一次施放只接受更新版本");
        check(!changed.newerThan(changed), "重复快照不重播");
        check(waiting.newerThan(changed) && resumed.newerThan(waiting), "无目标时会话保留并可恢复");
        check(stopped.newerThan(resumed) && !resumed.newerThan(stopped), "停止后拒绝旧活动快照");
        check(recast.newerThan(stopped) && !stopped.newerThan(recast), "重施放拒绝旧施放数据");
        check(!new TwinBladeMessages.Snapshot(dimension, UUID.randomUUID(), cast, 5, 100, 300, true, -1, null, enemy, 0)
                .newerThan(first), "玩家之间会话隔离");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, -1, 100, 300, true, -1, null, enemy, 0), "负版本");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, -1, 300, true, -1, null, enemy, 0), "负时刻");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 100, true, -1, null, enemy, 0), "无效到期");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 1301, true, -1, null, enemy, 0), "寿命上限");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 300, true, -2, null, enemy, 0), "目标编号范围");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 300, true, 42, null, enemy, 0), "缺失目标UUID");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 300, true, -1, targetA, enemy, 0), "空目标携带UUID");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 300, false, 42, targetA, enemy, 0), "停止仍带目标");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 300, true, -1, null, null, 0), "缺少决斗中心");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 300, true, -1, null, enemy, Float.NaN), "蓄能非有限值");
        failure(() -> new TwinBladeMessages.Snapshot(dimension, owner, cast, 0, 100, 300, true, -1, null, enemy, 1.01F), "蓄能越界");
        for (int mode = 0; mode < 3; mode++) {
            var pulse = new TwinBladeMessages.Pulse(dimension, owner, cast, mode + 1, 120, mode, enemy,
                    enemy.add(3, 1, -2), 37.5F, 0.75F, mode == 0 ? 0 : 8);
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                TwinBladeMessages.Pulse.encode(pulse, buffer);
                check(pulse.equals(TwinBladeMessages.Pulse.decode(buffer)), "交锋、周期爆发与结束爆发消息往返");
                check(buffer.readableBytes() == 0, "交锋消息完整消费");
                check(buffer.writerIndex() <= 144, "交锋消息大小有界");
            } finally { buffer.release(); }
        }
        failure(() -> new TwinBladeMessages.Pulse(dimension, owner, cast, 0, 120, 3, enemy, enemy, 0, 1, 8), "未知交锋模式");
        failure(() -> new TwinBladeMessages.Pulse(dimension, owner, cast, 0, 120, 1, enemy, enemy, 0, 1, 33), "爆发范围上限");
        failure(() -> new TwinBladeMessages.Pulse(dimension, owner, cast, 0, 120, 1, enemy, enemy, Float.NaN, 1, 8), "滚转非有限值");
        failure(() -> new TwinBladeMessages.Pulse(dimension, owner, cast, 0, 120, 0, enemy, enemy, 0, 1, 8), "交锋错误携带爆炸范围");
        checkDuel();
        System.out.println("TwinBlade logic/protocol checks passed: " + checks);
    }

    private static void checkDuel() {
        Vec3 center = new Vec3(5, 72.9, -3), offset = new Vec3(0, 0.9, 0);
        for (int yaw = -180; yaw <= 180; yaw += 30) {
            Vec3 idle = TwinBladeMirror.idleCenter(center, new Vec3(0, 1, 0), yaw);
            Vec3 ghost = TwinBladeMirror.feet(center.subtract(offset), offset, idle).add(offset);
            check(close(ghost.y, center.y), "仰视时空场虚影仍与玩家同高");
            check(close(ghost.distanceTo(center), 4), "空场虚影始终在四格对峙距离");
            check(close(idle, center.add(ghost).scale(0.5)), "空场决斗中心仍是三维中点");
        }
        check(close(TwinBladeMirror.idleCenter(center, new Vec3(10, -8, 0), 0), center.add(2, 0, 0)),
                "俯视时空场中心按水平视线归一化");
        TwinBladeDuel duel = new TwinBladeDuel(100, 4, 20);
        check(!duel.clash(99, 1), "施放前的斩击不蓄能");
        check(duel.clash(100, 1), "首刀立即蓄能");
        check(!duel.clash(100, 1) && !duel.clash(102, 1), "副手和同次追加刀不会重复蓄能");
        check(duel.drain(100, false) == null, "未蓄满不爆发");
        for (long tick : new long[] { 103, 106, 109 }) check(duel.clash(tick, 1), "后续交锋继续蓄能");
        check(close(duel.charge(), 1), "四次交锋蓄满");
        check(duel.drain(119, false) == null, "满蓄能仍等待最短爆发间隔");
        check(duel.clash(112, 100), "满蓄能等待时仍有交锋反馈");
        var burst = duel.drain(120, false);
        check(burst != null && close(burst.ratio(), 4) && close(burst.strength(), 1), "满蓄能只结算本轮四刀伤害");
        check(close(duel.charge(), 0) && duel.drain(120, true) == null, "爆发后清空，结束不重复结算");
        check(duel.clash(123, 2) && duel.clash(126, 2), "新一轮继续蓄能");
        check(duel.drain(200, false) == null, "两刀的剩余能量不会自动触发常规爆炸");
        var finale = duel.drain(200, true);
        check(finale != null && close(finale.ratio(), 4) && close(finale.strength(), 0.5), "自然结束释放未满的剩余能量");
        check(duel.drain(200, true) == null, "结束爆发只结算一次");
        TwinBladeDuel bounded = new TwinBladeDuel(0, 12, 6);
        check(!bounded.clash(0, Double.NaN) && !bounded.clash(0, Double.POSITIVE_INFINITY)
                && !bounded.clash(0, -1), "拒绝无效攻击系数");
        for (int i = 0; i < 12; i++) check(bounded.clash(i * 3, Double.MAX_VALUE), "巨大输入贡献受到上限保护");
        check(close(bounded.drain(36, false).ratio(), 32), "存储伤害系数有界");
        check(close(TwinBladeDuel.damageWeight(0, 8), 1), "爆发中心获得完整伤害");
        check(close(TwinBladeDuel.damageWeight(8, 8), 0.35F), "范围边缘仍有伤害");
        check(TwinBladeDuel.damageWeight(8.01, 8) == 0 && TwinBladeDuel.damageWeight(Double.NaN, 8) == 0,
                "范围外和无效位置没有伤害");
        failure(() -> new TwinBladeDuel(0, 0, 20), "交锋数量下限");
        failure(() -> new TwinBladeDuel(0, 4, 0), "爆发间隔下限");
    }

    private static boolean close(double a, double b) { return Math.abs(a - b) < 1.0E-7; }
    private static boolean close(Vec3 a, Vec3 b) { return a.distanceToSqr(b) < 1.0E-14; }
    private static void check(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
        checks++;
    }
    private static void failure(Runnable action, String message) {
        try { action.run(); }
        catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError(message);
    }
}
