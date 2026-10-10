package tennouboshiuzume.mods.FantasyDesire.mixin;

import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.function.Consumer;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;

/** clickAction 只在连段提交并通过 BladeMotionEvent 取消检查后执行。 */
@Mixin(value = ComboState.class, remap = false)
public abstract class StarlessComboMixin {
    @WrapOperation(method = "clickAction", at = @At(value = "INVOKE",
            target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"), remap = false)
    private void fantasydesire$captureAcceptedSlash(Consumer<LivingEntity> action, Object user, Operation<Void> original) {
        StarlessConstellation.withSlashCapture((LivingEntity) user, (ComboState) (Object) this, true,
                () -> original.call(action, user));
    }
    @WrapOperation(method = "tickAction", at = @At(value = "INVOKE",
            target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"), remap = false)
    private void fantasydesire$captureDelayedSlash(Consumer<LivingEntity> action, Object user, Operation<Void> original) {
        StarlessConstellation.withSlashCapture((LivingEntity) user, (ComboState) (Object) this, false,
                () -> original.call(action, user));
    }
}
