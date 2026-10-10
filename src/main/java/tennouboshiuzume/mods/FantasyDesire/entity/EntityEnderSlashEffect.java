package tennouboshiuzume.mods.FantasyDesire.entity;

import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource;
import tennouboshiuzume.mods.FantasyDesire.utils.FDAttackManager;

import java.util.List;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessStar;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;

public class EntityEnderSlashEffect extends EntityFDSlashEffect {
    private static final EntityDataAccessor<Boolean> STARLESS_DIRECTED = SynchedEntityData.defineId(
            EntityEnderSlashEffect.class, EntityDataSerializers.BOOLEAN);
    // 仅服务端伤害使用；外观仍由实体的起点、朝向和倍率同步。
    private Vec3 starlessTarget;
    public EntityEnderSlashEffect(EntityType<? extends EntitySlashEffect> entityTypeIn, Level worldIn) {
        super(entityTypeIn, worldIn);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(STARLESS_DIRECTED, false);
    }

    /** 星辰/星核定向斩击：十倍外观，沿起点到目标按实体倍率独立结算刀伤害。 */
    public void setStarlessDirected(boolean value) { entityData.set(STARLESS_DIRECTED, value); }
    public boolean isStarlessDirected() { return entityData.get(STARLESS_DIRECTED); }
    public void setStarlessTarget(Vec3 target) {
        starlessTarget = StarlessStar.valid(target) ? target : null;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("StarlessDirected", isStarlessDirected());
        if (starlessTarget != null) {
            tag.putDouble("StarlessTargetX", starlessTarget.x);
            tag.putDouble("StarlessTargetY", starlessTarget.y);
            tag.putDouble("StarlessTargetZ", starlessTarget.z);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setStarlessDirected(tag.getBoolean("StarlessDirected"));
        setStarlessTarget(tag.contains("StarlessTargetX") && tag.contains("StarlessTargetY") && tag.contains("StarlessTargetZ")
                ? new Vec3(tag.getDouble("StarlessTargetX"), tag.getDouble("StarlessTargetY"), tag.getDouble("StarlessTargetZ")) : null);
    }

    @Override
    protected void handleParticlesAndCollision() {
        if (!isStarlessDirected()) super.handleParticlesAndCollision();
    }

    @Override
    protected void handleAttack() {
        if (level().isClientSide()) return;
        if (isStarlessDirected()) {
            if (tickCount != 2 || !(getShooter() instanceof net.minecraft.server.level.ServerPlayer owner)) return;
            if (starlessTarget == null) return;
            Vec3 segment = starlessTarget.subtract(position());
            double lengthSq = segment.lengthSqr();
            if (!Double.isFinite(lengthSq) || lengthSq > 160 * 160) return;
            double width = Math.max(0.1, Math.min(10, getScale()));
            Vec3 middle = position().lerp(starlessTarget, 0.5);
            // 普通 SA 起点不能当作节点爆心；选择器初筛后，仅结算斩光覆盖的有限胶囊体。
            for (LivingEntity target : FDTargetSelector.getNearbyLivingEntities(owner, middle,
                    Math.sqrt(lengthSq) * 0.5 + width, false, getAlreadyHits())) {
                Vec3 point = target.getBoundingBox().getCenter();
                double along = lengthSq < 1.0E-8 ? 0 : net.minecraft.util.Mth.clamp(
                        point.subtract(position()).dot(segment) / lengthSq, 0, 1);
                if (!StarlessConstellation.canAttackEnemy(owner, target)
                        || point.distanceToSqr(position().add(segment.scale(along))) > width * width) continue;
                FDAttackManager.doMeleeAttackWithSource(owner, target, true, false, (float) getDamage(),
                        FDDamageSource.getEntityDamageSource(level(), FDDamageSource.ECHO, owner));
                getAlreadyHits().add(target);
            }
            return;
        }
        if (this.tickCount % 2 == 0) {
            boolean forceHit = true;
            List<Entity> hits;
            if (!getIndirect() && getShooter() instanceof LivingEntity shooter) {
                float ratio = (float) getDamage() * (getIsCritical() ? 1.1f : 1.0f);
                hits = FDAttackManager.areaAttackScaled(shooter, this.getAction().action, this.position(),
                        this.getLookAngle(), this.getScale(), ratio,
                        forceHit, false, true,
                        getAlreadyHits(), FDDamageSource.getEntityDamageSource(shooter.level(),FDDamageSource.ECHO,shooter));
            } else {
                hits = AttackManager.areaAttack(this, this.getAction().action, 4.0 * this.getScale(), forceHit,
                        false,
                        getAlreadyHits());
            }

            if (!this.doCycleHit()) {
                getAlreadyHits().addAll(hits);
            }
        }
    }
}
