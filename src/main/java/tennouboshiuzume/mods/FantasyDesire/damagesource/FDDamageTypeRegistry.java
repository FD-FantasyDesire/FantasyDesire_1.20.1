package tennouboshiuzume.mods.FantasyDesire.damagesource;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.damagesource.handlers.EchoHandler;
import tennouboshiuzume.mods.FantasyDesire.damagesource.handlers.EternityHandler;
import tennouboshiuzume.mods.FantasyDesire.damagesource.handlers.ResolutionHandler;
import tennouboshiuzume.mods.FantasyDesire.damagesource.handlers.SinDamageHandlers;
import tennouboshiuzume.mods.FantasyDesire.damagesource.handlers.SustainHandlers;
import tennouboshiuzume.mods.FantasyDesire.potioneffect.VoidStrikeEffect;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 自定义伤害类型行为注册表与统一 Forge 伤害事件分发入口。
 * 将原 {@code DamageConverterEvent} 中的巨型 {@code if} 链彻底解耦为按 {@link DamageType} 路由的独立处理器。
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FDDamageTypeRegistry {
    private static final Map<ResourceKey<DamageType>, FDDamageTypeHandler> HANDLERS = new LinkedHashMap<>();

    static {
        register(FDDamageSource.RESOLUTION, new ResolutionHandler());
        register(FDDamageSource.ETERNITY, new EternityHandler());
        register(FDDamageSource.ECHO, new EchoHandler());
        register(FDDamageSource.ABSORB, SustainHandlers.ABSORB);
        register(FDDamageSource.CRIMSON_GARDEN, SustainHandlers.ABSORB);
        register(FDDamageSource.LUST, SustainHandlers.LUST);
        register(FDDamageSource.GLUTTONY, SustainHandlers.GLUTTONY);
        register(FDDamageSource.WRATH, SinDamageHandlers.WRATH);
        register(FDDamageSource.SLOTH, SinDamageHandlers.SLOTH);
        register(FDDamageSource.GLOOM, SinDamageHandlers.GLOOM);
        register(FDDamageSource.PRIDE, SinDamageHandlers.PRIDE);
        register(FDDamageSource.ENVY, SinDamageHandlers.ENVY);
        register(FDDamageSource.OMEGA, SinDamageHandlers.OMEGA);
    }

    private FDDamageTypeRegistry() {
    }

    public static void register(ResourceKey<DamageType> key, FDDamageTypeHandler handler) {
        if (key != null && handler != null) {
            HANDLERS.put(key, handler);
        }
    }

    @Nullable
    private static FDDamageTypeHandler resolve(DamageSource source) {
        return source.typeHolder().unwrapKey().map(HANDLERS::get).orElse(null);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttack(LivingAttackEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)) {
            return;
        }
        FDDamageTypeHandler handler = resolve(event.getSource());
        if (handler != null) {
            handler.onAttack(event, attacker, event.getEntity());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)) {
            return;
        }
        FDDamageTypeHandler handler = resolve(event.getSource());
        if (handler != null) {
            float updated = handler.onHurt(event, attacker, event.getEntity(), event.getAmount());
            if (Float.isFinite(updated) && updated >= 0.0F) {
                event.setAmount(updated);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide()) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)) {
            return;
        }
        float amount = event.getAmount();
        // 虚空强袭易伤：保持在 LivingDamageEvent（护甲后、回响引爆时生效）且读取穿透药水免疫的权威层数。
        int voidStrikeLayers = VoidStrikeEffect.getVoidStrikeLayers(target);
        if (voidStrikeLayers > 0 && amount > 0.0F) {
            amount *= 1.0F + voidStrikeLayers * FDConfig.VOID_STRIKE_EFFECT.damagePerLayer();
        }
        FDDamageTypeHandler handler = resolve(event.getSource());
        if (handler != null) {
            amount = handler.onDamage(event, attacker, target, amount);
        }
        if (Float.isFinite(amount) && amount >= 0.0F) {
            event.setAmount(amount);
        }
    }
}
