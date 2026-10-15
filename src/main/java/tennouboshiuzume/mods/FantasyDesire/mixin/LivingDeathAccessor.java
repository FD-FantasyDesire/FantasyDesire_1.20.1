package tennouboshiuzume.mods.FantasyDesire.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 区分 Forge 取消的死亡与真正执行完成的死亡。 */
@Mixin(LivingEntity.class)
public interface LivingDeathAccessor {
    @Accessor("dead") boolean fantasydesire$isDeathCommitted();
}
