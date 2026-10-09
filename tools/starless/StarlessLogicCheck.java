import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.network.StarlessMessages;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessDamageLedger;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessStar;

import java.util.List;
import java.util.UUID;

/** 独立逻辑回归，不启动 Minecraft，不加入模组源码集。 */
public class StarlessLogicCheck {
    private static int checks;

    public static void main(String[] args) {
        StarlessStar star = new StarlessStar(new Vec3(0, 30, 10), new Vec3(0, 0, 10), 100, 120, 320, 7);
        check(star.position(90).equals(star.start()), "出生前坐标");
        check(star.position(110).equals(new Vec3(0, 22.5, 10)), "下降轨迹");
        check(star.position(400).equals(star.end()), "落定坐标");
        check(!star.armed(119) && star.armed(120) && !star.armed(320), "生命周期边界");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, new Vec3(0, 0, 1), 119, 24) == -1, "坠落中不能单斩");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, new Vec3(0, 0, 1), 120, 24) == 0, "正向选星");
        check(StarlessStar.select(List.of(star), 0, Vec3.ZERO, new Vec3(0, 0, 1), 120, 24) == -1, "已消费不能再选");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, new Vec3(0, 0, -1), 120, 24) == -1, "身后不能选");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, Vec3.ZERO, 120, 24) == -1, "退化朝向");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, new Vec3(0, 0, 1), 120, 9.9) == -1, "距离边界");
        StarlessStar offset = new StarlessStar(new Vec3(1, 30, 8), new Vec3(1, 0, 8), 100, 120, 320, 8);
        check(StarlessStar.select(List.of(offset, star), 3, Vec3.ZERO, new Vec3(0, 0, 1), 120, 24) == 1, "准星角度优先");
        check(StarlessStar.select(List.of(star, star), 3, Vec3.ZERO, new Vec3(0, 0, 1), 120, 24) == 0, "重叠节点稳定选择");
        check(StarlessStar.damageWeight(0, 6) == 1 && close(StarlessStar.damageWeight(6, 6), 0.35F)
                && StarlessStar.damageWeight(6.01, 6) == 0, "中心、边缘与范围外伤害");
        expectFailure(() -> new StarlessStar(new Vec3(Double.NaN, 0, 0), Vec3.ZERO, 1, 2, 3, 0), "非法坐标");
        expectFailure(() -> new StarlessStar(Vec3.ZERO, Vec3.ZERO, -10, Long.MAX_VALUE - 1, Long.MAX_VALUE, 0), "时间差溢出");

        UUID target = UUID.randomUUID();
        StarlessDamageLedger ledger = new StarlessDamageLedger(3);
        try (var first = ledger.reserve(target, List.of(1F, 10F, 3F, 7F))) {
            check(first.damage() == 20, "全爆选取最高三份贡献");
            first.commit();
        }
        try (var next = ledger.reserve(target, List.of(100F))) {
            check(next.damage() == 0, "已达上限不会继续伤害");
        }
        UUID reentrant = UUID.randomUUID();
        try (var failed = ledger.reserve(reentrant, List.of(2F))) {
            try (var nested = ledger.reserve(reentrant, List.of(3F, 4F, 5F))) {
                check(nested.damage() == 9, "重入共享预留上限");
                nested.commit();
            }
        }
        try (var retry = ledger.reserve(reentrant, List.of(8F, 9F))) {
            check(retry.damage() == 9, "失败回滚保留重入已提交命中");
            retry.commit();
        }
        UUID immune = UUID.randomUUID();
        try (var failed = ledger.reserve(immune, List.of(5F, Float.NaN, -1F))) {
            check(failed.damage() == 5, "伤害贡献过滤非法值");
        }
        try (var retry = ledger.reserve(immune, List.of(1F, 2F, 3F))) {
            check(retry.damage() == 6, "取消伤害释放预留");
        }

        ResourceLocation dimension = new ResourceLocation("minecraft", "overworld");
        StarlessMessages.Snapshot snapshot = new StarlessMessages.Snapshot(dimension, UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), 3, 1, 24, List.of(star));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StarlessMessages.Snapshot.encode(snapshot, buffer);
            check(snapshot.equals(StarlessMessages.Snapshot.decode(buffer)), "星阵协议往返");
            check(buffer.readableBytes() == 0, "协议完整消费");
        } finally { buffer.release(); }
        StarlessMessages.Burst burst = new StarlessMessages.Burst(dimension, snapshot.castId(), 122, 6,
                List.of(star.end(), offset.end()), List.of(7, 8));
        buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StarlessMessages.Burst.encode(burst, buffer);
            check(burst.equals(StarlessMessages.Burst.decode(buffer)), "全爆协议往返");
        } finally { buffer.release(); }
        expectFailure(() -> new StarlessMessages.Snapshot(dimension, snapshot.owner(), snapshot.castId(),
                snapshot.bladeId(), 0, 4, 24, List.of(star)), "状态掩码越界");
        expectFailure(() -> new StarlessMessages.Burst(dimension, snapshot.castId(), 120, Float.NaN,
                List.of(star.end()), List.of(7)), "消息半径非法");
        System.out.println("StarlessLogicCheck: " + checks + " checks passed");
    }

    private static boolean close(float a, float b) { return Math.abs(a - b) < 0.0001; }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
    private static void expectFailure(Runnable action, String message) {
        try { action.run(); } catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError(message);
    }
}
