package tennouboshiuzume.mods.FantasyDesire.utils;

import mods.flammpfeil.slashblade.SlashBladeConfig;
import mods.flammpfeil.slashblade.util.AttackHelper;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import javax.annotation.Nullable;

/**
 * SA、SE 共用的统一伤害换算工具，与 SlashBladeResharped 的 {@link AttackHelper} 保持同源公式。
 * <p>
 * 通用基准公式（{@link #baseDamage} / {@link #calculate}）：
 * （攻击属性 + 横扫加成 + 评分加成 + 通用攻击附魔[锋利]）× 倍率 × 拔刀伤害属性 × 本体全局倍率。
 * <ul>
 *   <li>施放期无法确定目标种族或需要跨阶段保留附魔上下文时，使用 {@link #snapshot(LivingEntity)} 生成轻量可序列化的
 *       {@link FDDamageSnapshot}（包含锋利及亡灵/节肢/水生杀手差值）。</li>
 *   <li>即时命中且已知目标时，可使用 {@link #direct(LivingEntity, Entity, float, boolean)} 直接转发至本体
 *       {@link AttackHelper#calculateTotalDamage}（包含完整目标杀手附魔与 Forge 暴击事件）。</li>
 * </ul>
 */
public final class FDDamageCalculator {
    private FDDamageCalculator() {
    }

    /** 捕获施放期完整伤害快照（含锋利与可跨阶段传递的种族杀手差值）。 */
    public static FDDamageSnapshot snapshot(@Nullable LivingEntity attacker) {
        return FDDamageSnapshot.capture(attacker);
    }

    /** 返回当前状态下一倍伤害（含锋利），可在施放时保存，供本轮多段攻击共用。 */
    public static float baseDamage(@Nullable LivingEntity attacker) {
        return calculate(attacker, 1.0D);
    }

    /**
     * 将倍率换算为伤害点数（含锋利，不含种族专属杀手附魔与暴击）；建议在服务端施放或命中时调用。
     */
    public static float calculate(@Nullable LivingEntity attacker, double ratio) {
        return calculate(attacker, ratio, true);
    }

    /**
     * 即时判伤入口：委托 SlashBladeResharped 本体 {@link AttackHelper#calculateTotalDamage}，
     * 完整计入目标相关杀手附魔并经过 Forge 暴击事件。
     */
    public static float direct(@Nullable LivingEntity attacker, @Nullable Entity target, float ratio, boolean allowCrit) {
        if (attacker == null || target == null || !Float.isFinite(ratio) || ratio <= 0.0F) {
            return 0.0F;
        }
        boolean crit = allowCrit && AttackHelper.isCriticalHit(attacker, target);
        double result = AttackHelper.calculateTotalDamage(attacker, target, ratio, crit);
        return Double.isFinite(result) && result > 0.0D && result <= Float.MAX_VALUE ? (float) result : 0.0F;
    }

    /**
     * 换算为尚未乘拔刀伤害属性及全局倍率的伤害点数（供未切换至 {@code setCalculatedDamage} 的旧弹体节点兼容）。
     */
    public static float calculateBeforeBladeScaling(@Nullable LivingEntity attacker, double ratio) {
        return calculate(attacker, ratio, false);
    }

    private static float calculate(@Nullable LivingEntity attacker, double ratio, boolean includeBladeScaling) {
        if (attacker == null || !Double.isFinite(ratio) || ratio <= 0.0D) {
            return 0.0F;
        }
        var attackAttribute = attacker.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attackAttribute == null) {
            return 0.0F;
        }

        double attack = attackAttribute.getValue();
        double sweeping = AttackHelper.getSweepingBonus(attacker);
        double rank = AttackHelper.getRankBonus(attacker);
        double sharp = EnchantmentHelper.getDamageBonus(attacker.getMainHandItem(), MobType.UNDEFINED);
        double bladeScale = includeBladeScaling ? AttackManager.getSlashBladeDamageScale(attacker) : 1.0D;
        double globalScale = includeBladeScaling ? SlashBladeConfig.SLASHBLADE_DAMAGE_MULTIPLIER.get() : 1.0D;
        if (!Double.isFinite(attack) || !Double.isFinite(sweeping) || !Double.isFinite(rank)
                || !Double.isFinite(sharp) || sharp < 0.0D
                || !Double.isFinite(bladeScale) || bladeScale < 0.0D
                || !Double.isFinite(globalScale) || globalScale < 0.0D) {
            return 0.0F;
        }

        double damage = (attack + sweeping + rank + sharp) * ratio * bladeScale * globalScale;
        if (!Double.isFinite(damage) || damage <= 0.0D || damage > Float.MAX_VALUE) {
            return 0.0F;
        }
        return (float) damage;
    }
}
