package tennouboshiuzume.mods.FantasyDesire.damagesource;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade.CapabilityFantasySlashBlade;
import tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade.IFantasySlashBladeState;
import tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade.ItemFantasySlashBlade;

import javax.annotation.Nullable;

/**
 * 低侵入伤害源上下文：供 {@code AttackHelperDamageSourceMixin} 在 {@code AttackHelper.attack}
 * 调用 {@code target.hurt} 的单点位置解析目标 {@link DamageSource}。
 * <p>
 * 优先级：
 * <ol>
 *   <li>显式线程局部覆盖（由 {@link #withOverride} 开启，用于技能/自定义伤害类型近战调用）。</li>
 *   <li>当原伤害源为原版默认近战（{@code playerAttack}/{@code mobAttack}）且攻击者主手为
 *       {@link ItemFantasySlashBlade} 时，自动读取其 {@code SpecialAttackEffect} 构造自定义伤害源。</li>
 *   <li>其余所有情况（含其他附属拔刀剑或其他模组已改写的自定义伤害源）原样透传。</li>
 * </ol>
 */
public final class FDDamageSourceContext {
    private static final ThreadLocal<DamageSource> OVERRIDE = new ThreadLocal<>();

    private FDDamageSourceContext() {
    }

    public static void withOverride(@Nullable DamageSource override, Runnable action) {
        if (override == null) {
            action.run();
            return;
        }
        DamageSource previous = OVERRIDE.get();
        OVERRIDE.set(override);
        try {
            action.run();
        } finally {
            if (previous == null) {
                OVERRIDE.remove();
            } else {
                OVERRIDE.set(previous);
            }
        }
    }

    public static DamageSource resolveForAttackHelper(@Nullable LivingEntity attacker, DamageSource original) {
        DamageSource explicit = OVERRIDE.get();
        if (explicit != null) {
            return explicit;
        }
        if (attacker == null || original == null) {
            return original;
        }
        // 不覆盖其他模组已主动改写过的自定义 DamageSource，仅替换原版默认近战伤害源。
        if (!original.is(DamageTypes.PLAYER_ATTACK) && !original.is(DamageTypes.MOB_ATTACK)) {
            return original;
        }
        ItemStack mainHand = attacker.getMainHandItem();
        if (!(mainHand.getItem() instanceof ItemFantasySlashBlade)) {
            return original;
        }
        IFantasySlashBladeState fdState = mainHand.getCapability(CapabilityFantasySlashBlade.FDBLADESTATE)
                .resolve().orElse(null);
        if (fdState == null) {
            return original;
        }
        String typeName = fdState.getSpecialAttackEffect();
        if (typeName == null || typeName.isBlank() || "Null".equals(typeName)) {
            return original;
        }
        ResourceKey<DamageType> key = typeName.indexOf(':') >= 0
                ? resolveKey(typeName)
                : FDDamageSource.fromString(typeName);
        if (key == null || !attacker.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).containsKey(key)) {
            return original;
        }
        return FDDamageSource.getEntityDamageSource(attacker.level(), key, attacker);
    }

    @Nullable
    private static ResourceKey<DamageType> resolveKey(String idText) {
        ResourceLocation id = ResourceLocation.tryParse(idText);
        return id == null ? null : ResourceKey.create(Registries.DAMAGE_TYPE, id);
    }
}
