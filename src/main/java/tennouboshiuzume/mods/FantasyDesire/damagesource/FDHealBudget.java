package tennouboshiuzume.mods.FantasyDesire.damagesource;

import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 吸取/回复类伤害类型的服务端每秒预算管理器（20 tick 滑动窗口）。
 * 所有治疗与护盾均按攻击者最大生命值百分比折算并受每秒上限约束，与伤害数值完全脱钩。
 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FDHealBudget {
    private static final long WINDOW_TICKS = 20L;
    private static final Map<UUID, Bucket> BUCKETS = new HashMap<>();

    private FDHealBudget() {
    }

    private static final class Bucket {
        long windowStartTick = Long.MIN_VALUE;
        float absorbUsed;
        float lustUsed;
        float gluttonyShieldUsed;
        long lastGluttonyFoodTick = Long.MIN_VALUE;

        void rollWindow(long now) {
            if (windowStartTick == Long.MIN_VALUE || now - windowStartTick >= WINDOW_TICKS || now < windowStartTick) {
                windowStartTick = now;
                absorbUsed = 0.0F;
                lustUsed = 0.0F;
                gluttonyShieldUsed = 0.0F;
            }
        }
    }

    private static Bucket bucket(LivingEntity attacker) {
        long now = attacker.level().getGameTime();
        Bucket bucket = BUCKETS.computeIfAbsent(attacker.getUUID(), id -> new Bucket());
        bucket.rollWindow(now);
        return bucket;
    }

    /** 消耗 Absorb 每秒回复额度（含溢出转盾总额度），返回本次实际允许量。 */
    public static float consumeAbsorb(LivingEntity attacker, float requested, float capPerSecond) {
        if (requested <= 0.0F || capPerSecond <= 0.0F) {
            return 0.0F;
        }
        Bucket b = bucket(attacker);
        float remaining = Math.max(0.0F, capPerSecond - b.absorbUsed);
        float granted = Math.min(requested, remaining);
        b.absorbUsed += granted;
        return granted;
    }

    /** 消耗 Lust 每秒回复额度，返回本次实际允许量。 */
    public static float consumeLust(LivingEntity attacker, float requested, float capPerSecond) {
        if (requested <= 0.0F || capPerSecond <= 0.0F) {
            return 0.0F;
        }
        Bucket b = bucket(attacker);
        float remaining = Math.max(0.0F, capPerSecond - b.lustUsed);
        float granted = Math.min(requested, remaining);
        b.lustUsed += granted;
        return granted;
    }

    /** 消耗 Gluttony 每秒护盾额度，返回本次实际允许量。 */
    public static float consumeGluttonyShield(LivingEntity attacker, float requested, float capPerSecond) {
        if (requested <= 0.0F || capPerSecond <= 0.0F) {
            return 0.0F;
        }
        Bucket b = bucket(attacker);
        float remaining = Math.max(0.0F, capPerSecond - b.gluttonyShieldUsed);
        float granted = Math.min(requested, remaining);
        b.gluttonyShieldUsed += granted;
        return granted;
    }

    /** 检查并消耗 Gluttony 饱食度回复冷却。 */
    public static boolean tryConsumeGluttonyFoodCooldown(LivingEntity attacker, int cooldownTicks) {
        long now = attacker.level().getGameTime();
        Bucket b = bucket(attacker);
        if (b.lastGluttonyFoodTick != Long.MIN_VALUE && now >= b.lastGluttonyFoodTick
                && now - b.lastGluttonyFoodTick < cooldownTicks) {
            return false;
        }
        b.lastGluttonyFoodTick = now;
        return true;
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        BUCKETS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        BUCKETS.clear();
    }
}
