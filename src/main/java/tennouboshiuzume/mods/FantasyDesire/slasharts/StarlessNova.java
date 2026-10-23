package tennouboshiuzume.mods.FantasyDesire.slasharts;

import net.minecraft.world.phys.Vec3;

/** 施放即建立的超新星；斩星延长初始五秒汇聚，截止后加速坠落一秒。 */
public record StarlessNova(Vec3 start, Vec3 end, long chargeTick, long chargeEndTick, int hits,
        float storedDamage, float baseDamage, float blastRadius) {
    public static final int CHARGE_TICKS = 100;
    public static final int FALL_TICKS = 20;
    public static final int MAX_REMAINING_TICKS = 200; // 续时后最多再等十秒；持续斩星不限制总汇聚时间。
    public static final float MAX_MULTIPLIER = 10;
    public static final int MAX_HITS = 90; // 一倍基础加九十个 0.1× 单位。
    public static final int VOID_STRIKE_STACKS = 50;
    public static final int TARGET = StarlessStar.MAX_STARS;
    public static final float VISUAL_RADIUS = 64;
    public static final double HEIGHT_ABOVE_HEAD = 40;
    public static final double MIN_SELECT_RANGE = 64;
    public static final float SKY_RADIUS = 64;
    public static final float BASE_BLAST_RADIUS = 32;
    public static final float MAX_BLAST_RADIUS = 64;

    public StarlessNova {
        if (!StarlessStar.valid(start) || !StarlessStar.valid(end) || chargeTick < 0
                || chargeTick > Long.MAX_VALUE - CHARGE_TICKS - FALL_TICKS
                || chargeEndTick < chargeTick + CHARGE_TICKS || chargeEndTick > Long.MAX_VALUE - FALL_TICKS
                || hits < 0 || hits > MAX_HITS || !Float.isFinite(storedDamage) || storedDamage < 0
                || storedDamage > 1.0E6F
                || !Float.isFinite(baseDamage) || baseDamage < 0 || baseDamage > 1.0E6F
                || !Float.isFinite(blastRadius) || blastRadius < BASE_BLAST_RADIUS || blastRadius > MAX_BLAST_RADIUS)
            throw new IllegalArgumentException("无效的最终超新星数据");
    }

    public static StarlessNova create(Vec3 start, Vec3 end, long tick, float radius) {
        return new StarlessNova(start, end, tick, tick + CHARGE_TICKS, 0, 0, 0, radius);
    }

    public float baseMultiplier() {
        return 1;
    }

    public float remainingSeconds(double tick) {
        return (float) Math.max(0, (chargeEndTick - tick) / 20);
    }

    public float durationSeconds() {
        return (chargeEndTick - chargeTick) / 20F;
    }

    public boolean charging(double tick) {
        return tick >= chargeTick && tick < chargeEndTick;
    }

    /** 每一百点原始攻击伤害提升一级闪耀程度，与斩星累计半径独立。 */
    public int powerLevels() {
        return (int) ((baseDamage + storedDamage) / 100);
    }

    public float radius() {
        return blastRadius;
    }

    public float brightness() {
        return 1 + (float) Math.sqrt(powerLevels()) * 0.35F;
    }

    public float damage() {
        return (float) Math.min(1.0E6, (baseDamage + storedDamage) * damageMultiplier());
    }

    /** hits 是十分之一倍的整数累计单位；普通斩星与普通 SA 每颗均贡献一个单位。 */
    public float damageMultiplier() {
        return Math.min(MAX_MULTIPLIER, baseMultiplier() + hits * 0.1F);
    }

    /** 直接斩核计入原连段与追加 2× 刀，不延长汇聚时间。 */
    public StarlessNova addAttack(float damage) {
        checkDamage(damage);
        return new StarlessNova(start, end, chargeTick, chargeEndTick, Math.min(MAX_HITS, hits + 1),
                Math.min(1.0E6F, storedDamage + damage), baseDamage, blastRadius);
    }

    /** 每颗普通斩星计入调用方计算的 0.5A，增加 0.1× 并延长一秒。 */
    public StarlessNova addStarAttack(float damage, long now) {
        checkDamage(damage);
        return new StarlessNova(start, end, chargeTick, extendedEnd(20, now), Math.min(MAX_HITS, hits + 1),
                storedDamage,
                Math.min(1.0E6F, baseDamage + damage), Math.min(MAX_BLAST_RADIUS, blastRadius + 1));
    }

    /** 普通 SA 仅按本次新激活的星辰计数：每颗存入该刀伤害、增加 0.1×、延长半秒。 */
    public StarlessNova addDetonation(float damage, int stars, long now) {
        checkDamage(damage);
        if (stars < 0 || stars > StarlessStar.MAX_STARS)
            throw new IllegalArgumentException("无效的普通 SA 引爆颗数");
        if (stars == 0)
            return this;
        return new StarlessNova(start, end, chargeTick, extendedEnd(stars * 10, now),
                Math.min(MAX_HITS, hits + stars), storedDamage,
                (float) Math.min(1.0E6, baseDamage + (double) damage * stars),
                Math.min(MAX_BLAST_RADIUS, blastRadius + stars));
    }

    private static void checkDamage(float damage) {
        if (!Float.isFinite(damage) || damage < 0)
            throw new IllegalArgumentException("无效的超新星攻击伤害");
    }

    private long extendedEnd(int ticks, long now) {
        if (now < chargeTick || now >= chargeEndTick)
            throw new IllegalArgumentException("不能在汇聚期外延长超新星");
        return Math.min(addTicks(chargeEndTick, ticks), addTicks(now, MAX_REMAINING_TICKS));
    }

    private static long addTicks(long tick, int ticks) {
        long maximum = Long.MAX_VALUE - FALL_TICKS;
        return tick > maximum - ticks ? maximum : tick + ticks;
    }

    public long impactTick() {
        return chargeEndTick + FALL_TICKS;
    }

    /** 汇聚结束时锁定落点；保留施放位置、截止时刻和全部伤害。 */
    public StarlessNova withLanding(Vec3 landing) {
        return new StarlessNova(start, landing, chargeTick, chargeEndTick, hits,
                storedDamage, baseDamage, blastRadius);
    }

    public Vec3 position(double tick) {
        double t = Math.max(0, Math.min(1, (tick - chargeEndTick) / FALL_TICKS));
        return start.lerp(end, t * t);
    }

    public boolean selected(Vec3 eye, Vec3 look, double tick, double range) {
        if (!charging(tick) || !StarlessStar.valid(eye) || look == null
                || !Double.isFinite(look.lengthSqr()) || look.lengthSqr() < 1.0E-8
                || !Double.isFinite(range) || range <= 0)
            return false;
        Vec3 delta = start.subtract(eye), direction = look.normalize();
        double distance = delta.length(), along = delta.dot(direction);
        double tolerance = 6.0 + distance * Math.tan(Math.toRadians(4));
        return distance <= Math.max(range, MIN_SELECT_RANGE) && along >= 0
                && Math.max(0, delta.lengthSqr() - along * along) <= tolerance * tolerance;
    }
}
