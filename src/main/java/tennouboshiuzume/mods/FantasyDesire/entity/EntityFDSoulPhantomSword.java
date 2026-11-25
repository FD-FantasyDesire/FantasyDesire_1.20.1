package tennouboshiuzume.mods.FantasyDesire.entity;

import mods.flammpfeil.slashblade.entity.Projectile;
import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource;
import tennouboshiuzume.mods.FantasyDesire.particle.TechExplosionParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.utils.ParticleUtils;

import java.util.HashSet;
import java.util.UUID;

// 具有星型闪光的幻影魂剑
public class EntityFDSoulPhantomSword extends EntityFDPhantomSword {
    private static final TargetingConditions EXPLOSION_TARGETS = new TargetSelector.SlashBladeTargetingConditions()
            .ignoreLineOfSight().ignoreInvisibilityTesting().selector(new TargetSelector.AttackablePredicate());
    private boolean exploded;
    private float explosionAlpha = 1;
    private int explosionLifetime = TechExplosionParticleOptions.DEFAULT_LIFETIME;
    private Long explosionSeed;
    private int debugFeatherIndex = 0;
    private int debugFeatherTotal = 0;
    public EntityFDSoulPhantomSword(EntityType<? extends Projectile> entityTypeIn, Level worldIn) {
        super(entityTypeIn, worldIn);
    }

    public void setDebugFeatherInfo(int index, int total) {
        this.debugFeatherIndex = index;
        this.debugFeatherTotal = total;
    }

    public int getDebugFeatherIndex() {
        return this.debugFeatherIndex;
    }

    public int getDebugFeatherTotal() {
        return this.debugFeatherTotal;
    }

    /** 颜色沿用剑的 getColor，范围沿用 ExpRadius；这里设置爆炸透明度与 tick 寿命。 */
    public void setExplosionVisual(float alpha, int lifetime) {
        // 共用粒子参数校验，禁止非有限值进入网络包。
        new TechExplosionParticleOptions(0xFFFFFF, alpha, lifetime, 1, 0);
        explosionAlpha = alpha;
        explosionLifetime = lifetime;
    }

    /** 未指定时以本剑 UUID 派生；同一次爆炸的所有观察者使用同一粒子种子。 */
    public void setExplosionSeed(long seed) { explosionSeed = seed; }
    public long getExplosionSeed() {
        return explosionSeed != null ? explosionSeed
                : getUUID().getMostSignificantBits() ^ Long.rotateLeft(getUUID().getLeastSignificantBits(), 29);
    }

    @Override public void setExpRadius(float radius) {
        super.setExpRadius(Float.isFinite(radius) ? Mth.clamp(radius, 0, TechExplosionParticleOptions.MAX_RADIUS) : 0);
    }

    @Override protected boolean handleAreaImpact(Entity target) {
        if (getExpRadius() <= 0) return false;
        // 由范围结算统一资格与伤害，直击不再额外清免疫、点火或扣血。
        doExplosive();
        burst();
        return true;
    }

    @Override protected void onHitBlock(BlockHitResult hit) {
        if (!level().isClientSide() && getExpRadius() > 0) {
            // 保留方块的投射物命中回调；基类会调用本类的范围爆炸，再统一碎裂。
            Vec3 point = hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.015));
            super.onHitBlock(new BlockHitResult(point, hit.getDirection(), hit.getBlockPos(), hit.isInside()));
        } else super.onHitBlock(hit);
    }

    @Override protected void doExplosive() {
        if (!(level() instanceof ServerLevel server) || exploded || getExpRadius() <= 0) return;
        // 在事件、伤害和声音回调之前占用，阻止同 tick 重入与实体/方块连续触发。
        exploded = true;
        float radius = getExpRadius();
        Vec3 center = position();
        ParticleUtils.spawnTechExplosion(server, center,
                new TechExplosionParticleOptions(getColor() & 0xFFFFFF, explosionAlpha, explosionLifetime, radius, getExplosionSeed()));
        server.playSound(null, center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1, 1.15F);
        float baseDamage = getImpactDamage();
        if ((!Float.isFinite(baseDamage) || baseDamage <= 0) && getMaxHealthPercent() <= 0.0F) return;
        Entity shooter = getShooter();
        DamageSource source = FDDamageSource.source(server, FDDamageSource.DIMENSION, this, shooter != null ? shooter : this);
        var seen = new HashSet<UUID>();
        for (LivingEntity target : server.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(radius))) {
            if (!seen.add(target.getUUID()) || !isExplosionTarget(target, shooter)
                    || target.getBoundingBox().distanceToSqr(center) > (double) radius * radius) continue;
            float targetDamage = getImpactDamage(target);
            if (!Float.isFinite(targetDamage) || targetDamage <= 0.0F) continue;
            tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.chikeflare.ChikeFlareDamageLog
                    .logWingFeatherHit(this, target, targetDamage);
            int previousInvulnerability = target.invulnerableTime;
            target.invulnerableTime = 0;
            try {
                if (doHurt(target, source, targetDamage)) {
                    if (shooter instanceof LivingEntity living) living.setLastHurtMob(target);
                    affectEntity(target, getPotionEffects(), 1);
                }
            } finally {
                // 仅本次范围结算绕过免疫；Forge 取消 LivingHurt 时 hurt 也可能返回 true。
                target.invulnerableTime = previousInvulnerability;
            }
        }
    }

    private boolean isExplosionTarget(LivingEntity target, Entity shooter) {
        if (!target.isAlive() || !target.isAttackable() || target.isSpectator() || target == shooter
                || shooter != null && (shooter.isAlliedTo(target) || target.isAlliedTo(shooter))
                || target instanceof TamableAnimal pet && shooter != null && shooter.getUUID().equals(pet.getOwnerUUID())
                || target instanceof Player other && shooter instanceof Player owner && !owner.canHarmPlayer(other)) return false;
        return shooter instanceof LivingEntity living ? EXPLOSION_TARGETS.test(living, target)
                : new TargetSelector.AttackablePredicate().test(target);
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("TechExplosionAlpha", explosionAlpha);
        tag.putInt("TechExplosionLifetime", explosionLifetime);
        tag.putBoolean("TechExploded", exploded);
        if (explosionSeed != null) tag.putLong("TechExplosionSeed", explosionSeed);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        float alpha = tag.contains("TechExplosionAlpha", Tag.TAG_ANY_NUMERIC) ? tag.getFloat("TechExplosionAlpha") : 1;
        explosionAlpha = Float.isFinite(alpha) ? Mth.clamp(alpha, 0, 1) : 1;
        explosionLifetime = tag.contains("TechExplosionLifetime", Tag.TAG_ANY_NUMERIC)
                ? Mth.clamp(tag.getInt("TechExplosionLifetime"), 1, TechExplosionParticleOptions.MAX_LIFETIME)
                : TechExplosionParticleOptions.DEFAULT_LIFETIME;
        exploded = tag.getBoolean("TechExploded");
        explosionSeed = tag.contains("TechExplosionSeed", Tag.TAG_LONG) ? tag.getLong("TechExplosionSeed") : null;
    }

    // ========== 十字星型闪光特效 ==========
    /** 闪光剩余 tick（客户端） */
    private int flashTicks = 0;
    /** 标记是否已在发射时触发过闪光 */
    private boolean flashOnFireTriggered = false;

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide() && this.flashTicks > 0) {
            this.flashTicks--;
        }
    }

    /**
     * 获取当前闪光剩余 tick
     */
    public int getFlashTicks() {
        return flashTicks;
    }

    @Override
    public void customEffectFired() {
        if (this.level().isClientSide()) {
            if (this.getHitEntity() != null && this.flashTicks <= 0) {
                this.flashTicks = 15;
            }
            if (this.getFired() && !flashOnFireTriggered) {
                this.flashTicks = 20;
                this.flashOnFireTriggered = true;
            }
        }
    }

    @Override
    protected void playparticle() {
        // SpreadingRingParticleOptions particleOptions = new
        // SpreadingRingParticleOptions(
        // getColor(), 0.5f, 0.1f * getScale(), 20);
        // if (!this.level().isClientSide() && this.getFired()) {
        // Vec3 pos = this.position();
        // tennouboshiuzume.mods.FantasyDesire.utils.ParticleUtils.sendForceParticles((ServerLevel)
        // this.level(),
        // particleOptions, pos.x, pos.y, pos.z, 1, 0, 0,
        // 0, 0, 64.0);
        // }
    }

}
