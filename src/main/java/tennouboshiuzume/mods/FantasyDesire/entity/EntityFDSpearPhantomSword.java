package tennouboshiuzume.mods.FantasyDesire.entity;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import mods.flammpfeil.slashblade.ability.StunManager;
import mods.flammpfeil.slashblade.entity.Projectile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.entity.PartEntity;
import org.joml.Vector3f;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.init.FDPotionEffects;
import tennouboshiuzume.mods.FantasyDesire.particle.FlatSpreadingRingParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.utils.ParticleUtils;

import javax.annotation.Nullable;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * 幻影长枪（“长枪即为钉”三段物理状态机）：
 * <ol>
 *   <li>{@link #PHASE_DESCENDING}：高空无视地形（{@code noClip = true}）穿界追踪落下；</li>
 *   <li>{@link #PHASE_IMPALING}：命中并穿透目标后结算穿刺伤害，脱离上方实心天花板后立即恢复地形碰撞，携行压落目标；</li>
 *   <li>{@link #PHASE_PINNED}：刺入地面/墙体（或达最大携行上限）后锁死姿态，将受刺目标物理钉在锚点并施加传送管制。</li>
 * </ol>
 */
public class EntityFDSpearPhantomSword extends EntityFDPhantomSword {
    public static final byte PHASE_DESCENDING = 0;
    public static final byte PHASE_IMPALING = 1;
    public static final byte PHASE_PINNED = 2;

    /** 贯体后携行下压的最大距离（格），防止在虚空或超高空无限拖行。 */
    private static final double MAX_IMPALE_DISTANCE = 24.0D;
    /** 钉地锚点对目标的最大有效束缚半径（格）。 */
    private static final double MAX_PIN_TETHER_DISTANCE = 5.5D;
    /** 神域保存状态下的绝对安全寿命上限（tick），防止异常泄漏。 */
    private static final int SANCTUM_SAFETY_MAX_TICKS = 1200;

    private static final EntityDataAccessor<Byte> SPEAR_PHASE = SynchedEntityData.defineId(
            EntityFDSpearPhantomSword.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> PINNED_TARGET_ID = SynchedEntityData.defineId(
            EntityFDSpearPhantomSword.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Vector3f> PINNED_ANCHOR = SynchedEntityData.defineId(
            EntityFDSpearPhantomSword.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Integer> PULSE_SEQ = SynchedEntityData.defineId(
            EntityFDSpearPhantomSword.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> PRESERVED_BY_SANCTUM = SynchedEntityData.defineId(
            EntityFDSpearPhantomSword.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> PINNED_YAW = SynchedEntityData.defineId(
            EntityFDSpearPhantomSword.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PINNED_PITCH = SynchedEntityData.defineId(
            EntityFDSpearPhantomSword.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Vector3f> PINNED_POS = SynchedEntityData.defineId(
            EntityFDSpearPhantomSword.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Boolean> PINNED_POS_VALID = SynchedEntityData.defineId(
            EntityFDSpearPhantomSword.class, EntityDataSerializers.BOOLEAN);

    // ========== 客户端十字星闪与钉地插值同步状态 ==========
    private int flashTicks = 0;
    private boolean flashOnFireTriggered = false;
    private int lastSeenPulseSeq = 0;
    private boolean clientPinnedInitialized = false;

    // ========== 服务端贯体与钉地权威状态 ==========
    @Nullable
    private UUID pinnedTargetUUID;
    @Nullable
    private Vec3 impaleOrigin;
    private Vec3 impaleDirection = new Vec3(0.0D, -1.0D, 0.0D);
    private int pinDurationTicks = 50;
    private int sanctumPreservedAge = 0;
    private int ticksSincePinned = 0;
    @Nullable
    private BiConsumer<EntityFDSpearPhantomSword, LivingEntity> impaleCallback;
    @Nullable
    private String debugSourceLabel;

    public EntityFDSpearPhantomSword(EntityType<? extends Projectile> entityTypeIn, Level worldIn) {
        super(entityTypeIn, worldIn);
    }

    public void setDebugSourceLabel(@Nullable String label) {
        this.debugSourceLabel = label;
    }

    @Nullable
    public String getDebugSourceLabel() {
        return this.debugSourceLabel;
    }

    /** 注册服务端贯体命中一次性回调（用于尘封天命神域在长枪实际刺穿目标时登记钉层与接管保存）。 */
    public void setImpaleCallback(@Nullable BiConsumer<EntityFDSpearPhantomSword, LivingEntity> callback) {
        this.impaleCallback = callback;
    }

    /** 终幕前两拍无形重锤敲击：将已钉地的长枪沿自身枪轴进一步向地面深楔并激发十字星闪。 */
    public void hammerDeeper(double extraBlocks) {
        if (this.level().isClientSide() || !isPinned()) {
            return;
        }
        double step = Double.isFinite(extraBlocks) ? Mth.clamp(extraBlocks, 0.0D, 1.5D) : 0.0D;
        if (step > 0.0D) {
            Vec3 next = this.position().add(this.impaleDirection.scale(step));
            this.setPos(next.x, next.y, next.z);
            this.entityData.set(PINNED_POS, next.toVector3f());
            this.entityData.set(PINNED_POS_VALID, true);
            this.hasImpulse = true;
        }
        triggerResonancePulse();
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(SPEAR_PHASE, PHASE_DESCENDING);
        this.entityData.define(PINNED_TARGET_ID, -1);
        this.entityData.define(PINNED_ANCHOR, new Vector3f());
        this.entityData.define(PULSE_SEQ, 0);
        this.entityData.define(PRESERVED_BY_SANCTUM, false);
        this.entityData.define(PINNED_YAW, 0.0F);
        this.entityData.define(PINNED_PITCH, -75.0F);
        this.entityData.define(PINNED_POS, new Vector3f());
        this.entityData.define(PINNED_POS_VALID, false);
    }

    public byte getSpearPhase() {
        return this.entityData.get(SPEAR_PHASE);
    }

    public boolean isPinned() {
        return getSpearPhase() == PHASE_PINNED;
    }

    public boolean isPreservedBySanctum() {
        return this.entityData.get(PRESERVED_BY_SANCTUM);
    }

    public void setPreservedBySanctum(boolean preserved) {
        this.entityData.set(PRESERVED_BY_SANCTUM, preserved);
        if (preserved) {
            this.sanctumPreservedAge = 0;
        }
    }

    public void setPinDurationTicks(int ticks) {
        this.pinDurationTicks = Math.max(1, ticks);
        this.setGroundLifespan(this.pinDurationTicks);
    }

    public int getPinDurationTicks() {
        return this.pinDurationTicks;
    }

    @Nullable
    public UUID getPinnedTargetUUID() {
        return this.pinnedTargetUUID;
    }

    /** 触发一次十字星闪脉冲（供命中、钉地及超 SA 保存震爆/终幕深楔共鸣调用）。 */
    public void triggerResonancePulse() {
        if (!this.level().isClientSide()) {
            this.entityData.set(PULSE_SEQ, this.entityData.get(PULSE_SEQ) + 1);
        }
    }

    public int getFlashTicks() {
        return this.flashTicks;
    }

    @Override
    public ResourceLocation getModelLoc() {
        return FantasyDesire.prefix("models/util/spear.obj");
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (!this.level().isClientSide()) {
            return;
        }
        if (PULSE_SEQ.equals(key)) {
            int seq = this.entityData.get(PULSE_SEQ);
            if (seq != this.lastSeenPulseSeq) {
                this.lastSeenPulseSeq = seq;
                this.flashTicks = 18;
            }
        }
        if ((SPEAR_PHASE.equals(key) || PINNED_POS.equals(key) || PINNED_POS_VALID.equals(key)
                || PINNED_YAW.equals(key) || PINNED_PITCH.equals(key)) && isPinned()) {
            applyLockedPinnedTransform(!this.clientPinnedInitialized);
            this.clientPinnedInitialized = true;
        }
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int increments, boolean teleport) {
        if (isPinned()) {
            applyLockedPinnedTransform(false);
            return;
        }
        super.lerpTo(x, y, z, yaw, pitch, increments, teleport);
    }

    @Override
    public void burst() {
        // 幻影长枪的碎裂与回收统一由服务端权威驱动（通过实体移除包、音效包、粒子包同步），
        // 禁止客户端在预测碰撞或回退拉高锚点时因 noCollision 误判而提前本地删除实体。
        if (this.level().isClientSide()) {
            return;
        }
        super.burst();
    }

    @Override
    public void tick() {
        // 已钉入地面后独立接管双端位置、姿态与寿命：
        // 1. 避免父类 flyticking() 因枪身回退锚点悬于碰撞箱上方而误判“插入方块被破坏”触发 burst()；
        // 2. 避免零速度下 atan2(0,0) 重置插地俯仰角。
        if (isPinned()) {
            this.baseTick();
            if (this.isRemoved()) {
                return;
            }
            applyLockedPinnedTransform(this.level().isClientSide() && !this.clientPinnedInitialized);
            if (this.level().isClientSide()) {
                this.clientPinnedInitialized = true;
                if (this.flashTicks > 0) {
                    this.flashTicks--;
                }
                return;
            }
            if (this.getShooter() == null || !this.getShooter().isAlive()) {
                if (this.tickCount > 20) {
                    this.discard();
                }
                return;
            }
            resolvePendingPinnedTarget();
            tickPinnedServer();
            return;
        }

        Vec3 preTickPos = this.position();
        byte preTickPhase = getSpearPhase();

        super.tick();
        if (this.isRemoved()) {
            return;
        }

        if (this.level().isClientSide()) {
            if (this.getFired() && !this.flashOnFireTriggered) {
                this.flashTicks = 20;
                this.flashOnFireTriggered = true;
            }
            if (this.flashTicks > 0) {
                this.flashTicks--;
            }
            return;
        }

        resolvePendingPinnedTarget();

        // 若本 tick 内 super.tick() 已通过 onHitBlock 进入 PHASE_PINNED，立即覆写 flyticking 尾部的零速旋转污染。
        if (isPinned()) {
            applyLockedPinnedTransform(true);
            return;
        }

        byte phase = getSpearPhase();

        // 兜底防穿地：在穿透贴地目标的同一 tick 子步内，父类 flyticking 的局部 disallowedHitBlock 可能仍为旧值 true，
        // 或在下一子步直接 setInGround(true) 跳过 onHitBlock；此处对本帧已恢复碰撞的位移段补做方块射线检测。
        if (!this.isNoClip()) {
            Vec3 segStart = (preTickPhase == PHASE_DESCENDING && phase == PHASE_IMPALING && this.impaleOrigin != null)
                    ? this.impaleOrigin
                    : preTickPos;
            Vec3 segEnd = this.position();
            if (segStart.distanceToSqr(segEnd) > 1.0E-6D) {
                BlockHitResult tunnelHit = this.level().clip(new ClipContext(
                        segStart, segEnd, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
                if (tunnelHit.getType() == HitResult.Type.BLOCK) {
                    enterPinnedState(tunnelHit.getLocation(), true);
                    return;
                }
            }
            if (this.getInGround()) {
                enterPinnedState(segEnd, true);
                return;
            }
        }

        if (phase == PHASE_DESCENDING && this.getFired()) {
            // 若原锁定目标在命中前已死亡或失效，一旦长枪离开上方实心障碍则恢复地形碰撞，使其自然插地而非穿地消失。
            LivingEntity target = this.getTargetEntity();
            if ((target == null || !target.isAlive()) && this.tickCount > this.getDelayTicks() + 6
                    && !isPointInsideSolidBlock(this.position())) {
                this.setNoClip(false);
            }
        } else if (phase == PHASE_IMPALING) {
            tickImpalingServer();
        }
    }

    @Override
    public void customEffectFired() {
        // 已废除旧版命中后每 tick 在外围随机刷 0.2 缩放小魂剑的行为；闪光与物理钉地由本类统一管理。
    }

    @Override
    protected void applyDamage(Entity targetEntity, DamageSource damagesource, float damageValue, Entity shooter,
            int fireTime) {
        Entity resolved = targetEntity instanceof PartEntity<?> part ? part.getParent() : targetEntity;
        recordAlreadyHit(targetEntity.getId());
        if (resolved != null) {
            recordAlreadyHit(resolved.getId());
        }

        if (!this.level().isClientSide()) {
            tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.chikeflare.ChikeFlareDamageLog
                    .logSpearImpact(this, targetEntity, damageValue);
        }
        boolean hurtAccepted = doHurt(targetEntity, damagesource, damageValue);
        if (hurtAccepted) {
            if (resolved instanceof LivingEntity targetLiving) {
                StunManager.setStun(targetLiving);
                if (!this.level().isClientSide() && shooter instanceof LivingEntity livingShooter) {
                    EnchantmentHelper.doPostHurtEffects(targetLiving, livingShooter);
                    EnchantmentHelper.doPostDamageEffects(livingShooter, targetLiving);
                }
                this.affectEntity(targetLiving, this.getPotionEffects(), 1.0D);
                if (shooter != null && targetLiving != shooter && targetLiving instanceof Player
                        && shooter instanceof ServerPlayer serverPlayer) {
                    serverPlayer.playNotifySound(this.getHitEntityPlayerSound(), SoundSource.PLAYERS, 0.18F, 0.45F);
                }
            }
            this.playSound(this.getHitEntitySound(), 1.0F, 1.2F / (this.random.nextFloat() * 0.2F + 0.9F));
        } else {
            targetEntity.setRemainingFireTicks(fireTime);
        }

        // 无论本次伤害是否直接击杀目标，长枪都不悬停在半空或碎裂，而是穿透目标恢复地形碰撞向地面钉落。
        if (!this.level().isClientSide() && getSpearPhase() == PHASE_DESCENDING) {
            enterImpalingState(resolved instanceof LivingEntity living ? living : null);
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        if (this.level().isClientSide()) {
            // 客户端不写父类 inGround，交由服务端计算回退锚点并通过 PINNED_POS 权威同步。
            this.setDeltaMovement(Vec3.ZERO);
            return;
        }
        super.onHitBlock(hit);
        if (getSpearPhase() != PHASE_PINNED) {
            enterPinnedState(hit.getLocation(), true);
        }
    }

    private void enterImpalingState(@Nullable LivingEntity hitTarget) {
        this.entityData.set(SPEAR_PHASE, PHASE_IMPALING);
        this.impaleOrigin = this.position();

        Vec3 dir = this.getDeltaMovement();
        if (dir.lengthSqr() < 1.0E-6D) {
            dir = Vec3.directionFromRotation(-this.getXRot(), -this.getYRot());
        }
        dir = dir.normalize();
        // 保底具备充足向下分量，确保穿透后必定朝地面/斜下方钉入而非平飞上扬。
        if (dir.y > -0.55D) {
            dir = new Vec3(dir.x, -Math.max(0.75D, Math.abs(dir.y)), dir.z).normalize();
        }
        this.impaleDirection = dir;

        // 停止追踪转向，沿贯体枪轴直线突刺入地。
        this.setMovingMode(MovingMode.NORMAL);
        float impaleSpeed = Math.max(this.getSpeed(), 4.0F);
        Vec3 newVel = dir.scale(impaleSpeed);
        this.setDeltaMovement(newVel);
        syncPoseToDirection(dir);

        if (hitTarget != null && hitTarget.isAlive()) {
            this.pinnedTargetUUID = hitTarget.getUUID();
            this.entityData.set(PINNED_TARGET_ID, hitTarget.getId());
            applyTeleportBlock(hitTarget, 20);
        }
        triggerResonancePulse();

        if (this.impaleCallback != null && hitTarget != null) {
            BiConsumer<EntityFDSpearPhantomSword, LivingEntity> cb = this.impaleCallback;
            this.impaleCallback = null;
            cb.accept(this, hitTarget);
        }

        // 若接触点已不在上方天花板实心碰撞箱内，当场恢复地形碰撞；否则在脱离天花板的第一帧恢复。
        if (!isPointInsideSolidBlock(this.position())) {
            this.setNoClip(false);
        }
    }

    private void tickImpalingServer() {
        if (this.isNoClip() && !isPointInsideSolidBlock(this.position())) {
            this.setNoClip(false);
        }

        // 保持直线下刺速度，防止水中阻力或重力改向偏离枪轴。
        float impaleSpeed = Math.max(this.getSpeed(), 4.0F);
        this.setDeltaMovement(this.impaleDirection.scale(impaleSpeed));
        syncPoseToDirection(this.impaleDirection);

        LivingEntity pinned = getPinnedLivingTarget();
        if (pinned != null && pinned.isAlive()) {
            dragTargetAlongSpear(pinned);
            applyTeleportBlock(pinned, 15);
        }

        Vec3 origin = this.impaleOrigin != null ? this.impaleOrigin : this.position();
        boolean exceededDistance = this.position().distanceToSqr(origin) >= MAX_IMPALE_DISTANCE * MAX_IMPALE_DISTANCE;
        boolean nearVoidFloor = this.getY() <= this.level().getMinBuildHeight() + 2.5D;
        if (exceededDistance || nearVoidFloor) {
            enterPinnedState(this.position(), false);
        }
    }

    private void enterPinnedState(Vec3 impactPos, boolean hitSolidBlock) {
        this.entityData.set(SPEAR_PHASE, PHASE_PINNED);
        this.setNoClip(false);
        this.setInGround(true);
        this.setHasTail(false);
        this.setDeltaMovement(Vec3.ZERO);
        this.setGroundLifespan(this.pinDurationTicks);
        this.ticksSincePinned = 0;

        // spear.obj 枪尖在 +120（0.90×scale 格），回退 0.25×scale 使枪尖大半深埋入地、十字枪锷与枪杆完整露于地表。
        double pullback = hitSolidBlock ? 0.25D * Math.max(0.5F, this.getScale()) : 0.0D;
        Vec3 spearOrigin = impactPos.subtract(this.impaleDirection.scale(pullback));
        this.setPos(spearOrigin.x, spearOrigin.y, spearOrigin.z);
        this.xo = spearOrigin.x;
        this.yo = spearOrigin.y;
        this.zo = spearOrigin.z;
        syncPoseToDirection(this.impaleDirection);
        this.entityData.set(PINNED_POS, spearOrigin.toVector3f());
        this.entityData.set(PINNED_POS_VALID, true);
        this.entityData.set(PINNED_YAW, this.getYRot());
        this.entityData.set(PINNED_PITCH, this.getXRot());
        this.hasImpulse = true;

        Vec3 anchor = computeSafeEntityAnchor(impactPos);
        this.entityData.set(PINNED_ANCHOR, anchor.toVector3f());

        LivingEntity pinned = getPinnedLivingTarget();
        if (pinned != null && pinned.isAlive()) {
            restrainTargetAtAnchor(pinned, anchor, true);
            applyTeleportBlock(pinned, 15);
        }

        triggerResonancePulse();
        this.playSound(SoundEvents.TRIDENT_HIT_GROUND, 1.1F, 0.85F + this.random.nextFloat() * 0.15F);
        this.playSound(SoundEvents.ANVIL_LAND, 0.35F, 1.65F);

        if (this.level() instanceof ServerLevel serverLevel) {
            int ringColor = this.getColor() != 0 ? (this.getColor() & 0xFFFFFF) : 0xFFFF00;
            FlatSpreadingRingParticleOptions ring = new FlatSpreadingRingParticleOptions(
                    ringColor, Math.max(2.0F, 1.4F * this.getScale()), 0.45F, 12);
            ParticleUtils.sendForceParticles(serverLevel, ring,
                    impactPos.x, impactPos.y + 0.06D, impactPos.z, 1, 0, 0, 0, 0, 64.0D);
        }
    }

    private void tickPinnedServer() {
        this.setDeltaMovement(Vec3.ZERO);
        this.ticksSincePinned++;
        // 入地残影消退后关闭飞行拖尾同步，减少静止长枪的冗余渲染开销。
        if (this.ticksSincePinned == 8 && this.getHasTail()) {
            this.setHasTail(false);
        }

        LivingEntity pinned = getPinnedLivingTarget();
        if (pinned != null && pinned.isAlive() && pinned.level() == this.level()) {
            Vec3 anchor = new Vec3(this.entityData.get(PINNED_ANCHOR));
            if (pinned.position().distanceToSqr(anchor) <= MAX_PIN_TETHER_DISTANCE * MAX_PIN_TETHER_DISTANCE) {
                restrainTargetAtAnchor(pinned, anchor, false);
                applyTeleportBlock(pinned, 12);
            } else {
                clearPinnedTarget();
            }
        } else if (this.pinnedTargetUUID != null && (pinned == null || !pinned.isAlive())) {
            clearPinnedTarget();
        }

        if (isPreservedBySanctum()) {
            this.sanctumPreservedAge++;
            if (this.sanctumPreservedAge >= SANCTUM_SAFETY_MAX_TICKS) {
                this.setPreservedBySanctum(false);
                this.burst();
            }
            return;
        }

        if (this.ticksSincePinned >= this.pinDurationTicks) {
            this.burst();
        }
    }

    private void dragTargetAlongSpear(LivingEntity target) {
        double kbResist = getKnockbackResistance(target);
        if (kbResist >= 1.0D) {
            return;
        }
        double strength = Mth.clamp(1.0D - 0.55D * kbResist, 0.25D, 1.0D);
        Vec3 desiredPos = this.position().subtract(0.0D, target.getBbHeight() * 0.45D, 0.0D);
        Vec3 delta = desiredPos.subtract(target.position()).scale(strength);
        // 单 tick 位移幅度保护，通过 move 遵守世界方块碰撞箱，绝不将生物卡入墙内。
        if (delta.lengthSqr() > 16.0D) {
            delta = delta.normalize().scale(4.0D);
        }
        target.move(MoverType.SELF, delta);
        Vec3 motion = target.getDeltaMovement();
        target.setDeltaMovement(motion.x * 0.2D, Math.min(0.0D, motion.y * 0.2D), motion.z * 0.2D);
        target.fallDistance = 0.0F;
        if (target instanceof ServerPlayer) {
            target.hurtMarked = true;
        }
    }

    private void restrainTargetAtAnchor(LivingEntity target, Vec3 anchor, boolean initialSnap) {
        double kbResist = getKnockbackResistance(target);
        double factor = Mth.clamp(1.0D - 0.5D * kbResist, 0.3D, 1.0D);
        Vec3 current = target.position();
        Vec3 diff = anchor.subtract(current);
        double pullScale = initialSnap ? 0.65D * factor : 0.38D * factor;
        Vec3 pull = new Vec3(diff.x * pullScale, diff.y > 0.05D ? 0.0D : diff.y * pullScale, diff.z * pullScale);
        if (pull.lengthSqr() > 1.0E-5D && pull.lengthSqr() <= 9.0D) {
            target.move(MoverType.SELF, pull);
        }
        Vec3 vel = target.getDeltaMovement();
        double damp = 1.0D - 0.82D * factor;
        target.setDeltaMovement(vel.x * damp, Math.min(0.0D, vel.y), vel.z * damp);
        if (target instanceof ServerPlayer && (initialSnap || vel.lengthSqr() > 0.04D)) {
            target.hurtMarked = true;
        }
    }

    private Vec3 computeSafeEntityAnchor(Vec3 impactPos) {
        BlockPos pos = BlockPos.containing(impactPos);
        BlockState state = this.level().getBlockState(pos);
        if (!state.isAir()) {
            VoxelShape shape = state.getCollisionShape(this.level(), pos);
            if (!shape.isEmpty()) {
                double topY = pos.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                if (topY >= impactPos.y - 0.2D && topY <= impactPos.y + 1.1D) {
                    return new Vec3(impactPos.x, topY, impactPos.z);
                }
            }
        }
        return impactPos;
    }

    private boolean isPointInsideSolidBlock(Vec3 point) {
        BlockPos pos = BlockPos.containing(point);
        if (!this.level().isLoaded(pos)) {
            return false;
        }
        BlockState state = this.level().getBlockState(pos);
        if (state.isAir()) {
            return false;
        }
        VoxelShape shape = state.getCollisionShape(this.level(), pos);
        if (shape.isEmpty()) {
            return false;
        }
        for (AABB box : shape.toAabbs()) {
            if (box.move(pos).inflate(0.02D).contains(point)) {
                return true;
            }
        }
        return false;
    }

    private void applyLockedPinnedTransform(boolean snapOldPos) {
        if (this.entityData.get(PINNED_POS_VALID)) {
            Vector3f p = this.entityData.get(PINNED_POS);
            if (p.isFinite()) {
                this.setPos(p.x(), p.y(), p.z());
                if (snapOldPos) {
                    this.xo = p.x();
                    this.yo = p.y();
                    this.zo = p.z();
                }
            }
        }
        float lockedYaw = this.entityData.get(PINNED_YAW);
        float lockedPitch = this.entityData.get(PINNED_PITCH);
        this.setDeltaMovement(Vec3.ZERO);
        this.setYRot(lockedYaw);
        this.setXRot(lockedPitch);
        this.yRotO = lockedYaw;
        this.xRotO = lockedPitch;
    }

    private void syncPoseToDirection(Vec3 dir) {
        float horizontal = Mth.sqrt((float) dir.horizontalDistanceSqr());
        float yaw = (float) (Mth.atan2(dir.x, dir.z) * (180.0D / Math.PI));
        float pitch = (float) (Mth.atan2(dir.y, horizontal) * (180.0D / Math.PI));
        this.setYRot(yaw);
        this.setXRot(pitch);
        this.yRotO = yaw;
        this.xRotO = pitch;
    }

    private void recordAlreadyHit(int entityId) {
        IntOpenHashSet hits = this.getAlreadyHits();
        if (hits == null) {
            hits = new IntOpenHashSet(4);
            this.setAlreadyHits(hits);
        }
        hits.add(entityId);
    }

    private void applyTeleportBlock(LivingEntity target, int durationTicks) {
        if (FDPotionEffects.TELEPORT_BLOCKED.isPresent()) {
            target.addEffect(new MobEffectInstance(
                    FDPotionEffects.TELEPORT_BLOCKED.get(), durationTicks, 0, false, false, true));
        }
    }

    private static double getKnockbackResistance(LivingEntity entity) {
        var attr = entity.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        return attr != null ? Mth.clamp(attr.getValue(), 0.0D, 1.0D) : 0.0D;
    }

    private void resolvePendingPinnedTarget() {
        if (this.pinnedTargetUUID != null && this.entityData.get(PINNED_TARGET_ID) == -1
                && this.level() instanceof ServerLevel serverLevel) {
            Entity found = serverLevel.getEntity(this.pinnedTargetUUID);
            if (found instanceof LivingEntity living && living.isAlive()) {
                this.entityData.set(PINNED_TARGET_ID, living.getId());
            }
        }
    }

    @Nullable
    public LivingEntity getPinnedLivingTarget() {
        int id = this.entityData.get(PINNED_TARGET_ID);
        if (id != -1 && this.level().getEntity(id) instanceof LivingEntity living) {
            return living;
        }
        if (this.pinnedTargetUUID != null && this.level() instanceof ServerLevel serverLevel
                && serverLevel.getEntity(this.pinnedTargetUUID) instanceof LivingEntity living) {
            this.entityData.set(PINNED_TARGET_ID, living.getId());
            return living;
        }
        return null;
    }

    public void clearPinnedTarget() {
        this.pinnedTargetUUID = null;
        this.entityData.set(PINNED_TARGET_ID, -1);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putByte("SpearPhase", getSpearPhase());
        tag.putInt("PinDurationTicks", this.pinDurationTicks);
        tag.putBoolean("PreservedBySanctum", isPreservedBySanctum());
        tag.putInt("SanctumPreservedAge", this.sanctumPreservedAge);
        if (this.pinnedTargetUUID != null) {
            tag.putUUID("PinnedTargetUUID", this.pinnedTargetUUID);
        }
        Vector3f anchor = this.entityData.get(PINNED_ANCHOR);
        CompoundTag anchorTag = new CompoundTag();
        anchorTag.putFloat("X", anchor.x());
        anchorTag.putFloat("Y", anchor.y());
        anchorTag.putFloat("Z", anchor.z());
        tag.put("PinnedAnchor", anchorTag);
        CompoundTag dirTag = new CompoundTag();
        dirTag.putDouble("X", this.impaleDirection.x);
        dirTag.putDouble("Y", this.impaleDirection.y);
        dirTag.putDouble("Z", this.impaleDirection.z);
        tag.put("ImpaleDirection", dirTag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("SpearPhase", Tag.TAG_ANY_NUMERIC)) {
            byte p = tag.getByte("SpearPhase");
            this.entityData.set(SPEAR_PHASE, (p >= PHASE_DESCENDING && p <= PHASE_PINNED) ? p : PHASE_DESCENDING);
        }
        if (tag.contains("PinDurationTicks", Tag.TAG_ANY_NUMERIC)) {
            this.pinDurationTicks = Math.max(1, tag.getInt("PinDurationTicks"));
        }
        if (tag.contains("PreservedBySanctum", Tag.TAG_ANY_NUMERIC)) {
            this.entityData.set(PRESERVED_BY_SANCTUM, tag.getBoolean("PreservedBySanctum"));
        }
        this.sanctumPreservedAge = tag.contains("SanctumPreservedAge", Tag.TAG_ANY_NUMERIC)
                ? Math.max(0, tag.getInt("SanctumPreservedAge"))
                : 0;
        this.pinnedTargetUUID = tag.hasUUID("PinnedTargetUUID") ? tag.getUUID("PinnedTargetUUID") : null;
        this.entityData.set(PINNED_TARGET_ID, -1);
        if (tag.contains("PinnedAnchor", Tag.TAG_COMPOUND)) {
            CompoundTag a = tag.getCompound("PinnedAnchor");
            Vector3f v = new Vector3f(a.getFloat("X"), a.getFloat("Y"), a.getFloat("Z"));
            if (v.isFinite()) {
                this.entityData.set(PINNED_ANCHOR, v);
            }
        }
        if (tag.contains("ImpaleDirection", Tag.TAG_COMPOUND)) {
            CompoundTag d = tag.getCompound("ImpaleDirection");
            Vec3 vec = new Vec3(d.getDouble("X"), d.getDouble("Y"), d.getDouble("Z"));
            if (Double.isFinite(vec.x) && Double.isFinite(vec.y) && Double.isFinite(vec.z) && vec.lengthSqr() > 1.0E-6D) {
                this.impaleDirection = vec.normalize();
            }
        }
        if (isPinned()) {
            this.entityData.set(PINNED_POS, this.position().toVector3f());
            this.entityData.set(PINNED_POS_VALID, true);
            syncPoseToDirection(this.impaleDirection);
            this.entityData.set(PINNED_YAW, this.getYRot());
            this.entityData.set(PINNED_PITCH, this.getXRot());
        }
    }
}
