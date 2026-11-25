package tennouboshiuzume.mods.FantasyDesire.damagesource.handlers;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageTypeHandler;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDHealBudget;

/**
 * 吸取/续航类伤害类型行为（Absorb / CrimsonGarden、Lust、Gluttony）。
 * 回复量与护盾量完全与伤害数值脱钩，仅与攻击者最大生命值百分比挂钩并受每秒限额约束，
 * 防止高攻速拔刀剑或整合包高数值面板导致无限回血永生。
 * <p>
 * 以下常量均已登记在 {@code docs/systems/combat/damage-config-candidates.md}，供后续统一接入 Cloth Config。
 */
public final class SustainHandlers {
    private SustainHandlers() {
    }

    // ---- Absorb / CrimsonGarden 待配置参数 ----
    public static final float ABSORB_HEAL_PER_HIT_PCT = 0.02F;
    public static final float ABSORB_HEAL_CAP_PER_SEC_PCT = 0.12F;
    public static final float ABSORB_OVERFLOW_TO_SHIELD_RATIO = 0.50F;
    public static final float ABSORB_SHIELD_CAP_PCT = 0.25F;

    // ---- Lust 待配置参数 ----
    public static final float LUST_HEAL_PER_HIT_PCT = 0.015F;
    public static final float LUST_HEAL_CAP_PER_SEC_PCT = 0.06F;

    // ---- Gluttony 待配置参数 ----
    public static final int GLUTTONY_FOOD_COOLDOWN_TICKS = 10;
    public static final int GLUTTONY_FOOD_PER_PROC = 1;
    public static final float GLUTTONY_SATURATION_PER_PROC = 0.25F;
    public static final float GLUTTONY_SHIELD_PER_HIT_PCT = 0.02F;
    public static final float GLUTTONY_SHIELD_CAP_PER_SEC_PCT = 0.06F;
    public static final float GLUTTONY_SHIELD_CAP_PCT = 0.20F;

    /** 吸收（Absorb）与永恒庭院（CrimsonGarden）共用续航规则。 */
    public static final FDDamageTypeHandler ABSORB = new FDDamageTypeHandler() {
        @Override
        public float onDamage(LivingDamageEvent event, LivingEntity attacker, LivingEntity target, float amount) {
            if (amount <= 0.0F || !attacker.isAlive()) {
                return amount;
            }
            float maxHp = attacker.getMaxHealth();
            if (!Float.isFinite(maxHp) || maxHp <= 0.0F) {
                return amount;
            }
            float granted = FDHealBudget.consumeAbsorb(attacker,
                    maxHp * ABSORB_HEAL_PER_HIT_PCT,
                    maxHp * ABSORB_HEAL_CAP_PER_SEC_PCT);
            if (granted <= 0.0F) {
                return amount;
            }
            float missing = Math.max(0.0F, maxHp - attacker.getHealth());
            float heal = Math.min(granted, missing);
            if (heal > 0.0F) {
                attacker.heal(heal);
            }
            float overflow = granted - heal;
            if (overflow > 0.0F) {
                float shieldCap = maxHp * ABSORB_SHIELD_CAP_PCT;
                float current = attacker.getAbsorptionAmount();
                if (current < shieldCap) {
                    attacker.setAbsorptionAmount(Math.min(shieldCap,
                            current + overflow * ABSORB_OVERFLOW_TO_SHIELD_RATIO));
                }
            }
            return amount;
        }
    };

    /** 色欲（Lust）：低比例最大生命回复，无护盾。 */
    public static final FDDamageTypeHandler LUST = new FDDamageTypeHandler() {
        @Override
        public float onDamage(LivingDamageEvent event, LivingEntity attacker, LivingEntity target, float amount) {
            if (amount <= 0.0F || !attacker.isAlive()) {
                return amount;
            }
            float maxHp = attacker.getMaxHealth();
            if (!Float.isFinite(maxHp) || maxHp <= 0.0F) {
                return amount;
            }
            float granted = FDHealBudget.consumeLust(attacker,
                    maxHp * LUST_HEAL_PER_HIT_PCT,
                    maxHp * LUST_HEAL_CAP_PER_SEC_PCT);
            if (granted > 0.0F) {
                attacker.heal(granted);
            }
            return amount;
        }
    };

    /** 暴食（Gluttony）：按冷却回复饱食度，满饱食度时按最大生命百分比与每秒限额转为吸收盾。 */
    public static final FDDamageTypeHandler GLUTTONY = new FDDamageTypeHandler() {
        @Override
        public float onDamage(LivingDamageEvent event, LivingEntity attacker, LivingEntity target, float amount) {
            if (amount <= 0.0F || !(attacker instanceof Player player) || !player.isAlive()) {
                return amount;
            }
            int currentFood = player.getFoodData().getFoodLevel();
            if (currentFood < 20) {
                if (FDHealBudget.tryConsumeGluttonyFoodCooldown(player, GLUTTONY_FOOD_COOLDOWN_TICKS)) {
                    player.getFoodData().eat(GLUTTONY_FOOD_PER_PROC, GLUTTONY_SATURATION_PER_PROC);
                }
                return amount;
            }
            float maxHp = player.getMaxHealth();
            if (!Float.isFinite(maxHp) || maxHp <= 0.0F) {
                return amount;
            }
            float granted = FDHealBudget.consumeGluttonyShield(player,
                    maxHp * GLUTTONY_SHIELD_PER_HIT_PCT,
                    maxHp * GLUTTONY_SHIELD_CAP_PER_SEC_PCT);
            if (granted > 0.0F) {
                float shieldCap = maxHp * GLUTTONY_SHIELD_CAP_PCT;
                float current = player.getAbsorptionAmount();
                if (current < shieldCap) {
                    player.setAbsorptionAmount(Math.min(shieldCap, current + granted));
                }
            }
            return amount;
        }
    };
}
