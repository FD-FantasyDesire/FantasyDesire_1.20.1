package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.gunblade;

import java.util.*;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.entity.*;
import tennouboshiuzume.mods.FantasyDesire.init.*;
import tennouboshiuzume.mods.FantasyDesire.network.SmartPistolMessages;
import tennouboshiuzume.mods.FantasyDesire.slasharts.SmartPistolMode;
import tennouboshiuzume.mods.FantasyDesire.utils.*;

/** 服务端独立弹匣会话。所有期限均使用游戏 tick，枪实体只同步视觉状态。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class SmartPistolSuper {
    private static final int MAX_DURATION_TICKS = 60 * 20;
    private static final float SENTRY_SPREAD_DEGREES = 1.5f;
    private static final int SENTRY_TAIL_NODES = 30;
    private static final int OVERCLOCK_TICKS = 10 * 20;
    private static final class Session {
        final ServerPlayer player;
        final ItemStack blade;
        final EntityPhantomGun[] guns;
        final long expiresAt;
        long targetRefresh = -1;
        List<LivingEntity> targets = List.of();
        Session(ServerPlayer player, ItemStack blade, EntityPhantomGun[] guns) {
            this.player = player; this.blade = blade; this.guns = guns;
            // 普通 SA 超频和空场等待均不延长本次召唤的一分钟硬截止。
            this.expiresAt = player.level().getGameTime() + MAX_DURATION_TICKS;
        }
    }
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static boolean enemy(Player player, LivingEntity target) {
        return FDTargetSelector.canAttackEnemy(player, target)
                && FDTargetSelector.AREA_ATTACK_UNBOUNDED.test(player, target);
    }

    public static void begin(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || !SmartPistolMode.AntiNTR(player)) return;
        var fd = CapabilityUtils.getFantasyBladeState(player.getMainHandItem());
        if (fd == null) return;
        stop(player.getUUID());
        EntityPhantomGun[] guns = new EntityPhantomGun[4];
        Session session = new Session(player, player.getMainHandItem(), guns);
        SESSIONS.put(player.getUUID(), session);
        for (int i = 0; i < 4; i++) {
            guns[i] = new EntityPhantomGun(FDEntitys.PhantomGun.get(), player.level());
            guns[i].initialize(player, i, i < 2 ? Math.max(0, fd.getMaxSpecialCharge()) : 300);
            guns[i].aim(player.getLookAngle());
            if (!player.level().addFreshEntity(guns[i])) { stop(player.getUUID()); return; }
        }
        sendVisual(player, SmartPistolMessages.VisualEvent.DEPLOY, -1, Vec3.ZERO, false);
    }
    private static void sendVisual(ServerPlayer player, int type, int slot, Vec3 targetPos, boolean sa) {
        Vec3 safeTarget = targetPos == null ? Vec3.ZERO : targetPos;
        SmartPistolMessages.sendToTrackingAndSelf(player, new SmartPistolMessages.VisualEvent(
                player.level().dimension().location(),
                player.getUUID(),
                type,
                slot,
                player.level().getGameTime(),
                safeTarget,
                sa));
    }
    private static boolean valid(Session s) {
        return s.player.isAlive() && !s.player.isSpectator() && !s.player.hasDisconnected()
                && s.player.level().getGameTime() < s.expiresAt
                && s.player.getMainHandItem() == s.blade && SmartPistolMode.AntiNTR(s.player)
                && Arrays.stream(s.guns).allMatch(g -> g != null && !g.isRemoved() && g.level() == s.player.level());
    }
    public static boolean owns(EntityPhantomGun gun) {
        LivingEntity owner = gun.owner();
        Session s = owner == null ? null : SESSIONS.get(owner.getUUID());
        return s != null && valid(s) && s.guns[gun.slot()] == gun;
    }
    private static Session active(Player player) {
        Session s = SESSIONS.get(player.getUUID());
        if (s != null && !valid(s)) { stop(player.getUUID()); return null; }
        return s;
    }
    private static void stop(UUID owner) {
        Session s = SESSIONS.remove(owner);
        if (s != null) {
            if (!s.player.hasDisconnected() && s.player.level() != null) {
                sendVisual(s.player, SmartPistolMessages.VisualEvent.DISENGAGE, -1, Vec3.ZERO, false);
            }
            for (var gun : s.guns) if (gun != null) gun.discard();
        }
    }
    private record Aim(Vec3 point, Vec3 direction) {
        Vec3 from(Vec3 muzzle) { return point == null || point.distanceToSqr(muzzle) < 1e-12 ? direction : point.subtract(muzzle).normalize(); }
    }
    private static Aim aim(Player player) {
        Vec3 eye = player.getEyePosition(), view = player.getLookAngle(), end = eye.add(view.scale(35));
        var block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 limit = block.getType() == HitResult.Type.MISS ? end : block.getLocation();
        var hit = ProjectileUtil.getEntityHitResult(player.level(), player, eye, limit,
                player.getBoundingBox().expandTowards(view.scale(35)).inflate(1),
                e -> e instanceof LivingEntity living && enemy(player, living));
        Vec3 contact = hit == null ? null : hit.getEntity().getBoundingBox().inflate(0.3)
                .clip(eye, limit).orElse(hit.getLocation());
        return new Aim(contact != null ? contact : block.getType() == HitResult.Type.MISS ? null : block.getLocation(), view);
    }
    public static void onPlayerShot(Player player, double ratio) {
        if (GunShotContext.isDerived() || player.level().isClientSide()) return;
        Session s = active(player);
        if (s == null) return;
        Aim aim = aim(player);
        for (int i = 0; i < 2; i++) fireCompanion(s, s.guns[i], aim, ratio, false);
    }
    public static void onPlayerSA(Player player) {
        if (GunShotContext.isDerived() || player.level().isClientSide()) return;
        Session s = active(player);
        if (s == null) return;
        Aim aim = aim(player);
        for (int i = 0; i < 2; i++) {
            fireCompanion(s, s.guns[i], aim, 1, true);
            s.guns[i].flipMode();
        }
        for (int i = 2; i < 4; i++) s.guns[i].overclock(player.level().getGameTime() + OVERCLOCK_TICKS);
        sendVisual(s.player, SmartPistolMessages.VisualEvent.MORPH, -1, Vec3.ZERO, true);
        sendVisual(s.player, SmartPistolMessages.VisualEvent.OVERCLOCK, -1, Vec3.ZERO, true);
    }
    private static void fireCompanion(Session s, EntityPhantomGun gun, Aim aim, double ratio, boolean sa) {
        long now = s.player.level().getGameTime();
        if (gun.reloadAt > 0 && now >= gun.reloadAt) { gun.setAmmo(gun.capacity); gun.reloadAt = 0; gun.setReloadUntil(0L); }
        if (gun.reloadAt > now || (!sa && gun.readyAt > now)) return;
        var state = CapabilityUtils.getBladeState(s.blade);
        if (state == null) return;
        if (!sa && CapabilityUtils.SEConditionMatcher.of(s.blade, s.player)
                .requireSE(gun.modeB() ? FDSpecialEffectsRegistry.EnergyBullet : FDSpecialEffectsRegistry.TripleBullet)
                .match() == null) return;
        int cost = gun.modeB() ? FDConfig.ENERGY_BULLET.ammoCost() : FDConfig.TRIPLE_BULLET.ammoCost();
        if (gun.ammo() < (sa ? 1 : cost)) {
            if (!sa && CapabilityUtils.tryConsumeProudSoul(state, FDConfig.TRIPLE_BULLET.reloadSoulCost(), s.player, null)) {
                gun.reloadAt = now + Math.max(1, FDConfig.TRIPLE_BULLET.reloadCooldown());
                gun.setReloadUntil(gun.reloadAt);
            }
            return;
        }
        // 副本只提供本枪的模式与弹药，不替换玩家主手，伤害属性仍由真实玩家读取。
        ItemStack copy = s.blade.copy();
        ISlashBladeState mode = CapabilityUtils.getBladeState(copy);
        var fd = CapabilityUtils.getFantasyBladeState(copy);
        if (mode == null || fd == null) return;
        if (gun.modeB()) SmartPistolMode.TransformToB(mode, fd); else SmartPistolMode.TransformToA(mode, fd);
        fd.setSpecialCharge(gun.ammo());
        gun.setPos(EntityPhantomGun.anchor(s.player, gun.slot()));
        Vec3 direction = aim.from(gun.position());
        gun.aim(direction);
        Vec3 muzzle = gun.muzzle(direction);
        direction = aim.from(muzzle);
        boolean explosive = CapabilityUtils.SEConditionMatcher.of(s.blade, s.player).requireSE(FDSpecialEffectsRegistry.ExplosiveBullet).match() != null;
        boolean thunder = CapabilityUtils.SEConditionMatcher.of(s.blade, s.player).requireSE(FDSpecialEffectsRegistry.ThunderBullet).match() != null;
        new GunShotContext(s.player, muzzle, direction, gun.color(), sa && !gun.modeB()).run(() -> {
            if (sa) {
                if (gun.modeB()) SmartPistolMode.BFGShot(s.player, mode, fd); else SmartPistolMode.dumpAmmo(s.player, mode, fd);
            } else if (gun.modeB()) GunBladeEffects.shootEnergyBullet(s.player, s.blade, mode, ratio, thunder, new Random());
            else GunBladeEffects.shootSmartBullets(s.player, s.blade, mode, fd, ratio, explosive, new Random());
        });
        Vec3 visualTarget = aim.point() != null ? aim.point() : muzzle.add(direction.scale(14.0));
        sendVisual(s.player, SmartPistolMessages.VisualEvent.FIRE, gun.slot(), visualTarget, sa);
        gun.setAmmo(sa ? 0 : gun.ammo() - cost);
        if (!sa && gun.modeB()) gun.readyAt = now + Math.max(1, FDConfig.ENERGY_BULLET.cooldown());
    }
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Session s = active(player);
        if (s == null) return;
        long now = player.level().getGameTime();
        float sentryRange = 16f + Math.max(0, s.blade.getEnchantmentLevel(Enchantments.SWEEPING_EDGE)) * 4f;
        double sentryRangeSquared = (double) sentryRange * sentryRange;
        for (int i = 0; i < 2; i++) {
            var gun = s.guns[i];
            if (gun.reloadAt > 0 && now >= gun.reloadAt) { gun.setAmmo(gun.capacity); gun.reloadAt = 0; gun.setReloadUntil(0L); }
        }
        if (now >= s.targetRefresh) {
            s.targets = player.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(sentryRange),
                    t -> t.getBoundingBox().getCenter().distanceToSqr(player.position()) <= sentryRangeSquared && enemy(player, t));
            s.targets.sort(Comparator.comparingInt(Entity::getId));
            s.targetRefresh = now + 2;
        }
        List<LivingEntity> targets = s.targets;
        for (int i = 2; i < 4; i++) {
            EntityPhantomGun gun = s.guns[i];
            boolean overclocked = gun.isOverclocked();
            if (gun.ammo() == 0 || now < gun.readyAt) continue;
            gun.setPos(EntityPhantomGun.anchor(player, i));
            int start = (int) ((now / 2 + i) % Math.max(1, targets.size()));
            for (int j = 0; j < targets.size(); j++) {
                LivingEntity target = targets.get((start + j) % targets.size());
                if (target.level() != player.level() || target.isRemoved() || !enemy(player, target)
                        || target.getBoundingBox().getCenter().distanceToSqr(player.position()) > sentryRangeSquared) continue;
                if (player.level().clip(new ClipContext(gun.position(), target.getBoundingBox().getCenter(),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) continue;
                Vec3 direction = target.getBoundingBox().getCenter().subtract(gun.position()).normalize();
                gun.aim(direction);
                var sword = new EntityFDPhantomSword(FDEntitys.FDPhantomSword.get(), player.level());
                sword.setOwner(player); sword.setColor(gun.color());
                sword.setCalculatedDamage(FDDamageCalculator.calculate(player, overclocked ? 0.10 : 0.05));
                sword.setSpeed(overclocked ? 6f : 3f);
                sword.setFireSound(SoundEvents.GENERIC_EXPLODE, 0.5f, 2f);
                sword.setPos(gun.muzzle(direction));
                sword.setStandbyMode(EntityFDPhantomSword.StandbyMode.WORLD);
                sword.setStandbyYawPitch(gun.getYRot() + (float) player.getRandom().nextGaussian() * SENTRY_SPREAD_DEGREES,
                        gun.getXRot() + (float) player.getRandom().nextGaussian() * SENTRY_SPREAD_DEGREES);
                sword.setDelayTicks(0); sword.setSeekDelay(40); sword.setDelay(40);
                sword.setHardDeadline(now + 40); sword.setPiercingHoming(2, sentryRange); sword.setTargetId(target.getId());
                sword.setHasTail(true); sword.setTailNodes(SENTRY_TAIL_NODES); sword.setScale(0.35f); sword.tryInit();
                sword.launchImmediately();
                if (player.level().addFreshEntity(sword)) {
                    if (!overclocked) gun.setAmmo(gun.ammo() - 1);
                    sendVisual(player, SmartPistolMessages.VisualEvent.FIRE, i, target.getBoundingBox().getCenter(), overclocked);
                }
                gun.readyAt = now + (overclocked ? 1 : 2);
                break;
            }
        }
        if (s.guns[2].ammo() == 0 && s.guns[3].ammo() == 0) stop(player.getUUID());
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { stop(event.getEntity().getUUID()); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        for (UUID id : new ArrayList<>(SESSIONS.keySet())) stop(id);
    }
}
