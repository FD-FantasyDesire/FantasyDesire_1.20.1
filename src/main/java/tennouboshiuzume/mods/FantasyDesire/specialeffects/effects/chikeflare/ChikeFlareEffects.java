package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.chikeflare;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import mods.flammpfeil.slashblade.util.KnockBacks;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.particle.FlatSpreadingRingParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDSpearPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.init.FDEntitys;
import tennouboshiuzume.mods.FantasyDesire.init.FDPotionEffects;
import tennouboshiuzume.mods.FantasyDesire.init.FDSpecialEffectsRegistry;
import tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade.IFantasySlashBladeState;
import tennouboshiuzume.mods.FantasyDesire.utils.*;

import java.util.List;

@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class ChikeFlareEffects {
    // 数值全部来自 FDConfig（服务端同步配置），使用处实时读取，不缓存
    private static final FDConfig.SoulShield SOUL_SHIELD = FDConfig.SOUL_SHIELD;
    private static final FDConfig.ImmortalSoul IMMORTAL_SOUL = FDConfig.IMMORTAL_SOUL;
    private static final FDConfig.TyrantStrike TYRANT_STRIKE = FDConfig.TYRANT_STRIKE;
    private static final FDConfig.CometElytra COMET_ELYTRA = FDConfig.COMET_ELYTRA;

    // 灵魂之盾 攻击阶段触发
    @SubscribeEvent
    public static void OnBypassAttack(LivingAttackEvent event) {
        if (event.getSource().is(DamageTypes.GENERIC_KILL))
            return;
        if (!(event.getEntity() instanceof Player player))
            return;
        if (player.level().isClientSide())
            return;
        CapabilityUtils.BladeContext ctx = CapabilityUtils.SEConditionMatcher.of(player)
                .requireTranslation("item.fantasydesire.chikeflare")
                .requireSE(FDSpecialEffectsRegistry.SoulShield)
                .match();
        if (ctx == null)
            return;
        LivingEntity attacker = getLivingAttacker(event.getSource(), player);
        if (attacker == null)
            return;
        IFantasySlashBladeState fdState = ctx.fantasyState;
        RandomSource random = player.getRandom();
        float chargeRatio = CapabilityUtils.getSpecialChargePercentage(fdState);
        float counterProgress = Mth.clamp(chargeRatio / SOUL_SHIELD.counterChanceCapRatio(), 0.0f, 1.0f);
        float counterChance = SOUL_SHIELD.counterChanceMin()
                + counterProgress * (SOUL_SHIELD.counterChanceMax() - SOUL_SHIELD.counterChanceMin());
        counterChance = SealedFateSanctum.modifySoulShieldChance(player, counterChance);
        CapabilityUtils.addSpecialCharge(fdState, SOUL_SHIELD.counterFixedCharge());
        if (!MathUtils.RandomCheck(counterChance))
            return;
        Vec3 VecToAttacker = VecMathUtils.calculateDirectionVec(player, attacker);
        float[] YP = VecMathUtils.getYawPitchFromVec(VecToAttacker);
        // 自动反击：采用 百分比 + 武器倍率 + 来袭反伤 统合次元结算
        attacker.playSound(SoundEvents.SHIELD_BLOCK, 0.5F, 2.0F);
        AddonSlashUtils.doAddonFDSlash(player, random.nextInt(180), YP[0], YP[1], 0x00FFFF, 0, VecToAttacker,
                false, false, SOUL_SHIELD.counterWeaponRatio(), KnockBacks.cancel, 1.5f, 60,
                FDDamageSource.DIMENSION.location().toString());
        float extraCounterDamage = attacker.getMaxHealth() * SOUL_SHIELD.counterHealthPercent()
                + event.getAmount() * SOUL_SHIELD.counterSuccessDamageRatio();
        float remoteWeaponAdded = 0.0F;
        // 远程攻击者超出反击刀光覆盖范围时，补足武器倍率部分使远近反击口径一致
        if (player.distanceToSqr(attacker) > 20.25D) {
            remoteWeaponAdded = FDDamageCalculator.direct(player, attacker, SOUL_SHIELD.counterWeaponRatio(), false);
            extraCounterDamage += remoteWeaponAdded;
        }
        ChikeFlareDamageLog.logPanelBreakdown(player, "灵魂之盾·防反");
        ChikeFlareDamageLog.logSoulShieldCounter(player, attacker, event.getAmount(),
                SOUL_SHIELD.counterSuccessDamageRatio(), SOUL_SHIELD.counterWeaponRatio(),
                remoteWeaponAdded, SOUL_SHIELD.counterHealthPercent(), extraCounterDamage);
        if (Float.isFinite(extraCounterDamage) && extraCounterDamage > 0.0F && player.level() instanceof ServerLevel serverLevel) {
            int prevInvuln = attacker.invulnerableTime;
            attacker.invulnerableTime = 0;
            try {
                attacker.hurt(FDDamageSource.entityDamageSource(serverLevel, FDDamageSource.DIMENSION, player),
                        extraCounterDamage);
            } finally {
                attacker.invulnerableTime = prevInvuln;
            }
        }
        int chargeAmount = (int) (event.getAmount());
        CapabilityUtils.addSpecialCharge(fdState, Math.min(chargeAmount, SOUL_SHIELD.counterSuccessChargeCap()));
        SealedFateSanctum.onSoulShieldParry(player, attacker, ctx.state, fdState);
        event.setCanceled(true);
    }

    // 伤害结算触发
    @SubscribeEvent
    public static void OnBypassAttack(LivingDamageEvent event) {
        if (event.getSource().is(DamageTypes.GENERIC_KILL))
            return;
        if (!(event.getEntity() instanceof Player player))
            return;
        if (player.level().isClientSide())
            return;
        CapabilityUtils.BladeContext ctx = CapabilityUtils.SEConditionMatcher.of(player)
                .allowBothHands()
                .requireTranslation("item.fantasydesire.chikeflare")
                .requireSE(FDSpecialEffectsRegistry.SoulShield)
                .match();
        if (ctx == null)
            return;
        LivingEntity attacker = getLivingAttacker(event.getSource(), player);
        if (attacker == null)
            return;
        IFantasySlashBladeState fdState = ctx.fantasyState;
        float incomingDamage = event.getAmount();
        // 最终伤害大于5
        if (incomingDamage <= SOUL_SHIELD.counterFailDamageCap())
            return;
        float overflow = incomingDamage - SOUL_SHIELD.counterFailDamageCap();
        int chargeAmount = Mth.ceil(overflow * SOUL_SHIELD.counterFailOverflowToCharge());
        chargeAmount = Mth.clamp(chargeAmount, 0, SOUL_SHIELD.counterFailChargeCap());
        CapabilityUtils.addSpecialCharge(fdState, chargeAmount);
        // 减缓防反失败后的伤害
        event.setAmount(SOUL_SHIELD.counterFailDamageCap());
    }

    // 不屈之魂
    // 最高优先级触发，防止其他复活效果抢占永久成长的机会，这是作为永久成长养成玩法而有意为之的
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void OnDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Player player))
            return;
        if (player.level().isClientSide())
            return;
        CapabilityUtils.BladeContext ctx = CapabilityUtils.SEConditionMatcher.of(player)
                .allowBothHands()
                .requireTranslation("item.fantasydesire.chikeflare")
                .requireSE(FDSpecialEffectsRegistry.ImmortalSoul)
                .match();
        if (ctx == null)
            return;
        ISlashBladeState state = ctx.state;
        IFantasySlashBladeState fdState = ctx.fantasyState;
        float baseattack = state.getBaseAttackModifier();
        if (!CapabilityUtils.tryConsumeProudSoul(state, IMMORTAL_SOUL.reviveSoulCost(), player, null)) {
            return;
        }
        // 永久提升拔刀剑0.67攻击力，最大耐久+5，回复50%血量，清除所有Debuff，获得6秒再生5级和抗性5级
        state.setBaseAttackModifier(baseattack + IMMORTAL_SOUL.baseAttackBonus());
        state.setMaxDamage(state.getMaxDamage() + IMMORTAL_SOUL.maxDamageBonus());
        CapabilityUtils.addSpecialCharge(fdState,
                Mth.ceil(fdState.getMaxSpecialCharge() * IMMORTAL_SOUL.reviveChargeRatio()));
        player.setHealth(player.getMaxHealth() * IMMORTAL_SOUL.healthRatio());
        player.removeAllEffects();
        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, IMMORTAL_SOUL.regenDuration(),
                IMMORTAL_SOUL.regenAmplifier()));
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, IMMORTAL_SOUL.resistDuration(),
                IMMORTAL_SOUL.resistAmplifier()));
        event.setCanceled(true);
    }

    // 暴君一击
    @SubscribeEvent
    public static void OnHit(SlashBladeEvent.HitEvent event) {
        if (!(event.getUser() instanceof Player player))
            return;
        if (player.level().isClientSide())
            return;
        CapabilityUtils.BladeContext ctx = CapabilityUtils.SEConditionMatcher.of(player)
                .allowBothHands()
                .requireTranslation("item.fantasydesire.chikeflare")
                .requireSE(FDSpecialEffectsRegistry.TyrantStrike)
                .match();
        CapabilityUtils.BladeContext ctxCheat = CapabilityUtils.SEConditionMatcher.of(player)
                .allowBothHands()
                .requireTranslation("item.fantasydesire.chikeflare")
                .requireSE(FDSpecialEffectsRegistry.CheatRumble)
                .match();
        if (ctx == null)
            return;
        ISlashBladeState state = ctx.state;
        IFantasySlashBladeState fdState = ctx.fantasyState;
        LivingEntity target = event.getTarget();
        // 保存神域激活期间由神域接管回魂、无门槛耗魂暴君触发及 ≥6 钉双枪齐落
        if (SealedFateSanctum.handleTyrantOnHit(player, target, state, fdState, ctxCheat != null)) {
            return;
        }
        if (CapabilityUtils.getSpecialChargePercentage(fdState) < TYRANT_STRIKE.triggerRatio() && ctxCheat == null)
            return;
        int consumeAmount = Mth.ceil(fdState.getMaxSpecialCharge() * TYRANT_STRIKE.consumeRatio());
        if (!CapabilityUtils.tryConsumeSpecialCharge(fdState, consumeAmount) && ctxCheat == null)
            return;
        RandomSource random = target.getRandom();
        FDDamageSnapshot snapshot = FDDamageCalculator.snapshot(player);
        ChikeFlareDamageLog.logPanelBreakdown(player, "暴君一击");
        EntityFDSpearPhantomSword spear = spawnTyrantStrikePhantomSword(player, target, state, random,
                snapshot, TYRANT_STRIKE.weaponDamageRatio(), TYRANT_STRIKE.healthPercent(),
                TYRANT_STRIKE.pinDurationTicks());
        spear.setDebugSourceLabel("普通暴君一击");
    }

    // SA 鞘翅滑翔 联动 彗星猛击
    // 思考如何防止意外触发并且在玩家意图触发的时候才触发
    @SubscribeEvent
    public static void OnElytraClashBlock(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof Player entity))
            return;
        if (!event.getSource().is(DamageTypes.FLY_INTO_WALL) && !event.getSource().is(DamageTypes.FALL))
            return;
        if (!entity.hasEffect(FDPotionEffects.COMET_ELYTRA.get()))
            return;
        if (entity.level().isClientSide())
            return;
        // 保留撞击伤害作为猛击加值，但不承受该次坠落或撞墙伤害。
        float impactDamage = Float.isFinite(event.getAmount()) ? Math.max(0.0F, event.getAmount()) : 0.0F;
        event.setCanceled(true);
        CapabilityUtils.BladeContext ctx = CapabilityUtils.SEConditionMatcher.of(entity)
                .allowBothHands()
                .requireTranslation("item.fantasydesire.chikeflare")
                .match();
        FDDamageSnapshot snapshot = ctx != null ? FDDamageCalculator.snapshot(entity) : FDDamageSnapshot.EMPTY;
        float explosionRadius = COMET_ELYTRA.clashExplosionRadius();
        ServerLevel serverLevel = (ServerLevel) entity.level();

        // 使该范围内敌人受到 目标最大生命百分比 + 本次撞击伤害 + 统一基准伤害×倍率 的次元伤害，并降下钉地长枪
        List<LivingEntity> enemies = FDTargetSelector.getNearbyLivingEntities(entity, explosionRadius, false, null);
        if (!enemies.isEmpty()) {
            ChikeFlareDamageLog.logPanelBreakdown(entity, "彗星猛击");
        }
        for (LivingEntity target : enemies) {
            float weaponDamage = snapshot.damageAgainst(target, COMET_ELYTRA.clashWeaponDamageMult());
            float damage = target.getMaxHealth() * COMET_ELYTRA.clashHealthPercent() + impactDamage + weaponDamage;
            ChikeFlareDamageLog.logCometClash(entity, target, impactDamage,
                    COMET_ELYTRA.clashWeaponDamageMult(), weaponDamage, COMET_ELYTRA.clashHealthPercent(), damage);
            target.hurt(FDDamageSource.entityDamageSource(serverLevel, FDDamageSource.DIMENSION, entity), damage);
            if (ctx != null) {
                EntityFDSpearPhantomSword spear = spawnTyrantStrikePhantomSword(entity, target, ctx.state, target.getRandom(),
                        snapshot, TYRANT_STRIKE.weaponDamageRatio(), COMET_ELYTRA.clashHealthPercent(),
                        TYRANT_STRIKE.pinDurationTicks());
                spear.setDebugSourceLabel("彗星猛击钉枪");
            }
        }
        serverLevel.playSound(null, entity.blockPosition(), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 2, 1);
        FlatSpreadingRingParticleOptions particleOptions = new FlatSpreadingRingParticleOptions(
                0xFFFF00, explosionRadius, 1.5f, 20);
        ParticleUtils.sendForceParticles(serverLevel, particleOptions,
                entity.getX(), entity.getY() + 0.1, entity.getZ(), 1, 0, 0, 0, 0, 64.0);
        entity.removeEffect(FDPotionEffects.COMET_ELYTRA.get());
        // SA 连携：滑翔彗星猛击落回保存神域时，赋予应许落槌乘区并提前引爆终幕审判
        SealedFateSanctum.tryTriggerCometFinale(entity, enemies);
    }

    public static EntityFDSpearPhantomSword spawnTyrantStrikePhantomSword(Player player, LivingEntity target,
            ISlashBladeState state, RandomSource random, FDDamageSnapshot snapshot,
            float weaponRatio, float healthPercent, int pinDurationTicks) {
        float azimuthDeg = random.nextFloat() * 360.0F;
        // 保持 68°~82° 俯仰斜角落下，使多根长枪钉地时自然交错成神枪刑架
        float elevationDeg = Mth.clamp(75.0F + (float) (random.nextGaussian() * 4.0D), 66.0F, 83.0F);
        float roll = (float) (random.nextInt(360) - 180);
        double elevRad = Math.toRadians(elevationDeg);
        double azimRad = Math.toRadians(azimuthDeg);
        double spawnDist = 26.0D;
        double horiz = Math.cos(elevRad) * spawnDist;
        Vec3 targetCenter = target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D);
        Vec3 spawnPos = targetCenter.add(
                Math.sin(azimRad) * horiz,
                Math.sin(elevRad) * spawnDist,
                Math.cos(azimRad) * horiz);

        Vec3 lookVec = targetCenter.subtract(spawnPos).normalize();
        // PhantomSwordBehaviors.WORLD 会将 StandbyYawPitch 取反写入实体旋转，因此此处须传入取反前的正俯角与原版偏航角
        float standbyYaw = (float) Math.toDegrees(Math.atan2(-lookVec.x, lookVec.z));
        float standbyPitch = (float) Math.toDegrees(Math.asin(Mth.clamp(-lookVec.y, -1.0D, 1.0D)));

        int spearColor = random.nextBoolean() ? 0xFFFF00 : 0x00FFFF;
        if (state != null && state.getColorCode() != 0 && state.getColorCode() != 0xFFFF00) {
            spearColor = state.getColorCode();
        }
        FlatSpreadingRingParticleOptions particleOptions = new FlatSpreadingRingParticleOptions(
                spearColor, 2.6F, 0.45F, 6);
        ParticleUtils.sendForceParticles((ServerLevel) player.level(),
                particleOptions, spawnPos.x, spawnPos.y + 0.05D, spawnPos.z, 1, 0, 0,
                0, 0, 64.0D);

        EntityFDSpearPhantomSword ss = new EntityFDSpearPhantomSword(
                FDEntitys.FDSpearPhantomSword.get(), player.level());
        ss.setIsCritical(false);
        ss.setOwner(player);
        ss.setColor(spearColor);
        ss.setRoll(roll);
        ss.setSnapshotDamage(snapshot, weaponRatio);
        ss.setMaxHealthPercent(healthPercent);
        ss.setPinDurationTicks(pinDurationTicks);
        ss.setSpeed(5.0F);
        ss.setStandbyMode(EntityFDPhantomSword.StandbyMode.WORLD);
        ss.setMovingMode(EntityFDPhantomSword.MovingMode.SEEK);
        ss.setDamageType(FDDamageSource.DIMENSION.location().toString());
        ss.setSeekAngle(36.0F);
        ss.setDelay(100);
        ss.setDelayTicks(0);
        ss.setNoClip(true);
        ss.setHasTail(true);
        ss.setScale(Mth.clamp(target.getBbHeight() * 0.85F, 1.15F, 3.2F));
        ss.setTargetId(target.getId());
        ss.setStandbyYawPitch(standbyYaw, standbyPitch);
        ss.setPos(spawnPos);
        ss.tryInit();
        player.level().addFreshEntity(ss);
        return ss;
    }

    private static LivingEntity getLivingAttacker(DamageSource source, Player player) {
        if (source == null)
            return null;

        if (source.getEntity() instanceof LivingEntity attacker && attacker != player)
            return attacker;

        if (source.getDirectEntity() instanceof Projectile projectile
                && projectile.getOwner() instanceof LivingEntity owner
                && owner != player) {
            return owner;
        }

        return null;
    }
}
