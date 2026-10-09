package tennouboshiuzume.mods.FantasyDesire.mixin.client;

import com.mojang.blaze3d.shaders.BlendMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 独立 pass 必须同时恢复 GL 混合状态与原版 shader 的模式缓存。 */
@Mixin(BlendMode.class)
public interface BlendModeAccessor {
    @Accessor("lastApplied")
    static BlendMode fantasydesire$getLastApplied() {
        throw new AssertionError("Mixin accessor 未应用");
    }

    @Accessor("lastApplied")
    static void fantasydesire$setLastApplied(BlendMode value) {
        throw new AssertionError("Mixin accessor 未应用");
    }
}
