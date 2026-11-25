package tennouboshiuzume.mods.FantasyDesire.entity;

import mods.flammpfeil.slashblade.entity.Projectile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.particle.TechExplosionParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.particle.TechExplosionParticleOptions.Variant;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;
import tennouboshiuzume.mods.FantasyDesire.utils.ParticleUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class EntityFDBFG extends EntityFDEnergyBullet {
    private static final EntityDataAccessor<Boolean> CHAINING = SynchedEntityData.defineId(EntityFDBFG.class,
            EntityDataSerializers.BOOLEAN);
    private static final int CHAIN_DAMAGE_INTERVAL = 10;
    private static final float CHAIN_DAMAGE_RATE = 0.05f;
    // 最终爆炸独立保留旧的剩余次数 × 20% 基数，不随连锁闪电的 5% 一同降低。
    private static final float FINAL_EXPLOSION_DAMAGE_RATE = 0.2f;

    public List<LivingEntity> clientTargets = new ArrayList<>();
    private boolean exploded = false;

    public EntityFDBFG(EntityType<? extends Projectile> entityTypeIn, Level worldIn) {
        super(entityTypeIn, worldIn);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(CHAINING, false);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide() && this.getChaining() && this.tickCount % 2 == 0) {
            List<Entity> excludeList = new ArrayList<>();
            excludeList.add(this.getShooter());
            this.clientTargets = FDTargetSelector.getLivingEntitiesInRadius(this, this.position(), 25, false,
                    excludeList);
        }
    }

    // 非常！？DOOM？！的BFG
    @Override
    public void customEffectFired() {
        if (!(this.level() instanceof ServerLevel serverLevel) || !this.getChaining())
            return;
        if (this.tickCount % CHAIN_DAMAGE_INTERVAL != 0)
            return;
        List<Entity> excludeList = new ArrayList<>();
        excludeList.add(this.getShooter());
        List<LivingEntity> targets = FDTargetSelector.getLivingEntitiesInRadius(this, this.position(), 25, false,
                excludeList);
        for (LivingEntity target : targets) {
            DamageSource damagesource;
            Entity shooter = this.getShooter();
            if (shooter == null) {
                damagesource = this.damageSources().indirectMagic(this, this);
            } else {
                damagesource = this.damageSources().indirectMagic(this, shooter);
            }
            target.invulnerableTime = 0; // 确保可以被高频攻击
            if (target.hurt(damagesource, scaleOutputDamage(this.getDamage() * CHAIN_DAMAGE_RATE))) {
                Vec3 hit = target.position().add(0, target.getBbHeight() / 2.0, 0);
                long seed = this.getUUID().getLeastSignificantBits() ^ target.getUUID().getMostSignificantBits()
                        ^ ((long) this.tickCount << 32);
                sendImpactVisual(serverLevel, hit, 0.82f, 9, 0.72f, seed, Variant.TECH);
            }
        }
    }

    @Override
    protected void doExplosive() {
        if (this.exploded)
            return;
        this.exploded = true;
        if (!this.level().isClientSide() && this.level() instanceof ServerLevel serverLevel) {
            float expRadius = this.getExpRadius();
            if (!Float.isFinite(expRadius) || expRadius <= 0)
                return;
            Vec3 center = this.position();
            sendImpactVisual(serverLevel, center, 0.92f, 28, expRadius,
                    this.getUUID().getLeastSignificantBits(), Variant.ARCANE);
            Entity shooterEntity = this.getShooter();
            List<Entity> excludes = new ArrayList<>();
            excludes.add(this);
            if (shooterEntity != null) {
                excludes.add(shooterEntity);
            }
            List<LivingEntity> targets = new ArrayList<>(
                    FDTargetSelector.getLivingEntitiesInRadius(
                            shooterEntity != null ? shooterEntity : this,
                            center,
                            expRadius,
                            true,
                            excludes));
            targets.sort(Comparator.comparingDouble(e -> e.distanceToSqr(this)));
            this.playSound(SoundEvents.GENERIC_EXPLODE, 3, 0.5f);
            for (LivingEntity target : targets) {
                // Deal damage
                Entity shooter = this.getShooter();
                DamageSource source = shooter == null ? this.damageSources().indirectMagic(this, this)
                        : this.damageSources().indirectMagic(this, shooter);
                target.invulnerableTime = 0;
                this.doExplosiveDamage(target, source);
            }
        }
    }

    private void sendImpactVisual(ServerLevel level, Vec3 center, float alpha, int lifetime, float radius, long seed,
            Variant variant) {
        // 粒子参数有独立边界，越界时跳过表现，不影响伤害结算。
        if (!(radius >= Float.MIN_NORMAL && radius <= TechExplosionParticleOptions.MAX_RADIUS)
                || !(Math.abs(center.x) <= 3.0E7 && Math.abs(center.y) <= 3.0E7 && Math.abs(center.z) <= 3.0E7)) return;
        // SlashBlade 投射物保存的是 ARGB，参数粒子只接受 RGB。
        ParticleUtils.spawnExplosionVisual(level, center,
                new TechExplosionParticleOptions(this.getColor() & 0xFFFFFF, alpha, lifetime, radius, seed, variant));
    }

    @Override
    protected boolean doExplosiveDamage(LivingEntity target, DamageSource source) {
        if (!this.getChaining()) {
            return target.hurt(source, scaleOutputDamage(this.getDamage()));
        }
        int tickRemain = Math.max(0, getDelay() - tickCount);
        float damage = (float) (this.getDamage() * FINAL_EXPLOSION_DAMAGE_RATE);
        int remainDamageTimes = (int) Math.ceil(tickRemain / (double) CHAIN_DAMAGE_INTERVAL);
        // 提前引爆仍按原规则：每个剩余周期结算 20% 基数。
        return target.hurt(source, scaleOutputDamage(remainDamageTimes * damage));
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!this.exploded && !this.level().isClientSide() && reason == RemovalReason.DISCARDED
                && this.getExpRadius() > 0) {
            this.doExplosive();
        }
        super.remove(reason);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Chaining", this.getChaining());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.setChaining(tag.getBoolean("Chaining"));
    }

    public void setChaining(boolean value) {
        this.entityData.set(CHAINING, value);
    }

    public boolean getChaining() {
        return this.entityData.get(CHAINING);
    }
}
