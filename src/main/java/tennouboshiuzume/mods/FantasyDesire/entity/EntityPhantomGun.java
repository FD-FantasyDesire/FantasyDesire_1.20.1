package tennouboshiuzume.mods.FantasyDesire.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.gunblade.SmartPistolSuper;

/** 枪位只承载同步与模型，不参与碰撞或伤害归属，随服务端会话销毁。 */
public class EntityPhantomGun extends Entity {
    private static final EntityDataAccessor<Integer> OWNER = SynchedEntityData.defineId(EntityPhantomGun.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SLOT = SynchedEntityData.defineId(EntityPhantomGun.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> MODE_B = SynchedEntityData.defineId(EntityPhantomGun.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> AMMO = SynchedEntityData.defineId(EntityPhantomGun.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CAPACITY = SynchedEntityData.defineId(EntityPhantomGun.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> OVERCLOCK = SynchedEntityData.defineId(EntityPhantomGun.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> SPAWN_TICK = SynchedEntityData.defineId(EntityPhantomGun.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> RELOAD_UNTIL = SynchedEntityData.defineId(EntityPhantomGun.class, EntityDataSerializers.LONG);
    public long readyAt;
    public long reloadAt;
    public int capacity;

    public EntityPhantomGun(EntityType<? extends EntityPhantomGun> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override protected void defineSynchedData() {
        entityData.define(OWNER, -1); entityData.define(SLOT, 0);
        entityData.define(MODE_B, false); entityData.define(AMMO, 0);
        entityData.define(CAPACITY, 36); entityData.define(OVERCLOCK, 0L);
        entityData.define(SPAWN_TICK, 0L); entityData.define(RELOAD_UNTIL, 0L);
    }
    public void initialize(LivingEntity owner, int slot, int ammo) {
        entityData.set(OWNER, owner.getId()); entityData.set(SLOT, slot);
        entityData.set(MODE_B, slot == 1); capacity = Math.max(1, ammo);
        entityData.set(CAPACITY, capacity); setAmmo(ammo);
        entityData.set(SPAWN_TICK, owner.level().getGameTime());
        entityData.set(RELOAD_UNTIL, 0L);
        setPos(anchor(owner, slot));
    }
    public LivingEntity owner() { return level().getEntity(entityData.get(OWNER)) instanceof LivingEntity living ? living : null; }
    public int slot() { return entityData.get(SLOT); }
    public boolean modeB() { return entityData.get(MODE_B); }
    public void flipMode() { entityData.set(MODE_B, !modeB()); }
    public int ammo() { return entityData.get(AMMO); }
    public void setAmmo(int value) { entityData.set(AMMO, Math.max(0, value)); }
    public int syncedCapacity() { return Math.max(1, entityData.get(CAPACITY)); }
    public long spawnTick() { return entityData.get(SPAWN_TICK); }
    public long reloadUntil() { return entityData.get(RELOAD_UNTIL); }
    public void setReloadUntil(long tick) { entityData.set(RELOAD_UNTIL, Math.max(0L, tick)); }
    public long overclockUntil() { return entityData.get(OVERCLOCK); }
    public void overclock(long until) { entityData.set(OVERCLOCK, until); }
    public boolean isOverclocked() { return level().getGameTime() < overclockUntil(); }
    public int color() { return slot() >= 2 ? (isOverclocked() ? 0xFF0000 : 0xFF8800) : modeB() ? 0x99FF00 : 0x00FFFF; }
    public static Vec3 anchor(LivingEntity owner, int slot) {
        double side = (slot % 2 == 0 ? 1 : -1) * (slot < 2 ? 0.85 : 0.65);
        double height = slot < 2 ? owner.getBbHeight() * 0.75 : owner.getBbHeight() + 0.35;
        return owner.position().add(new Vec3(side, height, -0.15).yRot((float) Math.toRadians(-owner.yBodyRot)));
    }
    public Vec3 muzzle(Vec3 direction) { return position().add(direction.normalize().scale(0.55)); }
    public void aim(Vec3 direction) {
        if (direction.lengthSqr() < 1e-12) return;
        setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
        setXRot((float) Math.toDegrees(Math.atan2(-direction.y, direction.horizontalDistance())));
    }
    @Override public void tick() {
        super.tick();
        LivingEntity owner = owner();
        if (!level().isClientSide() && (owner == null || !SmartPistolSuper.owns(this))) { discard(); return; }
        if (owner != null) {
            setPos(anchor(owner, slot()));
            if (level().isClientSide() && slot() < 2) aim(owner.getLookAngle());
        }
    }
    @Override public boolean canBeHitByProjectile() { return false; }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
}
