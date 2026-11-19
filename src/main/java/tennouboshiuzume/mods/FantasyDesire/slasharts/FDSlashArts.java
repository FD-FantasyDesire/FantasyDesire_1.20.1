package tennouboshiuzume.mods.FantasyDesire.slasharts;

import mods.flammpfeil.slashblade.slasharts.SlashArts;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

import java.util.function.Function;

public class FDSlashArts extends SlashArts {
    private final boolean hasAltName;
    private String superDescriptionId;

    public FDSlashArts(Function<LivingEntity, ResourceLocation> state) {
        this(state, false);
    }

    public FDSlashArts(Function<LivingEntity, ResourceLocation> state, boolean hasAltName) {
        super(state);
        this.hasAltName = hasAltName;
    }

    public boolean hasAltName() {
        return this.hasAltName;
    }

    public FDSlashArts setSuperDescriptionId(String name) {
        this.superDescriptionId = "super_slash_art.fantasydesire." + name;
        return this;
    }

    public String getSuperDescriptionId() {
        // 默认与 SA 注册名对齐；多个 SA 共用超 SA 时显式映射到同一组语言键。
        return this.superDescriptionId != null ? this.superDescriptionId : "super_" + this.getDescriptionId();
    }

}
