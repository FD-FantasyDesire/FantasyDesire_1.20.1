package tennouboshiuzume.mods.FantasyDesire.damagesource;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.capability.EchoDamageProvider;
import tennouboshiuzume.mods.FantasyDesire.capability.IEchoDamageCap;
import tennouboshiuzume.mods.FantasyDesire.init.FDAttributes;
import tennouboshiuzume.mods.FantasyDesire.init.FDPotionEffects;
import tennouboshiuzume.mods.FantasyDesire.potioneffect.VoidStrikeEffect;
import tennouboshiuzume.mods.FantasyDesire.utils.EchoDamageHelper;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 虚空强袭与回响计时的服务端权威状态推进器。
 * <p>
 * 真实层数与倒计时存储在 {@link IEchoDamageCap} 中并由本类按活跃实体集推进，
 * 彻底穿透免疫药水效果的 Boss（如末影龙、凋灵及第三方 Boss）；同时对可受药水影响的实体继续挂载镜像
 * {@link MobEffectInstance} 以保留 HUD 图标与粒子表现。
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class VoidEchoTracker {
    private static final Set<LivingEntity> TRACKED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final ThreadLocal<Boolean> MIRROR_UPDATING = ThreadLocal.withInitial(() -> false);

    private VoidEchoTracker() {
    }

    /** 施加虚空强袭：权威写入 Capability 并同步属性，同时镜像挂载药水效果（目标免疫药水时不影响增伤与渲染）。 */
    public static void applyVoidStrike(LivingEntity target, int addStacks, int durationTicks) {
        if (target == null || target.level().isClientSide() || !target.isAlive()
                || addStacks <= 0 || durationTicks <= 0) {
            return;
        }
        IEchoDamageCap cap = target.getCapability(EchoDamageProvider.ECHO_DAMAGE).resolve().orElse(null);
        int finalStacks;
        int finalTicks;
        if (cap != null) {
            finalStacks = Math.min(VoidStrikeEffect.MAX_STACKS, cap.getVoidStrikeStacks() + addStacks);
            finalTicks = Math.max(cap.getVoidStrikeTicks(), durationTicks);
            cap.setVoidStrikeTicks(finalTicks);
            cap.setVoidStrikeStacks(finalStacks);
            TRACKED.add(target);
        } else {
            MobEffectInstance current = target.getEffect(FDPotionEffects.VOID_STRIKE.get());
            finalStacks = Math.min(VoidStrikeEffect.MAX_STACKS,
                    (current != null ? current.getAmplifier() + 1 : 0) + addStacks);
            finalTicks = durationTicks;
        }
        VoidStrikeEffect.syncStackAttribute(target, finalStacks - 1);
        MIRROR_UPDATING.set(true);
        try {
            target.forceAddEffect(new MobEffectInstance(FDPotionEffects.VOID_STRIKE.get(), finalTicks, finalStacks - 1),
                    null);
        } finally {
            MIRROR_UPDATING.remove();
        }
    }

    /** 刷新回响引爆倒计时：权威写入 Capability，并镜像挂载隐藏的 ECHO_TIMER 药水效果。 */
    public static void refreshEchoTimer(LivingEntity target, int durationTicks, @Nullable Entity attacker) {
        if (target == null || target.level().isClientSide() || !target.isAlive()) {
            return;
        }
        int ticks = Math.max(1, durationTicks);
        target.getCapability(EchoDamageProvider.ECHO_DAMAGE).ifPresent(cap -> {
            cap.setEchoTimerTicks(ticks);
            TRACKED.add(target);
        });
        MIRROR_UPDATING.set(true);
        try {
            target.forceAddEffect(new MobEffectInstance(FDPotionEffects.ECHO_TIMER.get(), ticks, 0,
                    false, false, false), attacker);
        } finally {
            MIRROR_UPDATING.remove();
        }
    }

    public static void clearVoidStrike(LivingEntity target) {
        if (target == null || target.level().isClientSide()) {
            return;
        }
        target.getCapability(EchoDamageProvider.ECHO_DAMAGE).ifPresent(cap -> {
            cap.setVoidStrikeStacks(0);
            cap.setVoidStrikeTicks(0);
        });
        AttributeInstance attr = target.getAttribute(FDAttributes.VOID_STRIKE_STACK.get());
        if (attr != null) {
            attr.removeModifier(VoidStrikeEffect.STACK_MODIFIER_UUID);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || TRACKED.isEmpty()) {
            return;
        }
        // 快照遍历：detonateSingle 会触发 hurt / 死亡 / 新状态施加，避免回调修改 TRACKED 导致 CME。
        List<LivingEntity> snapshot = new ArrayList<>(TRACKED);
        for (LivingEntity entity : snapshot) {
            if (entity == null || entity.isRemoved() || !entity.isAlive() || entity.level().isClientSide()) {
                TRACKED.remove(entity);
                continue;
            }
            IEchoDamageCap cap = entity.getCapability(EchoDamageProvider.ECHO_DAMAGE).resolve().orElse(null);
            if (cap == null) {
                TRACKED.remove(entity);
                continue;
            }

            // 1. 回响倒计时权威推进
            int echoTicks = cap.getEchoTimerTicks();
            if (echoTicks > 0) {
                echoTicks--;
                cap.setEchoTimerTicks(echoTicks);
                if (echoTicks <= 0) {
                    EchoDamageHelper.detonateSingle(entity);
                }
            }

            // 2. 虚空强袭权威推进（仅在实体仍存活时继续）
            if (!entity.isRemoved() && entity.isAlive()) {
                int voidTicks = cap.getVoidStrikeTicks();
                int voidStacks = cap.getVoidStrikeStacks();
                if (voidTicks > 0 && voidStacks > 0) {
                    voidTicks--;
                    if (voidTicks <= 0) {
                        clearVoidStrike(entity);
                    } else {
                        cap.setVoidStrikeTicks(voidTicks);
                        VoidStrikeEffect.syncStackAttribute(entity, voidStacks - 1);
                    }
                }
            }

            // 回调结束后复核当前状态，避免误删在引爆过程中刚被重新施加状态的实体。
            if (entity.isRemoved() || !entity.isAlive()
                    || (cap.getEchoTimerTicks() <= 0
                            && (cap.getVoidStrikeTicks() <= 0 || cap.getVoidStrikeStacks() <= 0))) {
                TRACKED.remove(entity);
            }
        }
    }

    /** 区块加载/重新进服时恢复已有权威状态的跟踪与客户端属性同步。 */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof LivingEntity living)) {
            return;
        }
        living.getCapability(EchoDamageProvider.ECHO_DAMAGE).ifPresent(cap -> {
            if (cap.getEchoTimerTicks() > 0 || (cap.getVoidStrikeStacks() > 0 && cap.getVoidStrikeTicks() > 0)) {
                TRACKED.add(living);
                if (cap.getVoidStrikeStacks() > 0) {
                    VoidStrikeEffect.syncStackAttribute(living, cap.getVoidStrikeStacks() - 1);
                }
            }
        });
    }

    /** 普通实体通过奶桶/净化主动移除药水效果时同步清理 Capability 状态。 */
    @SubscribeEvent
    public static void onEffectRemove(MobEffectEvent.Remove event) {
        if (MIRROR_UPDATING.get() || event.getEntity().level().isClientSide()) {
            return;
        }
        MobEffect effect = event.getEffect();
        if (effect == FDPotionEffects.VOID_STRIKE.get()) {
            clearVoidStrike(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity entity = event.getEntity();
        if (!entity.level().isClientSide()) {
            TRACKED.remove(entity);
            entity.getCapability(EchoDamageProvider.ECHO_DAMAGE).ifPresent(cap -> {
                cap.setEchoTimerTicks(0);
                cap.setVoidStrikeStacks(0);
                cap.setVoidStrikeTicks(0);
            });
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TRACKED.clear();
    }
}
