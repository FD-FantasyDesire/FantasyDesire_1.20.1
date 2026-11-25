package tennouboshiuzume.mods.FantasyDesire.damagesource;

import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

/**
 * 自定义伤害类型的行为扩展接口。
 * 每种伤害类型独立实现所需阶段，由 {@link FDDamageTypeRegistry} 统一按 {@code DamageType} 路由分发。
 */
public interface FDDamageTypeHandler {
    /** 伤害判定前（{@link LivingAttackEvent}）。 */
    default void onAttack(LivingAttackEvent event, LivingEntity attacker, LivingEntity target) {
    }

    /** 护甲与抗性结算前（{@link LivingHurtEvent}），返回调整后的伤害值。 */
    default float onHurt(LivingHurtEvent event, LivingEntity attacker, LivingEntity target, float amount) {
        return amount;
    }

    /** 护甲结算后、实际扣血前（{@link LivingDamageEvent}），返回调整后的伤害值。 */
    default float onDamage(LivingDamageEvent event, LivingEntity attacker, LivingEntity target, float amount) {
        return amount;
    }
}
