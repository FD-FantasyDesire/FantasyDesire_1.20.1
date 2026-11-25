package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.chikeflare;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.SealedFateRenderer;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDSpearPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade.IFantasySlashBladeState;
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.network.SealedFateMessages;
import tennouboshiuzume.mods.FantasyDesire.network.SealedFateMessages.Snapshot;
import tennouboshiuzume.mods.FantasyDesire.network.SealedFateMessages.TargetEntry;
import tennouboshiuzume.mods.FantasyDesire.particle.TechExplosionParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDDamageCalculator;
import tennouboshiuzume.mods.FantasyDesire.utils.FDDamageSnapshot;
import tennouboshiuzume.mods.FantasyDesire.utils.ParticleUtils;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 奇克芙蕾雅超 SA「尘封天命 · 保存神域」服务端权威会话管理器。
 * <p>
 * 核心闭环：固定施放点保存神域 → 长枪即钉穿墙钉地（1~9 钉阶梯与 &lt;90% 先驱法则）→
 * 高额回魂驱动暴君循环叠「保存神威」乘区 → 终幕（自然到期或彗星猛击提前落槌）三拍必中拔钉清算。
 * 全部伤害节点统一采用「目标最大生命百分比 + 武器统一基准倍率」设计。
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class SealedFateSanctum {
    private static final String CHIKEFLARE_KEY = "item.fantasydesire.chikeflare";
    private static final int TYRANT_TARGET_COOLDOWN_TICKS = 5;

    private static final Map<UUID, Session> SESSIONS = new LinkedHashMap<>();
    private static long generationCounter = 0L;
    private static final ThreadLocal<Integer> DERIVED_DEPTH = ThreadLocal.withInitial(() -> 0);

    private SealedFateSanctum() {
    }

    private static final class TargetRecord {
        final UUID uuid;
        int lastEntityId;
        Vec3 lastGroundPos;
        int nails;
        boolean below90Triggered;
        long lastTyrantTick = -100L;
        final List<EntityFDSpearPhantomSword> preservedSpears = new ArrayList<>();

        TargetRecord(LivingEntity entity, Vec3 groundPos) {
            this.uuid = entity.getUUID();
            this.lastEntityId = entity.getId();
            this.lastGroundPos = groundPos;
        }
    }

    private static final class Session {
        final UUID owner;
        final UUID castId = UUID.randomUUID();
        final long generation = ++generationCounter;
        final ServerLevel level;
        final ItemStack bladeRef;
        final Vec3 center;
        final int seed;
        final long startTick;
        long endTick;
        final long hardEndTick;
        long stopTick = 0L;
        int phase = Snapshot.ACTIVE;
        int revision = 0;
        boolean dirty = true;
        long lastSyncTick = -100L;
        long nextAutoSpearTick;
        int autoCursor = 0;

        // 施放期冻结的配置规则
        final int cfgBaseDuration;
        final int cfgNailExtension;
        final int cfgAutoSpearInterval;
        final int cfgMaxNails;
        final int cfgHitSoulGain;
        final int cfgParrySoulGain;
        final int cfgSaSoulGain;
        final float cfgRadius;
        final float cfgFinaleReach;
        final float cfgMinParryChance;
        final float cfgVulnPerNail;
        final float cfgSpearWeaponRatio;
        final float cfgSpearHealthPercent;
        final float cfgOverdriveWeaponRatio;
        final float cfgOverdriveHealthPercent;
        final float cfgOverdriveRadius;
        final float cfgFinaleBaseWeaponRatio;
        final float cfgLedgerWeaponPerSpear;
        final float cfgLedgerWeaponPerTyrant;
        final float cfgLedgerHpPctPerSpear;
        final float cfgLedgerHpPctCap;
        final float cfgPresMultPerSpear;
        final float cfgPresMultPerTyrant;
        final float cfgPresMultCap;
        final float cfgExtractWeaponPerNail;
        final float cfgExtractHpPctPerNail;
        final float cfgCometFinaleMult;

        // 实时积累的终幕账本与保存神威乘区
        FDDamageSnapshot castSnapshot;
        float ledgerWeaponRatio = 0.0F;
        float ledgerHpPercent = 0.0F;
        float preservationMult = 1.0F;
        float cometBonusMult = 1.0F;

        final Map<UUID, TargetRecord> targets = new LinkedHashMap<>();
        List<TargetEntry> frozenFinaleEntries = List.of();
        final Set<ServerPlayer> watchers = new HashSet<>();

        Session(ServerPlayer player) {
            FDConfig.SealedFate cfg = FDConfig.SEALED_FATE;
            this.owner = player.getUUID();
            this.level = player.serverLevel();
            this.bladeRef = player.getMainHandItem();
            this.center = computeGroundCenter(this.level, player.position());
            this.seed = player.getRandom().nextInt();
            this.startTick = this.level.getGameTime();

            this.cfgBaseDuration = cfg.baseDuration.get();
            int maxDur = Math.max(this.cfgBaseDuration, cfg.maxDuration.get());
            this.endTick = this.startTick + this.cfgBaseDuration;
            this.hardEndTick = this.startTick + maxDur;
            this.cfgNailExtension = cfg.nailExtension.get();
            this.cfgAutoSpearInterval = cfg.autoSpearInterval.get();
            this.nextAutoSpearTick = this.startTick + Math.min(12, this.cfgAutoSpearInterval);
            this.cfgMaxNails = cfg.maxNails.get();
            this.cfgHitSoulGain = cfg.hitSoulGain.get();
            this.cfgParrySoulGain = cfg.parrySoulGain.get();
            this.cfgSaSoulGain = cfg.saSoulGain.get();
            this.cfgRadius = cfg.sanctumRadius.get().floatValue();
            this.cfgFinaleReach = Math.max(this.cfgRadius, cfg.finaleReach.get().floatValue());
            this.cfgMinParryChance = cfg.minParryChance.get().floatValue();
            this.cfgVulnPerNail = cfg.vulnPerNail.get().floatValue();
            this.cfgSpearWeaponRatio = cfg.spearWeaponRatio.get().floatValue();
            this.cfgSpearHealthPercent = cfg.spearHealthPercent.get().floatValue();
            this.cfgOverdriveWeaponRatio = cfg.overdriveWeaponRatio.get().floatValue();
            this.cfgOverdriveHealthPercent = cfg.overdriveHealthPercent.get().floatValue();
            this.cfgOverdriveRadius = cfg.overdriveRadius.get().floatValue();
            this.cfgFinaleBaseWeaponRatio = cfg.finaleBaseWeaponRatio.get().floatValue();
            this.cfgLedgerWeaponPerSpear = cfg.ledgerWeaponPerSpear.get().floatValue();
            this.cfgLedgerWeaponPerTyrant = cfg.ledgerWeaponPerTyrant.get().floatValue();
            this.cfgLedgerHpPctPerSpear = cfg.ledgerHpPctPerSpear.get().floatValue();
            this.cfgLedgerHpPctCap = cfg.ledgerHpPctCap.get().floatValue();
            this.cfgPresMultPerSpear = cfg.presMultPerSpear.get().floatValue();
            this.cfgPresMultPerTyrant = cfg.presMultPerTyrant.get().floatValue();
            this.cfgPresMultCap = cfg.presMultCap.get().floatValue();
            this.cfgExtractWeaponPerNail = cfg.extractWeaponPerNail.get().floatValue();
            this.cfgExtractHpPctPerNail = cfg.extractHpPctPerNail.get().floatValue();
            this.cfgCometFinaleMult = cfg.cometFinaleMult.get().floatValue();

            this.castSnapshot = FDDamageCalculator.snapshot(player);
        }
    }

    /** 超 SA 首帧服务端入口。 */
    public static void begin(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || !player.isAlive() || player.isSpectator()) {
            return;
        }
        CapabilityUtils.BladeContext ctx = CapabilityUtils.SEConditionMatcher.of(player)
                .requireTranslation(CHIKEFLARE_KEY)
                .match();
        if (ctx == null || !SealedFateMessages.validCoord(player.position())) {
            return;
        }

        cancel(player.getUUID());
        // 开场补满灵魂碎片，启动灵魂-暴君高速循环
        CapabilityUtils.setSpecialCharge(ctx.fantasyState, ctx.fantasyState.getMaxSpecialCharge());

        Session session = new Session(player);
        SESSIONS.put(session.owner, session);
        ChikeFlareDamageLog.logPanelBreakdown(player, "尘封天命·神域开启");

        session.level.playSound(null, session.center.x, session.center.y, session.center.z,
                SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.4F, 1.25F);
        session.level.playSound(null, session.center.x, session.center.y, session.center.z,
                SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1.1F, 0.75F);
        session.level.playSound(null, session.center.x, session.center.y, session.center.z,
                SoundEvents.TRIDENT_THUNDER, SoundSource.PLAYERS, 0.9F, 1.35F);

        scanBelow90AndTargets(session, player);
        sync(session);
    }

    public static boolean isActive(@Nullable LivingEntity entity) {
        if (entity == null || entity.level().isClientSide()) {
            return false;
        }
        Session s = SESSIONS.get(entity.getUUID());
        return s != null && s.phase == Snapshot.ACTIVE && s.level == entity.level();
    }

    /** 普通斩击命中钩子：保存神域激活时提供高额回魂、无门槛暴君消耗触发及 ≥6 钉双枪齐落。 */
    public static boolean handleTyrantOnHit(Player player, LivingEntity target, ISlashBladeState state,
            IFantasySlashBladeState fdState, boolean hasCheatRumble) {
        if (!(player instanceof ServerPlayer serverPlayer) || DERIVED_DEPTH.get() > 0) {
            return false;
        }
        Session s = SESSIONS.get(serverPlayer.getUUID());
        if (s == null || s.phase != Snapshot.ACTIVE || !usable(s, serverPlayer)) {
            return false;
        }

        // 实时刷新最新攻击面板快照（兼顾会话中不屈之魂成长或评分提升）
        FDDamageSnapshot fresh = FDDamageCalculator.snapshot(serverPlayer);
        if (!fresh.isEmpty()) {
            s.castSnapshot = fresh;
        }

        CapabilityUtils.addSpecialCharge(fdState, s.cfgHitSoulGain);

        if (!isLegalTarget(s, serverPlayer, target)) {
            return true;
        }

        TargetRecord rec = getOrCreateRecord(s, target);
        long now = s.level.getGameTime();
        if (now - rec.lastTyrantTick < TYRANT_TARGET_COOLDOWN_TICKS) {
            return true;
        }

        int consumeAmount = Mth.ceil(fdState.getMaxSpecialCharge() * FDConfig.TYRANT_STRIKE.consumeRatio());
        if (!hasCheatRumble && !CapabilityUtils.tryConsumeSpecialCharge(fdState, consumeAmount)) {
            return true;
        }
        rec.lastTyrantTick = now;

        // 发射消耗灵魂的主暴君长枪（计入保存神威独立乘区）
        spawnSanctumSpear(s, serverPlayer, target, state, true, false, "神域·耗魂暴君枪");

        // ≥6 钉「钉 [断点]」暴露：单次耗魂额外追加第 2 杆交叉幻影长枪
        if (rec.nails >= 6) {
            spawnSanctumSpear(s, serverPlayer, target, state, false, true, "神域·≥6钉双枪");
        }
        return true;
    }

    /** 灵魂之盾防反率修正：神域内进入既视感高防反状态。 */
    public static float modifySoulShieldChance(Player player, float baseChance) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return baseChance;
        }
        Session s = SESSIONS.get(serverPlayer.getUUID());
        if (s == null || s.phase != Snapshot.ACTIVE || !usable(s, serverPlayer)) {
            return baseChance;
        }
        return Math.max(baseChance, s.cfgMinParryChance);
    }

    /** 灵魂之盾成功防反回调：高额回魂并立即免费反赐一杆天命钉枪。 */
    public static void onSoulShieldParry(Player player, LivingEntity attacker,
            ISlashBladeState state, IFantasySlashBladeState fdState) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        Session s = SESSIONS.get(serverPlayer.getUUID());
        if (s == null || s.phase != Snapshot.ACTIVE || !usable(s, serverPlayer)) {
            return;
        }
        CapabilityUtils.addSpecialCharge(fdState, s.cfgParrySoulGain);
        if (isLegalTarget(s, serverPlayer, attacker)) {
            spawnSanctumSpear(s, serverPlayer, attacker, state, false, true, "神域·防反天命枪");
        }
    }

    /** 地面普通 SA「翱向未来之翼」连携：强制满编 3 对羽翼、高额回魂并优先索敌神域猎物。 */
    @Nullable
    public static List<LivingEntity> onWingToTheFutureCast(Player player, IFantasySlashBladeState fdState) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return null;
        }
        Session s = SESSIONS.get(serverPlayer.getUUID());
        if (s == null || s.phase != Snapshot.ACTIVE || !usable(s, serverPlayer)) {
            return null;
        }
        CapabilityUtils.addSpecialCharge(fdState, s.cfgSaSoulGain);
        List<LivingEntity> domainTargets = queryDomainEnemies(s, serverPlayer);
        // 优先轰炸尚未跌破 90% HP 的无瑕目标与受钉目标
        domainTargets.sort(Comparator
                .comparing((LivingEntity e) -> e.getHealth() < e.getMaxHealth() * 0.90F ? 1 : 0)
                .thenComparingDouble(e -> e.distanceToSqr(s.center)));
        return domainTargets;
    }

    /** 滑翔「彗星猛击」落地连携：砸回神域范围内时补钉、附加 1.25× 应许落槌乘区并提前引爆终幕审判。 */
    public static void tryTriggerCometFinale(Player player, List<LivingEntity> slammedEnemies) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        Session s = SESSIONS.get(serverPlayer.getUUID());
        if (s == null || s.phase != Snapshot.ACTIVE || !usable(s, serverPlayer)) {
            return;
        }
        double maxTriggerDist = s.cfgRadius + 10.0D;
        if (serverPlayer.position().distanceToSqr(s.center) > maxTriggerDist * maxTriggerDist) {
            return;
        }

        FDDamageSnapshot fresh = FDDamageCalculator.snapshot(serverPlayer);
        if (!fresh.isEmpty()) {
            s.castSnapshot = fresh;
        }
        s.cometBonusMult = s.cfgCometFinaleMult;

        for (LivingEntity target : slammedEnemies) {
            if (isLegalTarget(s, serverPlayer, target)) {
                TargetRecord rec = getOrCreateRecord(s, target);
                rec.nails = Math.min(s.cfgMaxNails, rec.nails + 2);
                if (target.getHealth() < target.getMaxHealth() * 0.90F) {
                    rec.below90Triggered = true;
                }
                s.ledgerWeaponRatio += s.cfgLedgerWeaponPerSpear;
            }
        }

        enterFinale(s, serverPlayer, s.level.getGameTime());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide() || DERIVED_DEPTH.get() > 0) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof ServerPlayer attacker)
                || !Float.isFinite(event.getAmount()) || event.getAmount() <= 0.0F) {
            return;
        }
        Session s = SESSIONS.get(attacker.getUUID());
        if (s == null || s.level != event.getEntity().level() || s.phase == Snapshot.CANCELLED) {
            return;
        }
        TargetRecord rec = s.targets.get(event.getEntity().getUUID());
        if (rec != null && rec.nails > 0) {
            float mult = 1.0F + s.cfgVulnPerNail * rec.nails;
            event.setAmount(Math.min(1.0E7F, event.getAmount() * mult));
        }
    }

    /** ≥3 钉「钉 [控制台]」法则：已跌破 90% 血线的目标生命上限被尘封，禁止通过治疗回满至 90% 以上。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingHeal(LivingHealEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide() || SESSIONS.isEmpty()) {
            return;
        }
        for (Session s : SESSIONS.values()) {
            if (s.level != entity.level() || s.phase != Snapshot.ACTIVE) {
                continue;
            }
            TargetRecord rec = s.targets.get(entity.getUUID());
            if (rec != null && rec.nails >= 3 && rec.below90Triggered) {
                float cap = entity.getMaxHealth() * 0.899F;
                float current = entity.getHealth();
                if (current >= cap) {
                    event.setCanceled(true);
                } else if (current + event.getAmount() > cap) {
                    event.setAmount(Math.max(0.0F, cap - current));
                }
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SESSIONS.isEmpty()) {
            return;
        }

        for (Session s : List.copyOf(SESSIONS.values())) {
            ServerPlayer owner = s.level.getServer().getPlayerList().getPlayer(s.owner);
            if (owner == null || !usable(s, owner)) {
                cancel(s.owner);
                continue;
            }

            long now = s.level.getGameTime();
            if (s.phase == Snapshot.ACTIVE) {
                if (now >= s.endTick || now >= s.hardEndTick) {
                    enterFinale(s, owner, now);
                    continue;
                }
                tickActiveSanctum(s, owner, now);
            } else if (s.phase == Snapshot.FINALE) {
                tickFinale(s, owner, now);
            }
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer watcher) || !(event.getTarget() instanceof ServerPlayer target)) {
            return;
        }
        Session s = SESSIONS.get(target.getUUID());
        if (s != null && s.level == watcher.level()) {
            s.watchers.add(watcher);
            FDNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> watcher), toSnapshot(s));
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        cancel(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
    }

    private static void tickActiveSanctum(Session s, ServerPlayer owner, long now) {
        FDDamageSnapshot fresh = FDDamageCalculator.snapshot(owner);
        if (!fresh.isEmpty()) {
            s.castSnapshot = fresh;
        }

        List<LivingEntity> domainEnemies = scanBelow90AndTargets(s, owner);

        // 清理已死亡或移除的保留长枪引用
        for (TargetRecord rec : s.targets.values()) {
            rec.preservedSpears.removeIf(sp -> sp == null || sp.isRemoved() || !sp.isAlive());
        }

        // 神域周期自动降下穿界天命长枪（优先未受钉 / 钉数较少的目标）
        if (now >= s.nextAutoSpearTick) {
            s.nextAutoSpearTick = now + s.cfgAutoSpearInterval;
            if (!domainEnemies.isEmpty()) {
                domainEnemies.sort(Comparator
                        .comparingInt((LivingEntity e) -> {
                            TargetRecord r = s.targets.get(e.getUUID());
                            return r != null ? r.nails : 0;
                        })
                        .thenComparingDouble(e -> e.distanceToSqr(s.center)));
                int idx = Math.floorMod(s.autoCursor++, Math.min(3, domainEnemies.size()));
                LivingEntity chosen = domainEnemies.get(idx);
                ISlashBladeState bladeState = CapabilityUtils.getBladeState(s.bladeRef);
                spawnSanctumSpear(s, owner, chosen, bladeState, false, false, "神域·周期天命枪");
            }
        }

        if (s.dirty && now - s.lastSyncTick >= 3 || now - s.lastSyncTick >= 10) {
            sync(s);
        }
    }

    private static List<LivingEntity> scanBelow90AndTargets(Session s, ServerPlayer owner) {
        List<LivingEntity> enemies = queryDomainEnemies(s, owner);
        ISlashBladeState bladeState = CapabilityUtils.getBladeState(s.bladeRef);
        for (LivingEntity enemy : enemies) {
            boolean isBelow90 = enemy.getHealth() < enemy.getMaxHealth() * 0.90F;
            TargetRecord rec = s.targets.get(enemy.getUUID());
            if (rec != null) {
                rec.lastEntityId = enemy.getId();
                rec.lastGroundPos = computeGroundCenter(s.level, enemy.position());
            }
            if (isBelow90) {
                if (rec == null) {
                    rec = getOrCreateRecord(s, enemy);
                }
                if (!rec.below90Triggered) {
                    rec.below90Triggered = true;
                    s.dirty = true;
                    // 先驱 <90% 尘封法则响应：首次跌破 90% 无瑕血线时，立即连降 2 杆纯金断点钉枪
                    spawnSanctumSpear(s, owner, enemy, bladeState, false, true, "神域·<90%无瑕破灭枪");
                    spawnSanctumSpear(s, owner, enemy, bladeState, false, true, "神域·<90%无瑕破灭枪");
                    s.level.playSound(null, enemy.getX(), enemy.getY(), enemy.getZ(),
                            SoundEvents.END_PORTAL_FRAME_FILL, SoundSource.PLAYERS, 1.1F, 0.75F);
                }
            }
        }
        return enemies;
    }

    private static void spawnSanctumSpear(Session s, ServerPlayer owner, LivingEntity target,
            @Nullable ISlashBladeState state, boolean fromTyrant, boolean forceGoldBreakpoint, String sourceLabel) {
        float weaponRatio = fromTyrant ? FDConfig.TYRANT_STRIKE.weaponDamageRatio() : s.cfgSpearWeaponRatio;
        float healthPct = fromTyrant ? FDConfig.TYRANT_STRIKE.healthPercent() : s.cfgSpearHealthPercent;

        EntityFDSpearPhantomSword spear = ChikeFlareEffects.spawnTyrantStrikePhantomSword(
                owner, target, state, target.getRandom(),
                s.castSnapshot, weaponRatio, healthPct, 80);
        spear.setDebugSourceLabel(sourceLabel);
        if (forceGoldBreakpoint) {
            spear.setColor(0xFFFF00);
        }
        UUID expectedCast = s.castId;
        spear.setImpaleCallback((sp, hitTarget) -> onSpearImpaled(s.owner, expectedCast, sp, hitTarget, fromTyrant, sourceLabel));
    }

    private static void onSpearImpaled(UUID ownerId, UUID expectedCastId, EntityFDSpearPhantomSword spear,
            LivingEntity hitTarget, boolean fromTyrant, String sourceLabel) {
        Session s = SESSIONS.get(ownerId);
        if (s == null || !s.castId.equals(expectedCastId) || s.phase != Snapshot.ACTIVE) {
            return;
        }
        ServerPlayer owner = s.level.getServer().getPlayerList().getPlayer(ownerId);
        if (owner == null || !isLegalTarget(s, owner, hitTarget)) {
            return;
        }

        long now = s.level.getGameTime();
        // 记入终幕百分比 + 武器倍率账本与保存神威独立乘区
        s.ledgerWeaponRatio += s.cfgLedgerWeaponPerSpear + (fromTyrant ? s.cfgLedgerWeaponPerTyrant : 0.0F);
        s.ledgerHpPercent = Math.min(s.cfgLedgerHpPctCap, s.ledgerHpPercent + s.cfgLedgerHpPctPerSpear);
        s.preservationMult = Math.min(s.cfgPresMultCap,
                s.preservationMult + s.cfgPresMultPerSpear + (fromTyrant ? s.cfgPresMultPerTyrant : 0.0F));

        // 钉入续时（不超过硬截止与单次剩余上限）
        s.endTick = Math.min(s.hardEndTick, Math.min(s.endTick + s.cfgNailExtension, now + s.cfgBaseDuration));

        TargetRecord rec = getOrCreateRecord(s, hitTarget);
        rec.lastEntityId = hitTarget.getId();
        rec.lastGroundPos = computeGroundCenter(s.level, hitTarget.position());
        if (hitTarget.getHealth() < hitTarget.getMaxHealth() * 0.90F) {
            rec.below90Triggered = true;
        }

        rec.preservedSpears.removeIf(sp -> sp == null || sp.isRemoved() || !sp.isAlive());
        if (rec.nails < s.cfgMaxNails) {
            rec.nails++;
            spear.setPreservedBySanctum(true);
            rec.preservedSpears.add(spear);

            if (rec.nails == 3 || rec.nails == 6 || rec.nails == s.cfgMaxNails) {
                float pitch = 0.85F + 0.22F * (rec.nails / 3.0F);
                s.level.playSound(null, hitTarget.getX(), hitTarget.getY(), hitTarget.getZ(),
                        SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.2F, pitch);
            }
        } else {
            // 满 9 钉「钉 [异常]」超额共鸣：不堆积多余实体长枪，触发范围「保存震爆」并唤醒地上 9 枪星闪
            spear.setPreservedBySanctum(false);
            spear.setPinDurationTicks(14);
            for (EntityFDSpearPhantomSword p : rec.preservedSpears) {
                p.triggerResonancePulse();
            }
            triggerOverdriveConservationBurst(s, owner, hitTarget);
        }

        ChikeFlareDamageLog.logSanctumNailRecorded(
                sourceLabel, hitTarget, rec.nails, s.cfgMaxNails,
                rec.below90Triggered, s.ledgerWeaponRatio, s.ledgerHpPercent, s.preservationMult);
        s.dirty = true;
    }

    private static void triggerOverdriveConservationBurst(Session s, ServerPlayer owner, LivingEntity centerTarget) {
        Vec3 center = centerTarget.position().add(0.0D, centerTarget.getBbHeight() * 0.45D, 0.0D);
        ParticleUtils.spawnTechExplosion(s.level, center,
                new TechExplosionParticleOptions(0xFFFF00, 0.78F, 12, Math.min(2.6F, s.cfgOverdriveRadius * 0.6F)));
        s.level.playSound(null, center.x, center.y, center.z,
                SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS, 0.75F, 1.75F);

        double r = s.cfgOverdriveRadius;
        DamageSource source = FDDamageSource.entityDamageSource(s.level, FDDamageSource.DIMENSION, owner);
        withDerivedScope(() -> {
            for (LivingEntity enemy : s.level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(r))) {
                if (!isLegalTarget(s, owner, enemy) || enemy.getBoundingBox().distanceToSqr(center) > r * r) {
                    continue;
                }
                float weaponPart = s.castSnapshot.damageAgainst(enemy, s.cfgOverdriveWeaponRatio);
                float hpPart = enemy.getMaxHealth() * s.cfgOverdriveHealthPercent;
                TargetRecord rec = s.targets.get(enemy.getUUID());
                int nails = rec != null ? rec.nails : 0;
                float vuln = 1.0F + s.cfgVulnPerNail * nails;
                float dmg = (weaponPart + hpPart) * vuln;
                ChikeFlareDamageLog.logSanctumOverdrive(
                        enemy, nails, weaponPart, s.cfgOverdriveWeaponRatio,
                        hpPart, s.cfgOverdriveHealthPercent, vuln, dmg);
                applyBypassCooldownHurt(enemy, source, dmg);
            }
        });
    }

    private static void enterFinale(Session s, ServerPlayer owner, long now) {
        if (s.phase != Snapshot.ACTIVE) {
            return;
        }
        FDDamageSnapshot fresh = FDDamageCalculator.snapshot(owner);
        if (!fresh.isEmpty()) {
            s.castSnapshot = fresh;
        }
        // 确保神域内所有现存敌人（即使尚未被钉）若 <90% HP 也被纳入终幕宣判名单
        for (LivingEntity enemy : queryDomainEnemies(s, owner)) {
            TargetRecord rec = getOrCreateRecord(s, enemy);
            if (enemy.getHealth() < enemy.getMaxHealth() * 0.90F) {
                rec.below90Triggered = true;
            }
        }

        s.phase = Snapshot.FINALE;
        s.stopTick = now;
        s.frozenFinaleEntries = buildSyncTargetEntries(s, true);
        s.dirty = true;
        ChikeFlareDamageLog.logFinaleOverview(
                owner, s.castSnapshot, s.cfgFinaleBaseWeaponRatio, s.ledgerWeaponRatio,
                s.ledgerHpPercent, s.preservationMult, s.cometBonusMult,
                collectFinaleTargets(s, owner).size());

        // Stillness 静止钟音
        s.level.playSound(null, s.center.x, s.center.y, s.center.z,
                SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, SoundSource.PLAYERS, 1.5F, 0.55F);
        s.level.playSound(null, s.center.x, s.center.y, s.center.z,
                SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.2F, 0.85F);
        sync(s);
    }

    private static void tickFinale(Session s, ServerPlayer owner, long now) {
        long finaleAge = now - s.stopTick;
        if (finaleAge == 13L) {
            // 第一拍：重锤深楔 + 结算 25% 保存账本
            hammerAllPreservedSpears(s, 0.24D);
            s.level.playSound(null, s.center.x, s.center.y, s.center.z,
                    SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.1F, 0.72F);
            s.level.playSound(null, s.center.x, s.center.y, s.center.z,
                    SoundEvents.TRIDENT_HIT_GROUND, SoundSource.PLAYERS, 1.3F, 0.8F);
            executeFinaleLedgerBeat(s, owner, 0.25F);
        } else if (finaleAge == 17L) {
            // 第二拍：重锤深楔 + 结算 75% 保存账本
            hammerAllPreservedSpears(s, 0.28D);
            s.level.playSound(null, s.center.x, s.center.y, s.center.z,
                    SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.2F, 0.95F);
            s.level.playSound(null, s.center.x, s.center.y, s.center.z,
                    SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 1.6F, 0.68F);
            executeFinaleLedgerBeat(s, owner, 0.75F);
        } else if (finaleAge == 20L) {
            // 第三拍：尘封天命 · 零延迟必中拔钉清算 + 全场钉枪引爆化尘
            shatterAllPreservedSpears(s);
            s.level.playSound(null, s.center.x, s.center.y, s.center.z,
                    SoundEvents.TRIDENT_THUNDER, SoundSource.PLAYERS, 2.0F, 0.85F);
            s.level.playSound(null, s.center.x, s.center.y, s.center.z,
                    SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.5F, 1.15F);
            executeFinaleSealedFateExtraction(s, owner);
        } else if (finaleAge >= SealedFateRenderer.FINALE_DURATION_TICKS) {
            shatterAllPreservedSpears(s);
            SESSIONS.remove(s.owner);
        }
    }

    private static void executeFinaleLedgerBeat(Session s, ServerPlayer owner, float beatShare) {
        float totalWeaponRatio = (s.cfgFinaleBaseWeaponRatio + s.ledgerWeaponRatio)
                * s.preservationMult * s.cometBonusMult * beatShare;
        float hpShare = s.ledgerHpPercent * beatShare;
        DamageSource source = FDDamageSource.entityDamageSource(s.level, FDDamageSource.DIMENSION, owner);

        withDerivedScope(() -> {
            for (LivingEntity target : collectFinaleTargets(s, owner)) {
                TargetRecord rec = s.targets.get(target.getUUID());
                int nails = rec != null ? rec.nails : 0;
                float vuln = 1.0F + s.cfgVulnPerNail * nails;
                float weaponPart = s.castSnapshot.damageAgainst(target, totalWeaponRatio);
                float hpPart = target.getMaxHealth() * hpShare;
                float dmg = (weaponPart + hpPart) * vuln;
                ChikeFlareDamageLog.logFinaleLedgerBeat(
                        beatShare, target, nails, totalWeaponRatio, weaponPart, hpShare, hpPart, vuln, dmg);
                applyBypassCooldownHurt(target, source, dmg);
            }
        });
    }

    private static void executeFinaleSealedFateExtraction(Session s, ServerPlayer owner) {
        DamageSource source = FDDamageSource.entityDamageSource(s.level, FDDamageSource.DIMENSION, owner);
        withDerivedScope(() -> {
            for (LivingEntity target : collectFinaleTargets(s, owner)) {
                TargetRecord rec = s.targets.get(target.getUUID());
                int rawNails = rec != null ? rec.nails : 0;
                int effectiveNails = Math.max(1, rawNails);
                boolean below90 = (rec != null && rec.below90Triggered)
                        || target.getHealth() < target.getMaxHealth() * 0.90F;

                // 先驱 <90% 尘封天命法则：不满足无瑕生命的目标，拔钉最大生命百分比真伤翻倍！
                float hpPct = effectiveNails * s.cfgExtractHpPctPerNail * (below90 ? 2.0F : 1.0F);
                float weaponRatio = effectiveNails * s.cfgExtractWeaponPerNail * s.preservationMult * s.cometBonusMult;
                float vuln = 1.0F + s.cfgVulnPerNail * rawNails;

                float weaponPart = s.castSnapshot.damageAgainst(target, weaponRatio);
                float hpPart = target.getMaxHealth() * hpPct;
                float dmg = (weaponPart + hpPart) * vuln;
                ChikeFlareDamageLog.logFinaleExtraction(
                        target, rawNails, effectiveNails, below90,
                        weaponRatio, weaponPart, hpPct, hpPart, vuln, dmg);
                applyBypassCooldownHurt(target, source, dmg);
            }
        });
    }

    /** 终幕 Cannot Miss 目标集合：64 格内所有已登记钉契目标或仍在神域内的合法敌对目标，无视视线与墙体遮挡。 */
    private static List<LivingEntity> collectFinaleTargets(Session s, ServerPlayer owner) {
        double reach = s.cfgFinaleReach;
        double reachSqr = reach * reach;
        double domainR2 = (double) s.cfgRadius * s.cfgRadius;
        List<LivingEntity> result = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();

        for (LivingEntity candidate : s.level.getEntitiesOfClass(LivingEntity.class,
                new AABB(s.center, s.center).inflate(reach))) {
            if (!seen.add(candidate.getUUID()) || !isLegalTarget(s, owner, candidate)) {
                continue;
            }
            double distSqr = candidate.position().distanceToSqr(s.center);
            if (distSqr > reachSqr) {
                continue;
            }
            if (distSqr <= domainR2 || s.targets.containsKey(candidate.getUUID())) {
                result.add(candidate);
            }
        }
        return result;
    }

    private static void hammerAllPreservedSpears(Session s, double stepScale) {
        for (TargetRecord rec : s.targets.values()) {
            for (EntityFDSpearPhantomSword spear : rec.preservedSpears) {
                if (spear != null && spear.isAlive() && !spear.isRemoved()) {
                    spear.hammerDeeper(stepScale * Math.max(0.8F, spear.getScale()));
                }
            }
        }
    }

    private static void shatterAllPreservedSpears(Session s) {
        for (TargetRecord rec : s.targets.values()) {
            for (EntityFDSpearPhantomSword spear : rec.preservedSpears) {
                if (spear != null && !spear.isRemoved()) {
                    spear.setPreservedBySanctum(false);
                    spear.burst();
                }
            }
            rec.preservedSpears.clear();
        }
    }

    public static void cancel(UUID ownerId) {
        Session removed = SESSIONS.remove(ownerId);
        if (removed == null) {
            return;
        }
        shatterAllPreservedSpears(removed);
        if (removed.phase == Snapshot.ACTIVE) {
            removed.phase = Snapshot.CANCELLED;
            removed.stopTick = removed.level.getGameTime();
            removed.frozenFinaleEntries = List.of();
            sync(removed);
        }
    }

    private static boolean usable(Session s, ServerPlayer owner) {
        if (!owner.isAlive() || owner.isSpectator() || owner.level() != s.level
                || !s.level.isLoaded(BlockPos.containing(s.center))) {
            return false;
        }
        ItemStack main = owner.getMainHandItem();
        if (main != s.bladeRef || main.isEmpty() || !(main.getItem() instanceof ItemSlashBlade)) {
            return false;
        }
        ISlashBladeState state = CapabilityUtils.getBladeState(main);
        return state != null && !state.isBroken() && CHIKEFLARE_KEY.equals(state.getTranslationKey());
    }

    private static List<LivingEntity> queryDomainEnemies(Session s, ServerPlayer owner) {
        double r = s.cfgRadius;
        double r2 = r * r;
        List<LivingEntity> list = new ArrayList<>();
        for (LivingEntity entity : s.level.getEntitiesOfClass(LivingEntity.class, new AABB(s.center, s.center).inflate(r))) {
            if (entity.position().distanceToSqr(s.center) <= r2 && isLegalTarget(s, owner, entity)) {
                list.add(entity);
            }
        }
        return list;
    }

    private static boolean isLegalTarget(Session s, ServerPlayer owner, LivingEntity target) {
        if (target == null || target == owner || !target.isAlive() || !target.isAttackable() || target.isSpectator()
                || target.level() != s.level || !SealedFateMessages.validCoord(target.position())
                || !s.level.isLoaded(target.blockPosition())) {
            return false;
        }
        if (owner.isAlliedTo(target) || target.isAlliedTo(owner)) {
            return false;
        }
        if (target instanceof TamableAnimal pet && pet.getOwnerUUID() != null
                && (owner.getUUID().equals(pet.getOwnerUUID())
                        || (pet.getOwner() != null && owner.isAlliedTo(pet.getOwner())))) {
            return false;
        }
        if (target instanceof Player other && !owner.canHarmPlayer(other)) {
            return false;
        }
        return TargetSelector.test.test(owner, target);
    }

    private static TargetRecord getOrCreateRecord(Session s, LivingEntity target) {
        TargetRecord rec = s.targets.get(target.getUUID());
        if (rec == null) {
            rec = new TargetRecord(target, computeGroundCenter(s.level, target.position()));
            s.targets.put(target.getUUID(), rec);
            s.dirty = true;
        }
        return rec;
    }

    private static Vec3 computeGroundCenter(ServerLevel level, Vec3 pos) {
        BlockPos base = BlockPos.containing(pos);
        for (int dy = 0; dy >= -6; dy--) {
            BlockPos check = base.offset(0, dy, 0);
            if (!level.isLoaded(check)) {
                break;
            }
            BlockState state = level.getBlockState(check);
            if (!state.isAir()) {
                VoxelShape shape = state.getCollisionShape(level, check);
                if (!shape.isEmpty()) {
                    double topY = check.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                    if (topY <= pos.y + 0.6D) {
                        return new Vec3(pos.x, topY, pos.z);
                    }
                }
            }
        }
        return pos;
    }

    private static List<TargetEntry> buildSyncTargetEntries(Session s, boolean freezeForFinale) {
        if (s.phase == Snapshot.CANCELLED) {
            return List.of();
        }
        if (s.phase == Snapshot.FINALE && !freezeForFinale && !s.frozenFinaleEntries.isEmpty()) {
            return s.frozenFinaleEntries;
        }
        List<TargetEntry> out = new ArrayList<>();
        for (TargetRecord rec : s.targets.values()) {
            Entity entity = s.level.getEntity(rec.uuid);
            if (entity instanceof LivingEntity living && living.isAlive()) {
                rec.lastEntityId = living.getId();
                rec.lastGroundPos = computeGroundCenter(s.level, living.position());
                if (rec.nails > 0 || rec.below90Triggered) {
                    out.add(new TargetEntry(
                            rec.lastEntityId, rec.uuid, rec.lastGroundPos,
                            Mth.clamp(rec.nails, 0, 9), rec.below90Triggered));
                }
            } else if (freezeForFinale && (rec.nails > 0 || rec.below90Triggered)) {
                out.add(new TargetEntry(-1, rec.uuid, rec.lastGroundPos,
                        Mth.clamp(rec.nails, 0, 9), rec.below90Triggered));
            }
            if (out.size() >= SealedFateMessages.MAX_SYNC_TARGETS) {
                break;
            }
        }
        return out;
    }

    private static Snapshot toSnapshot(Session s) {
        List<TargetEntry> entries = buildSyncTargetEntries(s, false);
        return new Snapshot(
                s.level.dimension().location(),
                s.owner,
                s.castId,
                s.generation,
                s.revision,
                s.phase,
                s.startTick,
                s.endTick,
                s.hardEndTick,
                s.stopTick,
                s.center,
                s.cfgRadius,
                s.seed,
                s.preservationMult,
                entries);
    }

    private static void sync(Session s) {
        s.revision++;
        s.dirty = false;
        s.lastSyncTick = s.level.getGameTime();
        Snapshot packet = toSnapshot(s);

        Set<ServerPlayer> recipients = new HashSet<>();
        for (ServerPlayer player : s.level.players()) {
            if (player.getUUID().equals(s.owner) || player.position().distanceToSqr(s.center) <= 160.0D * 160.0D) {
                recipients.add(player);
            }
        }
        s.watchers.removeIf(w -> w.isRemoved() || w.level() != s.level);
        recipients.addAll(s.watchers);
        s.watchers.addAll(recipients);

        for (ServerPlayer recipient : recipients) {
            FDNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> recipient), packet);
        }
    }

    private static void applyBypassCooldownHurt(LivingEntity target, DamageSource source, float amount) {
        if (!Float.isFinite(amount) || amount <= 0.0F || !target.isAlive()) {
            return;
        }
        int prevInvuln = target.invulnerableTime;
        target.invulnerableTime = 0;
        try {
            target.hurt(source, amount);
        } finally {
            if (target.isAlive()) {
                target.invulnerableTime = prevInvuln;
            }
        }
    }

    private static void withDerivedScope(Runnable action) {
        int depth = DERIVED_DEPTH.get();
        DERIVED_DEPTH.set(depth + 1);
        try {
            action.run();
        } finally {
            if (depth == 0) DERIVED_DEPTH.remove();
            else DERIVED_DEPTH.set(depth);
        }
    }
}
