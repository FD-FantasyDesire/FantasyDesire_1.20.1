package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.twinblade;

/** 双子决斗的选敌排序；世界、敌对与存活资格由调用方先过滤，距离统一为中心间三维距离。 */
public final class TwinBladeTargeting {
    public static final double RANGE = 16.0D;
    public static final double NEAR_RANGE = 4.0D;
    private static final double SIGHT_COS = Math.cos(Math.toRadians(35.0D));

    private TwinBladeTargeting() { }

    public static boolean inRange(double distanceSqr) {
        return Double.isFinite(distanceSqr) && distanceSqr >= 0 && distanceSqr <= RANGE * RANGE;
    }

    public static boolean inSightCone(double alignment) {
        return Double.isFinite(alignment) && alignment >= SIGHT_COS;
    }

    public record Candidate<T>(T target, double distanceSqr, double alignment, boolean visible, boolean locked) {
        private int priority() {
            return locked ? 0 : distanceSqr <= NEAR_RANGE * NEAR_RANGE ? 1 : visible ? 2 : 3;
        }
    }

    /** 主手有效锁定 → 四格内最近敌人 → 视线敌人（准星优先）→ 十六格内最近敌人。 */
    public static <T> T select(Iterable<Candidate<T>> candidates) {
        Candidate<T> best = null;
        for (Candidate<T> candidate : candidates) {
            if (candidate.target == null || !inRange(candidate.distanceSqr)) continue;
            if (best == null || preferred(candidate, best)) best = candidate;
        }
        return best == null ? null : best.target;
    }

    private static boolean preferred(Candidate<?> candidate, Candidate<?> best) {
        int priority = candidate.priority();
        if (priority != best.priority()) return priority < best.priority();
        if (priority == 2) {
            // 非有限视线分数不能优于有限分数；距离仍可作为最终回退。
            double alignment = Double.isFinite(candidate.alignment) ? candidate.alignment : -1.0D;
            double bestAlignment = Double.isFinite(best.alignment) ? best.alignment : -1.0D;
            int comparison = Double.compare(alignment, bestAlignment);
            if (comparison != 0) return comparison > 0;
        }
        return candidate.distanceSqr < best.distanceSqr;
    }
}
