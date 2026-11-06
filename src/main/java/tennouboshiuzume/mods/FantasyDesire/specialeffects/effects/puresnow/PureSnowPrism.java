package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.util.AttackHelper;
import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.network.PureSnowPrismMessage;
import tennouboshiuzume.mods.FantasyDesire.network.PureSnowPrismMessage.PrismTarget;
import tennouboshiuzume.mods.FantasyDesire.slasharts.RainbowStar;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;

import static tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.PureSnowPrismLogic.*;

/** 光通量过载：固定七槽、均衡分光、拔刀主锁定聚焦及普通 SA 快照。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class PureSnowPrism {
    private record Ray(Vec3 start, Vec3 end) { }
    private static final Map<UUID, Session> SESSIONS = new LinkedHashMap<>();
    private static final TargetingConditions TARGETS = new TargetSelector.SlashBladeTargetingConditions()
            .selector(new TargetSelector.AttackablePredicate()).ignoreLineOfSight().ignoreInvisibilityTesting();
    private static long generation;

    private static final class Session {
        final ServerLevel level;
        final UUID owner, castId = UUID.randomUUID();
        final long start, order = ++generation;
        final UUID[] targets = new UUID[PRISM_COUNT];
        final Vec3[] endpoints = new Vec3[PRISM_COUNT];
        final Vec3[] entryEnds = new Vec3[PRISM_COUNT];
        final Vec3[] meetings = new Vec3[PRISM_COUNT];
        Vec3 meeting;
        UUID focus;
        long lastDamage = -1, lastScan = -1;
        int revision;
        Vec3 center;
        float yaw;
        PureSnowPrismMessage latest;
        Session(ServerPlayer owner) {
            level = owner.serverLevel(); this.owner = owner.getUUID(); start = level.getGameTime();
            center = owner.position(); yaw = Mth.wrapDegrees(owner.getYRot());
        }
    }

    /** slots 允许空槽；列表不可修改，批次之后不再读取会话。 */
    public record TrackingBatch(UUID castId, UUID batchId, List<UUID> slots, List<UUID> candidates) {
        public TrackingBatch {
            slots = java.util.Collections.unmodifiableList(new ArrayList<>(slots));
            candidates = List.copyOf(candidates);
        }
    }

    private PureSnowPrism() { }

    public static void begin(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer owner) || !usable(owner)) return;
        cancel(owner.getUUID());
        Session session = new Session(owner); SESSIONS.put(owner.getUUID(), session);
        updateTargets(session, owner, true); publish(session, owner);
        session.level.playSound(null, owner.blockPosition(), SoundEvents.BEACON_POWER_SELECT,
                SoundSource.PLAYERS, 1, 1.5F);
    }

    private static boolean usable(ServerPlayer owner) {
        return owner.isAlive() && !owner.isSpectator() && finite(owner.position()) && RainbowStar.AntiNTR(owner)
                && owner.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).resolve()
                        .map(state -> !state.isBroken()).orElse(false);
    }

    /** 会话、普通 SA 批次都使用同一资格与三维距离校验；批次不依赖当前持刀。 */
    public static boolean validBatchTarget(ServerPlayer owner, LivingEntity target) {
        return owner != null && owner.isAlive() && !owner.isSpectator() && target != null
                && finite(owner.position()) && finite(target.position()) && target.isAlive()
                && target.level() == owner.level() && !target.isRemoved()
                && owner.serverLevel().hasChunkAt(target.blockPosition()) && owner.distanceToSqr(target) <= RANGE * RANGE
                && StarlessConstellation.canAttackEnemy(owner, target) && TARGETS.test(owner, target);
    }

    private static boolean finite(Vec3 point) {
        return point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
                && Math.abs(point.x) <= 30_000_000 && Math.abs(point.y) <= 30_000_000 && Math.abs(point.z) <= 30_000_000;
    }

    /** 只读取拔刀明确主锁定，不使用带视线回退的通用 getLockTarget。 */
    private static LivingEntity manualTarget(ServerPlayer owner) {
        Entity target = owner.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).resolve()
                .map(state -> state.getTargetEntity(owner.level())).orElse(null);
        return target instanceof LivingEntity living && validLockTarget(owner, living) ? living : null;
    }

    /** 七槽共享玩家视线与玩家距离；棱镜局部位置只用于光路及命中，不决定锁定。 */
    private static boolean validLockTarget(ServerPlayer owner, LivingEntity target) {
        return validBatchTarget(owner, target) && owner.hasLineOfSight(target);
    }

    private static List<Ray> rays(Session session, ServerPlayer owner, int slot, Vec3 destination) {
        double age = Math.max(0, session.level.getGameTime() - session.start) / 20.0;
        Vec3 start = source(orbitCenter(owner.getBoundingBox()), session.castId, slot, age);
        Vec3 meeting = session.meetings[slot] == null ? destination : session.meetings[slot];
        Vec3 firstEnd = clip(session, owner, start, meeting);
        if (session.meetings[slot] == null || firstEnd.distanceToSqr(meeting) > 1.0E-6)
            return List.of(new Ray(start, firstEnd));
        return List.of(new Ray(start, meeting), new Ray(meeting, clip(session, owner, meeting, destination)));
    }

    private static Vec3 clip(Session session, ServerPlayer owner, Vec3 start, Vec3 destination) {
        if (!session.level.hasChunksAt(BlockPos.containing(start), BlockPos.containing(destination))) return start;
        var hit = session.level.clip(new ClipContext(start, destination, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, owner));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : destination;
    }

    private static void updateTargets(Session session, ServerPlayer owner, boolean force) {
        long now = session.level.getGameTime(), age = now - session.start;
        LivingEntity manual = manualTarget(owner); UUID focus = manual == null ? null : manual.getUUID();
        boolean focusChanged = !java.util.Objects.equals(session.focus, focus);
        session.focus = focus;
        session.meeting = manual == null ? null : convergence(orbitCenter(owner.getBoundingBox()), manual.getBoundingBox().getCenter());
        if (focus != null) {
            for (int slot = 0; slot < PRISM_COUNT; slot++) session.targets[slot] = focus;
        } else {
            boolean invalid = false;
            for (UUID id : session.targets) if (id != null && !(session.level.getEntity(id) instanceof LivingEntity target
                    && validLockTarget(owner, target))) { invalid = true; break; }
            if (force || focusChanged || invalid || now - session.lastScan >= TARGET_SCAN_INTERVAL) {
                session.lastScan = now;
                List<LivingEntity> candidates = session.level.getEntitiesOfClass(LivingEntity.class,
                        owner.getBoundingBox().inflate(RANGE), target -> validLockTarget(owner, target));
                candidates.sort(Comparator.comparing(Entity::getUUID));
                int rotation = candidates.isEmpty() ? 0 : (int) (age / TARGET_ROTATION_INTERVAL % candidates.size());
                java.util.Collections.rotate(candidates, -rotation);
                Map<UUID, Integer> usage = new HashMap<>();
                for (int slot = 0; slot < PRISM_COUNT; slot++) {
                    LivingEntity chosen = null;
                    for (LivingEntity candidate : candidates) {
                        if (chosen == null || usage.getOrDefault(candidate.getUUID(), 0) < usage.getOrDefault(chosen.getUUID(), 0))
                            chosen = candidate;
                    }
                    session.targets[slot] = chosen == null ? null : chosen.getUUID();
                    if (chosen != null) usage.merge(chosen.getUUID(), 1, Integer::sum);
                }
            }
        }
        // 自动共目标和手动聚焦按同一规则生成汇聚点。
        Map<UUID, Integer> counts = new HashMap<>();
        for (UUID target : session.targets) if (target != null) counts.merge(target, 1, Integer::sum);
        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            Entity target = session.targets[slot] == null ? null : session.level.getEntity(session.targets[slot]);
            if (target instanceof LivingEntity living && validLockTarget(owner, living)) {
                session.meetings[slot] = counts.getOrDefault(living.getUUID(), 0) < 2 ? null
                        : convergence(orbitCenter(owner.getBoundingBox()), living.getBoundingBox().getCenter());
                List<Ray> path = rays(session, owner, slot, living.getBoundingBox().getCenter());
                session.entryEnds[slot] = path.get(0).end();
                session.endpoints[slot] = path.get(path.size() - 1).end();
            } else { session.targets[slot] = null; session.endpoints[slot] = null;
                session.entryEnds[slot] = null; session.meetings[slot] = null; }
        }
    }

    public static TrackingBatch snapshotForStar(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer owner) || !usable(owner)) return null;
        Session session = SESSIONS.get(owner.getUUID());
        if (session == null || owner.serverLevel() != session.level || session.level.getGameTime() < session.start
                || session.level.getGameTime() - session.start >= DURATION)
            return null;
        updateTargets(session, owner, true);
        List<UUID> slots = new ArrayList<>(PRISM_COUNT), candidates = new ArrayList<>();
        for (UUID target : session.targets) {
            slots.add(target);
            if (target != null && !candidates.contains(target)) candidates.add(target);
        }
        if (candidates.isEmpty()) return null;
        for (int slot = 0; slot < slots.size(); slot++) if (slots.get(slot) == null)
            slots.set(slot, candidates.get(slot % candidates.size()));
        publish(session, owner);
        return new TrackingBatch(session.castId, UUID.randomUUID(), slots, candidates);
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (Session session : List.copyOf(SESSIONS.values())) {
            ServerPlayer owner = session.level.getServer().getPlayerList().getPlayer(session.owner);
            long now = session.level.getGameTime(), age = now - session.start;
            if (owner == null || !usable(owner) || owner.serverLevel() != session.level || age < 0 || age >= DURATION) {
                cancel(session.owner); continue;
            }
            updateTargets(session, owner, false);
            if (damaging(age) && session.lastDamage != now) {
                session.lastDamage = now;
                for (int slot = 0; slot < PRISM_COUNT; slot++) impact(session, owner, slot);
            }
            if (age % 2 == 0) publish(session, owner);
        }
    }

    private static void impact(Session session, ServerPlayer owner, int slot) {
        Entity assigned = session.targets[slot] == null ? null : session.level.getEntity(session.targets[slot]);
        if (!(assigned instanceof LivingEntity target) || !validBatchTarget(owner, target)) return;
        List<Ray> rays = rays(session, owner, slot, target.getBoundingBox().getCenter());
        AABB bounds = new AABB(rays.get(0).start(), rays.get(0).end());
        for (int i = 1; i < rays.size(); i++) bounds = bounds.minmax(new AABB(rays.get(i).start(), rays.get(i).end()));
        bounds = bounds.inflate(BEAM_RADIUS);
        Map<UUID, Double> distances = new HashMap<>();
        java.util.Set<UUID> rainbowHits = new java.util.HashSet<>();
        boolean rainbow = fullyCombined(session, slot);
        List<LivingEntity> hits = session.level.getEntitiesOfClass(LivingEntity.class, bounds,
                candidate -> validBatchTarget(owner, candidate) && (rainbow || candidate == target));
        hits.removeIf(candidate -> {
            double distance = Double.POSITIVE_INFINITY;
            double prefix = 0;
            for (int segment = 0; segment < rays.size(); segment++) {
                // 只有完整虹彩公共段可横扫其他敌人；入射段和不足七色的束只命中自己的锁定目标。
                if (candidate != target && (!rainbow || segment != 1)) continue;
                Ray ray = rays.get(segment);
                double length = ray.end().distanceTo(ray.start());
                if (length < 1E-6) continue;
                AABB expanded = candidate.getBoundingBox().inflate(BEAM_RADIUS);
                Vec3 contact = expanded.contains(ray.start()) ? ray.start()
                        : expanded.clip(ray.start(), ray.end()).orElse(null);
                if (contact != null) {
                    AABB box = candidate.getBoundingBox();
                    Vec3 surface = new Vec3(Mth.clamp(contact.x, box.minX, box.maxX),
                            Mth.clamp(contact.y, box.minY, box.maxY), Mth.clamp(contact.z, box.minZ, box.maxZ));
                    // 膨胀命中区不能将贴着薄墙另一面的实体算作命中。
                    if (clip(session, owner, contact, surface).distanceToSqr(surface) < 1E-8) {
                        distance = Math.min(distance, prefix + contact.distanceTo(ray.start()));
                        if (rainbow && segment == 1) rainbowHits.add(candidate.getUUID());
                    }
                }
                prefix += length;
            }
            if (Double.isFinite(distance)) distances.put(candidate.getUUID(), distance);
            return !Double.isFinite(distance);
        });
        hits.sort(Comparator.comparingDouble(candidate -> distances.get(candidate.getUUID())));
        int hitCount = 0;
        for (LivingEntity hit : hits) {
            if (hitCount >= MAX_HITS_PER_PRISM) break;
            applySlotDamage(session, owner, slot, hit,
                    rainbowHits.contains(hit.getUUID()) ? RAINBOW_DAMAGE_RATIO : DAMAGE_RATIO);
            hitCount++;
        }
    }

    /** 七路均抵达交点才增强公共段；被挡通道不凭锁定数量贡献虹彩增幅。 */
    private static boolean fullyCombined(Session session, int slot) {
        Vec3 meeting = session.meetings[slot];
        UUID target = session.targets[slot];
        if (meeting == null || target == null) return false;
        for (int i = 0; i < PRISM_COUNT; i++)
            if (!target.equals(session.targets[i]) || !meeting.equals(session.meetings[i])
                    || session.entryEnds[i] == null || session.entryEnds[i].distanceToSqr(meeting) > 1E-6) return false;
        return true;
    }

    private static void applySlotDamage(Session session, ServerPlayer owner, int slot, LivingEntity target, float ratio) {
        double amount = AttackHelper.calculateTotalDamage(owner, target, ratio, false);
        if (!Double.isFinite(amount) || amount <= 0) return;
        var holder = session.level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolder(SINS.get(slot));
        if (holder.isEmpty()) return;
        DamageSource damage = new DamageSource(holder.get(), owner, owner) {
            @Override public boolean is(TagKey<DamageType> tag) {
                return tag.equals(DamageTypeTags.BYPASSES_COOLDOWN) || super.is(tag);
            }
        };
        Vec3 velocity = target.getDeltaMovement();
        try { target.hurt(damage, (float) Math.min(amount, 1.0E6)); }
        finally { target.setDeltaMovement(velocity); }
    }

    private static void publish(Session session, ServerPlayer owner) {
        session.center = owner.position(); session.yaw = Mth.wrapDegrees(owner.getYRot());
        List<PrismTarget> targets = new ArrayList<>(PRISM_COUNT);
        for (int slot = 0; slot < PRISM_COUNT; slot++) targets.add(new PrismTarget(slot, session.targets[slot],
                session.meetings[slot], session.entryEnds[slot], session.endpoints[slot]));
        session.latest = new PureSnowPrismMessage(session.level.dimension().location(), session.owner, session.castId,
                session.order, session.start, session.level.getGameTime(), ++session.revision, false,
                session.center, session.yaw, session.focus, session.meeting, targets);
        broadcast(session, session.latest);
    }

    private static void broadcast(Session session, PureSnowPrismMessage message) {
        Vec3 center = session.center;
        FDNetwork.CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                center.x, center.y, center.z, 128, session.level.dimension())), message);
    }

    private static void cancel(UUID owner) {
        Session session = SESSIONS.remove(owner); if (session == null) return;
        broadcast(session, new PureSnowPrismMessage(session.level.dimension().location(), session.owner, session.castId,
                session.order, session.start, Math.min(session.start + DURATION + 40, Math.max(session.start, session.level.getGameTime())),
                ++session.revision, true, session.center, session.yaw, null, null, List.of()));
    }

    @SubscribeEvent public static void tracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)) return;
        Session session = SESSIONS.get(event.getTarget().getUUID());
        if (session != null && session.latest != null && viewer.serverLevel() == session.level)
            FDNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), session.latest);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { cancel(event.getEntity().getUUID()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) { cancel(event.getEntity().getUUID()); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { SESSIONS.clear(); }
}
