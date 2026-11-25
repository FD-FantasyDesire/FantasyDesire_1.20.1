package tennouboshiuzume.mods.FantasyDesire.utils;

import mods.flammpfeil.slashblade.SlashBladeConfig;
import mods.flammpfeil.slashblade.util.AttackHelper;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import javax.annotation.Nullable;

/**
 * 施放时捕获的轻量化伤害快照（仅 4 个 float，不持久化 ItemStack）。
 * <p>
 * {@code baseDamage} 已经包含：面板攻击 + 横扫加成 + 评分/精炼加成 + 通用攻击附魔（锋利 / {@link MobType#UNDEFINED}）
 * 并乘以拔刀伤害属性与本体全局倍率，与 SlashBladeResharped {@link AttackHelper#calculateTotalDamage}
 * 在普通目标非暴击下的 1× 基准一致。
 * <p>
 * 三个 {@code *Extra} 字段保存针对特定种族（亡灵/节肢/水生）超出锋利部分的杀手类附魔加值（已预乘拔刀与全局倍率），
 * 使投射物或跨阶段技能在玩家切手后仍能完整继承附魔上下文。
 */
public record FDDamageSnapshot(float baseDamage, float undeadExtra, float arthropodExtra, float waterExtra) {
    public static final FDDamageSnapshot EMPTY = new FDDamageSnapshot(0.0F, 0.0F, 0.0F, 0.0F);

    public FDDamageSnapshot {
        baseDamage = sanitize(baseDamage);
        undeadExtra = sanitize(undeadExtra);
        arthropodExtra = sanitize(arthropodExtra);
        waterExtra = sanitize(waterExtra);
    }

    public static FDDamageSnapshot capture(@Nullable LivingEntity attacker) {
        if (attacker == null) {
            return EMPTY;
        }
        var attackAttribute = attacker.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attackAttribute == null) {
            return EMPTY;
        }
        double attack = attackAttribute.getValue();
        double sweeping = AttackHelper.getSweepingBonus(attacker);
        double rank = AttackHelper.getRankBonus(attacker);
        double bladeScale = AttackManager.getSlashBladeDamageScale(attacker);
        double globalScale = SlashBladeConfig.SLASHBLADE_DAMAGE_MULTIPLIER.get();
        if (!Double.isFinite(attack) || !Double.isFinite(sweeping) || !Double.isFinite(rank)
                || !Double.isFinite(bladeScale) || bladeScale < 0.0D
                || !Double.isFinite(globalScale) || globalScale < 0.0D) {
            return EMPTY;
        }
        ItemStack blade = attacker.getMainHandItem();
        double sharp = EnchantmentHelper.getDamageBonus(blade, MobType.UNDEFINED);
        if (!Double.isFinite(sharp) || sharp < 0.0D) {
            sharp = 0.0D;
        }
        double totalScale = bladeScale * globalScale;
        double base = (attack + sweeping + rank + sharp) * totalScale;
        if (!Double.isFinite(base) || base <= 0.0D || base > Float.MAX_VALUE) {
            return EMPTY;
        }
        float undead = computeExtra(blade, MobType.UNDEAD, sharp, totalScale);
        float arthropod = computeExtra(blade, MobType.ARTHROPOD, sharp, totalScale);
        float water = computeExtra(blade, MobType.WATER, sharp, totalScale);
        return new FDDamageSnapshot((float) base, undead, arthropod, water);
    }

    private static float computeExtra(ItemStack blade, MobType mobType, double sharp, double totalScale) {
        double bonus = EnchantmentHelper.getDamageBonus(blade, mobType) - sharp;
        if (!Double.isFinite(bonus) || bonus <= 0.0D) {
            return 0.0F;
        }
        double scaled = bonus * totalScale;
        return Double.isFinite(scaled) && scaled > 0.0D && scaled <= Float.MAX_VALUE ? (float) scaled : 0.0F;
    }

    public boolean isEmpty() {
        return baseDamage <= 0.0F && undeadExtra <= 0.0F && arthropodExtra <= 0.0F && waterExtra <= 0.0F;
    }

    /** 按倍率换算通用目标伤害（含锋利）。 */
    public float damage(double ratio) {
        return scale(baseDamage, ratio);
    }

    /** 按倍率与实际受击目标种族换算完整伤害（含锋利与亡灵/节肢/水生杀手加值）。 */
    public float damageAgainst(@Nullable Entity target, double ratio) {
        float extra = 0.0F;
        if (target instanceof LivingEntity living) {
            MobType type = living.getMobType();
            if (type == MobType.UNDEAD) {
                extra = undeadExtra;
            } else if (type == MobType.ARTHROPOD) {
                extra = arthropodExtra;
            } else if (type == MobType.WATER) {
                extra = waterExtra;
            }
        }
        return scale((double) baseDamage + extra, ratio);
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("Base", baseDamage);
        if (undeadExtra > 0.0F) {
            tag.putFloat("Undead", undeadExtra);
        }
        if (arthropodExtra > 0.0F) {
            tag.putFloat("Arthropod", arthropodExtra);
        }
        if (waterExtra > 0.0F) {
            tag.putFloat("Water", waterExtra);
        }
        return tag;
    }

    public static FDDamageSnapshot fromTag(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains("Base", Tag.TAG_ANY_NUMERIC)) {
            return EMPTY;
        }
        float base = tag.getFloat("Base");
        float undead = tag.contains("Undead", Tag.TAG_ANY_NUMERIC) ? tag.getFloat("Undead") : 0.0F;
        float arthropod = tag.contains("Arthropod", Tag.TAG_ANY_NUMERIC) ? tag.getFloat("Arthropod") : 0.0F;
        float water = tag.contains("Water", Tag.TAG_ANY_NUMERIC) ? tag.getFloat("Water") : 0.0F;
        return new FDDamageSnapshot(base, undead, arthropod, water);
    }

    private static float scale(double value, double ratio) {
        if (!Double.isFinite(value) || value <= 0.0D || !Double.isFinite(ratio) || ratio <= 0.0D) {
            return 0.0F;
        }
        double result = value * ratio;
        return Double.isFinite(result) && result > 0.0D && result <= Float.MAX_VALUE ? (float) result : 0.0F;
    }

    private static float sanitize(float v) {
        return Float.isFinite(v) && v > 0.0F ? v : 0.0F;
    }
}
