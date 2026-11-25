package tennouboshiuzume.mods.FantasyDesire.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mods.flammpfeil.slashblade.util.AttackHelper;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSourceContext;

/**
 * 低侵入替换 SlashBladeResharped {@link AttackHelper#attack} 中的 {@link DamageSource} 参数，
 * 避免在 {@code DoSlashEvent} 清零原刀光并借代重打，完整保留本体连段、击退、暴击、附魔与事件链路。
 */
@Mixin(value = AttackHelper.class, remap = false)
public abstract class AttackHelperDamageSourceMixin {
    @WrapOperation(
            method = "attack",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
                    remap = true
            )
    )
    private static boolean fantasydesire$replaceAttackDamageSource(
            Entity target, DamageSource source, float amount, Operation<Boolean> original,
            LivingEntity attacker, Entity targetParam, float comboRatio) {
        DamageSource resolved = FDDamageSourceContext.resolveForAttackHelper(attacker, source);
        return original.call(target, resolved, amount);
    }
}
