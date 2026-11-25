package tennouboshiuzume.mods.FantasyDesire.utils;

import com.google.common.collect.Lists;
import mods.flammpfeil.slashblade.entity.IShootable;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.util.RayTraceHelper;
import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.extensions.IForgeEntity;
import net.minecraftforge.entity.PartEntity;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 基于 SlashBladeResharped {@link TargetSelector} 的目标选择器。
 * 保留本体阵营/复仇/黑名单规则，并补充以观察者位置为起点的 360° 全方位射线遮挡判定开关（参考 Warframe 视线检测），
 * 同时提供统一的友伤/宠物/PvP 过滤、区块安全射线和以任意中心点为基准的范围检索。
 */
public class FDTargetSelector extends TargetSelector {
    private static final AttackablePredicate ATTACKABLE_PREDICATE = new AttackablePredicate();

    /**
     * 无距离上限、由调用方显式控制中心距离与视线开关的 SlashBlade 范围攻击条件。
     * 独立实例避免修改本体 {@link TargetSelector#areaAttack} 的全局可变 range 字段。
     */
    public static final TargetingConditions AREA_ATTACK_UNBOUNDED = new SlashBladeTargetingConditions()
            .range(-1.0D)
            .ignoreLineOfSight()
            .ignoreInvisibilityTesting()
            .selector(ATTACKABLE_PREDICATE);

    /**
     * 统一的敌我/友伤/宠物/PvP 资格校验，供各技能与超 SA 复用。
     */
    public static boolean canAttackEnemy(@Nullable LivingEntity attacker, @Nullable LivingEntity target) {
        if (target == null || !target.isAlive() || !target.isAttackable() || target.isSpectator()) {
            return false;
        }
        if (attacker == null) {
            return true;
        }
        if (target == attacker || target.level() != attacker.level()
                || target.isAlliedTo(attacker) || attacker.isAlliedTo(target)) {
            return false;
        }
        if (attacker instanceof ServerPlayer owner) {
            if (target instanceof ServerPlayer other
                    && (!owner.serverLevel().getServer().isPvpAllowed() || !owner.canHarmPlayer(other))) {
                return false;
            }
        } else if (attacker instanceof Player player && target instanceof Player other && !player.canHarmPlayer(other)) {
            return false;
        }
        if (target instanceof TamableAnimal animal && animal.getOwnerUUID() != null) {
            if (attacker.getUUID().equals(animal.getOwnerUUID())) {
                return false;
            }
            LivingEntity petOwner = animal.getOwner();
            if (petOwner != null && petOwner.isAlliedTo(attacker)) {
                return false;
            }
        }
        return !(target instanceof AbstractHorse horse) || !attacker.getUUID().equals(horse.getOwnerUUID());
    }

    public static Optional<Entity> getLockTarget(LivingEntity sender) {
        if (sender == null) {
            return Optional.empty();
        }
        Level worldIn = sender.level();
        Entity lockTarget = sender.getMainHandItem()
                .getCapability(ItemSlashBlade.BLADESTATE)
                .resolve()
                .map(state -> state.getTargetEntity(worldIn))
                .orElse(null);
        if (lockTarget != null) {
            return Optional.of(lockTarget);
        }
        // 否则用 RayTraceHelper 尝试寻找
        return RayTraceHelper.rayTrace(
                worldIn,
                sender,
                sender.getEyePosition(1.0f),
                sender.getLookAngle(),
                35, 35,
                e -> true)
                .filter(r -> r.getType() == HitResult.Type.ENTITY)
                .filter(r -> {
                    Entity target = ((EntityHitResult) r).getEntity();
                    if (target instanceof LivingEntity living) {
                        return TargetSelector.test.test(sender, living);
                    }
                    if (target instanceof IShootable shootable) {
                        return shootable.getShooter() != sender;
                    }
                    return true;
                })
                .map(r -> ((EntityHitResult) r).getEntity());
    }

    public static List<LivingEntity> getNearbyLivingEntities(Entity entity, double radius, boolean requireVisible,
            @Nullable List<Entity> exclude) {
        if (entity == null || entity.level().isClientSide) {
            return List.of();
        }
        return getNearbyLivingEntities(entity, entity.getEyePosition(1.0f), radius, requireVisible, exclude);
    }

    public static List<LivingEntity> getNearbyLivingEntities(Entity entity, Vec3 center, double radius,
            boolean requireVisible, @Nullable List<Entity> exclude) {
        return collectLivingEntitiesInRadius(entity, center, radius, requireVisible, exclude, false, true);
    }

    public static List<LivingEntity> getLivingEntitiesInRadius(Entity entity, Vec3 pos, double range,
            boolean requireVisible, @Nullable List<Entity> exclude) {
        return collectLivingEntitiesInRadius(entity, pos, range, requireVisible, exclude, true, false);
    }

    private static List<LivingEntity> collectLivingEntitiesInRadius(@Nullable Entity entity, @Nullable Vec3 center,
            double radius, boolean requireVisible, @Nullable List<Entity> exclude,
            boolean allowClient, boolean useCenterDistance) {
        if (entity == null || center == null || !Double.isFinite(radius) || radius <= 0.0D
                || (!allowClient && entity.level().isClientSide)) {
            return List.of();
        }
        Level level = entity.level();
        AABB searchBox = new AABB(
                center.x - radius, center.y - radius, center.z - radius,
                center.x + radius, center.y + radius, center.z + radius);
        double radiusSq = radius * radius;
        return level.getEntitiesOfClass(LivingEntity.class, searchBox)
                .stream()
                .filter(e -> e != entity)
                .filter(e -> exclude == null || !exclude.contains(e))
                .filter(Entity::isAlive)
                .filter(Entity::isAttackable)
                .filter(e -> !e.isSpectator())
                .filter(ATTACKABLE_PREDICATE)
                .filter(e -> (useCenterDistance ? e.getBoundingBox().getCenter().distanceToSqr(center)
                        : e.distanceToSqr(center)) <= radiusSq)
                .filter(e -> !requireVisible || canSee(entity, e))
                .collect(Collectors.toList());
    }

    /**
     * 以指定中心点（如远程/扩展斩击实体位置）检索可攻击实体，包含多部件实体、可弹反投射物和可熄灭 TNT。
     * 距离严格以 {@code center} 为圆心，不回落到 {@code attacker} 位置。
     */
    public static List<Entity> getTargettableEntitiesAround(Level level, LivingEntity attacker, Vec3 center,
            AABB aabb, double radius) {
        List<Entity> result = Lists.newArrayList();
        if (level == null || attacker == null || center == null || aabb == null
                || !Double.isFinite(radius) || radius <= 0.0D) {
            return result;
        }
        double radiusSq = radius * radius;

        // 可弹反投射物
        result.addAll(level.getEntitiesOfClass(Projectile.class, aabb).stream()
                .filter(e -> (e.getOwner() == null || e.getOwner() != attacker)
                        && (!(e instanceof IShootable shootable) || shootable.getShooter() != attacker))
                .filter(e -> e.getBoundingBox().getCenter().distanceToSqr(center) < radiusSq)
                .toList());

        // 可熄灭 TNT
        result.addAll(level.getEntitiesOfClass(PrimedTnt.class, aabb).stream()
                .filter(e -> e.getBoundingBox().getCenter().distanceToSqr(center) < radiusSq)
                .toList());

        // 多部件实体（如末影龙）
        result.addAll(level.getEntitiesOfClass(LivingEntity.class, aabb.inflate(5.0D), IForgeEntity::isMultipartEntity)
                .stream()
                .flatMap(e -> e.isMultipartEntity() && e.getParts() != null ? Stream.of(e.getParts()) : Stream.of(e))
                .filter(t -> {
                    if (t instanceof LivingEntity living) {
                        return canAttackEnemy(attacker, living) && ATTACKABLE_PREDICATE.test(living)
                                && living.getBoundingBox().getCenter().distanceToSqr(center) < radiusSq;
                    }
                    if (t instanceof PartEntity<?> part && part.getParent() instanceof LivingEntity parent) {
                        return canAttackEnemy(attacker, parent) && ATTACKABLE_PREDICATE.test(parent)
                                && part.getBoundingBox().getCenter().distanceToSqr(center) < radiusSq;
                    }
                    return false;
                })
                .toList());

        // 常规活体目标
        result.addAll(level.getEntitiesOfClass(LivingEntity.class, aabb).stream()
                .filter(living -> !living.isMultipartEntity())
                .filter(living -> canAttackEnemy(attacker, living)
                        && AREA_ATTACK_UNBOUNDED.test(attacker, living)
                        && living.getBoundingBox().getCenter().distanceToSqr(center) <= radiusSq)
                .toList());

        return result;
    }

    public static List<LivingEntity> getTargetsInSight(Entity entity, double maxDistance, double maxAngleDeg,
            boolean requireVisible, @Nullable List<Entity> exclude) {
        if (entity == null || !Double.isFinite(maxDistance) || maxDistance <= 0.0D) {
            return List.of();
        }
        Level level = entity.level();
        Vec3 eyePos = entity.getEyePosition(1.0f);
        AABB searchBox = new AABB(
                eyePos.x - maxDistance, eyePos.y - maxDistance, eyePos.z - maxDistance,
                eyePos.x + maxDistance, eyePos.y + maxDistance, eyePos.z + maxDistance);

        return level.getEntitiesOfClass(LivingEntity.class, searchBox, e -> e != entity).stream()
                .filter(e -> exclude == null || !exclude.contains(e))
                .filter(Entity::isAlive)
                .filter(Entity::isAttackable)
                .filter(e -> !e.isSpectator())
                .filter(ATTACKABLE_PREDICATE)
                .filter(e -> inVisionCone(entity, e, maxDistance, maxAngleDeg))
                .filter(e -> !requireVisible || canSee(entity, e))
                .collect(Collectors.toList());
    }

    @Nullable
    public static LivingEntity getNearestTargetInSight(Entity entity, double maxDistance, double maxAngleDeg,
            boolean requireVisible, @Nullable List<Entity> exclude) {
        if (entity == null) {
            return null;
        }
        Vec3 eyePos = entity.getEyePosition(1.0f);
        return getTargetsInSight(entity, maxDistance, maxAngleDeg, requireVisible, exclude).stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(eyePos)))
                .orElse(null);
    }

    private static boolean inVisionCone(Entity observer, LivingEntity target, double maxDistance,
            double halfAngleDeg) {
        if (observer == null || target == null || !target.isAlive()) {
            return false;
        }
        Vec3 eyePos = observer.getEyePosition(1.0f);

        // 获取观察者朝向向量，若 getViewVector 返回零则使用 yaw/pitch 计算
        Vec3 lookVec = observer.getViewVector(1.0f);
        if (lookVec == null || lookVec.lengthSqr() < 1e-6) {
            double yawRad = Math.toRadians(observer.getYRot());
            double pitchRad = Math.toRadians(observer.getXRot());
            lookVec = new Vec3(-Math.sin(yawRad) * Math.cos(pitchRad),
                    -Math.sin(pitchRad),
                    Math.cos(yawRad) * Math.cos(pitchRad));
        }
        lookVec = lookVec.normalize();

        Vec3 targetPos = target.getEyePosition(1.0f);
        if (targetPos == null) {
            targetPos = target.getBoundingBox().getCenter();
        }

        Vec3 toTarget = targetPos.subtract(eyePos);
        double distSq = toTarget.lengthSqr();
        if (distSq > maxDistance * maxDistance) {
            return false;
        }
        if (distSq < 1e-8) {
            return true;
        }

        double dot = lookVec.dot(toTarget.normalize());
        double cosLimit = Math.cos(Math.toRadians(halfAngleDeg));
        return dot >= cosLimit;
    }

    /**
     * 基于观察者位置的 360° 全方位视线遮挡检测（参考 Warframe）：
     * 从观察者眼位向目标碰撞箱下、中、上三点发射方块碰撞射线，任一点无遮挡即视为可见。
     */
    public static boolean canSee(@Nullable Entity looker, @Nullable Entity entity) {
        if (looker == null || entity == null || looker.level() != entity.level()) {
            return false;
        }
        return canSee(looker.level(), looker, looker.getEyePosition(1.0f), entity);
    }

    /**
     * 从指定世界坐标 {@code from} 向目标碰撞箱下、中、上三点执行区块安全射线遮挡检测。
     */
    public static boolean canSee(Level level, @Nullable Entity contextEntity, Vec3 from, Entity target) {
        if (level == null || from == null || target == null) {
            return false;
        }
        AABB box = target.getBoundingBox();
        double cx = (box.minX + box.maxX) * 0.5D;
        double cz = (box.minZ + box.maxZ) * 0.5D;
        double height = Math.max(0.0D, box.getYsize());
        Vec3 bottom = new Vec3(cx, box.minY + Math.min(0.2D, height * 0.25D), cz);
        Vec3 middle = box.getCenter();
        Vec3 top = new Vec3(cx, box.maxY - Math.min(0.1D, height * 0.15D), cz);
        return hasClearLineOfSight(level, contextEntity, from, bottom)
                || hasClearLineOfSight(level, contextEntity, from, middle)
                || hasClearLineOfSight(level, contextEntity, from, top);
    }

    /**
     * 区块安全的方块碰撞视线检测：在调用 {@link Level#clip} 前先逐段校验已加载区块，避免射线意外触发区块加载。
     */
    public static boolean hasClearLineOfSight(Level level, @Nullable Entity contextEntity, Vec3 from, Vec3 to) {
        if (level == null || from == null || to == null
                || !isFiniteVec(from) || !isFiniteVec(to)) {
            return false;
        }
        double dist = from.distanceTo(to);
        int steps = (int) Math.ceil(dist * 2.0D);
        if (steps > 256) {
            return false;
        }
        int denom = Math.max(1, steps);
        for (int i = 0; i <= steps; i++) {
            if (!level.hasChunkAt(BlockPos.containing(from.lerp(to, i / (double) denom)))) {
                return false;
            }
        }
        BlockHitResult result = level.clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, contextEntity));
        return result.getType() == HitResult.Type.MISS;
    }

    private static boolean isFiniteVec(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}
