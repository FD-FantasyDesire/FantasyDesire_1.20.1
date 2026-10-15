package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe;

/** 每庭独立的实际扣血账本；份额是生命点数，不再乘近战系数。停止后不能入账或再次释放。 */
public final class CrimsonGardenPool {
    private final double ratio, cap;
    private double stored;
    private boolean frozen, released;
    public CrimsonGardenPool(double ratio, double cap) {
        if (!Double.isFinite(ratio) || ratio < 0 || ratio > 1 || !Double.isFinite(cap) || cap < 0 || cap > 10000)
            throw new IllegalArgumentException("无效庭院伤害池配置");
        this.ratio = ratio; this.cap = cap;
    }
    public void record(double actualDamage) {
        if (!frozen && Double.isFinite(actualDamage) && actualDamage > 0)
            stored = Math.min(cap, stored + actualDamage * ratio);
    }
    public double stored() { return stored; }
    public float charge() { return cap > 0 ? (float)(stored / cap) : 0; }
    public float release(int targets) {
        if (released) return 0;
        frozen = true; released = true;
        double amount = stored; stored = 0;
        return targets > 0 ? (float)(amount / targets) : 0;
    }
    public void freeze() { frozen = true; }
    public void cancel() { frozen = true; released = true; stored = 0; }
}
