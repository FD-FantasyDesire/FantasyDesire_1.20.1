package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 庭院纯逻辑；所有时刻、间隔和续时均使用服务端游戏 tick。 */
public final class CrimsonGardenState {
    public static final int MAX_TARGETS = 64, FADE_TICKS = 20;
    public record Rules(int opening, int duration, int maximum, int targetInterval, int hitInterval,
            int hitExtension, int rewardInterval, int rewardExtension, int pulseInterval,
            int harvestInterval, int harvestDelay, int hookReward) {
        public Rules {
            if (opening < 1 || opening > 100 || duration < 1 || maximum < duration || maximum > 2400
                    || targetInterval < 1 || hitInterval < 1 || rewardInterval < 1 || pulseInterval < 1
                    || harvestInterval < 1 || harvestDelay < 1 || hitExtension < 0 || rewardExtension < 0
                    || hookReward < 0) throw new IllegalArgumentException("无效庭院规则");
        }
        public static Rules defaults() { return new Rules(12, 240, 600, 5, 10, 5, 20, 10, 40, 40, 3, 1); }
    }
    public record Hit(boolean accepted, boolean bloom) { }
    private static final class Flower { int petals; long lastHit = Long.MIN_VALUE / 2; }
    private final Map<UUID, Flower> flowers = new HashMap<>();
    public final Rules rules;
    public final long start, activeStart, hardEnd;
    private long end, nextPulse, pendingHarvest = -1, lastHarvest = Long.MIN_VALUE / 2;
    private long lastAction = Long.MIN_VALUE, lastHit = Long.MIN_VALUE / 2, lastReward = Long.MIN_VALUE / 2;
    private boolean stopped;

    public CrimsonGardenState(long start, Rules rules) {
        if (start < 0 || start > Long.MAX_VALUE - 3000) throw new IllegalArgumentException("无效庭院时间");
        this.rules = rules;
        this.start = start;
        activeStart = start + rules.opening;
        end = activeStart + rules.duration;
        hardEnd = activeStart + rules.maximum;
        nextPulse = activeStart + rules.pulseInterval;
    }
    public long end() { return end; }
    public boolean active(long now) { return !stopped && now >= activeStart && now < end; }
    public boolean expired(long now) { return !stopped && now >= end; }
    public void stop() { stopped = true; pendingHarvest = -1; }
    public void retain(Set<UUID> targets) {
        flowers.keySet().retainAll(targets);
        for (UUID target : targets) if (flowers.size() < MAX_TARGETS) flowers.computeIfAbsent(target, k -> new Flower());
    }
    public int petals(UUID target) { Flower flower = flowers.get(target); return flower == null ? 0 : flower.petals; }
    public int takePetals(UUID target) {
        int result = petals(target);
        Flower flower = flowers.get(target);
        if (flower != null) flower.petals = 0;
        return result;
    }
    public Hit hit(UUID target, long now) {
        Flower flower = flowers.get(target);
        if (!active(now) || flower == null || now - flower.lastHit < rules.targetInterval) return new Hit(false, false);
        flower.lastHit = now;
        if (now - lastHit >= rules.hitInterval) { lastHit = now; extend(rules.hitExtension); }
        boolean bloom = ++flower.petals == 3;
        if (bloom) flower.petals = 0;
        return new Hit(true, bloom);
    }
    public boolean reward(long now) {
        if (!active(now) || now - lastReward < rules.rewardInterval) return false;
        lastReward = now;
        extend(rules.rewardExtension);
        return true;
    }
    private void extend(int ticks) { end = Math.min(hardEnd, end + ticks); }
    public boolean pulse(long now) {
        if (!active(now) || now < nextPulse) return false;
        nextPulse = now + rules.pulseInterval;
        return true;
    }
    public boolean queueHarvest(long now, long action) {
        if (!active(now) || action <= lastAction || pendingHarvest >= 0) return false;
        lastAction = action;
        if (now - lastHarvest < rules.harvestInterval) return false;
        pendingHarvest = now + rules.harvestDelay;
        return true;
    }
    public boolean harvest(long now) {
        if (!active(now) || pendingHarvest < 0 || now < pendingHarvest) return false;
        pendingHarvest = -1;
        lastHarvest = now;
        return true;
    }
    public static boolean contains(double x, double y, double z, double radius, double height) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Math.abs(y) <= height && x * x + z * z <= radius * radius;
    }
}
