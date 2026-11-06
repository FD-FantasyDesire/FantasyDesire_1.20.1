package tennouboshiuzume.mods.FantasyDesire.slasharts;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDRainbowPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.init.FDEntitys;
import tennouboshiuzume.mods.FantasyDesire.init.FDPotionEffects;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.ColorUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDDamageCalculator;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.PureSnowPrism;

import java.util.Random;

public class RainbowStar {
    private static final int SWORD_COUNT = 21;
    // 数值来自 FDConfig（服务端同步配置），使用处实时读取
    private static final FDConfig.RainbowStar RAINBOW_STAR = FDConfig.RAINBOW_STAR;
    private static final FDConfig.RainbowSevenEdge RAINBOW_SEVEN_EDGE = FDConfig.RAINBOW_SEVEN_EDGE;

    public static boolean AntiNTR(LivingEntity entity) {
        return CapabilityUtils.SEConditionMatcher.of(entity)
                .requireTranslation("item.fantasydesire.pure_snow")
                .match() != null;
    }

    public static void RainbowStar(LivingEntity player, ItemStack blade) {
        if (blade.getItem() instanceof ItemSlashBlade) {
            ISlashBladeState state = CapabilityUtils.getBladeState(blade);
            if (state.getTranslationKey().equals("item.fantasydesire.pure_snow")) {
                if (player.level().isClientSide())
                    return;
                if (!(player instanceof Player))
                    return;
                // 普通与联动批次共用施放时的半倍完整基准。
                float magicDamage = FDDamageCalculator.calculate(player, 0.5D);
                Random random = new Random();

                // 检查玩家是否潜行
                boolean isSneaking = player.isShiftKeyDown();
                // 模式在服务端实际接受并生成这批 21 剑时确定，之后与超 SA 转火/到期独立。
                PureSnowPrism.TrackingBatch tracking = PureSnowPrism.snapshotForStar(player);

                for (int i = 0; i < SWORD_COUNT; i++) {
                    float yaw, pitch;
                    Vec3 pos;

                    if (tracking != null) {
                        pos = player.position().add(random.nextGaussian() * 3, 24 + random.nextGaussian() * 3,
                                random.nextGaussian() * 3);
                        net.minecraft.world.entity.Entity target = ((net.minecraft.server.level.ServerLevel) player.level())
                                .getEntity(tracking.slots().get(i / 3));
                        Vec3 destination = target == null ? player.getEyePosition() : target.getBoundingBox().getCenter();
                        Vec3 direction = destination.subtract(pos).normalize();
                        // WORLD 待命绑定会把存储角度取反后写入实体旋转；这里存储其逆向角度，
                        // 让首 tick 和真正发射都沿生成点指向锁定目标，而不是翻到相反象限。
                        yaw = (float) -Math.toDegrees(Math.atan2(direction.x, direction.z));
                        pitch = (float) -Math.toDegrees(Math.atan2(direction.y, direction.horizontalDistance()));
                    } else if (!isSneaking) {
                        // 非潜行时朝视线落点周围的水平圆盘采样点发射。
                        Vec3 lookVec = player.getLookAngle();
                        Vec3 playerPos = player.position();

                        // 使用射线追踪找到第一个方块落点
                        Vec3 rayStart = playerPos.add(0, player.getEyeHeight(), 0);
                        Vec3 rayEnd = rayStart.add(lookVec.scale(32.0)); // 射线追踪最多32格
                        BlockHitResult rayResult = player.level().clip(new ClipContext(rayStart, rayEnd,
                                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));

                        // 如果找到落点则使用落点，否则使用射线终点
                        Vec3 targetPoint = rayResult.getType() == HitResult.Type.BLOCK ? rayResult.getLocation()
                                : rayEnd;

                        // 水平半径十格圆盘内按面积均匀采样。
                        double angle = random.nextDouble() * Math.PI * 2.0;
                        double radius = 10.0 * Math.sqrt(random.nextDouble());
                        double offsetX = Math.cos(angle) * radius;
                        double offsetZ = Math.sin(angle) * radius;
                        targetPoint = targetPoint.add(offsetX, 0, offsetZ); // 保持Y高度不变

                        // 计算从原始生成点到新目标点的方向
                        Vec3 originalSpawnPos = playerPos.add(new Vec3(0, 24, 0));
                        pos = originalSpawnPos.add(random.nextGaussian() * 3, random.nextGaussian() * 3,
                                random.nextGaussian() * 3);
                        Vec3 directionToTarget = targetPoint.subtract(pos).normalize();

                        // 计算朝向新目标的偏航角和俯仰角
                        yaw = (float) -Math.toDegrees(Math.atan2(directionToTarget.x, directionToTarget.z));
                        double horizontalDistance = Math.sqrt(
                                directionToTarget.x * directionToTarget.x + directionToTarget.z * directionToTarget.z);
                        pitch = (float) -Math.toDegrees(Math.atan2(directionToTarget.y, horizontalDistance));

                        // 已按圆盘采样目标点，不再追加角度散射。
                    } else {
                        // 潜行时的原始逻辑
                        yaw = (float) random.nextInt(360);
                        pitch = 90 + (float) random.nextGaussian() * 3;
                        Vec3 originalPos = player.position().add(new Vec3(0, 32, 0));
                        pos = originalPos.add(
                                new Vec3(random.nextGaussian() * 3, random.nextGaussian() * 3,
                                        random.nextGaussian() * 3));
                    }

                    EntityFDRainbowPhantomSword ss = new EntityFDRainbowPhantomSword(
                            FDEntitys.FDRainbowPhantomSword.get(), player.level());
                    ss.setDelay(200);
                    ss.setPos(pos);
                    ss.setDelayTicks(5 + i);
                    ss.setStandbyMode(EntityFDPhantomSword.StandbyMode.WORLD);
                    ss.setStandbyYawPitch(yaw, pitch);
                    if (tracking != null || !isSneaking) {
                        // 瞄准分支的 WORLD 绑定会把待命角度取反；先设为真实目标方向。
                        ss.setYRot(-yaw);
                        ss.setXRot(-pitch);
                    } else {
                        ss.setYRot(yaw);
                        ss.setXRot(pitch);
                    }
                    ss.setColor(ColorUtils.getSmoothTransitionColor(i, SWORD_COUNT, true));
                    ss.setCalculatedDamage(magicDamage);
                    ss.setRoll(random.nextInt(360));
                    ss.setScale(2f);
                    ss.setSpeed(RAINBOW_STAR.speed());
                    ss.setHasTail(true);
                    ss.setOwner(player);
                    if (tracking != null) ss.setPrismTracking(tracking, i / 3);
                    player.level().addFreshEntity(ss);
                }
                player.addEffect(new MobEffectInstance(FDPotionEffects.RAINBOW_SEVEN_EDGE.get(),
                        RAINBOW_SEVEN_EDGE.castDuration(), 0));
            }
        }
    }
}
