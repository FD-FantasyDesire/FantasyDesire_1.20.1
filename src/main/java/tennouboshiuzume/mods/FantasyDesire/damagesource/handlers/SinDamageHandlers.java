package tennouboshiuzume.mods.FantasyDesire.damagesource.handlers;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageTypeHandler;

/** 七罪（攻击向）与终焉伤害类型行为集合。 */
public final class SinDamageHandlers {
    private SinDamageHandlers() {
    }

    /** 暴怒（Wrath）：按目标已损失生命百分比增伤，最高 +200%。 */
    public static final FDDamageTypeHandler WRATH = new FDDamageTypeHandler() {
        @Override
        public float onHurt(LivingHurtEvent event, LivingEntity attacker, LivingEntity target, float amount) {
            float maxHp = target.getMaxHealth();
            if (maxHp <= 0.0F) {
                return amount;
            }
            float missingPct = Math.max(0.0F, Math.min(1.0F, (maxHp - target.getHealth()) / maxHp));
            return amount * (1.0F + missingPct * 2.0F);
        }
    };

    /** 怠惰（Sloth）：50% 概率施加缓慢 II 与虚弱 II。 */
    public static final FDDamageTypeHandler SLOTH = new FDDamageTypeHandler() {
        @Override
        public float onHurt(LivingHurtEvent event, LivingEntity attacker, LivingEntity target, float amount) {
            if (target.level().random.nextFloat() < 0.5F) {
                target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 1));
                target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 20, 1));
            }
            return amount;
        }
    };

    /** 忧郁（Gloom）：抽干氧气并按剩余氧气百分比增伤（无氧气条目标固定 1.5×）。 */
    public static final FDDamageTypeHandler GLOOM = new FDDamageTypeHandler() {
        @Override
        public float onHurt(LivingHurtEvent event, LivingEntity attacker, LivingEntity target, float amount) {
            int maxAir = target.getMaxAirSupply();
            if (maxAir > 0) {
                float airPct = Math.max(0.0F, Math.min(1.0F, (float) target.getAirSupply() / maxAir));
                target.setAirSupply(0);
                return amount * (1.0F + airPct);
            }
            return amount * 1.5F;
        }
    };

    /** 傲慢（Pride）：根据攻击者当前生命值比例线性缩放（满血 3.0×，低血趋近 0）。 */
    public static final FDDamageTypeHandler PRIDE = new FDDamageTypeHandler() {
        @Override
        public float onHurt(LivingHurtEvent event, LivingEntity attacker, LivingEntity target, float amount) {
            float maxHp = attacker.getMaxHealth();
            if (maxHp <= 0.0F) {
                return amount;
            }
            float healthPct = Math.max(0.0F, attacker.getHealth() / maxHp);
            float factor = Math.max(0.0F, 3.4375F * healthPct - 0.4375F);
            return amount * factor;
        }
    };

    /** 嫉妒（Envy）：目标护甲高于攻击者时，每高 1 点增伤 5%。 */
    public static final FDDamageTypeHandler ENVY = new FDDamageTypeHandler() {
        @Override
        public float onHurt(LivingHurtEvent event, LivingEntity attacker, LivingEntity target, float amount) {
            int diff = target.getArmorValue() - attacker.getArmorValue();
            return diff > 0 ? amount * (1.0F + diff * 0.05F) : amount;
        }
    };

    /** 终焉（Omega，预留伤害类型）：目标当前生命不高于攻击者最大生命时直接斩杀。 */
    public static final FDDamageTypeHandler OMEGA = new FDDamageTypeHandler() {
        @Override
        public void onAttack(LivingAttackEvent event, LivingEntity attacker, LivingEntity target) {
            if (target.getHealth() <= attacker.getMaxHealth()) {
                target.kill();
            }
        }
    };
}
