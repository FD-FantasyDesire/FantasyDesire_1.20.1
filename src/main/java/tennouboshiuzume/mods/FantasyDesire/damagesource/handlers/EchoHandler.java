package tennouboshiuzume.mods.FantasyDesire.damagesource.handlers;

import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import tennouboshiuzume.mods.FantasyDesire.capability.EchoDamageProvider;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageTypeHandler;
import tennouboshiuzume.mods.FantasyDesire.damagesource.VoidEchoTracker;
import tennouboshiuzume.mods.FantasyDesire.utils.EchoDamageHelper;

/**
 * 回响（Echo）：每次命中保留固定极小即时伤害，其余记入 {@link EchoDamageProvider} 并通过
 * {@link VoidEchoTracker} 刷新服务端权威引爆计时（穿透药水免疫 Boss）。
 */
public final class EchoHandler implements FDDamageTypeHandler {
    public static final float DIRECT_DAMAGE = 0.1F;

    @Override
    public float onHurt(LivingHurtEvent event, LivingEntity attacker, LivingEntity target, float amount) {
        VoidEchoTracker.refreshEchoTimer(target, FDConfig.ECHO_TIMER.duration(), attacker);
        if (amount > DIRECT_DAMAGE) {
            float storeAmount = amount - DIRECT_DAMAGE;
            target.getCapability(EchoDamageProvider.ECHO_DAMAGE).ifPresent(cap -> {
                cap.addDamage(attacker.getUUID(), storeAmount);
                EchoDamageHelper.syncTotalDamageAttribute(target);
            });
            return DIRECT_DAMAGE;
        }
        return amount;
    }
}
