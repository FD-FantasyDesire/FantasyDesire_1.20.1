package tennouboshiuzume.mods.FantasyDesire.damagesource.handlers;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageTypeHandler;

import java.util.UUID;

/**
 * 永劫（Eternity）：按伤害比例持续削减目标最大生命上限，至少保留 {@value #MIN_REMAINING_MAX_HEALTH} 点最大生命。
 * 仅在死亡或玩家睡眠时清理，不再因区块重载（EntityJoinLevelEvent）误清 Boss 状态。
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class EternityHandler implements FDDamageTypeHandler {
    public static final UUID ETERNITY_HEALTH_MODIFIER = UUID.fromString("a5b1b2f0-2f3c-4e3b-8a71-123456789abc");
    public static final double MIN_REMAINING_MAX_HEALTH = 1.0D;

    @Override
    public float onDamage(LivingDamageEvent event, LivingEntity attacker, LivingEntity target, float amount) {
        if (amount <= 0.0F) {
            return amount;
        }
        float reduce = amount * FDConfig.ETERNITY.reduceRatio();
        if (!Float.isFinite(reduce) || reduce <= 0.0F) {
            return amount;
        }
        AttributeInstance maxHealth = target.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth == null) {
            return amount;
        }
        AttributeModifier old = maxHealth.getModifier(ETERNITY_HEALTH_MODIFIER);
        double previousReduce = old != null ? old.getAmount() : 0.0D;
        // 先移除旧修正以计算未受永劫影响时的可用最大生命基线，确保削减后至少保留 1 点最大生命。
        if (old != null) {
            maxHealth.removeModifier(old);
        }
        double unaffectedMax = maxHealth.getValue();
        double maxAllowedReduction = Math.max(0.0D, unaffectedMax - MIN_REMAINING_MAX_HEALTH);
        double desiredReduction = Math.min(maxAllowedReduction, Math.abs(previousReduce) + reduce);
        if (desiredReduction > 0.0D) {
            maxHealth.addPermanentModifier(new AttributeModifier(
                    ETERNITY_HEALTH_MODIFIER,
                    "eternity_reduce",
                    -desiredReduction,
                    AttributeModifier.Operation.ADDITION));
            float newMax = target.getMaxHealth();
            if (target.getHealth() > newMax) {
                target.setHealth(newMax);
            }
        }
        return amount;
    }

    public static void clear(LivingEntity entity) {
        AttributeInstance maxHealth = entity.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null && maxHealth.getModifier(ETERNITY_HEALTH_MODIFIER) != null) {
            maxHealth.removeModifier(ETERNITY_HEALTH_MODIFIER);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!event.getEntity().level().isClientSide()) {
            clear(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onSleep(PlayerSleepInBedEvent event) {
        if (!event.getEntity().level().isClientSide()) {
            clear(event.getEntity());
        }
    }
}
