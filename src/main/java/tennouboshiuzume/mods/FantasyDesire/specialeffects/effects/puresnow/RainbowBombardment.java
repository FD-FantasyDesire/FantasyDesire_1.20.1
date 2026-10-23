package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow;

import java.util.*;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import mods.flammpfeil.slashblade.util.AttackHelper;
import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource;
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.network.RainbowBombardmentMessage;
import tennouboshiuzume.mods.FantasyDesire.network.RainbowBombardmentMessage.Strike;
import tennouboshiuzume.mods.FantasyDesire.slasharts.RainbowStar;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGarden;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;
import static tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.RainbowBombardmentTiming.*;

/** 光通量过载：错峰长束、沿路径重复七罪、持续追踪与主动攻击扫射。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class RainbowBombardment {
    private static final Map<UUID, Session> SESSIONS = new LinkedHashMap<>();
    private static final TargetingConditions BEAM_TARGETS = new TargetSelector.SlashBladeTargetingConditions()
            .selector(new TargetSelector.AttackablePredicate()).ignoreLineOfSight().ignoreInvisibilityTesting();
    private static final List<ResourceKey<DamageType>> SINS = List.of(FDDamageSource.WRATH, FDDamageSource.LUST,
            FDDamageSource.SLOTH, FDDamageSource.GLUTTONY, FDDamageSource.GLOOM, FDDamageSource.PRIDE, FDDamageSource.ENVY);
    private static long generation;
    private RainbowBombardment() { }

    private static final class Beam {
        final int id, seed;
        final long born, end;
        final Vec3 source;
        UUID locked;
        Vec3 aim, target, sweepFrom, sweepTo, sweepAxis, sweepVelocity = Vec3.ZERO;
        long sweepStart, lastDamage = -1;
        boolean loaded;
        Beam(int id, long born, long end, Vec3 source, Vec3 aim, UUID locked, int seed) {
            this.id = id; this.born = born; this.end = end; this.source = source;
            this.aim = aim; this.target = aim; this.locked = locked; this.seed = seed;
        }
        Strike snapshot() { return new Strike(id, born, end, source, target, seed); }
    }
    private static final class Session {
        final ServerLevel level;
        final UUID owner, castId = UUID.randomUUID();
        final long start, order = ++generation;
        final List<Beam> beams = new ArrayList<>();
        int revision, lastLaunch = -1, commandPriority;
        long commandTick = -1;
        Vec3 center;
        RainbowBombardmentMessage latest;
        Session(ServerPlayer player) {
            level = player.serverLevel(); owner = player.getUUID(); start = level.getGameTime(); center = player.position();
        }
    }
    public static void begin(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer owner) || !usable(owner) || !RainbowStar.AntiNTR(owner)) return;
        cancel(owner.getUUID());
        Session s = new Session(owner); SESSIONS.put(s.owner, s);
        launch(s, owner, 0); publish(s, owner);
        s.level.playSound(null, owner.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1, 1.5F);
    }
    private static boolean usable(ServerPlayer owner) {
        return owner.isAlive() && !owner.isSpectator() && RainbowBombardmentMessage.valid(owner.position());
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        for (Session s : List.copyOf(SESSIONS.values())) {
            ServerPlayer owner = s.level.getServer().getPlayerList().getPlayer(s.owner);
            if (owner == null || !usable(owner) || owner.serverLevel() != s.level || !RainbowStar.AntiNTR(owner)) {
                cancel(s.owner); continue;
            }
            long now = s.level.getGameTime(), age = now - s.start;
            if (!active(age)) { cancel(s.owner); continue; }
            s.center = owner.position(); s.beams.removeIf(b -> now >= b.end);
            if (RainbowBombardmentTiming.launch(age) && s.lastLaunch != age) launch(s, owner, (int) age);
            for (Beam b : s.beams) {
                update(s, owner, b, now);
                if (b.loaded && damaging(now - b.born, b.end - b.born) && b.lastDamage != now) {
                    b.lastDamage = now; impact(s, owner, b);
                }
            }
            if (age % SYNC_INTERVAL == 0 || age % SPAWN_INTERVAL == 0) publish(s, owner);
        }
    }
    /** 光束命中与锁定保持不依赖玩家视线；真正的遮挡由发射端至终点的射线决定。 */
    private static boolean enemy(Session s, ServerPlayer owner, LivingEntity target) {
        return target != null && RainbowBombardmentMessage.valid(target.position()) && s.level.hasChunkAt(target.blockPosition())
                && owner.distanceToSqr(target) <= RANGE * RANGE
                && StarlessConstellation.canAttackEnemy(owner, target) && BEAM_TARGETS.test(owner, target);
    }
    private static void launch(Session s, ServerPlayer owner, int age) {
        s.lastLaunch = age;
        List<LivingEntity> candidates = s.level.getEntitiesOfClass(LivingEntity.class,
                owner.getBoundingBox().inflate(RANGE), t -> enemy(s, owner, t) && owner.hasLineOfSight(t));
        Vec3 eye = owner.getEyePosition(), rayEnd = eye.add(owner.getLookAngle().scale(RANGE));
        LivingEntity aimed = candidates.stream().filter(t -> t.getBoundingBox().inflate(.35).clip(eye, rayEnd).isPresent())
                .min(Comparator.comparingDouble(t -> t.getBoundingBox().inflate(.35).clip(eye, rayEnd)
                        .orElse(rayEnd).distanceToSqr(eye))).orElse(null);
        // 每三束保留一束自由落点，始终给主动攻击留下可调动的激光。
        LivingEntity chosen = age / SPAWN_INTERVAL % 3 == 2 || candidates.isEmpty() ? null
                : aimed != null ? aimed : candidates.get(owner.getRandom().nextInt(candidates.size()));
        Vec3 aim;
        if (chosen != null) aim = chosen.getBoundingBox().getCenter();
        else {
            double angle = owner.getRandom().nextDouble() * Math.PI * 2;
            double radius = Math.sqrt(owner.getRandom().nextDouble()) * (RANGE - HIT_RADIUS);
            Vec3 proposed = owner.position().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
            if (!s.level.hasChunksAt(BlockPos.containing(proposed.add(0, -16, 0)), BlockPos.containing(proposed.add(0, 16, 0)))) return;
            BlockHitResult ground = clip(s, owner, proposed.add(0, 16, 0), proposed.add(0, -16, 0));
            aim = ground.getType() == HitResult.Type.BLOCK ? ground.getLocation().add(0, .04, 0) : proposed;
            if (aim.distanceToSqr(owner.position()) > RANGE * RANGE) return;
        }
        Vec3 source = aim.add((owner.getRandom().nextDouble() * 2 - 1) * SOURCE_HORIZONTAL_OFFSET, SOURCE_HEIGHT,
                (owner.getRandom().nextDouble() * 2 - 1) * SOURCE_HORIZONTAL_OFFSET);
        if (!RainbowBombardmentMessage.valid(source) || !RainbowBombardmentMessage.valid(aim)) return;
        Beam b = new Beam(age / SPAWN_INTERVAL, s.start + age, Math.min(s.start + DURATION, s.start + age + BEAM_LIFE),
                source, aim, chosen == null ? null : chosen.getUUID(), owner.getRandom().nextInt(10000));
        update(s, owner, b, s.level.getGameTime());
        if (b.loaded) s.beams.add(b);
    }
    private static BlockHitResult clip(Session s, ServerPlayer owner, Vec3 from, Vec3 to) {
        return s.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
    }
    private static void update(Session s, ServerPlayer owner, Beam b, long now) {
        if (b.locked != null) {
            var entity = s.level.getEntity(b.locked);
            if (entity instanceof LivingEntity living && enemy(s, owner, living)) b.aim = living.getBoundingBox().getCenter();
            else b.locked = null;
        }
        if (b.locked == null && b.sweepTo != null) {
            b.aim = RainbowBeamMotion.sweep(b.sweepFrom, b.sweepTo, b.sweepAxis, b.sweepVelocity, now - b.sweepStart);
        }
        b.loaded = RainbowBombardmentMessage.valid(b.aim) && b.source.distanceToSqr(b.aim) <= 160 * 160
                && s.level.hasChunksAt(BlockPos.containing(b.source), BlockPos.containing(b.aim));
        if (b.loaded) {
            BlockHitResult hit = clip(s, owner, b.source, b.aim);
            b.target = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : b.aim;
        }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void attack(AttackEntityEvent e) {
        if (!e.isCanceled() && e.getEntity() instanceof ServerPlayer owner && e.getTarget() instanceof LivingEntity target)
            direct(owner, target, 2);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void bladeHit(SlashBladeEvent.HitEvent e) {
        if (!e.isCanceled() && !CrimsonGarden.isDerivedAttack() && e.getUser() instanceof ServerPlayer owner)
            direct(owner, e.getTarget(), 1);
    }
    /** 仅主动实体攻击/刀命中派发；本技能 hurt 不产生 HitEvent，不会由激光自反馈驱动。 */
    private static void direct(ServerPlayer owner, LivingEntity target, int priority) {
        Session s = SESSIONS.get(owner.getUUID());
        if (s == null || owner.serverLevel() != s.level || !usable(owner) || !RainbowStar.AntiNTR(owner)
                || !active(s.level.getGameTime() - s.start) || !enemy(s, owner, target)) return;
        long now = s.level.getGameTime();
        // 同刻的范围命中不覆盖玩家明确点击的实体，避免一次攻击来回改向。
        if (s.commandTick == now && priority <= s.commandPriority) return;
        s.commandTick = now; s.commandPriority = priority;
        s.beams.removeIf(b -> now >= b.end);
        for (Beam b : s.beams) {
            update(s, owner, b, now);
            if (b.locked != null || now >= b.end - FADE) continue;
            Vec3 destination = target.getBoundingBox().getCenter();
            if (b.sweepTo != null && b.sweepTo.distanceToSqr(destination) < .0025) continue;
            Vec3 velocity = b.sweepTo == null ? Vec3.ZERO : RainbowBeamMotion.sweepVelocity(
                    b.sweepFrom, b.sweepTo, b.sweepAxis, b.sweepVelocity, now - b.sweepStart);
            Vec3 radial = b.aim.subtract(destination).multiply(1, 0, 1);
            if (radial.lengthSqr() < .01) radial = b.source.subtract(destination).multiply(1, 0, 1);
            if (radial.lengthSqr() < .01) radial = new Vec3(1, 0, 0);
            b.sweepAxis = radial.normalize(); b.sweepVelocity = velocity;
            b.sweepFrom = b.aim; b.sweepTo = destination; b.sweepStart = now;
        }
        publish(s, owner);
    }
    private static void impact(Session s, ServerPlayer owner, Beam b) {
        if (b.source.distanceToSqr(b.target) < .01) return;
        // 同一束的一次判定仅访问一次实体；跨束和之后的十刻节拍允许再次命中。
        for (LivingEntity target : s.level.getEntitiesOfClass(LivingEntity.class, new AABB(b.source, b.target).inflate(HIT_RADIUS))) {
            if (!enemy(s, owner, target)) continue;
            AABB box = target.getBoundingBox();
            Vec3 nearest = nearestOnBeam(box, b.source, b.target);
            Vec3 surface = new Vec3(Math.max(box.minX, Math.min(box.maxX, nearest.x)),
                    Math.max(box.minY, Math.min(box.maxY, nearest.y)), Math.max(box.minZ, Math.min(box.maxZ, nearest.z)));
            if (nearest.distanceToSqr(surface) > HIT_RADIUS * HIT_RADIUS
                    || clip(s, owner, nearest, surface).getType() != HitResult.Type.MISS) continue;
            double amount = AttackHelper.calculateTotalDamage(owner, target, DAMAGE_RATIO, false);
            if (!Double.isFinite(amount) || amount <= 0) continue;
            Vec3 velocity = target.getDeltaMovement();
            try {
                for (ResourceKey<DamageType> sin : SINS) {
                    if (!target.isAlive()) break;
                    var holder = s.level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolder(sin);
                    if (holder.isEmpty()) continue;
                    DamageSource source = new DamageSource(holder.get(), owner, owner) {
                        @Override public boolean is(TagKey<DamageType> tag) {
                            return tag.equals(DamageTypeTags.BYPASSES_COOLDOWN) || super.is(tag);
                        }
                    };
                    target.hurt(source, (float) Math.min(amount, 1.0E6));
                }
            } finally { target.setDeltaMovement(velocity); }
        }
    }
    /** 线段到实体包围盒的精确最近点；按六个面的交点分段求二次函数极小值，避免漏掉高大实体。 */
    private static Vec3 nearestOnBeam(AABB box, Vec3 from, Vec3 to) {
        double[] a = {from.x, from.y, from.z}, d = {to.x - from.x, to.y - from.y, to.z - from.z};
        double[] lo = {box.minX, box.minY, box.minZ}, hi = {box.maxX, box.maxY, box.maxZ};
        List<Double> cuts = new ArrayList<>(List.of(0D, 1D));
        for (int i = 0; i < 3; i++) if (Math.abs(d[i]) > 1.0E-10)
            for (double face : new double[]{lo[i], hi[i]}) {
                double t = (face - a[i]) / d[i]; if (t > 0 && t < 1) cuts.add(t);
            }
        Collections.sort(cuts);
        double best = Double.POSITIVE_INFINITY, bestT = 0;
        for (int k = 1; k < cuts.size(); k++) {
            double left = cuts.get(k - 1), right = cuts.get(k), mid = (left + right) * .5, aa = 0, ab = 0;
            for (int i = 0; i < 3; i++) {
                double x = a[i] + d[i] * mid;
                if (x < lo[i] || x > hi[i]) { aa += d[i] * d[i]; ab += d[i] * (a[i] - (x < lo[i] ? lo[i] : hi[i])); }
            }
            double t = aa > 0 ? Math.max(left, Math.min(right, -ab / aa)) : mid, distance = 0;
            for (int i = 0; i < 3; i++) {
                double x = a[i] + d[i] * t, gap = x - Math.max(lo[i], Math.min(hi[i], x)); distance += gap * gap;
            }
            if (distance < best) { best = distance; bestT = t; }
        }
        return from.lerp(to, bestT);
    }
    private static void publish(Session s, ServerPlayer owner) {
        s.center = owner.position();
        s.latest = new RainbowBombardmentMessage(s.level.dimension().location(), s.owner, s.castId, s.order,
                s.start, s.level.getGameTime(), ++s.revision, false, s.beams.stream().map(Beam::snapshot).toList());
        broadcast(s, s.latest);
    }
    private static void broadcast(Session s, RainbowBombardmentMessage message) {
        Vec3 center = s.center;
        FDNetwork.CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                center.x, center.y, center.z, 128, s.level.dimension())), message);
    }
    private static void cancel(UUID ownerId) {
        Session s = SESSIONS.remove(ownerId); if (s == null) return;
        broadcast(s, new RainbowBombardmentMessage(s.level.dimension().location(), s.owner, s.castId, s.order,
                s.start, Math.min(s.start + DURATION + 40, Math.max(s.start, s.level.getGameTime())),
                ++s.revision, true, List.of()));
    }
    @SubscribeEvent public static void tracking(PlayerEvent.StartTracking e) {
        if (!(e.getEntity() instanceof ServerPlayer viewer)) return;
        Session s = SESSIONS.get(e.getTarget().getUUID());
        if (s != null && s.latest != null && viewer.serverLevel() == s.level)
            FDNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), s.latest);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) { cancel(e.getEntity().getUUID()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) { cancel(e.getEntity().getUUID()); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e) { SESSIONS.clear(); }
}
