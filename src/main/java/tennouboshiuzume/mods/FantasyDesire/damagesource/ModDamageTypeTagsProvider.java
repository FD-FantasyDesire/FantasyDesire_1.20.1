package tennouboshiuzume.mods.FantasyDesire.damagesource;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.data.tags.DamageTypeTagsProvider;
import net.minecraft.tags.DamageTypeTags;
import net.minecraftforge.common.data.ExistingFileHelper;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;

import javax.annotation.Nullable;
import java.util.concurrent.CompletableFuture;

public class ModDamageTypeTagsProvider extends DamageTypeTagsProvider {

    public ModDamageTypeTagsProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> provider,
            @Nullable ExistingFileHelper existingFileHelper) {
        super(output, provider, FantasyDesire.MODID, existingFileHelper);
    }

    @Override
    protected void addTags(HolderLookup.Provider provider) {
        // 独立领域按会话限制频率，不清零实体无敌帧干扰普通攻击。
        this.tag(DamageTypeTags.BYPASSES_COOLDOWN)
                .add(FDDamageSource.SUPERNOVA, FDDamageSource.CRIMSON_GARDEN);
        // 无视护甲
        this.tag(DamageTypeTags.BYPASSES_ARMOR)
                .add(FDDamageSource.DIMENSION)
                .add(FDDamageSource.ETERNITY);
        // 无视盾牌
        this.tag(DamageTypeTags.BYPASSES_SHIELD)
                .add(FDDamageSource.WRATH);
        // 无视抗性药水与保护附魔（完整真伤穿透，但不绕过创造/无敌阶段）
        this.tag(DamageTypeTags.BYPASSES_RESISTANCE)
                .add(FDDamageSource.DIMENSION);
        this.tag(DamageTypeTags.BYPASSES_ENCHANTMENTS)
                .add(FDDamageSource.DIMENSION);
    }
}
