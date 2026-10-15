import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.network.TwinBladeMessages;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade.TwinBladeTargeting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** 验证目标优先级与球形边界；无需启动游戏，不加入模组源码集。 */
public final class TwinBladeTargetingCheck {
    private static int checks;

    public static void main(String[] args) {
        var front = candidate("视线", 9, 1, true, false);
        var behind = candidate("近身背后", 3, -1, false, false);
        var locked = candidate("锁定", 15, -1, false, true);
        var side = candidate("近身侧面", 2, 0, false, false);
        check("近身背后".equals(select(front, behind)), "近身背后优先于较远准星目标");
        check("近身侧面".equals(select(behind, side, front)), "近身层按距离而非准星排序");
        check("锁定".equals(select(front, locked, side)), "有效主手锁定保留最高优先级");
        check("视线".equals(select(front, candidate("更近遮挡", 5, 1, false, false))), "近身层外视线优先");
        check("准星".equals(select(candidate("偏离准星", 9, 0.9, true, false),
                candidate("准星", 12, 1, true, false))), "视线层按准星排序");
        check("视线".equals(select(front, candidate("较远同角", 12, 1, true, false))), "同角度按距离排序");
        check("背后".equals(select(candidate("背后", 7, -1, false, false),
                candidate("侧面", 10, 0, false, false))), "没有视线时选范围内最近目标");
        check("四格".equals(select(front, candidate("四格", 4, -1, false, false))), "四格边界计入近身层");
        check("视线".equals(select(front, candidate("四格外", Math.nextUp(4.0), -1, false, false))), "四格外进入后续层");
        check("十六格锁定".equals(select(front, candidate("十六格锁定", 16, -1, false, true))), "十六格边界可锁定");
        check("近身背后".equals(select(behind, candidate("越界锁定", Math.nextUp(16.0), 1, true, true))), "越界锁定不能绕过范围");
        check(select(candidate("越界视线", 16.01, 1, true, false)) == null, "视线层同样受十六格上限");
        check(select(new TwinBladeTargeting.Candidate<>("盒角", 16 * 16 * 2, 1, true, true)) == null,
                "搜索盒角不能扩大球形范围");
        check(select(new TwinBladeTargeting.Candidate<>("垂直", 16.01 * 16.01, 1, true, true)) == null,
                "垂直距离同样受球形限制");
        check(select(new TwinBladeTargeting.Candidate<String>(null, 1, 1, true, true)) == null, "忽略空目标");
        check(select(new TwinBladeTargeting.Candidate<>("损坏", Double.NaN, 1, true, true), behind).equals("近身背后"),
                "非有限距离不能覆盖有效目标");
        check(!TwinBladeTargeting.inRange(-1) && !TwinBladeTargeting.inRange(Double.POSITIVE_INFINITY), "拒绝无效距离");
        check(TwinBladeTargeting.inSightCone(Math.cos(Math.toRadians(35)))
                && !TwinBladeTargeting.inSightCone(Math.cos(Math.toRadians(35.01)))
                && !TwinBladeTargeting.inSightCone(Double.NaN), "视线半角边界与无效输入");
        check(select(List.<TwinBladeTargeting.Candidate<String>>of()) == null, "空场不生成虚假目标");

        var candidates = new ArrayList<>(List.of(front, behind, locked, side));
        Random random = new Random(20261013);
        for (int i = 0; i < 50; i++) {
            Collections.shuffle(candidates, random);
            check("锁定".equals(TwinBladeTargeting.select(candidates)), "候选顺序不影响层级优先级");
        }

        ResourceLocation dimension = new ResourceLocation("minecraft", "overworld");
        UUID owner = UUID.randomUUID();
        var session = new TwinBladeMessages.Snapshot(dimension, owner, UUID.randomUUID(), 0, 100, 600,
                true, 42, UUID.randomUUID(), Vec3.ZERO, 0);
        check(session.expireTick() - session.startTick() == 25 * 20, "二十五秒会话兼容现有消息期限");
        System.out.println("通过 " + checks + " 项索敌检查。");
    }

    private static TwinBladeTargeting.Candidate<String> candidate(String target, double distance,
            double alignment, boolean visible, boolean locked) {
        return new TwinBladeTargeting.Candidate<>(target, distance * distance, alignment, visible, locked);
    }

    @SafeVarargs
    private static String select(TwinBladeTargeting.Candidate<String>... candidates) {
        return TwinBladeTargeting.select(List.of(candidates));
    }

    private static String select(List<TwinBladeTargeting.Candidate<String>> candidates) {
        return TwinBladeTargeting.select(candidates);
    }

    private static void check(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
        checks++;
    }
}
