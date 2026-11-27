package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDSlashEffect;
import tennouboshiuzume.mods.FantasyDesire.init.FDEntitys;
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.network.TwinBladeMessages;
import tennouboshiuzume.mods.FantasyDesire.slasharts.TwinSlash;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDAttackManager;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** 双子镜像超 SA：服务端维护动态决斗、复制斩击与众星蓄能爆发，严格仅由玩家本体主动挥刀叠加众星。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class TwinBladeSuper {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final String MIRRORED_SLASH = "FDTwinMirroredSlash";

    /**
     * 跟踪 {@code DoSlashEvent} 派发栈深度：
     * {@code AttackManager.doSlash} 先派发 {@code DoSlashEvent}（各 SE 在此期间生成副手共击或额外刀光），
     * 待事件返回后才生成真正的玩家本体主刀光。深度 > 0 时生成的刀光均为 SE 派生附加斩击，不计入众星。
     */
    private static final ThreadLocal<Integer> DO_SLASH_EVENT_DEPTH = ThreadLocal.withInitial(() -> 0);

    /**
     * 跟踪受击、伤害结算、命中回调与投射物碰撞栈深度：
     * 在此期间由反击 SE、命中追击 SE 或幻影剑爆炸派生的刀光均不属于玩家主动挥刀，既不镜像也不计入众星。
     */
    private static final ThreadLocal<Integer> SECONDARY_TRIGGER_DEPTH = ThreadLocal.withInitial(() -> 0);

    private TwinBladeSuper() { }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onDoSlashBegin(SlashBladeEvent.DoSlashEvent event) {
        if (!event.getUser().level().isClientSide()) {
            DO_SLASH_EVENT_DEPTH.set(DO_SLASH_EVENT_DEPTH.get() + 1);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onDoSlashEnd(SlashBladeEvent.DoSlashEvent event) {
        if (!event.getUser().level().isClientSide()) {
            DO_SLASH_EVENT_DEPTH.set(Math.max(0, DO_SLASH_EVENT_DEPTH.get() - 1));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onHitBegin(SlashBladeEvent.HitEvent event) {
        if (!event.getUser().level().isClientSide()) enterSecondary();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onHitEnd(SlashBladeEvent.HitEvent event) {
        if (!event.getUser().level().isClientSide()) exitSecondary();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onAttackBegin(LivingAttackEvent event) {
        if (!event.getEntity().level().isClientSide()) enterSecondary();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onAttackEnd(LivingAttackEvent event) {
        if (!event.getEntity().level().isClientSide()) exitSecondary();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onHurtBegin(LivingHurtEvent event) {
        if (!event.getEntity().level().isClientSide()) enterSecondary();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onHurtEnd(LivingHurtEvent event) {
        if (!event.getEntity().level().isClientSide()) exitSecondary();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onDamageBegin(LivingDamageEvent event) {
        if (!event.getEntity().level().isClientSide()) enterSecondary();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onDamageEnd(LivingDamageEvent event) {
        if (!event.getEntity().level().isClientSide()) exitSecondary();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onProjectileImpactBegin(ProjectileImpactEvent event) {
        if (!event.getEntity().level().isClientSide()) enterSecondary();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onProjectileImpactEnd(ProjectileImpactEvent event) {
        if (!event.getEntity().level().isClientSide()) exitSecondary();
    }

    private static void enterSecondary() {
        SECONDARY_TRIGGER_DEPTH.set(SECONDARY_TRIGGER_DEPTH.get() + 1);
    }

    private static void exitSecondary() {
        SECONDARY_TRIGGER_DEPTH.set(Math.max(0, SECONDARY_TRIGGER_DEPTH.get() - 1));
    }

    /** 超 SA 首帧开启持续会话；暂时没有敌人也可以在剩余时间内重新获得目标。 */
    public static void begin(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer owner) || !owner.isAlive() || owner.isSpectator()
                || !TwinSlash.AntiNTR(owner)) return;
        clear(owner.getUUID());
        Session session = new Session(owner);
        SESSIONS.put(session.owner, session);
        updateTarget(session, owner);
        broadcast(session, snapshot(session));
        owner.playSound(SoundEvents.RESPAWN_ANCHOR_CHARGE, 0.8F, 1.7F);
    }

    /**
     * 捕获玩家生成的刀光：
     * <ul>
     *   <li>分身镜像刀光（{@code MIRRORED_SLASH}）与次级伤害/反击/幻影剑派生刀光直接忽略；</li>
     *   <li>{@code DoSlashEvent} 回调期间由 SE（如双持 {@code TwinSet} 等）派生的附加刀光仅做镜像复制，绝不叠加众星；</li>
     *   <li>原版同一连段招式内紧随主刀光之后的 {@code mute=true} 视觉加厚刀光仅做镜像复制，不重复叠加众星；</li>
     *   <li>唯有玩家真实挥出的本体主动斩击推进众星蓄能，叠满 6 颗后第 7 刀直接引爆。</li>
     * </ul>
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSlashSpawn(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof EntitySlashEffect source)
                || source.getPersistentData().getBoolean(MIRRORED_SLASH)
                || !(source.getShooter() instanceof ServerPlayer owner)) return;
        if (SECONDARY_TRIGGER_DEPTH.get() > 0) return;

        Session session = SESSIONS.get(owner.getUUID());
        if (session == null || session.detonating || session.resolvingMirrorHit) return;
        if (!isActive(session, owner)) {
            if (isUsable(session, owner) && session.level.getGameTime() >= session.expireTick) finish(session, owner);
            else clear(owner.getUUID());
            return;
        }
        // 排除距离玩家异常遥远的投射物/场地延迟衍生刀光（真实手持挥刀均在玩家近身生成）
        if (source.position().distanceToSqr(owner.position()) > 36.0D) return;

        updateTarget(session, owner);
        double ratio = source.getDamage();
        if (!spawnMirroredSlash(owner, session.center, source, ratio)) return;

        // 1. DoSlashEvent 内部由任何 SE（含 TwinSet 副手共击、CrimsonStrike 等）派生的额外斩击不计入众星
        if (DO_SLASH_EVENT_DEPTH.get() > 0) return;

        // 2. 识别原版同一连段招式内紧随主刀光发出的同轨迹（夹角 <= 16°、4 tick 内）mute=true 视觉加厚影子刀光
        long now = session.level.getGameTime();
        if (!isPrimaryPlayerSwing(session, owner, source, now)) return;

        if (session.energy.clash(now, ratio)) {
            session.lastRoll = source.getRotationRoll();
            session.revision++;
            broadcast(session, new TwinBladeMessages.Pulse(session.level.dimension().location(), session.owner,
                    session.castId, session.revision, now, TwinBladeMessages.Pulse.CLASH,
                    session.center, owner.getBoundingBox().getCenter(), session.lastRoll, session.energy.charge(), 0));
            session.level.playSound(null, session.center.x, session.center.y, session.center.z,
                    SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.PLAYERS, 0.65F, 0.8F + session.energy.charge());
            broadcast(session, snapshot(session));
            discharge(session, owner, false);
        }
    }

    private static boolean isPrimaryPlayerSwing(Session session, ServerPlayer owner, EntitySlashEffect source, long now) {
        ISlashBladeState state = owner.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .resolve().orElse(null);
        if (state != null) {
            ResourceLocation seq = state.getComboSeq();
            long actionTime = state.getLastActionTime();
            if (!Objects.equals(seq, session.lastComboSeq) || actionTime != session.lastComboActionTime) {
                session.lastComboSeq = seq;
                session.lastComboActionTime = actionTime;
                session.comboHadUnmutedSlash = false;
                session.lastPrimarySlashTick = Long.MIN_VALUE;
            }
            float roll = source.getRotationRoll();
            if (!source.getMute()) {
                session.comboHadUnmutedSlash = true;
                session.lastPrimarySlashTick = now;
                session.lastPrimaryRoll = roll;
                return true;
            }
            // 原版普通平 A（combo_a1/a3/a4/aerial_rave）会在主刀后 1~4 tick 内沿几乎相同角度（偏差 3°~10°）补发 mute=true 加厚刀光；
            // 而 COMBO_B 等正反手连刺的静音刀角度相差约 180°。仅过滤同招紧随同轨迹的视觉加厚影子刀光。
            if (session.comboHadUnmutedSlash && now - session.lastPrimarySlashTick <= 4L
                    && Math.abs(Mth.wrapDegrees(roll - session.lastPrimaryRoll)) <= 16.0F) {
                return false;
            }
            session.lastPrimarySlashTick = now;
            session.lastPrimaryRoll = roll;
        }
        return true;
    }

    private static boolean spawnMirroredSlash(ServerPlayer owner, Vec3 center, EntitySlashEffect source,
            double ratio) {
        Vec3 ghostFeet = TwinBladeMirror.feet(owner, owner.position(), center);
        Vec3 offset = source.position().subtract(owner.position());
        Vec3 position = ghostFeet.add(-offset.x, offset.y, -offset.z);
        double damage = ratio * FDConfig.TWIN_SYSTEM_SUPER.damageRatio();
        if (!TwinBladeMirror.valid(position) || !Double.isFinite(damage) || damage < 0 || damage > Float.MAX_VALUE
                || !Float.isFinite(source.getYRot()) || !Float.isFinite(source.getXRot())
                || !Float.isFinite(source.getRotationRoll()) || !Float.isFinite(source.getRotationOffset())
                || !sessionChunkLoaded(owner.serverLevel(), position)) return false;

        EntityFDSlashEffect copy = new EntityFDSlashEffect(FDEntitys.FDSlashEffect.get(), owner.level());
        copy.getPersistentData().putBoolean(MIRRORED_SLASH, true);
        copy.setPos(position);
        copy.setOwner(owner);
        copy.setIndirect(false);
        copy.setNoClip(true);
        copy.setMute(source.getMute());
        copy.setLifetime(Mth.clamp(source.getLifetime(), 1, 1000));
        copy.setRotationRoll(source.getRotationRoll());
        copy.setRotationOffset(source.getRotationOffset());
        copy.setYRot(Mth.wrapDegrees(source.getYRot() + 180.0F));
        copy.setXRot(source.getXRot());
        copy.setColor(source.getColor());
        copy.setRank(Float.isFinite(source.getRank()) ? source.getRank() : 0.0F);
        copy.setIsCritical(source.getIsCritical());
        copy.setDamage(damage);
        copy.setKnockBack(source.getKnockBack());
        copy.setCycleHit(source.doCycleHit());
        float size = source instanceof EntityFDSlashEffect fd ? fd.getScale() : source.getBaseSize();
        copy.setScale(Float.isFinite(size) ? Mth.clamp(size, 0.05F, 10.0F) : 1.0F);
        copy.setBaseSize(copy.getScale());
        String customType = source instanceof EntityFDSlashEffect fd ? fd.getCustomDamageType() : "";
        if (customType == null || customType.isEmpty()) {
            var bladeState = CapabilityUtils.getFantasyBladeState(owner.getMainHandItem());
            String type = bladeState == null ? null : bladeState.getSpecialAttackEffect();
            customType = type == null || type.equals("Null") || type.isEmpty() ? ""
                    : FantasyDesire.MODID + ":" + type;
        }
        ResourceLocation damageId = ResourceLocation.tryParse(customType);
        copy.setCustomDamageType(damageId != null
                && owner.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).containsKey(damageId)
                ? damageId.toString() : "");
        return owner.level().addFreshEntity(copy);
    }

    /** 范围爆发按交锋中心选敌，仍由真实玩家结算；爆发造成的附加斩光不再为本轮蓄能。 */
    private static void discharge(Session session, ServerPlayer owner, boolean finale) {
        if (!sessionChunkLoaded(session.level, session.center)) return;
        TwinBladeDuel.Discharge energy = session.energy.drain(session.level.getGameTime(), finale);
        if (energy == null) return;
        float radius = session.burstRadius * (finale ? 1.25F : 1.0F);
        float ratio = energy.ratio() * session.burstDamageRatio * (finale ? 1.5F : 1.0F);
        session.revision++;
        broadcast(session, new TwinBladeMessages.Pulse(session.level.dimension().location(), session.owner,
                session.castId, session.revision, session.level.getGameTime(),
                finale ? TwinBladeMessages.Pulse.FINALE : TwinBladeMessages.Pulse.BURST, session.center,
                owner.getBoundingBox().getCenter(), session.lastRoll, energy.strength(), radius));
        broadcast(session, snapshot(session));
        session.level.playSound(null, session.center.x, session.center.y, session.center.z,
                SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, finale ? 1.4F : 1.0F, finale ? 0.65F : 0.95F);
        session.level.playSound(null, session.center.x, session.center.y, session.center.z,
                SoundEvents.RESPAWN_ANCHOR_DEPLETE.get(), SoundSource.PLAYERS, 0.9F, 1.1F);
        if (!Float.isFinite(ratio) || ratio <= 0) return;
        DamageSource damageSource = currentDamageSource(owner);
        session.detonating = true;
        try {
            for (LivingEntity target : session.level.getEntitiesOfClass(LivingEntity.class,
                    new AABB(session.center, session.center).inflate(radius))) {
                if (!canAttack(owner, target)) continue;
                float weight = TwinBladeDuel.damageWeight(target.getBoundingBox().getCenter()
                        .distanceTo(session.center), radius);
                if (weight <= 0) continue;
                FDAttackManager.doMeleeAttackWithSource(owner, target, true, false, ratio * weight, damageSource);
                target.knockback(0.4D + 0.4D * energy.strength(), session.center.x - target.getX(),
                        session.center.z - target.getZ());
            }
        } finally {
            session.detonating = false;
        }
    }

    private static DamageSource currentDamageSource(ServerPlayer owner) {
        var state = CapabilityUtils.getFantasyBladeState(owner.getMainHandItem());
        String type = state == null ? null : state.getSpecialAttackEffect();
        ResourceLocation id = type == null || type.isEmpty() || "Null".equals(type) ? null
                : ResourceLocation.tryParse(FantasyDesire.MODID + ":" + type);
        return id != null && owner.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).containsKey(id)
                ? FDDamageSource.getEntityDamageSource(owner.level(), ResourceKey.create(Registries.DAMAGE_TYPE, id), owner)
                : null;
    }

    private static void finish(Session session, ServerPlayer owner) {
        updateTarget(session, owner);
        discharge(session, owner, true);
        clear(session.owner);
    }

    /** 镜像刀光必须在自身位置选敌；命中结算期间屏蔽派生刀光递归计入众星。 */
    public static boolean handleMirroredAttack(EntityFDSlashEffect slash) {
        if (!slash.getPersistentData().getBoolean(MIRRORED_SLASH)) return false;
        if (slash.level().isClientSide() || slash.tickCount % 2 != 0
                || !(slash.getShooter() instanceof ServerPlayer owner) || !owner.isAlive()
                || owner.level() != slash.level()) return true;
        double reach = TargetSelector.getResolvedReach(owner) * slash.getScale();
        if (!Double.isFinite(reach) || reach <= 0) return true;
        reach = Math.min(reach, 64.0D);
        Vec3 center = slash.position();
        double rangeSqr = reach * reach;
        float ratio = (float) slash.getDamage() * (slash.getIsCritical() ? 1.1F : 1.0F);
        if (!Float.isFinite(ratio) || ratio <= 0) return true;
        DamageSource customSource = null;
        ResourceLocation id = ResourceLocation.tryParse(slash.getCustomDamageType());
        if (id != null) {
            ResourceKey<DamageType> key = ResourceKey.create(Registries.DAMAGE_TYPE, id);
            if (slash.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).containsKey(id))
                customSource = FDDamageSource.getEntityDamageSource(slash.level(), key, owner);
        }
        Session session = SESSIONS.get(owner.getUUID());
        if (session != null) session.resolvingMirrorHit = true;
        try {
            AABB area = new AABB(center, center).inflate(reach);
            for (LivingEntity target : slash.level().getEntitiesOfClass(LivingEntity.class, area)) {
                if (!canAttack(owner, target) || target.getBoundingBox().getCenter().distanceToSqr(center) > rangeSqr
                        || !slash.doCycleHit() && slash.getAlreadyHits().contains(target)) continue;
                slash.getKnockBack().action.accept(target);
                FDAttackManager.doMeleeAttackWithSource(owner, target, true, false, ratio, customSource);
                if (!slash.doCycleHit()) slash.getAlreadyHits().add(target);
            }
        } finally {
            if (session != null) session.resolvingMirrorHit = false;
        }
        return true;
    }

    /** 主手有效锁定 → 四格内最近敌人 → 视线敌人 → 十六格内最近敌人，所有层均受球形范围限制。 */
    private static LivingEntity findCurrentTarget(ServerPlayer owner) {
        Entity locked = owner.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .resolve().map(state -> state.getTargetEntity(owner.level())).orElse(null);
        Vec3 center = owner.getBoundingBox().getCenter();
        Vec3 eye = owner.getEyePosition(), look = owner.getLookAngle();
        List<TwinBladeTargeting.Candidate<LivingEntity>> candidates = new ArrayList<>();
        for (LivingEntity target : owner.serverLevel().getEntitiesOfClass(LivingEntity.class,
                owner.getBoundingBox().inflate(TwinBladeTargeting.RANGE), target -> canAttack(owner, target))) {
            Vec3 targetCenter = target.getBoundingBox().getCenter();
            double distanceSqr = targetCenter.distanceToSqr(center);
            if (!TwinBladeTargeting.inRange(distanceSqr)) continue;
            double alignment = targetCenter.subtract(eye).normalize().dot(look);
            double sightAlignment = target.getEyePosition(1.0F).subtract(eye).normalize().dot(look);
            boolean visible = target != locked && distanceSqr > TwinBladeTargeting.NEAR_RANGE * TwinBladeTargeting.NEAR_RANGE
                    && TwinBladeTargeting.inSightCone(sightAlignment) && FDTargetSelector.canSee(owner, target);
            candidates.add(new TwinBladeTargeting.Candidate<>(target, distanceSqr, alignment, visible, target == locked));
        }
        return TwinBladeTargeting.select(candidates);
    }

    private static LivingEntity updateTarget(Session session, ServerPlayer owner) {
        LivingEntity target = findCurrentTarget(owner);
        int id = target == null ? -1 : target.getId();
        UUID uuid = target == null ? null : target.getUUID();
        session.center = target == null ? TwinBladeMirror.idleCenter(owner, owner.position(), 1.0F)
                : target.getBoundingBox().getCenter();
        session.visualPosition = TwinBladeMirror.feet(owner, owner.position(), session.center);
        if (session.targetId != id || !Objects.equals(session.target, uuid)) {
            session.targetId = id;
            session.target = uuid;
            session.revision++;
            broadcast(session, snapshot(session));
        }
        return target;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        // 每刻保底归零线程局部事件深度，防止第三方异常破坏计数栈
        DO_SLASH_EVENT_DEPTH.set(0);
        SECONDARY_TRIGGER_DEPTH.set(0);
        if (event.phase != TickEvent.Phase.END) return;
        for (Session session : List.copyOf(SESSIONS.values())) {
            ServerPlayer owner = session.level.getServer().getPlayerList().getPlayer(session.owner);
            if (owner == null || !isUsable(session, owner)) {
                clear(session.owner);
                continue;
            }
            if (session.level.getGameTime() >= session.expireTick) {
                finish(session, owner);
                continue;
            }
            updateTarget(session, owner);
            discharge(session, owner, false);
            long now = session.level.getGameTime();
            if (now % 20 == 0) {
                session.revision++;
                broadcast(session, snapshot(session));
            }
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)) return;
        Session session = SESSIONS.get(event.getTarget().getUUID());
        if (session != null && viewer.serverLevel() == session.level) {
            FDNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), snapshot(session));
            session.viewers.add(viewer.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) clear(owner.getUUID());
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) clear(owner.getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
        DO_SLASH_EVENT_DEPTH.set(0);
        SECONDARY_TRIGGER_DEPTH.set(0);
    }

    private static boolean isActive(Session session, ServerPlayer owner) {
        return isUsable(session, owner) && session.level.getGameTime() < session.expireTick;
    }

    private static boolean isUsable(Session session, ServerPlayer owner) {
        return owner.isAlive() && !owner.isSpectator() && owner.serverLevel() == session.level && TwinSlash.AntiNTR(owner);
    }

    private static boolean canAttack(ServerPlayer owner, LivingEntity target) {
        return FDTargetSelector.canAttackEnemy(owner, target) && TargetSelector.test.test(owner, target)
                && TwinBladeMirror.valid(target.getBoundingBox().getCenter())
                && sessionChunkLoaded(owner.serverLevel(), target.position());
    }

    private static boolean sessionChunkLoaded(ServerLevel level, Vec3 position) {
        return TwinBladeMirror.valid(position) && level.hasChunkAt(BlockPos.containing(position));
    }

    private static void clear(UUID owner) {
        Session session = SESSIONS.remove(owner);
        if (session == null) return;
        session.active = false;
        session.targetId = -1;
        session.target = null;
        session.revision++;
        broadcast(session, snapshot(session));
    }

    private static TwinBladeMessages.Snapshot snapshot(Session session) {
        return new TwinBladeMessages.Snapshot(session.level.dimension().location(), session.owner, session.castId,
                session.revision, session.startTick, session.expireTick, session.active, session.targetId, session.target,
                session.center, session.energy.charge());
    }

    private static void broadcast(Session session, Object message) {
        ServerPlayer owner = session.level.getServer().getPlayerList().getPlayer(session.owner);
        for (ServerPlayer viewer : session.level.players()) {
            if (viewer.getUUID().equals(session.owner) || session.viewers.contains(viewer.getUUID())
                    || owner != null && viewer.distanceToSqr(owner) <= 128.0D * 128.0D
                    || viewer.position().distanceToSqr(session.visualPosition) <= 128.0D * 128.0D) {
                FDNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), message);
                session.viewers.add(viewer.getUUID());
            }
        }
    }

    private static final class Session {
        final ServerLevel level;
        final UUID owner, castId = UUID.randomUUID();
        final long startTick, expireTick;
        final TwinBladeDuel energy;
        final float burstRadius, burstDamageRatio;
        final Set<UUID> viewers = new HashSet<>();
        boolean active = true;
        boolean detonating;
        boolean resolvingMirrorHit;
        ResourceLocation lastComboSeq;
        long lastComboActionTime = Long.MIN_VALUE;
        long lastPrimarySlashTick = Long.MIN_VALUE;
        float lastPrimaryRoll;
        boolean comboHadUnmutedSlash;
        float lastRoll;
        int revision, targetId = -1;
        UUID target;
        Vec3 visualPosition, center;

        Session(ServerPlayer owner) {
            this.level = owner.serverLevel();
            this.owner = owner.getUUID();
            this.startTick = level.getGameTime();
            this.expireTick = startTick + FDConfig.TWIN_SYSTEM_SUPER.duration();
            this.energy = new TwinBladeDuel(startTick, FDConfig.TWIN_SYSTEM_SUPER.clashesPerBurst.get(),
                    FDConfig.TWIN_SYSTEM_SUPER.burstInterval.get());
            this.burstRadius = FDConfig.TWIN_SYSTEM_SUPER.burstRadius.get().floatValue();
            this.burstDamageRatio = FDConfig.TWIN_SYSTEM_SUPER.burstDamageRatio.get().floatValue();
            this.center = TwinBladeMirror.idleCenter(owner, owner.position(), 1.0F);
            this.visualPosition = owner.position();
        }
    }
}
