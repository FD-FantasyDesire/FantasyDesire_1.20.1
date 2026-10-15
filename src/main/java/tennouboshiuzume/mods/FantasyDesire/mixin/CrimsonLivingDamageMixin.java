package tennouboshiuzume.mods.FantasyDesire.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGarden;

/** 护甲、抗性和吸收处理后的实际生命扣除，只读记账，不改写伤害管线。 */
@Mixin(LivingEntity.class)
public abstract class CrimsonLivingDamageMixin {
    @WrapOperation(method="actuallyHurt",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;setHealth(F)V"))
    private void fantasydesire$recordHealthLoss(LivingEntity target,float health,Operation<Void> original,
                                                DamageSource source,float amount) {
        CrimsonGarden.Receipt receipt=CrimsonGarden.beforeHealthLoss(target,source);
        original.call(target,health);
        CrimsonGarden.afterHealthLoss(target,receipt);
    }
}