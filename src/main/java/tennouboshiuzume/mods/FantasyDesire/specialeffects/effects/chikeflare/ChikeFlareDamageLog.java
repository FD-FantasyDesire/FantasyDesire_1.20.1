package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.chikeflare;

import mods.flammpfeil.slashblade.SlashBladeConfig;
import mods.flammpfeil.slashblade.capability.concentrationrank.ConcentrationRankCapabilityProvider;
import mods.flammpfeil.slashblade.capability.concentrationrank.IConcentrationRank;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.util.AttackHelper;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDSoulPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDSpearPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDDamageSnapshot;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * 奇克芙蕾雅（ChikeFlare）与超 SA「尘封天命」服务端伤害结算诊断日志。
 * 可通过 JVM 参数 {@code -Dfd.chikeflare.damageLog=false} 随时静默。
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ChikeFlareDamageLog {
    private static final Logger LOGGER = LogManager.getLogger("FD-ChikeFlareDamage");
    private static final String CHIKEFLARE_KEY = "item.fantasydesire.chikeflare";
    private static final boolean ENABLED = Boolean.parseBoolean(
            System.getProperty("fd.chikeflare.damageLog", "true"));

    private record HurtTrace(int targetId, float preHp, float maxHp, float rawHurt, float postHurt) {
    }

    private static final ThreadLocal<Deque<HurtTrace>> TRACE_STACK = ThreadLocal.withInitial(ArrayDeque::new);

    private ChikeFlareDamageLog() {
    }

    public static boolean isEnabled() {
        return ENABLED;
    }

    /** 输出玩家当前面板与拔刀公式各项构成的完整拆解。 */
    public static void logPanelBreakdown(@Nullable LivingEntity attacker, String triggerTag) {
        if (!ENABLED || attacker == null || attacker.level().isClientSide()) {
            return;
        }
        double attack = attacker.getAttribute(Attributes.ATTACK_DAMAGE) != null
                ? attacker.getAttributeValue(Attributes.ATTACK_DAMAGE)
                : 0.0D;
        double sweeping = AttackHelper.getSweepingBonus(attacker);
        double rankBonus = AttackHelper.getRankBonus(attacker);
        ItemStack main = attacker.getMainHandItem();
        double sharp = EnchantmentHelper.getDamageBonus(main, MobType.UNDEFINED);
        double bladeScale = AttackManager.getSlashBladeDamageScale(attacker);
        double globalScale = SlashBladeConfig.SLASHBLADE_DAMAGE_MULTIPLIER.get();
        double refineMult = SlashBladeConfig.REFINE_DAMAGE_MULTIPLIER.get();
        int refine = main.getCapability(ItemSlashBlade.BLADESTATE).map(ISlashBladeState::getRefine).orElse(0);
        int expLv = attacker instanceof Player p ? p.experienceLevel : 0;
        String rankName = attacker.getCapability(ConcentrationRankCapabilityProvider.RANK_POINT)
                .map(rp -> rp.getRank(attacker.level().getGameTime()))
                .orElse(IConcentrationRank.ConcentrationRanks.NONE)
                .name();
        double base1x = (attack + sweeping + rankBonus + sharp) * bladeScale * globalScale;

        LOGGER.info(fmt(
                "[面板快照 | %s] 玩家=%s | 1.0x基准=%.2f = (攻击属性=%.2f + 横扫=%.2f + 评分精炼加成=%.2f[Rank=%s,Lv=%d,精炼=%d,精炼系数=%.3f] + 锋利=%.2f) × 拔刀属性倍率=%.3f × 全局倍率=%.3f",
                triggerTag, entityLabel(attacker), base1x,
                attack, sweeping, rankBonus, rankName, expLv, refine, refineMult, sharp, bladeScale, globalScale));
    }

    /** 长枪（暴君 / 神域 / 断点 / 防反 / 彗星）直击贯体结算日志。 */
    public static void logSpearImpact(EntityFDSpearPhantomSword spear, Entity targetEntity, float rawDamageInput) {
        if (!ENABLED || spear.level().isClientSide()) {
            return;
        }
        Entity resolved = targetEntity instanceof PartEntity<?> part ? part.getParent() : targetEntity;
        float curHp = resolved instanceof LivingEntity l ? l.getHealth() : 0.0F;
        float maxHp = resolved instanceof LivingEntity l ? l.getMaxHealth() : 0.0F;
        FDDamageSnapshot snap = spear.getDamageSnapshot();
        float ratio = spear.getSnapshotRatio();
        float snap1x = snap != null ? snap.damageAgainst(resolved, 1.0D) : 0.0F;
        float weaponPart = snap != null ? snap.damageAgainst(resolved, ratio) : 0.0F;
        float hpPct = spear.getMaxHealthPercent();
        float hpPart = maxHp * hpPct;
        String origin = spear.getDebugSourceLabel() != null ? spear.getDebugSourceLabel() : "幻影长枪";

        LOGGER.info(fmt(
                "[长枪贯体 | %s] 目标=%s (HP %.1f/%.1f) | 武器项=%.2f (1x基准%.2f × %.2fx) + 生命项=%.2f (MaxHP %.1f × %.2f%%) => 传入Hurt=%.2f",
                origin, entityLabel(resolved), curHp, maxHp,
                weaponPart, snap1x, ratio, hpPart, maxHp, hpPct * 100.0F, rawDamageInput));
    }

    /** 翱向未来之翼展开总览日志。 */
    public static void logWingCast(Player player, FDDamageSnapshot snapshot, int wingCount, int feathersPerWing,
            float weaponRatio, float healthPct, boolean inSanctum) {
        if (!ENABLED || player.level().isClientSide()) {
            return;
        }
        int totalFeathers = wingCount * feathersPerWing;
        float singleWeapon = snapshot.damage(weaponRatio);
        logPanelBreakdown(player, inSanctum ? "翱向未来之翼(神域满编)" : "翱向未来之翼");
        LOGGER.info(fmt(
                "[翱向未来之翼 | 展开] 羽翼=%d×%d=%d枚 | 单枚: 武器项=%.2f (%.2fx) + %.2f%%MaxHP | %d枚满中理论合计: %.2fx武器伤(%.2f) + %.2f%%MaxHP",
                wingCount, feathersPerWing, totalFeathers,
                singleWeapon, weaponRatio, healthPct * 100.0F,
                totalFeathers, totalFeathers * weaponRatio, totalFeathers * singleWeapon,
                totalFeathers * healthPct * 100.0F));
    }

    /** 翱向未来之翼单枚魂剑爆炸命中日志。 */
    public static void logWingFeatherHit(EntityFDSoulPhantomSword sword, LivingEntity target, float rawDamageInput) {
        if (!ENABLED || sword.level().isClientSide() || sword.getDebugFeatherTotal() <= 0) {
            return;
        }
        FDDamageSnapshot snap = sword.getDamageSnapshot();
        float ratio = sword.getSnapshotRatio();
        float weaponPart = snap != null ? snap.damageAgainst(target, ratio) : 0.0F;
        float hpPct = sword.getMaxHealthPercent();
        float hpPart = target.getMaxHealth() * hpPct;
        LOGGER.info(fmt(
                "[未来之翼爆炸 #%d/%d] 目标=%s (HP %.1f/%.1f) | 武器项=%.2f (%.2fx) + 生命项=%.2f (%.2f%%) => 传入Hurt=%.2f",
                sword.getDebugFeatherIndex(), sword.getDebugFeatherTotal(),
                entityLabel(target), target.getHealth(), target.getMaxHealth(),
                weaponPart, ratio, hpPart, hpPct * 100.0F, rawDamageInput));
    }

    /** 灵魂之盾防反追加伤害日志。 */
    public static void logSoulShieldCounter(Player player, LivingEntity attacker, float incomingDmg,
            float reflectRatio, float weaponRatio, float remoteWeaponAdded, float hpPct, float totalExtraDamage) {
        if (!ENABLED || player.level().isClientSide()) {
            return;
        }
        float maxHp = attacker.getMaxHealth();
        float hpPart = maxHp * hpPct;
        float reflectPart = incomingDmg * reflectRatio;
        LOGGER.info(fmt(
                "[灵魂之盾 | 防反追伤] 目标=%s (HP %.1f/%.1f) | 反伤项=%.2f (原伤%.2f×%.2f) + 生命项=%.2f (%.2f%%) + 远程补足武器项=%.2f (近战由%.2fx刀光另行结算) => 追伤传入Hurt=%.2f",
                entityLabel(attacker), attacker.getHealth(), maxHp,
                reflectPart, incomingDmg, reflectRatio, hpPart, hpPct * 100.0F,
                remoteWeaponAdded, weaponRatio, totalExtraDamage));
    }

    /** 彗星猛击坠地爆炸日志。 */
    public static void logCometClash(Player player, LivingEntity target, float impactDamage,
            float weaponRatio, float weaponPart, float hpPct, float totalDamage) {
        if (!ENABLED || player.level().isClientSide()) {
            return;
        }
        float maxHp = target.getMaxHealth();
        float hpPart = maxHp * hpPct;
        LOGGER.info(fmt(
                "[彗星猛击 | 坠地爆炸] 目标=%s (HP %.1f/%.1f) | 坠撞附加=%.2f + 武器项=%.2f (%.2fx) + 生命项=%.2f (MaxHP %.1f × %.2f%%) => 传入Hurt=%.2f",
                entityLabel(target), target.getHealth(), maxHp,
                impactDamage, weaponPart, weaponRatio, hpPart, maxHp, hpPct * 100.0F, totalDamage));
    }

    /** 神域长枪贯体记账状态日志。 */
    public static void logSanctumNailRecorded(String sourceLabel, LivingEntity target, int nails, int maxNails,
            boolean below90, float ledgerWeaponRatio, float ledgerHpPct, float preservationMult) {
        if (!ENABLED || target.level().isClientSide()) {
            return;
        }
        LOGGER.info(fmt(
                "[保存神域 | 钉入记账] 来源=%s -> 目标=%s | 钉层=%d/%d (<90%%破灭标记=%s) | 当前神域账本: 累积武器倍率=+%.2fx, 累积生命百分比=%.2f%%, 保存神威独立乘区=%.2fx",
                sourceLabel, entityLabel(target), nails, maxNails, below90,
                ledgerWeaponRatio, ledgerHpPct * 100.0F, preservationMult));
    }

    /** 满 9 钉超额「保存震爆」日志。 */
    public static void logSanctumOverdrive(LivingEntity target, int nails, float snapWeaponPart, float weaponRatio,
            float hpPart, float hpPct, float vulnMult, float finalInput) {
        if (!ENABLED || target.level().isClientSide()) {
            return;
        }
        LOGGER.info(fmt(
                "[保存神域 | 9钉超额震爆] 目标=%s (HP %.1f/%.1f, 钉=%d) | (武器项=%.2f[%.2fx] + 生命项=%.2f[%.2f%%]) × 钉易伤=%.2fx => 传入Hurt=%.2f",
                entityLabel(target), target.getHealth(), target.getMaxHealth(), nails,
                snapWeaponPart, weaponRatio, hpPart, hpPct * 100.0F, vulnMult, finalInput));
    }

    /** 进入终幕审判时的全局乘区总览。 */
    public static void logFinaleOverview(Player owner, FDDamageSnapshot snap, float baseWeaponRatio,
            float ledgerWeaponRatio, float ledgerHpPct, float preservationMult, float cometMult, int targetCount) {
        if (!ENABLED || owner.level().isClientSide()) {
            return;
        }
        logPanelBreakdown(owner, "尘封天命·终幕定格");
        float combinedBeatRatio = (baseWeaponRatio + ledgerWeaponRatio) * preservationMult * cometMult;
        LOGGER.info(fmt(
                "[尘封天命 | 进入终幕] 锁定目标数=%d | 1x快照基准=%.2f | 账本底倍=(固定%.2fx + 累积%.2fx = %.2fx) × 保存神威=%.2fx × 彗星落槌=%.2fx => 前两拍合计武器总倍率=%.2fx! 账本生命合计=%.2f%% (尚未乘目标钉易伤)",
                targetCount, snap.baseDamage(), baseWeaponRatio, ledgerWeaponRatio,
                baseWeaponRatio + ledgerWeaponRatio, preservationMult, cometMult,
                combinedBeatRatio, ledgerHpPct * 100.0F));
    }

    /** 终幕第一/二拍重锤账本清算日志。 */
    public static void logFinaleLedgerBeat(float beatShare, LivingEntity target, int nails,
            float beatWeaponRatio, float weaponPart, float hpShare, float hpPart, float vulnMult, float finalInput) {
        if (!ENABLED || target.level().isClientSide()) {
            return;
        }
        LOGGER.info(fmt(
                "[终幕审判 | 重锤拍击 %.0f%%] 目标=%s (HP %.1f/%.1f, 钉=%d) | (武器项=%.2f [有效倍率%.2fx] + 生命项=%.2f [MaxHP %.1f × %.2f%%]) × 钉易伤%.2fx => 传入Hurt=%.2f",
                beatShare * 100.0F, entityLabel(target), target.getHealth(), target.getMaxHealth(), nails,
                weaponPart, beatWeaponRatio, hpPart, target.getMaxHealth(), hpShare * 100.0F, vulnMult, finalInput));
    }

    /** 终幕第三拍拔钉清算日志。 */
    public static void logFinaleExtraction(LivingEntity target, int rawNails, int effectiveNails, boolean below90,
            float weaponRatio, float weaponPart, float hpPct, float hpPart, float vulnMult, float finalInput) {
        if (!ENABLED || target.level().isClientSide()) {
            return;
        }
        LOGGER.info(fmt(
                "[终幕审判 | 第三拍·拔钉天命] 目标=%s (HP %.1f/%.1f, 钉=%d[保底%d], <90%%真伤翻倍=%s) | (武器项=%.2f [有效倍率%.2fx] + 拔钉生命项=%.2f [MaxHP %.1f × %.2f%%]) × 钉易伤%.2fx => 传入Hurt=%.2f",
                entityLabel(target), target.getHealth(), target.getMaxHealth(), rawNails, effectiveNails, below90,
                weaponPart, weaponRatio, hpPart, target.getMaxHealth(), hpPct * 100.0F, vulnMult, finalInput));
    }

    // ==================== Forge 伤害管线实测监听 ====================

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingHurtHighest(LivingHurtEvent event) {
        if (!ENABLED || event.getEntity().level().isClientSide()) {
            return;
        }
        if (!isChikeFlareRelated(event.getSource())) {
            return;
        }
        LivingEntity target = event.getEntity();
        TRACE_STACK.get().push(new HurtTrace(
                target.getId(), target.getHealth(), target.getMaxHealth(), event.getAmount(), event.getAmount()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onLivingHurtLowest(LivingHurtEvent event) {
        if (!ENABLED || event.getEntity().level().isClientSide()) {
            return;
        }
        Deque<HurtTrace> stack = TRACE_STACK.get();
        HurtTrace top = stack.peek();
        if (top == null || top.targetId != event.getEntity().getId()) {
            return;
        }
        stack.pop();
        if (event.isCanceled() || event.getAmount() <= 0.0F) {
            LOGGER.info(fmt("[实扣管线 | 归零/取消] 源=%s -> 目标=%s | 初始Hurt=%.2f -> Hurt后=%.2f (canceled=%s)",
                    sourceLabel(event.getSource()), entityLabel(event.getEntity()),
                    top.rawHurt, event.getAmount(), event.isCanceled()));
            cleanupThreadLocal(stack);
            return;
        }
        stack.push(new HurtTrace(top.targetId, top.preHp, top.maxHp, top.rawHurt, event.getAmount()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onLivingDamageLowest(LivingDamageEvent event) {
        if (!ENABLED || event.getEntity().level().isClientSide()) {
            return;
        }
        LivingEntity target = event.getEntity();
        Deque<HurtTrace> stack = TRACE_STACK.get();
        HurtTrace trace = (stack.peek() != null && stack.peek().targetId == target.getId()) ? stack.pop() : null;
        cleanupThreadLocal(stack);

        if (trace == null && !isChikeFlareRelated(event.getSource())) {
            return;
        }

        float rawHurt = trace != null ? trace.rawHurt : event.getAmount();
        float postHurt = trace != null ? trace.postHurt : event.getAmount();
        float preHp = trace != null ? trace.preHp : target.getHealth();
        float maxHp = trace != null ? trace.maxHp : target.getMaxHealth();
        float finalDmg = event.isCanceled() ? 0.0F : event.getAmount();
        float hurtRatio = rawHurt > 1.0E-5F ? (postHurt / rawHurt) : 1.0F;
        float armorRatio = postHurt > 1.0E-5F ? (finalDmg / postHurt) : 1.0F;
        float postHpEst = Math.max(0.0F, preHp - finalDmg);

        LOGGER.info(fmt(
                "[实扣结算] 源=%s(直接体=%s) -> 目标=%s | 初始Hurt=%.2f -> Hurt事件后=%.2f(×%.2f) -> 护甲减伤后实扣=%.2f(×%.2f)%s | 生命: %.1f -> %.1f / %.1f",
                sourceLabel(event.getSource()),
                directEntityLabel(event.getSource()),
                entityLabel(target),
                rawHurt, postHurt, hurtRatio, finalDmg, armorRatio,
                event.isCanceled() ? "[已取消]" : "",
                preHp, postHpEst, maxHp));
    }

    private static void cleanupThreadLocal(Deque<HurtTrace> stack) {
        if (stack.isEmpty()) {
            TRACE_STACK.remove();
        }
    }

    private static boolean isChikeFlareRelated(@Nullable DamageSource source) {
        if (source == null) {
            return false;
        }
        Entity direct = source.getDirectEntity();
        if (direct instanceof EntityFDSpearPhantomSword) {
            return true;
        }
        if (direct instanceof EntityFDSoulPhantomSword soul && soul.getDebugFeatherTotal() > 0) {
            return true;
        }
        if (source.getEntity() instanceof LivingEntity attacker) {
            return CapabilityUtils.SEConditionMatcher.of(attacker)
                    .allowBothHands()
                    .requireTranslation(CHIKEFLARE_KEY)
                    .match() != null;
        }
        return false;
    }

    private static String sourceLabel(DamageSource source) {
        return source.typeHolder().unwrapKey()
                .map(k -> k.location().toString())
                .orElseGet(source::getMsgId);
    }

    private static String directEntityLabel(DamageSource source) {
        Entity direct = source.getDirectEntity();
        if (direct == null) {
            return "无";
        }
        if (direct == source.getEntity()) {
            return "本体近战";
        }
        return direct.getType().toShortString();
    }

    private static String entityLabel(@Nullable Entity entity) {
        if (entity == null) {
            return "null";
        }
        return entity.getName().getString() + "#" + entity.getId();
    }

    private static String fmt(String pattern, Object... args) {
        return String.format(Locale.ROOT, pattern, args);
    }
}
