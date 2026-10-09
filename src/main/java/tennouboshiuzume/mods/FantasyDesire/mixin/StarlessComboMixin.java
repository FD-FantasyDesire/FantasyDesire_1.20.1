package tennouboshiuzume.mods.FantasyDesire.mixin;

import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;

/** clickAction 只在连段提交并通过 BladeMotionEvent 取消检查后执行。 */
@Mixin(value = ComboState.class, remap = false)
public abstract class StarlessComboMixin {
    @Inject(method = "clickAction", at = @At("TAIL"), remap = false)
    private void fantasydesire$afterAcceptedSlash(LivingEntity user, CallbackInfo ci) {
        StarlessConstellation.onAcceptedCombo(user, (ComboState) (Object) this);
    }
}
