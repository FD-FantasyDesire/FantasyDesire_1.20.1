package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade;

import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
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
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;
import tennouboshiuzume.mods.FantasyDesire.utils.FDAttackManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** 双子镜像超 SA：服务端维护动态决斗、复制斩击与蓄能爆发，虚影及交锋表现仅由客户端绘制。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class TwinBladeSuper {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final String MIRRORED_SLASH = "FDTwinMirroredSlash";

    private TwinBladeSuper() { }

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

    /** 在全局伤害转换器清零原刀光前保存系数，只匹配同 tick、同 roll 与暴击状态的真实刀光。 */
    public static void captureConvertedSlash(LivingEntity entity, float roll, boolean critical, double ratio) {
        if (!(entity instanceof ServerPlayer owner) || !Float.isFinite(roll)
                || !Double.isFinite(ratio) || ratio <= 0) return;
        Session session = SESSIONS.get(owner.getUUID());
        if (session == null || !isActive(session, owner)) return;
        long now = session.level.getGameTime();
        session.converted.removeIf(slash -> slash.tick != now);
        if (session.converted.size() < 64)
            session.converted.add(new ConvertedSlash(now, roll, critical, ratio));
    }

    /** 捕获实际生成的刀光，包含不派发 DoSlashEvent 的副手共击和附加刀光。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSlashSpawn(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof EntitySlashEffect source)
                || source.getPersistentData().getBoolean(MIRRORED_SLASH)
                || !(source.getShooter() instanceof ServerPlayer owner)) return;
        Session session = SESSIONS.get(owner.getUUID());
        if (session == null || session.detonating) return;
        if (!isActive(session, owner)) {
            if (isUsable(session, owner) && session.level.getGameTime() >= session.expireTick) finish(session, owner);
            else clear(owner.getUUID());
            return;
        }
        updateTarget(session, owner);
        double ratio = originalDamage(session, source);
        if (spawnMirroredSlash(owner, session.center, source, ratio)
                && session.energy.clash(session.level.getGameTime(), ratio)) {
            session.lastRoll = source.getRotationRoll();
            session.revision++;
            broadcast(session, new TwinBladeMessages.Pulse(session.level.dimension().location(), session.owner,
                    session.castId, session.revision, session.level.getGameTime(), TwinBladeMessages.Pulse.CLASH,
                    session.center, owner.getBoundingBox().getCenter(), session.lastRoll, session.energy.charge(), 0));
            session.level.playSound(null, session.center.x, session.center.y, session.center.z,
                    SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.PLAYERS, 0.65F, 0.8F + session.energy.charge());
            broadcast(session, snapshot(session));
            discharge(session, owner, false);
        }
    }

    private static double originalDamage(Session session, EntitySlashEffect source) {
        long now = session.level.getGameTime();
        session.converted.removeIf(slash -> slash.tick != now);
        double ratio = source.getDamage();
        if (ratio == 0) {
            for (int i = session.converted.size() - 1; i >= 0; i--) {
                ConvertedSlash converted = session.converted.get(i);
                if (Float.compare(converted.roll, source.getRotationRoll()) == 0
                        && converted.critical == source.getIsCritical()) {
                    ratio = converted.ratio;
                    session.converted.remove(i);
                    break;
                }
            }
        }
        return ratio;
    }

    private static boolean spawnMirroredSlash(ServerPlayer owner, Vec3 center, EntitySlashEffect source,
            double ratio) {
        // 虚影绕竖直轴转过 180°，刀光相对脚部的水平偏移也必须同向旋转，才能落在虚影前方。
        // 保留高度偏移；直接反射 source.position() 会使平地上的虚影刀光下沉。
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
        // 命中由 handleMirroredAttack 在刀光处选敌，再走玩家的近战与自定义伤害路径。
        copy.setIndirect(false);
        copy.setNoClip(true);
        copy.setMute(source.getMute());
        copy.setLifetime(Mth.clamp(source.getLifetime(), 1, 1000));
        // 保留本体斩击的滚转与扫掠姿态，仅反转指向。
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

    /** 镜像刀光必须在自身位置选敌；通用 areaAttackScaled 的距离过滤仍以真实玩家为中心。 */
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
        AABB area = new AABB(center, center).inflate(reach);
        for (LivingEntity target : slash.level().getEntitiesOfClass(LivingEntity.class, area)) {
            if (!canAttack(owner, target) || target.getBoundingBox().getCenter().distanceToSqr(center) > rangeSqr
                    || !slash.doCycleHit() && slash.getAlreadyHits().contains(target)) continue;
            slash.getKnockBack().action.accept(target);
            FDAttackManager.doMeleeAttackWithSource(owner, target, true, false, ratio, customSource);
            if (!slash.doCycleHit()) slash.getAlreadyHits().add(target);
        }
        return true;
    }

    /** 主手有效锁定 → 四格内最近敌人 → 视线敌人 → 十六格内最近敌人，所有层均受球形范围限制。 */
    private static LivingEntity findCurrentTarget(ServerPlayer owner) {
        // 未锁定或目标已卸载时允许返回 null；先转为 Optional，避免 LazyOptional.map 拒绝空值。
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
            // 近身和主手锁定均不要求视线；只给视线层候选执行遮挡查询。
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
            session.converted.removeIf(slash -> slash.tick != now);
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
    public static void onServerStopped(ServerStoppedEvent event) { SESSIONS.clear(); }

    private static boolean isActive(Session session, ServerPlayer owner) {
        return isUsable(session, owner) && session.level.getGameTime() < session.expireTick;
    }

    private static boolean isUsable(Session session, ServerPlayer owner) {
        return owner.isAlive() && !owner.isSpectator() && owner.serverLevel() == session.level && TwinSlash.AntiNTR(owner);
    }

    private static boolean canAttack(ServerPlayer owner, LivingEntity target) {
        return StarlessConstellation.canAttackEnemy(owner, target) && TargetSelector.test.test(owner, target)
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

    /** 沿用星阵的附近玩家与既有观察者广播，覆盖虚影离玩家较远时的观察者。 */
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

    private record ConvertedSlash(long tick, float roll, boolean critical, double ratio) { }

    private static final class Session {
        final ServerLevel level;
        final UUID owner, castId = UUID.randomUUID();
        final long startTick, expireTick;
        final TwinBladeDuel energy;
        final float burstRadius, burstDamageRatio;
        final Set<UUID> viewers = new HashSet<>();
        final List<ConvertedSlash> converted = new ArrayList<>();
        boolean active = true;
        boolean detonating;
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
