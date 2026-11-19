package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.gunblade;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDEnergyBullet;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityRefinedMissile;
import tennouboshiuzume.mods.FantasyDesire.init.FDEntitys;
import tennouboshiuzume.mods.FantasyDesire.init.FDPotionEffects;
import tennouboshiuzume.mods.FantasyDesire.init.FDSlashArtRegistry;
import tennouboshiuzume.mods.FantasyDesire.init.FDSpecialEffectsRegistry;
import tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade.IFantasySlashBladeState;
import tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade.ItemFantasySlashBlade;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDDamageCalculator;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;

import java.util.Comparator;
import java.util.List;
import java.util.Random;

@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class GunBladeEffects {
    private static final float TRIPLE_BULLET_DAMAGE_RATIO = 0.2F;
    private static final float ENERGY_BULLET_DAMAGE_RATIO = 0.75F;
    private static final float EXPLOSIVE_BULLET_DAMAGE_RATIO = 0.75F;
    // 数值来自 FDConfig（服务端同步配置），使用处实时读取
    private static final FDConfig.TripleBullet TRIPLE_BULLET = FDConfig.TRIPLE_BULLET;
    private static final FDConfig.EnergyBullet ENERGY_BULLET = FDConfig.ENERGY_BULLET;
    private static final FDConfig.ExplosiveBullet EXPLOSIVE_BULLET = FDConfig.EXPLOSIVE_BULLET;

    // 填弹上膛
    // 非玩家无法使用，Human Use Tools
    @SubscribeEvent
    public static void onSlash(SlashBladeEvent.DoSlashEvent event) {
        ItemStack blade = event.getBlade();
        if (!(blade.getItem() instanceof ItemFantasySlashBlade))
            return;
        if (!(event.getUser() instanceof Player player))
            return;
        // shift不触发SE
        if (player.isShiftKeyDown() || player.getCooldowns().isOnCooldown(blade.getItem()))
            return;

        CapabilityUtils.BladeContext ctx = CapabilityUtils.SEConditionMatcher.of(blade, player)
                .requireTranslation("item.fantasydesire.smart_pistol")
                .match();

        if (ctx == null)
            return;

        ISlashBladeState state = ctx.state;
        IFantasySlashBladeState fdState = ctx.fantasyState;

        int ammo = fdState.getSpecialCharge();
        boolean TripleOn = CapabilityUtils.SEConditionMatcher.of(blade, player)
                .requireSE(FDSpecialEffectsRegistry.TripleBullet)
                .requireSA(FDSlashArtRegistry.CHARGE_SHOT.get())
                .match() != null;
        boolean EnergyOn = CapabilityUtils.SEConditionMatcher.of(blade, player)
                .requireSE(FDSpecialEffectsRegistry.EnergyBullet)
                .requireSA(FDSlashArtRegistry.OVER_CHARGE.get())
                .match() != null;
        boolean ExplosiveOn = CapabilityUtils.SEConditionMatcher.of(blade, player)
                .requireSE(FDSpecialEffectsRegistry.ExplosiveBullet)
                .match() != null;
        boolean ThunderOn = CapabilityUtils.SEConditionMatcher.of(blade, player)
                .requireSE(FDSpecialEffectsRegistry.ThunderBullet)
                .match() != null;

        int cost = TripleOn && !EnergyOn ? TRIPLE_BULLET.ammoCost() : ENERGY_BULLET.ammoCost();
        int soulcost = TRIPLE_BULLET.reloadSoulCost();
        // 简单装填检测
        if (ammo < cost) {
            // 符合装填条件时，取消斩击进入装填冷却
            // 否则使用常规拔刀近战攻击
            if (reload(player, blade, state, fdState, soulcost))
                event.setCanceled(true);
            return;
        }
        CapabilityUtils.tryConsumeSpecialCharge(fdState, cost, player, blade);
        Random random = new Random();
        if (!(player.level() instanceof ServerLevel))
            return;
        double ratio = event.getDamage();
        if (TripleOn && !EnergyOn) {
            shootSmartBullets(player, blade, state, fdState, ratio,
                    ExplosiveOn, random);
        }
        if (EnergyOn && !TripleOn) {
            shootEnergyBullet(player, blade, state, ratio,
                    ThunderOn, random);
            player.getCooldowns().addCooldown(blade.getItem(), ENERGY_BULLET.cooldown());
        }
        if (TripleOn != EnergyOn) SmartPistolSuper.onPlayerShot(player, ratio);
        event.setCanceled(true);
    }

    public static void shootSmartBullets(Player player,
            ItemStack blade,
            ISlashBladeState state,
            IFantasySlashBladeState fdState,
            double ratio,
            boolean explosive,
            Random random) {

        if (!(player.level() instanceof ServerLevel))
            return;
        int volleyCount = explosive ? EXPLOSIVE_BULLET.volleyCount() : TRIPLE_BULLET.volleyCount();
        int inaccuracy = explosive ? 3 : 15;
        int tailNodes = explosive ? 48 : 8;
        float seekAngle = explosive ? EXPLOSIVE_BULLET.seekAngle() : TRIPLE_BULLET.seekAngle();
        float sweepRangeMult = explosive ? EXPLOSIVE_BULLET.sweepRangeMult()
                : TRIPLE_BULLET.sweepRangeMult();
        float speed = explosive ? EXPLOSIVE_BULLET.speed() : TRIPLE_BULLET.speed();
        int delay = explosive ? EXPLOSIVE_BULLET.delay() : TRIPLE_BULLET.delay();

        int sweepLevel = blade.getEnchantmentLevel(Enchantments.SWEEPING_EDGE);
        float lockDistance = (explosive ? EXPLOSIVE_BULLET.lockBase() : TRIPLE_BULLET.lockBase())
                + sweepLevel * sweepRangeMult;
        // 普通追踪弹与爆裂弹统一从基准换算；后续保留附魔、连段及爆裂修正。
        float baseDamage = FDDamageCalculator.baseDamage(player)
                * (explosive ? EXPLOSIVE_BULLET_DAMAGE_RATIO : TRIPLE_BULLET_DAMAGE_RATIO);
        // 保留配置中的力量附魔乘区，默认每级增加 15%。
        int enchantLevel = blade.getEnchantmentLevel(Enchantments.POWER_ARROWS);
        float enchantMultiplier = 1.0f + (enchantLevel * TRIPLE_BULLET.enchantMultPerLevel());
        float finalDamage = (float) (baseDamage * enchantMultiplier * ratio);
        List<LivingEntity> targets = FDTargetSelector.getTargetsInSight(
                player, lockDistance, 30, true, null);

        targets.sort(Comparator.comparingDouble(e -> e.distanceToSqr(player)));
        int color = state.getColorCode();
        float expRadius = explosive ? EXPLOSIVE_BULLET.expRadiusBase() + enchantLevel
                : 0;
        finalDamage *= explosive ? EXPLOSIVE_BULLET.damageMult() : 1;
        for (int i = 0; i < volleyCount; i++) {

            EntityFDPhantomSword ss = explosive
                    ? new EntityRefinedMissile(FDEntitys.RefinedMissile.get(), player.level())
                    : new EntityFDPhantomSword(FDEntitys.FDPhantomSword.get(), player.level());

            setupSmartBullet(ss, player, state, random,
                    expRadius, color, finalDamage, speed, delay, i,
                    inaccuracy, seekAngle, tailNodes, !explosive);
            if (!explosive)
                ss.setCalculatedDamage(finalDamage);

            Entity target = selectTarget(player, state, targets, explosive, i);

            if (target instanceof LivingEntity living) {
                ss.setTargetId(target.getId());
                if (explosive) {
                    applyMissileLock(living);
                }
            }

            spawnProjectile(player, ss);
        }
    }

    public static void shootEnergyBullet(Player player,
            ItemStack blade,
            ISlashBladeState state,
            double ratio,
            boolean thunder,
            Random random) {

        if (!(player.level() instanceof ServerLevel))
            return;
        // 普通和宙霆能量弹均为每弹片 0.75 倍；附魔和连段在后续修正。
        float baseDamage = FDDamageCalculator.baseDamage(player) * ENERGY_BULLET_DAMAGE_RATIO;
        // 1 + (附魔等级 * 0.15) -> 力量5提供额外75%的总基础伤害乘区
        int enchantLevel = blade.getEnchantmentLevel(Enchantments.POWER_ARROWS);
        float enchantMultiplier = 1.0f + (enchantLevel * ENERGY_BULLET.enchantMultPerLevel());
        float finalDamage = (float) (baseDamage * enchantMultiplier * ratio);
        int pelletCount = ENERGY_BULLET.pelletCount();
        for (int i = 0; i < pelletCount; i++) {
            EntityFDEnergyBullet bullet = new EntityFDEnergyBullet(FDEntitys.FDEnergyBullet.get(), player.level());
            bullet.setIsCritical(false);
            bullet.setOwner(player);
            bullet.setColor(state.getColorCode());
            bullet.setRoll(random.nextInt(180));
            bullet.setCalculatedDamage(finalDamage);
            // bullet.setNoClip(true);
            bullet.setSpeed(ENERGY_BULLET.speed());
            bullet.setGroundLifespan(5);
            bullet.setStandbyMode(EntityFDPhantomSword.StandbyMode.PLAYER);
            bullet.setMovingMode(EntityFDPhantomSword.MovingMode.NORMAL);
            bullet.setDelay(10);
            bullet.setDelayTicks(0);
            bullet.setMultipleHit(true);
            bullet.setPierce((byte) ENERGY_BULLET.pierce()); // 可以穿透3个目标
            bullet.setExpRadius(thunder ? ENERGY_BULLET.thunderExpRadius() : 0);
            bullet.setFireSound(SoundEvents.SHULKER_SHOOT, 1, 2f);
            bullet.setHasTail(true);
            bullet.setScale(0.5f);
            float spread = 2.5f; // 15度散射角
            bullet.setStandbyYawPitch(
                    (float) random.nextGaussian() * spread,
                    (float) random.nextGaussian() * spread);

            spawnProjectile(player, bullet);
        }
    }

    private static void spawnProjectile(Player player, Entity ss) {
        ss.setPos(player.position());
        if (ss instanceof EntityFDPhantomSword sword) {
            sword.setCenterOffset(new Vec3(0, player.getEyeHeight(), 0));
            sword.setOffset(new Vec3(0, 0, 0.75f));
            sword.tryInit();
        }
        if (ss instanceof EntityFDPhantomSword sword)
            GunShotContext.apply(sword);
        player.level().addFreshEntity(ss);
    }

    private static void setupSmartBullet(EntityFDPhantomSword ss,
            Player player,
            ISlashBladeState state,
            Random random,
            float expRadius,
            int color,
            float damage,
            float speed,
            int delay,
            int index,
            int inaccuracy,
            float seekAngle,
            int tailNodes, boolean noclip) {

        ss.setIsCritical(false);
        ss.setOwner(player);
        ss.setColor(color);
        ss.setRoll(random.nextInt(180));
        ss.setDamage(damage);
        ss.setSpeed(speed);
        ss.setStandbyMode(EntityFDPhantomSword.StandbyMode.PLAYER);
        ss.setMovingMode(EntityFDPhantomSword.MovingMode.SEEK);
        ss.setDelay(delay + index);
        ss.setDelayTicks(index);
        ss.setSeekDelay(2 + index);
        ss.setSeekAngle(seekAngle);
        ss.setNoClip(noclip);
        ss.setMultipleHit(true);
        ss.setExpRadius(expRadius);
        ss.setStandbyYawPitch(
                (float) random.nextGaussian() * inaccuracy,
                (float) random.nextGaussian() * inaccuracy);
        ss.setFireSound(SoundEvents.WITHER_SHOOT, 1, 1.5f);
        ss.setHasTail(true);
        ss.setScale(0.2f);
        ss.setTailNodes(tailNodes);
    }

    private static Entity selectTarget(Player player,
            ISlashBladeState state,
            List<LivingEntity> targets,
            boolean explosive,
            int index) {

        Entity locked = state.getTargetEntity(player.level());
        if (locked != null)
            return locked;

        if (targets.isEmpty())
            return null;

        if (!explosive) {
            return targets.get(index % targets.size());
        }

        return targets.stream()
                .filter(e -> e.getEffect(FDPotionEffects.MISSILE_LOCKED.get()) == null)
                .findAny()
                .orElseGet(() -> targets.stream()
                        .min(Comparator.comparingInt(e -> {
                            MobEffectInstance effect = e.getEffect(FDPotionEffects.MISSILE_LOCKED.get());
                            return effect != null ? effect.getAmplifier() : Integer.MAX_VALUE;
                        }))
                        .orElse(targets.get(0)));
    }

    private static void applyMissileLock(LivingEntity target) {
        MobEffectInstance existing = target.getEffect(FDPotionEffects.MISSILE_LOCKED.get());

        int amp = existing == null ? 0 : Math.min(existing.getAmplifier() + 1, 18);

        target.forceAddEffect(new MobEffectInstance(
                FDPotionEffects.MISSILE_LOCKED.get(),
                60,
                amp,
                false, false, true), null);
    }

    // 填弹上膛
    public static boolean reload(Player player, ItemStack blade, ISlashBladeState state,
            IFantasySlashBladeState fdState, int soulcost) {
        if (!CapabilityUtils.tryConsumeProudSoul(state, soulcost, player, blade)) {
            return false;
        }
        player.getCooldowns().addCooldown(blade.getItem(), TRIPLE_BULLET.reloadCooldown());
        CapabilityUtils.setSpecialCharge(fdState, fdState.getMaxSpecialCharge());
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PISTON_CONTRACT,
                SoundSource.PLAYERS, 0.5f, 2f);
        return true;
    }
}
