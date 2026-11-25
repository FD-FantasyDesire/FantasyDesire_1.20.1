package tennouboshiuzume.mods.FantasyDesire.utils;

import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.capability.concentrationrank.ConcentrationRankCapabilityProvider;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.util.AttackManager;
import mods.flammpfeil.slashblade.util.KnockBacks;
import mods.flammpfeil.slashblade.util.VectorHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDSlashEffect;
import tennouboshiuzume.mods.FantasyDesire.init.FDEntitys;

import javax.annotation.Nullable;

public class AddonSlashUtils extends AttackManager {

    private static Vec3 computeSlashPosition(LivingEntity playerIn, Vec3 centerOffset) {
        Vec3 pos = playerIn.position().add(0.0, (double) playerIn.getEyeHeight() * 0.75, 0.0)
                .add(playerIn.getLookAngle().scale(0.30000001192092896));
        if (centerOffset != null && !centerOffset.equals(Vec3.ZERO)) {
            pos = pos.add(VectorHelper.getVectorForRotation(-90.0F, playerIn.getViewYRot(0.0F)).scale(centerOffset.y))
                    .add(VectorHelper.getVectorForRotation(0.0F, playerIn.getViewYRot(0.0F) + 90.0F)
                            .scale(centerOffset.z))
                    .add(playerIn.getLookAngle().scale(centerOffset.z));
        }
        return pos;
    }

    private static void initSlashEntity(EntitySlashEffect jc, LivingEntity rankOwner, LivingEntity entityOwner,
            Vec3 pos, float roll, float yRot, float xRot, float rotationOffset, int colorCode,
            boolean mute, boolean critical, double damage, KnockBacks knockback) {
        jc.setPos(pos.x, pos.y, pos.z);
        jc.setOwner(entityOwner);
        jc.setRotationRoll(roll);
        jc.setYRot(yRot);
        jc.setXRot(xRot);
        jc.setRotationOffset(rotationOffset);
        jc.setColor(colorCode);
        jc.setMute(mute);
        jc.setIsCritical(critical);
        jc.setDamage(damage);
        jc.setKnockBack(knockback);
        if (rankOwner != null) {
            rankOwner.getCapability(ConcentrationRankCapabilityProvider.RANK_POINT)
                    .ifPresent(rank -> jc.setRank(rank.getRankLevel(rankOwner.level().getGameTime())));
        }
    }

    public static EntitySlashEffect doAddonSlash(LivingEntity playerIn, float roll, float YRot, float XRot,
            int colorCode, float rotationOffset, Vec3 centerOffset, boolean mute, boolean critical, double damage,
            KnockBacks knockback) {
        if (playerIn == null || playerIn.level().isClientSide()) {
            return null;
        }
        Vec3 pos = computeSlashPosition(playerIn, centerOffset);
        EntitySlashEffect jc = new EntitySlashEffect(SlashBlade.RegistryEvents.SlashEffect, playerIn.level());
        initSlashEntity(jc, playerIn, playerIn, pos, roll, YRot, XRot, rotationOffset,
                colorCode, mute, critical, damage, knockback);
        playerIn.level().addFreshEntity(jc);
        return jc;
    }

    public static EntitySlashEffect doAddonFDSlash(LivingEntity playerIn, float roll, float YRot, float XRot,
            int colorCode, float rotationOffset, Vec3 centerOffset, boolean mute, boolean critical, double damage,
            KnockBacks knockback, float scale, int lifetime, @Nullable String damagetype) {
        if (playerIn == null || playerIn.level().isClientSide()) {
            return null;
        }
        Vec3 pos = computeSlashPosition(playerIn, centerOffset);
        EntityFDSlashEffect jc = new EntityFDSlashEffect(FDEntitys.FDSlashEffect.get(), playerIn.level());
        initSlashEntity(jc, playerIn, playerIn, pos, roll, YRot, XRot, rotationOffset,
                colorCode, mute, critical, damage, knockback);
        jc.setLifetime(lifetime);
        jc.setScale(scale);
        jc.setCustomDamageType(damagetype);
        playerIn.level().addFreshEntity(jc);
        return jc;
    }

    public static EntitySlashEffect doAddonSlashWithEvent(LivingEntity playerIn, float roll, float YRot, float XRot,
            int colorCode, float rotationOffset, Vec3 centerOffset, boolean mute, boolean critical, double comboRatio,
            KnockBacks knockback) {
        if (playerIn == null || playerIn.level().isClientSide()) {
            return null;
        }
        ItemStack blade = playerIn.getMainHandItem();
        ISlashBladeState state = blade.getCapability(ItemSlashBlade.BLADESTATE).resolve().orElse(null);
        if (state == null) {
            return null;
        }
        SlashBladeEvent.DoSlashEvent event = new SlashBladeEvent.DoSlashEvent(
                blade, state, playerIn, roll, critical, comboRatio, knockback);
        if (MinecraftForge.EVENT_BUS.post(event)) {
            return null;
        }
        Vec3 pos = computeSlashPosition(playerIn, centerOffset);
        EntitySlashEffect jc = new EntitySlashEffect(SlashBlade.RegistryEvents.SlashEffect, playerIn.level());
        initSlashEntity(jc, playerIn, event.getUser(), pos, event.getRoll(), YRot, XRot, rotationOffset,
                colorCode, mute, event.isCritical(), event.getDamage(), event.getKnockback());
        playerIn.level().addFreshEntity(jc);
        return jc;
    }
}
