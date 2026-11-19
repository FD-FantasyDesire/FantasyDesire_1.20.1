package tennouboshiuzume.mods.FantasyDesire.entity;

import mods.flammpfeil.slashblade.capability.concentrationrank.ConcentrationRankCapabilityProvider;
import mods.flammpfeil.slashblade.entity.Projectile;
import mods.flammpfeil.slashblade.util.AttackManager;
import mods.flammpfeil.slashblade.util.KnockBacks;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import tennouboshiuzume.mods.FantasyDesire.init.FDEntitys;
import tennouboshiuzume.mods.FantasyDesire.utils.ColorUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;
import tennouboshiuzume.mods.FantasyDesire.entity.phantomsword.PhantomSwordBehaviors;
import tennouboshiuzume.mods.FantasyDesire.entity.phantomsword.RainbowStarTrackingFlight;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.PureSnowPrism.TrackingBatch;

import java.util.ArrayList;
import java.util.List;

public class EntityFDRainbowPhantomSword extends EntityFDPhantomSword {
    private static final EntityDataAccessor<Boolean> PRISM_TRACKING = SynchedEntityData.defineId(
            EntityFDRainbowPhantomSword.class, EntityDataSerializers.BOOLEAN);

    public EntityFDRainbowPhantomSword(EntityType<? extends Projectile> entityTypeIn, Level worldIn) {
        super(entityTypeIn, worldIn);
    }

    boolean bursted = false;

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(PRISM_TRACKING, false);
    }

    public void setPrismTracking(TrackingBatch batch, int slot) {
        if (batch == null || slot < 0 || slot >= batch.slots().size())
            return;
        entityData.set(PRISM_TRACKING, true);
        RainbowStarTrackingFlight flight = new RainbowStarTrackingFlight();
        flight.configure(batch.castId(), batch.batchId(), batch.candidates());
        setFlightBehavior(PhantomSwordBehaviors.RAINBOW_STAR_TRACKING, flight.save());
        if (batch.slots().get(slot) != null && level() instanceof ServerLevel server
                && server.getEntity(batch.slots().get(slot)) instanceof LivingEntity target)
            setTargetId(target.getId());
        setSeekDelay(0);
        setSeekAngle(18);
        setInaccuracy(0);
    }

    public boolean isPrismTracking() {
        return entityData.get(PRISM_TRACKING);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("PrismTracking", isPrismTracking());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(PRISM_TRACKING, tag.getBoolean("PrismTracking"));
    }

    @Override
    public void tick() {
        // 待发射期也执行目标资格校验；只使用批次候选，不读取当前超 SA 或玩家新锁定。
        if (isPrismTracking() && !getFired() && !level().isClientSide() && getHitEntity() == null && !getInGround())
            getFlightBehavior().steer(this);
        super.tick();
        if (getShooter() != null)
            makeSurePierce();
        // if (!getInGround() && (getPierce() > 0 || getHitEntity() == null))
        // playRainbowParticle();
    }

    private void playRainbowParticle() {
        if (this.level().isClientSide())
            return;
        ServerLevel sl = (ServerLevel) this.level();

        // 上一 tick 位置
        double px = this.xo;
        double py = this.yo;
        double pz = this.zo;

        // 当前 tick 位置
        double cx = this.getX();
        double cy = this.getY();
        double cz = this.getZ();

        int hexColor = getColor();
        Vector3f color = hexToVector3f(hexColor);

        DustParticleOptions dust = new DustParticleOptions(color, getScale());
        // 插值生成粒子点
        int steps = (int) getSpeed(); // 轨迹分段数量，越大越密
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            double x = Mth.lerp(t, px, cx);
            double y = Mth.lerp(t, py, cy);
            double z = Mth.lerp(t, pz, cz);

            sl.sendParticles(
                    dust,
                    x, y, z,
                    1,
                    0.25,
                    0.25,
                    0.25,
                    0.05);
        }
    }

    // 天降类技能防止被洞穴挡住
    private void makeSurePierce() {
        if (getShooter().position().y + this.getDeltaMovement().length() <= this.position().y) {
            this.setNoClip(true);
        } else {
            this.setNoClip(false);
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult entityHitResult) {
        super.onHitEntity(entityHitResult);
        if (!bursted) {
            RainbowShockwave(entityHitResult.getLocation());
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult blockraytraceresult) {
        super.onHitBlock(blockraytraceresult);
        if (!bursted) {
            RainbowShockwave(blockraytraceresult.getLocation());
        }
    }

    @Override
    public void burst() {
        super.burst();
    }

    private void RainbowShockwave(Vec3 centerPosition) {
        if (level().isClientSide() || bursted || !(getShooter() instanceof LivingEntity player))
            return;
        bursted = true;
        for (int i = 0; i < 7; i++) {
            int cl = ColorUtils.getSmoothTransitionColor(i, 7, true);
            EntityFDSlashEffect jc = new EntityFDSlashEffect(FDEntitys.FDSlashEffect.get(), player.level());
            Vec3 pos = centerPosition.add(
                    new Vec3(0, 0, jc.getBbHeight() / 2).yRot(-(float) Math.toRadians(360 / 7 * i + player.getYRot())));
            jc.setPos(pos.x, pos.y + this.getBbHeight() / 2, pos.z);
            jc.setOwner(null);
            jc.setYRot((float) 360 / 7 * i + this.getYRot());
            jc.setXRot(0);
            jc.setColor(cl);
            jc.setRotationRoll(0f);
            jc.setMute(true);
            jc.setIsCritical(false);
            jc.setDamage(0);
            jc.setKnockBack(KnockBacks.cancel);
            jc.setDisableSLevelCritParticles(true); // Disable S.Level crit particles
            if (player != null) {
                player.getCapability(ConcentrationRankCapabilityProvider.RANK_POINT).ifPresent((rank) -> {
                    jc.setRank(rank.getRankLevel(player.level().getGameTime()));
                });
            }
            player.level().addFreshEntity(jc);
        }
        List<Entity> excludeList = new ArrayList<>();
        excludeList.add(player);
        List<LivingEntity> target = FDTargetSelector.getLivingEntitiesInRadius(this, this.position(), 5.0, false,
                excludeList);
        for (LivingEntity targetEntity : target) {
            AttackManager.doMeleeAttack(player, targetEntity, true, true, 1.5f);
        }
        burst();
    }

    public static Vector3f hexToVector3f(int hexColor) {
        // 提取红绿蓝，每个0~255
        int r = (hexColor >> 16) & 0xFF;
        int g = (hexColor >> 8) & 0xFF;
        int b = hexColor & 0xFF;

        // 转换为 0~1 的浮点数
        return new Vector3f(r / 255f, g / 255f, b / 255f);
    }
}
