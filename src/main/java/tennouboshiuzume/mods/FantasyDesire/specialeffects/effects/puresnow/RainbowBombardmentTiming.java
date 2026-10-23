package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow;

/** 时间单位均为游戏刻；发射、每束伤害节拍与视觉寿命独立。 */
public final class RainbowBombardmentTiming {
    public static final int DURATION = 200;
    public static final int SPAWN_INTERVAL = 10;
    public static final int DAMAGE_INTERVAL = 10;
    public static final int HIT_DELAY = 5;
    public static final int BEAM_LIFE = 100;
    public static final float DAMAGE_RATIO = .33F;
    public static final int FADE = 6;
    public static final int SWEEP_TIME = 12;
    public static final double SWEEP_REACH = 8;
    public static final int SYNC_INTERVAL = 2;
    public static final int MAX_BEAMS = (BEAM_LIFE + SPAWN_INTERVAL - 1) / SPAWN_INTERVAL;
    public static final double SOURCE_HEIGHT = 64;
    public static final double SOURCE_HORIZONTAL_OFFSET = 12;
    public static final double RANGE = 32;
    public static final double HIT_RADIUS = 3;
    private RainbowBombardmentTiming() { }

    public static boolean active(long age) { return age >= 0 && age < DURATION; }
    public static boolean launch(long age) {
        return active(age) && age % SPAWN_INTERVAL == 0 && age + HIT_DELAY < DURATION - FADE;
    }
    public static boolean damaging(long age, long life) {
        return age >= HIT_DELAY && age < life - FADE && (age - HIT_DELAY) % DAMAGE_INTERVAL == 0;
    }
    /** SkillAge 只控制蓄能、持续照射与消散的包络，不再用于材质运动。 */
    public static float shaderSeconds(double age, double life) {
        if (!Double.isFinite(age) || !Double.isFinite(life) || age <= 0 || life <= HIT_DELAY + FADE) return 0;
        if (age >= life) return 6.4F;
        if (age <= HIT_DELAY) return (float) (age * 1.6 / HIT_DELAY);
        double fadeStart = life - FADE;
        return (float) (age < fadeStart ? 1.6 + (age - HIT_DELAY) * 2.2 / (fadeStart - HIT_DELAY)
                : 3.8 + (age - fadeStart) * 2.6 / FADE);
    }
    /** 原型动画秒；固定照射期速度，不随光束寿命变化。 */
    public static float animationSeconds(double age) {
        if (!Double.isFinite(age) || age <= 0) return 0;
        return (float) (age <= HIT_DELAY ? age * 1.6 / HIT_DELAY
                : 1.6 + (age - HIT_DELAY) * 2.2 / (60 - HIT_DELAY - FADE));
    }
}
