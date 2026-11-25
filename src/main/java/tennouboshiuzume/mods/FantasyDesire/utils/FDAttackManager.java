package tennouboshiuzume.mods.FantasyDesire.utils;

import com.google.common.collect.Lists;
import mods.flammpfeil.slashblade.ability.ArrowReflector;
import mods.flammpfeil.slashblade.ability.TNTExtinguisher;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.util.AttackHelper;
import mods.flammpfeil.slashblade.util.AttackManager;
import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Consumer;

public class FDAttackManager extends AttackManager {

    public static List<Entity> areaAttack(LivingEntity playerIn, Consumer<LivingEntity> beforeHit,
            float comboRatio, boolean forceHit, boolean resetHit, boolean mute, List<Entity> exclude,
            @Nullable DamageSource type) {
        double reach = TargetSelector.getResolvedReach(playerIn);
        AABB aabb = TargetSelector.getResolvedAxisAligned(playerIn.getBoundingBox(), playerIn.getLookAngle(), reach);
        return areaAttack(playerIn, beforeHit, playerIn.position(), aabb, reach, comboRatio, forceHit, resetHit, mute,
                exclude, type);
    }

    public static List<Entity> areaAttackWithSource(LivingEntity playerIn, Consumer<LivingEntity> beforeHit,
            float comboRatio, boolean forceHit, boolean resetHit, boolean mute, List<Entity> exclude,
            @Nullable DamageSource type) {
        return areaAttack(playerIn, beforeHit, comboRatio, forceHit, resetHit, mute, exclude, type);
    }

    public static List<Entity> areaAttackWithSource(LivingEntity playerIn, Consumer<LivingEntity> beforeHit,
            double radius, float comboRatio, boolean forceHit, boolean resetHit, boolean mute, List<Entity> exclude,
            @Nullable DamageSource type) {
        return areaAttack(playerIn, beforeHit, radius, comboRatio, forceHit, resetHit, mute, exclude, type);
    }

    public static List<Entity> areaAttack(LivingEntity playerIn, Consumer<LivingEntity> beforeHit,
            double radius, float comboRatio, boolean forceHit, boolean resetHit, boolean mute, List<Entity> exclude,
            @Nullable DamageSource type) {
        AABB aabb = TargetSelector.getResolvedAxisAligned(playerIn.getBoundingBox(), playerIn.getLookAngle(), radius);
        return areaAttack(playerIn, beforeHit, playerIn.position(), aabb, radius, comboRatio, forceHit, resetHit, mute,
                exclude, type);
    }

    public static List<Entity> areaAttackScaled(LivingEntity playerIn, Consumer<LivingEntity> beforeHit,
            Vec3 center, Vec3 direction, double scale, float comboRatio, boolean forceHit, boolean resetHit,
            boolean mute, List<Entity> exclude, @Nullable DamageSource type) {
        if (playerIn == null || center == null || !Double.isFinite(scale) || scale <= 0.0D) {
            return Lists.newArrayList();
        }
        double reach = TargetSelector.getResolvedReach(playerIn);
        double scaledReach = Math.min(reach * scale, 128.0D);
        // 判定中心以传入 center（斩击实体位置）为准，而非玩家位置。
        AABB aabb = new AABB(center, center);
        if (direction != null && direction.lengthSqr() > 1.0E-7) {
            aabb = aabb.move(direction.normalize().scale(reach * 0.5D)).inflate(scaledReach);
        } else {
            aabb = aabb.inflate(scaledReach * 2.0D);
        }
        List<Entity> founds = Lists.newArrayList();
        if (!playerIn.level().isClientSide()) {
            founds = FDTargetSelector.getTargettableEntitiesAround(playerIn.level(), playerIn, center,
                    aabb.inflate(1.0D), scaledReach);
            if (exclude != null) {
                founds.removeAll(exclude);
            }
            applyAreaHits(playerIn, beforeHit, founds, comboRatio, forceHit, resetHit, type);
        }
        if (!mute) {
            playerIn.level().playSound(null, center.x, center.y, center.z,
                    SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.5F,
                    0.4F / (playerIn.getRandom().nextFloat() * 0.4F + 0.8F));
        }
        return founds;
    }

    private static List<Entity> areaAttack(LivingEntity playerIn, Consumer<LivingEntity> beforeHit, Vec3 soundPos,
            AABB aabb, double reach, float comboRatio, boolean forceHit, boolean resetHit, boolean mute,
            List<Entity> exclude, @Nullable DamageSource type) {
        List<Entity> founds = Lists.newArrayList();
        if (!playerIn.level().isClientSide()) {
            founds = TargetSelector.getTargettableEntitiesWithinAABB(playerIn.level(), playerIn, aabb, reach);

            if (exclude != null) {
                founds.removeAll(exclude);
            }
            applyAreaHits(playerIn, beforeHit, founds, comboRatio, forceHit, resetHit, type);
        }

        if (!mute) {
            playerIn.level().playSound(null, soundPos.x, soundPos.y, soundPos.z,
                    SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.5F,
                    0.4F / (playerIn.getRandom().nextFloat() * 0.4F + 0.8F));
        }
        return founds;
    }

    private static void applyAreaHits(LivingEntity playerIn, Consumer<LivingEntity> beforeHit, List<Entity> founds,
            float comboRatio, boolean forceHit, boolean resetHit, @Nullable DamageSource type) {
        for (Entity entity : founds) {
            if (entity instanceof LivingEntity living) {
                beforeHit.accept(living);
            }
            if (type != null) {
                doMeleeAttackWithSource(playerIn, entity, forceHit, resetHit, comboRatio, type);
            } else {
                doMeleeAttack(playerIn, entity, forceHit, resetHit, comboRatio);
            }
        }
    }

    public static void doMeleeAttackWithSource(LivingEntity attacker, Entity target, boolean forceHit, boolean resetHit,
            float comboRatio, @Nullable DamageSource type) {
        doManagedAttack((t) -> attacker.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            try {
                state.setOnClick(true);
                tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSourceContext.withOverride(type,
                        () -> AttackHelper.attack(attacker, t, comboRatio));
            } finally {
                state.setOnClick(false);
            }
        }), target, forceHit, resetHit);

        ArrowReflector.doReflect(target, attacker);
        TNTExtinguisher.doExtinguishing(target, attacker);
    }

    public static void doMeleeAttackWithSource(LivingEntity attacker, Entity target, boolean forceHit, boolean resetHit,
            float comboRatio, @Nullable DamageSource type, float flatBonus, java.util.function.DoubleConsumer actualDamage) {
        if (flatBonus == 0.0F && actualDamage == null) {
            doMeleeAttackWithSource(attacker, target, forceHit, resetHit, comboRatio, type);
            return;
        }
        doManagedAttack((t) -> attacker.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            try {
                state.setOnClick(true);
                if (type == null) {
                    AttackHelper.attack(attacker, t, comboRatio);
                } else {
                    FDPlayerAttackHelper.attack(attacker, t, comboRatio, type, flatBonus,
                            actualDamage != null ? actualDamage : amount -> { });
                }
            } finally {
                state.setOnClick(false);
            }
        }), target, forceHit, resetHit);

        ArrowReflector.doReflect(target, attacker);
        TNTExtinguisher.doExtinguishing(target, attacker);
    }
}
