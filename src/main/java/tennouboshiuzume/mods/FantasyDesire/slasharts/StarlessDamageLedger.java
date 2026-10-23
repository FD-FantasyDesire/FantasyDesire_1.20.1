package tennouboshiuzume.mods.FantasyDesire.slasharts;

import java.util.*;

/** 每批星辰爆炸的命中贡献预算；预留先于 hurt，回调重入时仍共享上限。 */
public final class StarlessDamageLedger {
    private final int cap;
    private final Map<UUID, Integer> used = new HashMap<>();

    public StarlessDamageLedger(int cap) {
        if (cap < 1 || cap > StarlessStar.MAX_STARS)
            throw new IllegalArgumentException("星阵命中上限越界");
        this.cap = cap;
    }

    public Reservation reserve(UUID target, List<Float> contributions) {
        int remaining = cap - used.getOrDefault(target, 0);
        List<Float> values = contributions.stream().filter(value -> value != null
                && Float.isFinite(value) && value > 0).sorted(Comparator.reverseOrder()).limit(Math.max(0, remaining)).toList();
        float total = 0;
        for (float value : values)
            total += value;
        if (!Float.isFinite(total))
            throw new IllegalArgumentException("星阵伤害总量越界");
        int count = values.size();
        used.merge(target, count, Integer::sum);
        return new Reservation(target, count, total);
    }

    public final class Reservation implements AutoCloseable {
        private final UUID target;
        private final int count;
        private final float damage;
        private boolean committed, closed;

        private Reservation(UUID target, int count, float damage) {
            this.target = target;
            this.count = count;
            this.damage = damage;
        }

        public float damage() { return damage; }
        public int count() { return count; }
        public void commit() { committed = true; }

        @Override
        public void close() {
            if (closed)
                return;
            closed = true;
            if (!committed) {
                // 只回滚本次预留，不能覆盖 hurt 回调中已提交的另一颗星辰。
                int left = used.getOrDefault(target, 0) - count;
                if (left <= 0)
                    used.remove(target);
                else
                    used.put(target, left);
            }
        }
    }
}
