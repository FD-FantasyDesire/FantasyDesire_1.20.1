package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade;

/** 决斗蓄能只由真实玩家斩击推进；时间单位为游戏 tick，伤害存储为玩家攻击系数。 */
public final class TwinBladeDuel {
    public static final int CLASH_INTERVAL = 3;
    private final int requiredClashes, burstInterval;
    private long lastClash = -CLASH_INTERVAL, lastBurst;
    private int clashes;
    private float storedRatio;

    public TwinBladeDuel(long startTick, int requiredClashes, int burstInterval) {
        if (startTick < 0 || requiredClashes < 1 || requiredClashes > 12 || burstInterval < 6 || burstInterval > 100)
            throw new IllegalArgumentException("无效的双子决斗蓄能参数");
        this.lastBurst = startTick;
        this.requiredClashes = requiredClashes;
        this.burstInterval = burstInterval;
    }

    /** 每三 tick 最多一次交锋，避免同帧副手与附加刀光重复蓄能；满能量等待时不继续累加伤害。 */
    public boolean clash(long tick, double ratio) {
        if (tick < lastBurst || tick - lastClash < CLASH_INTERVAL || !Double.isFinite(ratio) || ratio < 0)
            return false;
        lastClash = tick;
        if (clashes < requiredClashes) {
            clashes++;
            storedRatio = (float) Math.min(32.0D, storedRatio + Math.min(8.0D, ratio));
        }
        return true;
    }

    public float charge() { return clashes / (float) requiredClashes; }

    /** 自然结束释放剩余能量；常规爆发同时要求满蓄能与间隔到期。 */
    public Discharge drain(long tick, boolean finale) {
        if (tick < lastBurst || clashes == 0
                || !finale && (clashes < requiredClashes || tick - lastBurst < burstInterval)) return null;
        Discharge result = new Discharge(storedRatio, charge());
        clashes = 0;
        storedRatio = 0;
        lastBurst = tick;
        return result;
    }

    public static float damageWeight(double distance, double radius) {
        if (!Double.isFinite(distance) || !Double.isFinite(radius) || distance < 0 || radius <= 0 || distance > radius)
            return 0;
        return (float) (1.0D - 0.65D * distance / radius);
    }

    public record Discharge(float ratio, float strength) { }
}
