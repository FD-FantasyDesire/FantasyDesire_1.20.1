package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade;

/**
 * 决斗众星蓄能与引爆状态机：
 * <ul>
 *   <li>无跨刻强制冷却间隔（仅合并同 1 游戏 tick 内的复合刀片），玩家的每一刀主动斩击精准叠加 1 颗众星，最大叠满 {@code maxStars}（默认 6 颗）；</li>
 *   <li>叠满 {@code maxStars} 颗后，下一刀（默认第 7 刀）直接触发引爆并清空众星开启下一轮；</li>
 *   <li>持续时间自然到期时释放当前已叠众星的终幕爆发。</li>
 * </ul>
 */
public final class TwinBladeDuel {
    public static final int DEFAULT_MAX_STARS = 6;
    private static final double MAX_SINGLE_RATIO = 8.0D;
    private static final double MAX_STORED_RATIO = 56.0D;

    private final int maxStars, burstInterval;
    private long lastClashTick = Long.MIN_VALUE;
    private long lastBurst;
    private int stars;
    private boolean readyToDetonate;
    private float storedRatio;

    public TwinBladeDuel(long startTick, int maxStars, int burstInterval) {
        if (startTick < 0 || maxStars < 1 || maxStars > 12 || burstInterval < 0 || burstInterval > 100)
            throw new IllegalArgumentException("无效的双子决斗蓄能参数");
        this.lastBurst = startTick;
        this.maxStars = maxStars;
        this.burstInterval = burstInterval;
    }

    /** 同 1 tick 内多片复合刀光只记 1 刀，跨 tick 无冷却；前 maxStars 刀依次点亮众星，第 7 刀直接引爆。 */
    public boolean clash(long tick, double ratio) {
        if (tick < lastBurst || tick == lastClashTick || !Double.isFinite(ratio) || ratio < 0)
            return false;
        lastClashTick = tick;
        double added = Math.min(MAX_SINGLE_RATIO, ratio);
        if (stars < maxStars) {
            stars++;
            storedRatio = (float) Math.min(MAX_STORED_RATIO, storedRatio + added);
        } else {
            readyToDetonate = true;
            storedRatio = (float) Math.min(MAX_STORED_RATIO, storedRatio + added);
        }
        return true;
    }

    public int stars() { return stars; }

    public float charge() { return Math.min(1.0F, stars / (float) maxStars); }

    /** 第 7 刀（readyToDetonate）直接引爆；自然结束释放剩余已叠众星。 */
    public Discharge drain(long tick, boolean finale) {
        if (tick < lastBurst || stars == 0) return null;
        if (!finale && (!readyToDetonate || tick - lastBurst < burstInterval)) return null;
        Discharge result = new Discharge(storedRatio, charge());
        stars = 0;
        readyToDetonate = false;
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
