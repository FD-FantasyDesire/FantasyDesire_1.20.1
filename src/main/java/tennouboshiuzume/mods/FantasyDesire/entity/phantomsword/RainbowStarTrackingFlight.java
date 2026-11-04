package tennouboshiuzume.mods.FantasyDesire.entity.phantomsword;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.PureSnowPrism;

/** 普通 SA 批次内的有限目标追踪，不搜索会话快照以外的实体。 */
public final class RainbowStarTrackingFlight implements SwordFlightBehavior {
    private static final int MAX_TARGETS = 7;
    private final List<UUID> candidates = new ArrayList<>(MAX_TARGETS);
    private UUID castId, batchId;
    private boolean coasting;

    @Override
    public Vec3 steer(EntityFDPhantomSword sword) {
        if (!(sword.getShooter() instanceof ServerPlayer owner)) return steerCurrent(sword);
        if (coasting) return null;
        LivingEntity target = sword.getTargetEntity();
        if (target == null || !candidates.contains(target.getUUID()) || !PureSnowPrism.validBatchTarget(owner, target)) {
            target = candidates.stream().map(owner.serverLevel()::getEntity).filter(LivingEntity.class::isInstance)
                    .map(LivingEntity.class::cast).filter(candidate -> PureSnowPrism.validBatchTarget(owner, candidate))
                    .min(Comparator.<LivingEntity>comparingDouble(sword::distanceToSqr).thenComparing(Entity::getUUID)).orElse(null);
            sword.setTargetId(target == null ? -1 : target.getId());
            if (target == null) coasting = true;
        }
        return target == null ? null : toward(sword, target);
    }

    private static Vec3 steerCurrent(EntityFDPhantomSword sword) {
        LivingEntity target = sword.getTargetEntity();
        return target == null || !target.isAlive() ? null : toward(sword, target);
    }

    private static Vec3 toward(EntityFDPhantomSword sword, LivingEntity target) {
        Vec3 displacement = target.getBoundingBox().getCenter().subtract(sword.position());
        if (displacement.lengthSqr() < 1.0E-10) return sword.getDeltaMovement();
        double speed = Math.max(sword.getSpeed(), sword.getDeltaMovement().length());
        double turn = Math.min(HomingFlight.TURN_LIMIT_RADIANS,
                Math.toRadians(sword.getSeekAngle() * sword.getDeltaMovement().length()));
        Vec3 direction = HomingFlight.rotateTowards(sword.getDeltaMovement(), displacement, turn);
        // 大角度转弯适度减速，接近时限制单步长度，避免高速永远绕过小目标。
        double alignment = Math.max(.25, direction.dot(displacement.normalize()));
        return direction.scale(Math.min(speed, displacement.length()) * alignment);
    }

    public void configure(UUID castId, UUID batchId, List<UUID> targets) {
        this.castId = castId; this.batchId = batchId; coasting = false;
        candidates.clear();
        if (targets == null) return;
        for (UUID target : targets) if (target != null && !candidates.contains(target) && candidates.size() < MAX_TARGETS)
            candidates.add(target);
    }

    @Override public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (castId != null) tag.putUUID("Cast", castId);
        if (batchId != null) tag.putUUID("Batch", batchId);
        tag.putBoolean("Coasting", coasting);
        ListTag ids = new ListTag();
        for (UUID target : candidates) { CompoundTag entry = new CompoundTag(); entry.putUUID("Target", target); ids.add(entry); }
        tag.put("Targets", ids);
        return tag;
    }

    @Override public void load(CompoundTag tag) {
        castId = tag.hasUUID("Cast") ? tag.getUUID("Cast") : null;
        batchId = tag.hasUUID("Batch") ? tag.getUUID("Batch") : null;
        coasting = tag.getBoolean("Coasting");
        candidates.clear();
        ListTag ids = tag.getList("Targets", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(MAX_TARGETS, ids.size()); i++) {
            CompoundTag entry = ids.getCompound(i);
            if (entry.hasUUID("Target")) {
                UUID target = entry.getUUID("Target");
                if (!candidates.contains(target)) candidates.add(target);
            }
        }
    }
}
