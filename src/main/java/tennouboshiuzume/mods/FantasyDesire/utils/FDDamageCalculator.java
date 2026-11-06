package tennouboshiuzume.mods.FantasyDesire.utils;

import mods.flammpfeil.slashblade.SlashBladeConfig;
import mods.flammpfeil.slashblade.util.AttackHelper;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * SA、SE 共用的近战基准伤害换算工具，按调用时的实体属性和主手状态取值。
 * <p>
 * 公式：（攻击属性 + 横扫加成 + 评分加成）× 倍率 × 拔刀伤害属性 × 本体全局倍率。
 * 不计算锋利、亡灵杀手、节肢杀手等攻击附魔伤害，也不计算力量附魔或暴击。
 * 评分对应的经验、重铸加成由本体处理，不额外叠加一遍重铸奖励。
 * <p>
 * 返回值是进入 hurt 前的伤害点数，不是刀光的 Ratio，也不是目标实际扣血量。
 * 本类不派发攻击、刀光或暴击事件，不生成实体，不扣血、不消耗资源。
 * 伤害类型、护甲、无敌帧及伤害事件的后续修正仍由实际命中流程处理。
 */
public final class FDDamageCalculator {
    private FDDamageCalculator() {
    }

    /** 返回当前状态下一倍伤害，可在施放时保存，供本轮多段攻击共用。 */
    public static float baseDamage(LivingEntity attacker) {
        return calculate(attacker, 1.0D);
    }

    /**
     * 将倍率换算为伤害点数；建议在服务端施放或命中时调用。
     *
     * @param attacker 施放者；攻击属性来自实体，横扫和重铸来自其当前主手
     * @param ratio 伤害倍率，允许零和小数；外部乘区可由调用方合并到此倍率
     * @return 非负有限伤害；空实体、缺失攻击属性、负倍率、非有限输入或结果溢出时返回零
     */
    public static float calculate(LivingEntity attacker, double ratio) {
        return calculate(attacker, ratio, true);
    }

    /**
     * 换算为尚未乘拔刀伤害属性及全局倍率的伤害点数。
     * 用于 EntityFDPhantomSword 普通直接命中等已经在命中端乘这两项倍率的节点。
     * 命中端的取整、暴击、爆炸等处理仍然保留；这不是普通刀光的 Ratio。
     * 这两项倍率会在命中端实时读取，因此本方法不能保存完整的施放时快照。
     * 输入校验规则与 calculate 相同。
     */
    public static float calculateBeforeBladeScaling(LivingEntity attacker, double ratio) {
        return calculate(attacker, ratio, false);
    }

    private static float calculate(LivingEntity attacker, double ratio, boolean includeBladeScaling) {
        if (attacker == null || !Double.isFinite(ratio) || ratio <= 0) {
            return 0;
        }
        var attackAttribute = attacker.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attackAttribute == null) {
            return 0;
        }

        double attack = attackAttribute.getValue();
        double sweeping = AttackHelper.getSweepingBonus(attacker);
        double rank = AttackHelper.getRankBonus(attacker);
        double bladeScale = includeBladeScaling ? AttackManager.getSlashBladeDamageScale(attacker) : 1.0D;
        double globalScale = includeBladeScaling ? SlashBladeConfig.SLASHBLADE_DAMAGE_MULTIPLIER.get() : 1.0D;
        if (!Double.isFinite(attack) || !Double.isFinite(sweeping) || !Double.isFinite(rank)
                || !Double.isFinite(bladeScale) || bladeScale < 0
                || !Double.isFinite(globalScale) || globalScale < 0) {
            return 0;
        }

        double damage = (attack + sweeping + rank) * ratio * bladeScale * globalScale;
        return Double.isFinite(damage) && damage > 0 && damage <= Float.MAX_VALUE ? (float) damage : 0;
    }
}
