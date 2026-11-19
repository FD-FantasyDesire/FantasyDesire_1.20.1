package tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.item.SwordType;
import mods.flammpfeil.slashblade.registry.specialeffects.SpecialEffect;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import org.jetbrains.annotations.NotNull;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.text.RichTextClient;
import tennouboshiuzume.mods.FantasyDesire.slasharts.FDSlashArts;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.FDSpecialEffectBase;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.List;

public class ItemFantasySlashBlade extends ItemSlashBlade {
    public static final Capability<IFantasySlashBladeState> FDBLADESTATE = CapabilityManager
            .get(new CapabilityToken<IFantasySlashBladeState>() {
            });
    public static final Capability<ISlashBladeState> BLADESTATE = CapabilityManager
            .get(new CapabilityToken<ISlashBladeState>() {
            });

    public ItemFantasySlashBlade(Tier tier, int attackDamageIn, float attackSpeedIn, Properties builder) {
        super(tier, attackDamageIn, attackSpeedIn, builder);
    }

    @Override
    public Component getName(ItemStack stack) {
        String key = this.getDescriptionId(stack);
        return RichTextClient.fallbackTranslatable(key);
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void appendHoverText(ItemStack stack, @Nullable Level worldIn, List<Component> tooltip, TooltipFlag flagIn) {
        stack.getCapability(BLADESTATE).ifPresent((s) -> {
            this.appendSwordType(stack, worldIn, tooltip, flagIn);
            this.appendProudSoulCount(tooltip, stack);
            this.appendKillCount(tooltip, stack);
            this.appendSlashArt(stack, tooltip, s);
            this.appendSuperSlashArt(stack, tooltip, s);
            this.appendRefineCount(tooltip, stack);
            this.appendSpecialAttackEffect(tooltip, stack);
            this.appendSpecialEffects(tooltip, s);
            this.appendSpecialLore(tooltip, stack);
            this.appendSASENotice(tooltip, stack);
            this.appendSpecialCharge(tooltip, stack);
        });
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void appendSwordType(ItemStack stack, @Nullable Level worldIn, List<Component> tooltip, TooltipFlag flagIn) {
        EnumSet<SwordType> swordType = SwordType.from(stack);
        LazyOptional<IFantasySlashBladeState> state = stack.getCapability(FDBLADESTATE);
        state.ifPresent((s) -> {
            String specialType = s.getSpecialType();
            if (!specialType.isBlank() && !specialType.equals("Null")) {
                tooltip.add(Component.translatable(String.format("info.fantasydesire." + specialType)));
            } else {
                if (swordType.contains(SwordType.BEWITCHED)) {
                    tooltip.add(Component.translatable("slashblade.sword_type.bewitched")
                            .withStyle(ChatFormatting.DARK_PURPLE));
                } else if (swordType.contains(SwordType.ENCHANTED)) {
                    tooltip.add(Component.translatable("slashblade.sword_type.enchanted")
                            .withStyle(ChatFormatting.DARK_AQUA));
                } else {
                    tooltip.add(
                            Component.translatable("slashblade.sword_type.noname").withStyle(ChatFormatting.DARK_GRAY));
                }
            }
        });
    }

    @OnlyIn(Dist.CLIENT)
    public void appendSASENotice(List<Component> tooltip, ItemStack stack) {
        ISlashBladeState state = CapabilityUtils.getBladeState(stack);
        IFantasySlashBladeState fdState = CapabilityUtils.getFantasyBladeState(stack);
        if (!Screen.hasShiftDown()
                && state.getSpecialEffects().stream().anyMatch((se) -> FantasyDesire.MODID.equals(se.getNamespace()))) {
            // 提示玩家按 shift 查看更多信息
            tooltip.add(Component.translatable("tooltip.fantasydesire.press_shift_for_details"));
        }
        if (!Screen.hasControlDown() && state.getSlashArtsKey() != null
                && state.getSlashArtsKey().getNamespace().equals(FantasyDesire.MODID)) {
            // 提示玩家按 Ctrl 查看更多信息
            tooltip.add(Component.translatable("tooltip.fantasydesire.press_ctrl_for_details"));
        }
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void appendSlashArt(ItemStack stack, List<Component> tooltip, @NotNull ISlashBladeState s) {
        EnumSet<SwordType> swordType = SwordType.from(stack);
        ISlashBladeState state = CapabilityUtils.getBladeState(stack);
        IFantasySlashBladeState fdState = CapabilityUtils.getFantasyBladeState(stack);
        if (swordType.contains(SwordType.BEWITCHED) && !swordType.contains(SwordType.SEALED)) {
            if (state.getSlashArts() instanceof FDSlashArts slashArts) {
                // 处理 FDSlashArts 类型
                if (slashArts.hasAltName()) {
                    // 有 altname 的情况
                    String key = slashArts.getDescriptionId() + ".alt";
                    tooltip.add(RichTextClient.formatted(key + "@slash_art", "slashblade.tooltip.slash_art",
                            Style.EMPTY.applyFormat(ChatFormatting.GRAY), RichTextClient.rawTranslation(key)));
                } else {
                    // 没有 altname 的情况，使用基本描述
                    String key = slashArts.getDescriptionId();
                    tooltip.add(RichTextClient.formatted(key + "@slash_art", "slashblade.tooltip.slash_art",
                            Style.EMPTY.applyFormat(ChatFormatting.GRAY), RichTextClient.rawTranslation(key)));
                }
                // 显示详细描述（自动检测行数，无需手动维护）
                if (Screen.hasControlDown()) {
                    this.appendDescLines(tooltip, slashArts.getDescriptionId() + ".desc_");
                }
            } else {
                // 处理非 FDSlashArts 类型（原版或其他模组的 SA）
                tooltip.add(
                        Component
                                .translatable("slashblade.tooltip.slash_art",
                                        new Object[] { s.getSlashArts().getDescription() })
                                .withStyle(ChatFormatting.GRAY));
            }
        }
    }

    @OnlyIn(Dist.CLIENT)
    public void appendSuperSlashArt(ItemStack stack, List<Component> tooltip, @NotNull ISlashBladeState state) {
        EnumSet<SwordType> swordType = SwordType.from(stack);
        if (!swordType.contains(SwordType.BEWITCHED) || swordType.contains(SwordType.SEALED)
                || !(state.getSlashArts() instanceof FDSlashArts slashArts)) {
            return;
        }
        String key = slashArts.getSuperDescriptionId();
        if (!I18n.exists(key) || I18n.get(key).isBlank()) {
            return;
        }
        // 超 SA 独立使用名称与连续描述行，与普通 SA 保持相同的展开方式。
        String nameKey = I18n.exists(key + ".alt") ? key + ".alt" : key;
        tooltip.add(RichTextClient.formatted(key + "@super_slash_art", "tooltip.fantasydesire.super_slash_art",
                Style.EMPTY.applyFormat(ChatFormatting.GRAY), RichTextClient.rawTranslation(nameKey)));
        if (Screen.hasControlDown()) {
            this.appendDescLines(tooltip, key + ".desc_");
        }
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void appendSpecialEffects(List<Component> tooltip, @NotNull ISlashBladeState s) {
        if (!s.getSpecialEffects().isEmpty()) {
            Minecraft mcinstance = Minecraft.getInstance();
            Player player = mcinstance.player;
            s.getSpecialEffects().forEach((se) -> {
                boolean showingLevel = SpecialEffect.getRequestLevel(se) > 0;
                Component seComp = SpecialEffect.getDescription(se);
                if (se.getNamespace().equals(FantasyDesire.MODID) && FDSpecialEffectBase.hasAltName(se)
                        && SpecialEffect.isEffective(se, player.experienceLevel)) {
                    String key = "se.fantasydesire." + se.getPath() + ".alt";
                    String level = showingLevel ? String.valueOf(SpecialEffect.getRequestLevel(se)) : "";
                    String levelColor = SpecialEffect.isEffective(se, player.experienceLevel) ? "#FF5555" : "#555555";
                    String richLevel = "<style color=\"" + levelColor + "\">" + level + "</style>";
                    tooltip.add(RichTextClient.formatted(key + "@special_effect",
                            "slashblade.tooltip.special_effect", Style.EMPTY.applyFormat(ChatFormatting.GRAY),
                            RichTextClient.rawTranslation(key), richLevel));
                    if (Screen.hasShiftDown()) {
                        this.appendDescLines(tooltip, "se.fantasydesire." + se.getPath() + ".desc_");
                    }
                    return;
                }
                tooltip.add(Component.translatable("slashblade.tooltip.special_effect",
                        new Object[] { seComp,
                                Component.literal(showingLevel ? String.valueOf(SpecialEffect.getRequestLevel(se)) : "")
                                        .withStyle(SpecialEffect.isEffective(se, player.experienceLevel)
                                                ? ChatFormatting.RED
                                                : ChatFormatting.DARK_GRAY) })
                        .withStyle(ChatFormatting.GRAY));
                if (se.getNamespace().equals(FantasyDesire.MODID) && Screen.hasShiftDown()) {
                    this.appendDescLines(tooltip, "se.fantasydesire." + se.getPath() + ".desc_");
                }
            });
        }
    }

    /**
     * 自动检测并渲染以 baseKey 为前缀的连续描述行（desc_0、desc_1……），
     * 直到找不到对应翻译为止，无需手动维护行数。
     */
    @OnlyIn(Dist.CLIENT)
    private void appendDescLines(List<Component> tooltip, String baseKey) {
        int i = 0;
        String key;
        while (I18n.exists(key = baseKey + i)) {
            tooltip.add(RichTextClient.translatable(key));
            i++;
        }
    }

    @OnlyIn(Dist.CLIENT)
    private void appendSpecialLore(List<Component> tooltip, ItemStack stack) {
        // 行数由语言键自动检测，无需手动维护
        stack.getCapability(BLADESTATE).ifPresent((b) -> {
            this.appendDescLines(tooltip, b.getTranslationKey() + ".desc");
        });
    }

    @OnlyIn(Dist.CLIENT)
    private void appendSpecialCharge(List<Component> tooltip, ItemStack stack) {
        stack.getCapability(FDBLADESTATE).ifPresent((s) -> {
            String scType = s.getSpecialChargeName();
            if (!scType.equals("Null")) {
                int charge = s.getSpecialCharge();
                int maxCharge = s.getMaxSpecialCharge();
                String raw = I18n.get("tooltip.fantasydesire.SpecialCharge." + scType);
                String formatted = String.format(raw, charge, maxCharge);
                tooltip.add(Component.literal(formatted));
            }
        });
    }

    @OnlyIn(Dist.CLIENT)
    private void appendSpecialAttackEffect(List<Component> tooltip, ItemStack stack) {
        stack.getCapability(FDBLADESTATE).ifPresent((s) -> {
            String ae = s.getSpecialAttackEffect();
            if (!ae.equals("Null")) {
                Component attackEffect = Component.translatable("tooltip.fantasydesire.AttackEffect." + ae);
                Component damageText = Component.translatable("tooltip.fantasydesire.AttackEffect", attackEffect);
                tooltip.add(damageText);
                if (Screen.hasControlDown()) {
                    Component attackEffectDesc = Component
                            .translatable("tooltip.fantasydesire.AttackEffect." + ae + ".desc");
                    tooltip.add(attackEffectDesc);
                }
            }
        });
    }

    @Override
    public ICapabilityProvider initCapabilities(ItemStack stack, @Nullable CompoundTag nbt) {
        // 获取父类 Provider（负责 BLADESTATE）
        ICapabilityProvider parentProvider = super.initCapabilities(stack, nbt);
        // 创建子类新增的 Provider（负责 FDBLADESTATE）
        FantasyBladeStateCapabilityProvider fantasyProvider = new FantasyBladeStateCapabilityProvider(stack);
        // 返回组合 Provider
        return new CombinedCapabilityProvider(parentProvider, fantasyProvider);
    }

    @Nullable
    @Override
    public CompoundTag getShareTag(ItemStack stack) {
        CompoundTag tag = super.getShareTag(stack);
        stack.getCapability(FDBLADESTATE).ifPresent((state) -> {
            tag.put("fdBladeState", state.serializeNBT());
        });
        return tag;
    }

    @Override
    public void readShareTag(ItemStack stack, @Nullable CompoundTag nbt) {
        if (nbt != null && nbt.contains("fdBladeState")) {
            stack.getCapability(FDBLADESTATE).ifPresent((state) -> {
                state.deserializeNBT(nbt.getCompound("fdBladeState"));
            });
        }
        super.readShareTag(stack, nbt);
    }

}
