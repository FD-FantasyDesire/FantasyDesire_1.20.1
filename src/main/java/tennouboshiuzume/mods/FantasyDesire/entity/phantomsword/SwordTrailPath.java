package tennouboshiuzume.mods.FantasyDesire.entity.phantomsword;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** 世界坐标路径按飞行 tick 保存，子步不会缩短尾迹寿命；历史批次不可移动。 */
public final class SwordTrailPath {
    private record Batch(int sequence, List<Vec3> points) {}
    private final Deque<Batch> batches = new ArrayDeque<>();
    private int latest = -1;

    public boolean append(int sequence, List<Vec3> points, int lifetime) {
        if (sequence <= latest || points.isEmpty()) return false;
        latest = sequence;
        if (lifetime <= 0) { batches.clear(); return true; }
        batches.addLast(new Batch(sequence, List.copyOf(points)));
        while (!batches.isEmpty() && batches.getFirst().sequence <= sequence - Math.max(1, lifetime))
            batches.removeFirst();
        return true;
    }

    /** 最新 tick 沿实际折线路径推进，不跨过碰撞节点做端点直插值。 */
    public List<Vec3> sample(float partial) {
        List<Vec3> result = new ArrayList<>();
        for (Batch batch : batches) {
            List<Vec3> points = batch.points;
            double length = 0;
            for (int i = 1; i < points.size(); i++) length += points.get(i).distanceTo(points.get(i - 1));
            double remaining = batch.sequence == latest ? length * Math.max(0, Math.min(1, partial)) : length;
            add(result, points.get(0));
            for (int i = 1; i < points.size(); i++) {
                Vec3 start = points.get(i - 1), end = points.get(i);
                double segment = start.distanceTo(end);
                if (segment > remaining && segment > 1e-8) {
                    add(result, start.lerp(end, remaining / segment));
                    break;
                }
                add(result, end);
                remaining -= segment;
            }
        }
        java.util.Collections.reverse(result);
        return result;
    }

    private static void add(List<Vec3> points, Vec3 point) {
        if (points.isEmpty() || points.get(points.size() - 1).distanceToSqr(point) > 1e-12) points.add(point);
    }
}
