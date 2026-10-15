package tennouboshiuzume.mods.FantasyDesire.utils;

import mods.flammpfeil.slashblade.util.AttackHelper;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeHooks;

public class FDPlayerAttackHelper extends AttackHelper {
    public FDPlayerAttackHelper() {
    }

    public static void attack(LivingEntity attacker, Entity target, float comboRatio, DamageSource damageSource) {
        attack(attacker, target, comboRatio, damageSource, 0, amount -> { });
    }

    /** 固定追加值在近战公式后加入；扣血回调紧邻 hurt，避免后续附魔连锁被计入本次。 */
    public static void attack(LivingEntity attacker, Entity target, float comboRatio, DamageSource damageSource,
            float flatBonus, java.util.function.DoubleConsumer actualDamage) {
        if (!Float.isFinite(flatBonus) || flatBonus < 0) return;
        if (attacker instanceof Player player) {
            if (!ForgeHooks.onPlayerAttackTarget(player, target)) {
                return;
            }
        }

        if (target.isAttackable() && !target.skipAttackInteraction(attacker)) {
            boolean isCritical = isCriticalHit(attacker, target);
            double baseDamage = calculateTotalDamage(attacker, target, comboRatio, isCritical) + flatBonus;
            if (!(baseDamage <= 0.0)) {
                float knockback = calculateKnockback(attacker);
                FireAspectResult fireAspectResult = handleFireAspect(attacker, target);
                Vec3 originalMotion = target.getDeltaMovement();
                float beforeHealth = target instanceof LivingEntity living ? living.getHealth() : 0;
                boolean damageSuccess = target.hurt(damageSource, (float) baseDamage);
                if (damageSuccess && target instanceof LivingEntity living)
                    actualDamage.accept(Math.min(beforeHealth, Math.max(0, beforeHealth - living.getHealth())));
                if (damageSuccess) {
                    applyKnockback(attacker, target, knockback);
                    restoreTargetMotionIfNeeded(target, originalMotion);
                    playAttackEffects(attacker, target, isCritical);
                    handleEnchantmentsAndDurability(attacker, target);
                    handlePostAttackEffects(attacker, target, fireAspectResult);
                } else {
                    handleFailedAttack(attacker, target, fireAspectResult);
                }

            }
        }
    }

    public static void attack(LivingEntity attacker, Entity target, float comboRatio, double range,
            DamageSource damageSource) {
        if (attacker.distanceToSqr(target) <= range * range) {
            attack(attacker, target, comboRatio, damageSource);
        }
    }
}
