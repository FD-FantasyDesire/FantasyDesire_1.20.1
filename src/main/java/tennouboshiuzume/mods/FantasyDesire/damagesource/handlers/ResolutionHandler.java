package tennouboshiuzume.mods.FantasyDesire.damagesource.handlers;

import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageTypeHandler;

/** 决断（Resolution）：按当前配置比例追加一段魔法伤害，带防递归保护。 */
public final class ResolutionHandler implements FDDamageTypeHandler {
    private static final ThreadLocal<Boolean> IN_EXTRA_HIT = ThreadLocal.withInitial(() -> false);

    @Override
    public float onHurt(LivingHurtEvent event, LivingEntity attacker, LivingEntity target, float amount) {
        if (IN_EXTRA_HIT.get() || amount <= 0.0F) {
            return amount;
        }
        float extraDamage = amount * FDConfig.RESOLUTION.extraRatio();
        if (!Float.isFinite(extraDamage) || extraDamage <= 0.0F) {
            return amount;
        }
        IN_EXTRA_HIT.set(true);
        try {
            int savedInvuln = target.invulnerableTime;
            target.invulnerableTime = 0;
            target.hurt(attacker.damageSources().magic(), extraDamage);
            target.invulnerableTime = savedInvuln;
        } finally {
            IN_EXTRA_HIT.remove();
        }
        return amount;
    }
}
