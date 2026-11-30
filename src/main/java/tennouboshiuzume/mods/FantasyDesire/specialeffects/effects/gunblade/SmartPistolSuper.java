package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.gunblade;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityPhantomGun;
import tennouboshiuzume.mods.FantasyDesire.init.FDEntitys;
import tennouboshiuzume.mods.FantasyDesire.init.FDSpecialEffectsRegistry;
import tennouboshiuzume.mods.FantasyDesire.network.SmartPistolMessages;
import tennouboshiuzume.mods.FantasyDesire.slasharts.SmartPistolMode;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDDamageCalculator;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * SmartPistol 超 SA「终焉裁决协议」服务端纯内存独立弹匣会话。
 * <p>
 * 零世界实体挂载：服务端以纯内存 {@link Session} / {@link GunSlot} 驱动全部弹药、冷却、装填、
 * 6 连发智能弹射速匹配与双哨兵自动选敌，通过轻量 {@link SmartPistolMessages.Snapshot} 与
 * {@link SmartPistolMessages.VisualEvent} 向跟踪客户端同步状态。
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class SmartPistolSuper {
    private static final int MAX_DURATION_TICKS = 60 * 20;
    private static final float SENTRY_SPREAD_DEGREES = 1.5f;
    private static final int SENTRY_TAIL_NODES = 30;
    private static final int OVERCLOCK_TICKS = 10 * 20;
    private static final int ENERGY_MODE_SMART_BURST_TOTAL = 6;
    private static final long HEARTBEAT_SYNC_TICKS = 10L;

    private static final class GunSlot {
        final int slot;
        boolean modeB;
        int ammo;
        final int capacity;
        long readyAt;
        long reloadAt;
        long overclockUntil;
        int sentryTargetId = -1;

        // 玩家能量弹模式下智能弹合击枪 6 连发追射队列（仅合击槽 0/1 使用）
        int pendingBurstShots;
        long nextBurstTick;
        double burstDamageRatio;

        GunSlot(int slot, boolean modeB, int ammo, int capacity) {
            this.slot = slot;
            this.modeB = modeB;
            this.ammo = Math.max(0, ammo);
            this.capacity = Math.max(1, capacity);
        }

        boolean isOverclocked(long now) {
            return now < overclockUntil;
        }

        int color(long now) {
            return SmartPistolRigMath.slotColor(slot, modeB, isOverclocked(now));
        }

        void clearBurst() {
            pendingBurstShots = 0;
            nextBurstTick = 0L;
            burstDamageRatio = 0.0D;
        }
    }

    private static final class Session {
        final ServerPlayer player;
        final ItemStack blade;
        final ResourceKey<Level> dimension;
        final UUID castId;
        final long spawnTick;
        final long expiresAt;
        final GunSlot[] slots;
        long revision;
        long lastSyncTick;
        boolean dirty;
        long targetRefresh = -1L;
        List<LivingEntity> targets = List.of();

        Session(ServerPlayer player, ItemStack blade, int companionAmmo) {
            this.player = player;
            this.blade = blade;
            this.dimension = player.level().dimension();
            this.castId = UUID.randomUUID();
            this.spawnTick = player.level().getGameTime();
            // 普通 SA 超频和空场等待均不延长本次召唤的一分钟硬截止。
            this.expiresAt = this.spawnTick + MAX_DURATION_TICKS;
            int companionCap = Math.max(1, companionAmmo);
            this.slots = new GunSlot[]{
                    new GunSlot(0, false, companionAmmo, companionCap),
                    new GunSlot(1, true, companionAmmo, companionCap),
                    new GunSlot(2, false, 300, 300),
                    new GunSlot(3, false, 300, 300)
            };
            this.lastSyncTick = this.spawnTick;
        }

        void markDirty() {
            this.dirty = true;
        }

        long maxOverclockUntil() {
            return Math.max(slots[2].overclockUntil, slots[3].overclockUntil);
        }

        SmartPistolMessages.Snapshot buildSnapshot(boolean active) {
            int[] ammo = {slots[0].ammo, slots[1].ammo, slots[2].ammo, slots[3].ammo};
            int[] cap = {slots[0].capacity, slots[1].capacity, slots[2].capacity, slots[3].capacity};
            long[] reload = {Math.max(0L, slots[0].reloadAt), Math.max(0L, slots[1].reloadAt)};
            return new SmartPistolMessages.Snapshot(
                    dimension.location(),
                    player.getUUID(),
                    castId,
                    revision,
                    active,
                    spawnTick,
                    Math.max(0L, maxOverclockUntil()),
                    slots[0].modeB,
                    slots[1].modeB,
                    ammo,
                    cap,
                    reload,
                    active ? slots[2].sentryTargetId : -1,
                    active ? slots[3].sentryTargetId : -1);
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private SmartPistolSuper() {
    }

    private static boolean enemy(Player player, LivingEntity target) {
        return FDTargetSelector.canAttackEnemy(player, target)
                && FDTargetSelector.AREA_ATTACK_UNBOUNDED.test(player, target);
    }

    public static void begin(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || !SmartPistolMode.AntiNTR(player)) return;
        var fd = CapabilityUtils.getFantasyBladeState(player.getMainHandItem());
        if (fd == null) return;

        // 替换旧会话时不触发退场残影，新 castId 会原子级接管客户端外骨骼表现。
        SESSIONS.remove(player.getUUID());
        Session session = new Session(player, player.getMainHandItem(), Math.max(0, fd.getMaxSpecialCharge()));
        SESSIONS.put(player.getUUID(), session);
        broadcastSnapshot(session, true);
        sendVisual(player, SmartPistolMessages.VisualEvent.DEPLOY, -1, Vec3.ZERO, false);
    }

    private static void broadcastSnapshot(Session session, boolean active) {
        session.revision++;
        session.dirty = false;
        session.lastSyncTick = session.player.level().getGameTime();
        SmartPistolMessages.sendToTrackingAndSelf(session.player, session.buildSnapshot(active));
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
                && s.player.level().dimension().equals(s.dimension)
                && s.player.level().getGameTime() < s.expiresAt
                && s.player.getMainHandItem() == s.blade && SmartPistolMode.AntiNTR(s.player);
    }

    /** 存档兼容桩：零实体架构下不再由会话持有任何旧版 {@link EntityPhantomGun}，旧世界残留实体自动销毁。 */
    public static boolean owns(EntityPhantomGun gun) {
        return false;
    }

    private static Session active(Player player) {
        Session s = SESSIONS.get(player.getUUID());
        if (s != null && !valid(s)) {
            stop(player.getUUID());
            return null;
        }
        return s;
    }

    private static void stop(UUID owner) {
        Session s = SESSIONS.remove(owner);
        if (s != null) {
            for (GunSlot slot : s.slots) {
                slot.clearBurst();
                slot.sentryTargetId = -1;
            }
            if (!s.player.hasDisconnected() && s.player.level() != null) {
                s.revision++;
                SmartPistolMessages.sendToTrackingAndSelf(s.player, s.buildSnapshot(false));
                SmartPistolMessages.sendToTrackingAndSelf(s.player, new SmartPistolMessages.VisualEvent(
                        s.dimension.location(),
                        s.player.getUUID(),
                        SmartPistolMessages.VisualEvent.DISENGAGE,
                        -1,
                        s.player.level().getGameTime(),
                        Vec3.ZERO,
                        false));
            }
        }
    }

    private static SmartPistolRigMath.AimPoint aim(Player player) {
        return SmartPistolRigMath.raycastAim(
                player.level(),
                player,
                player.getEyePosition(),
                player.getLookAngle(),
                living -> enemy(player, living));
    }

    private static int energyBurstStepTicks() {
        return Math.max(1, FDConfig.ENERGY_BULLET.cooldown() / ENERGY_MODE_SMART_BURST_TOTAL);
    }

    public static void onPlayerShot(Player player, double ratio) {
        onPlayerShot(player, ratio, false);
    }

    /**
     * 玩家有效射击触发两把合击枪协同开火。
     * <p>
     * 当 {@code playerEnergyMode == true}（玩家主手为能量弹模式）时：
     * 处于能量弹模式的合击枪照常发射 1 发；处于智能弹模式的合击枪当刻立刻发射第 1 发，
     * 并排入 5 发高频追射（总计连续 6 发），匹配能量弹较慢的冷却与 6 点耗弹节奏。
     */
    public static void onPlayerShot(Player player, double ratio, boolean playerEnergyMode) {
        if (GunShotContext.isDerived() || player.level().isClientSide()) return;
        Session s = active(player);
        if (s == null) return;

        long now = player.level().getGameTime();
        SmartPistolRigMath.AimPoint aim = aim(player);
        for (int i = 0; i < 2; i++) {
            GunSlot slot = s.slots[i];
            if (playerEnergyMode && !slot.modeB) {
                // 新触发直接覆盖未打完的旧队列（不叠加超过 5 待发）
                slot.clearBurst();
                boolean fired = fireCompanion(s, slot, aim, ratio, false);
                if (fired && !slot.modeB && slot.reloadAt <= now) {
                    slot.pendingBurstShots = ENERGY_MODE_SMART_BURST_TOTAL - 1;
                    slot.nextBurstTick = now + energyBurstStepTicks();
                    slot.burstDamageRatio = ratio;
                }
            } else {
                if (!playerEnergyMode) {
                    slot.clearBurst();
                }
                fireCompanion(s, slot, aim, ratio, false);
            }
        }
        if (s.dirty) {
            broadcastSnapshot(s, true);
        }
    }

    public static void onPlayerSA(Player player) {
        if (GunShotContext.isDerived() || player.level().isClientSide()) return;
        Session s = active(player);
        if (s == null) return;

        long now = player.level().getGameTime();
        SmartPistolRigMath.AimPoint aim = aim(player);
        for (int i = 0; i < 2; i++) {
            GunSlot slot = s.slots[i];
            // 普通 SA 换形前立即清空智能弹连发队列，严防换形后的能量弹模式误打连发！
            slot.clearBurst();
            fireCompanion(s, slot, aim, 1.0D, true);
            slot.modeB = !slot.modeB;
            s.markDirty();
        }
        long ocUntil = now + OVERCLOCK_TICKS;
        for (int i = 2; i < 4; i++) {
            s.slots[i].overclockUntil = ocUntil;
        }
        s.markDirty();
        broadcastSnapshot(s, true);
        sendVisual(s.player, SmartPistolMessages.VisualEvent.MORPH, -1, Vec3.ZERO, true);
        sendVisual(s.player, SmartPistolMessages.VisualEvent.OVERCLOCK, -1, Vec3.ZERO, true);
    }

    private static boolean fireCompanion(
            Session s,
            GunSlot slot,
            SmartPistolRigMath.AimPoint aim,
            double ratio,
            boolean sa) {
        long now = s.player.level().getGameTime();
        if (slot.reloadAt > 0L && now >= slot.reloadAt) {
            slot.ammo = slot.capacity;
            slot.reloadAt = 0L;
            s.markDirty();
        }
        if (slot.reloadAt > now || (!sa && slot.readyAt > now)) return false;

        var state = CapabilityUtils.getBladeState(s.blade);
        if (state == null) return false;
        if (!sa && CapabilityUtils.SEConditionMatcher.of(s.blade, s.player)
                .requireSE(slot.modeB ? FDSpecialEffectsRegistry.EnergyBullet : FDSpecialEffectsRegistry.TripleBullet)
                .match() == null) {
            return false;
        }

        int cost = slot.modeB ? FDConfig.ENERGY_BULLET.ammoCost() : FDConfig.TRIPLE_BULLET.ammoCost();
        if (slot.ammo < (sa ? 1 : cost)) {
            if (!sa && CapabilityUtils.tryConsumeProudSoul(state, FDConfig.TRIPLE_BULLET.reloadSoulCost(), s.player, null)) {
                slot.reloadAt = now + Math.max(1, FDConfig.TRIPLE_BULLET.reloadCooldown());
                s.markDirty();
            }
            return false;
        }

        // 副本只提供本枪的模式与弹药，不替换玩家主手，伤害属性仍由真实玩家读取。
        ItemStack copy = s.blade.copy();
        ISlashBladeState mode = CapabilityUtils.getBladeState(copy);
        var fd = CapabilityUtils.getFantasyBladeState(copy);
        if (mode == null || fd == null) return false;
        if (slot.modeB) SmartPistolMode.TransformToB(mode, fd); else SmartPistolMode.TransformToA(mode, fd);
        fd.setSpecialCharge(slot.ammo);

        Vec3 anchor = SmartPistolRigMath.slotAnchorWorld(s.player, slot.slot);
        Vec3 initialDir = aim.directionFrom(anchor);
        Vec3 muzzle = SmartPistolRigMath.muzzleWorld(anchor, initialDir);
        Vec3 direction = aim.directionFrom(muzzle);

        boolean explosive = CapabilityUtils.SEConditionMatcher.of(s.blade, s.player)
                .requireSE(FDSpecialEffectsRegistry.ExplosiveBullet).match() != null;
        boolean thunder = CapabilityUtils.SEConditionMatcher.of(s.blade, s.player)
                .requireSE(FDSpecialEffectsRegistry.ThunderBullet).match() != null;

        new GunShotContext(s.player, muzzle, direction, slot.color(now), sa && !slot.modeB).run(() -> {
            if (sa) {
                if (slot.modeB) SmartPistolMode.BFGShot(s.player, mode, fd);
                else SmartPistolMode.dumpAmmo(s.player, mode, fd);
            } else if (slot.modeB) {
                GunBladeEffects.shootEnergyBullet(s.player, s.blade, mode, ratio, thunder, new Random());
            } else {
                GunBladeEffects.shootSmartBullets(s.player, s.blade, mode, fd, ratio, explosive, new Random());
            }
        });

        Vec3 visualTarget = aim.point() != null ? aim.point() : muzzle.add(direction.scale(14.0D));
        sendVisual(s.player, SmartPistolMessages.VisualEvent.FIRE, slot.slot, visualTarget, sa);
        slot.ammo = sa ? 0 : Math.max(0, slot.ammo - cost);
        if (!sa && slot.modeB) {
            slot.readyAt = now + Math.max(1, FDConfig.ENERGY_BULLET.cooldown());
        }
        s.markDirty();
        return true;
    }

    private static boolean isValidSentryTarget(
            ServerPlayer player,
            Vec3 anchor,
            LivingEntity target,
            double sentryRangeSquared) {
        if (target == null || target.level() != player.level() || target.isRemoved() || !enemy(player, target)) {
            return false;
        }
        Vec3 center = target.getBoundingBox().getCenter();
        if (center.distanceToSqr(player.position()) > sentryRangeSquared) return false;
        return player.level().clip(new ClipContext(
                anchor, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
                .getType() == HitResult.Type.MISS;
    }

    private static LivingEntity findSentryTarget(
            ServerPlayer player,
            Vec3 anchor,
            List<LivingEntity> candidates,
            int startIndex,
            double sentryRangeSquared) {
        int count = candidates.size();
        for (int j = 0; j < count; j++) {
            LivingEntity candidate = candidates.get((startIndex + j) % count);
            if (isValidSentryTarget(player, anchor, candidate, sentryRangeSquared)) {
                return candidate;
            }
        }
        return null;
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Session s = active(player);
        if (s == null) return;

        long now = player.level().getGameTime();
        float sentryRange = 16f + Math.max(0, s.blade.getEnchantmentLevel(Enchantments.SWEEPING_EDGE)) * 4f;
        double sentryRangeSquared = (double) sentryRange * sentryRange;

        // 1. 合击枪装填结算与能量弹模式下智能弹 6 连发队列推进
        SmartPistolRigMath.AimPoint cachedBurstAim = null;
        for (int i = 0; i < 2; i++) {
            GunSlot slot = s.slots[i];
            if (slot.reloadAt > 0L && now >= slot.reloadAt) {
                slot.ammo = slot.capacity;
                slot.reloadAt = 0L;
                slot.clearBurst();
                s.markDirty();
            }
            if (slot.pendingBurstShots > 0) {
                if (slot.modeB || slot.reloadAt > now) {
                    slot.clearBurst();
                } else if (now >= slot.nextBurstTick) {
                    if (cachedBurstAim == null) {
                        cachedBurstAim = aim(player);
                    }
                    int cost = FDConfig.TRIPLE_BULLET.ammoCost();
                    double burstRatio = slot.burstDamageRatio;
                    if (slot.ammo < cost) {
                        // 中途弹药不足：立刻终止连发并按原规则尝试扣耀魂装填，绝不透支弹药！
                        slot.clearBurst();
                        fireCompanion(s, slot, cachedBurstAim, burstRatio, false);
                    } else {
                        boolean fired = fireCompanion(s, slot, cachedBurstAim, burstRatio, false);
                        if (fired) {
                            slot.pendingBurstShots--;
                            if (slot.pendingBurstShots > 0) {
                                slot.nextBurstTick = now + energyBurstStepTicks();
                            } else {
                                slot.clearBurst();
                            }
                        } else {
                            slot.clearBurst();
                        }
                    }
                }
            }
        }

        // 2. 双哨兵候选目标刷新（每 2 tick 共享一次球形敌对快照）
        if (now >= s.targetRefresh) {
            s.targets = player.level().getEntitiesOfClass(
                    LivingEntity.class,
                    player.getBoundingBox().inflate(sentryRange),
                    t -> t.getBoundingBox().getCenter().distanceToSqr(player.position()) <= sentryRangeSquared
                            && enemy(player, t));
            s.targets.sort(Comparator.comparingInt(Entity::getId));
            s.targetRefresh = now + 2L;
        }

        // 3. 双哨兵跟踪锁定维护与射击
        List<LivingEntity> targets = s.targets;
        for (int i = 2; i < 4; i++) {
            GunSlot slot = s.slots[i];
            if (slot.ammo <= 0) {
                if (slot.sentryTargetId != -1) {
                    slot.sentryTargetId = -1;
                    s.markDirty();
                }
                continue;
            }

            Vec3 anchor = SmartPistolRigMath.slotAnchorWorld(player, i);
            boolean overclocked = slot.isOverclocked(now);
            int start = targets.isEmpty() ? 0 : (int) ((now / 2L + i) % targets.size());

            if (now < slot.readyAt) {
                // 射击间隔帧也保持锁定目标 ID 实时有效：目标死亡或空场立刻置为 -1 归正，避免旧角度反指后背！
                LivingEntity tracked = slot.sentryTargetId >= 0
                        && player.level().getEntity(slot.sentryTargetId) instanceof LivingEntity living
                        ? living : null;
                if (!isValidSentryTarget(player, anchor, tracked, sentryRangeSquared)) {
                    LivingEntity next = findSentryTarget(player, anchor, targets, start, sentryRangeSquared);
                    int nextId = next == null ? -1 : next.getId();
                    if (slot.sentryTargetId != nextId) {
                        slot.sentryTargetId = nextId;
                        s.markDirty();
                    }
                }
                continue;
            }

            LivingEntity target = findSentryTarget(player, anchor, targets, start, sentryRangeSquared);
            if (target == null) {
                if (slot.sentryTargetId != -1) {
                    slot.sentryTargetId = -1;
                    s.markDirty();
                }
                continue;
            }

            if (slot.sentryTargetId != target.getId()) {
                slot.sentryTargetId = target.getId();
                s.markDirty();
            }

            Vec3 targetCenter = target.getBoundingBox().getCenter();
            Vec3 direction = SmartPistolRigMath.safeNormalize(targetCenter.subtract(anchor), player.getLookAngle());
            Vec3 muzzle = SmartPistolRigMath.muzzleWorld(anchor, direction);
            Vec3 launchDir = SmartPistolRigMath.safeNormalize(targetCenter.subtract(muzzle), direction);
            float[] yawPitch = SmartPistolRigMath.directionToYawPitch(launchDir);

            var sword = new EntityFDPhantomSword(FDEntitys.FDPhantomSword.get(), player.level());
            sword.setOwner(player);
            sword.setColor(slot.color(now));
            sword.setCalculatedDamage(FDDamageCalculator.calculate(player, overclocked ? 0.10D : 0.05D));
            sword.setSpeed(overclocked ? 6f : 3f);
            sword.setFireSound(SoundEvents.GENERIC_EXPLODE, 0.5f, 2f);
            sword.setPos(muzzle);
            sword.setStandbyMode(EntityFDPhantomSword.StandbyMode.WORLD);
            sword.setStandbyYawPitch(
                    yawPitch[0] + (float) player.getRandom().nextGaussian() * SENTRY_SPREAD_DEGREES,
                    yawPitch[1] + (float) player.getRandom().nextGaussian() * SENTRY_SPREAD_DEGREES);
            sword.setDelayTicks(0);
            sword.setSeekDelay(40);
            sword.setDelay(40);
            sword.setHardDeadline(now + 40L);
            sword.setPiercingHoming(2, sentryRange);
            sword.setTargetId(target.getId());
            sword.setHasTail(true);
            sword.setTailNodes(SENTRY_TAIL_NODES);
            sword.setScale(0.35f);
            sword.tryInit();
            sword.launchImmediately();
            if (player.level().addFreshEntity(sword)) {
                if (!overclocked) {
                    slot.ammo = Math.max(0, slot.ammo - 1);
                    s.markDirty();
                }
                sendVisual(player, SmartPistolMessages.VisualEvent.FIRE, i, targetCenter, overclocked);
            }
            slot.readyAt = now + (overclocked ? 1L : 2L);
        }

        // 4. 双哨兵耗尽立即结束会话；否则按变更或 10 tick 心跳同步轻量快照
        if (s.slots[2].ammo <= 0 && s.slots[3].ammo <= 0) {
            stop(player.getUUID());
            return;
        }
        if (s.dirty || (now - s.lastSyncTick >= HEARTBEAT_SYNC_TICKS)) {
            broadcastSnapshot(s, true);
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer tracker)
                || !(event.getTarget() instanceof ServerPlayer tracked)) {
            return;
        }
        Session s = active(tracked);
        if (s != null) {
            SmartPistolMessages.sendToPlayer(tracker, s.buildSnapshot(true));
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        stop(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        stop(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        for (UUID id : new ArrayList<>(SESSIONS.keySet())) {
            stop(id);
        }
    }
}
