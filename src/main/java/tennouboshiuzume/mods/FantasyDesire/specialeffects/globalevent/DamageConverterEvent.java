package tennouboshiuzume.mods.FantasyDesire.specialeffects.globalevent;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.Event.Result;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.damagesource.handlers.EternityHandler;
import tennouboshiuzume.mods.FantasyDesire.init.FDPotionEffects;

/**
 * 全局状态效果兼容监听（传送管制与模组自定义药水效果强制适用白名单）。
 * 原伤害类型替换与结算逻辑已解耦迁入 {@code damagesource/} 模块与 {@code AttackHelperDamageSourceMixin}。
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class DamageConverterEvent {

    // 终焉/传送管制：阻止传送
    @SubscribeEvent
    public static void onEntityTeleport(EntityTeleportEvent.ChorusFruit event) {
        Entity entity = event.getEntity();
        if (entity instanceof Player player && player.hasEffect(FDPotionEffects.TELEPORT_BLOCKED.get())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onEntityTeleport(EntityTeleportEvent.EnderPearl event) {
        Entity entity = event.getEntity();
        if (entity instanceof Player player && player.hasEffect(FDPotionEffects.TELEPORT_BLOCKED.get())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onEntityTeleport(EntityTeleportEvent.EnderEntity event) {
        if (event.getEntityLiving().hasEffect(FDPotionEffects.TELEPORT_BLOCKED.get())) {
            event.setCanceled(true);
        }
    }

    /** 兼容转发：清理永劫最大生命削减。 */
    public static void clearEternity(LivingEntity entity) {
        EternityHandler.clear(entity);
    }

    // 允许特定药水效果被强制赋予
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMobEffectApplicable(MobEffectEvent.Applicable event) {
        MobEffect effect = event.getEffectInstance().getEffect();
        if (effect == FDPotionEffects.ECHO_TIMER.get()
                || effect == FDPotionEffects.VOID_STRIKE.get()
                || effect == FDPotionEffects.FROST_BITE.get()
                || effect == FDPotionEffects.FROST_STORM.get()
                || effect == FDPotionEffects.TELEPORT_BLOCKED.get()
                || effect == FDPotionEffects.DIMENSION_BREAK.get()
                || effect == FDPotionEffects.IMMORTAL_SOUL.get()
                || effect == FDPotionEffects.MISSILE_LOCKED.get()
                || effect == FDPotionEffects.RAINBOW_SEVEN_EDGE.get()
                || effect == FDPotionEffects.COMET_ELYTRA.get()) {
            event.setResult(Result.ALLOW);
        }
    }
}
