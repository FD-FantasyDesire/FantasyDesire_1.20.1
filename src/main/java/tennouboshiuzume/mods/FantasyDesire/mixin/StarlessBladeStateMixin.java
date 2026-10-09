package tennouboshiuzume.mods.FantasyDesire.mixin;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.capability.slashblade.SlashBladeState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;

import java.util.Map;

/** 委托依赖原有 default 方法，仅标记自动超时解析，避免其被临时 L_CLICK 输入误认为主动斩击。 */
@Mixin(value = SlashBladeState.class, remap = false)
public abstract class StarlessBladeStateMixin implements ISlashBladeState {
    @Override
    public Map.Entry<Integer, ResourceLocation> resolvCurrentComboStateTicks(LivingEntity user) {
        return StarlessConstellation.withAutomaticComboResolution(
                () -> ISlashBladeState.super.resolvCurrentComboStateTicks(user));
    }
}
