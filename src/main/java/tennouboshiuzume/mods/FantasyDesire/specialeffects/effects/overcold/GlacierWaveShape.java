package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.overcold;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 服务端与顶点着色器共用的 32 格有限路径、确定性随机与晶体覆盖约定。 */
public final class GlacierWaveShape {
    public static final double WAVE_LENGTH = 32.0;
    public static final double PROPAGATION_SECONDS = 1.00;
    public static final double AIR_CONE_RADIUS = 9.0;
    public static final double CONE_SLOPE = AIR_CONE_RADIUS / WAVE_LENGTH;
    public static final int CRYSTALS = 144;
    public static final int TERRAIN_SAMPLES = 99;
    public static final float NO_GROUND = -1024.0F;
    public static final int LIFE_TICKS = 100;

    private GlacierWaveShape() { }

    public static double halfWidth(double along) {
        return 0.65 + 4.85 * along;
    }

    /** 最多 99 次短碰撞射线（33 行每格一采样 × 左中右 3 列），逐行跟随高度；不加载新区块或取整列最高屋顶。 */
    public static float[] sampleTerrain(ServerLevel level, LivingEntity owner, Vec3 center, Vec3 axis) {
        float[] heights = new float[TERRAIN_SAMPLES];
        Vec3 side = side(axis);
        double previous = center.y;
        for (int row = 0; row < 33; row++) {
            double along = row / 32.0;
            double next = previous;
            for (int lane = 0; lane < 3; lane++) {
                Vec3 point = center.add(axis.scale(along * WAVE_LENGTH)).add(side.scale((lane - 1) * halfWidth(along)));
                float height = NO_GROUND;
                if (level.hasChunkAt(BlockPos.containing(point.x, previous, point.z))) {
                    Vec3 from = new Vec3(point.x, previous + 3.0, point.z);
                    Vec3 to = new Vec3(point.x, previous - 4.5, point.z);
                    var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, owner));
                    if (hit.getType() == HitResult.Type.BLOCK && hit.getDirection() == net.minecraft.core.Direction.UP) {
                        height = (float) (hit.getLocation().y + 0.04 - center.y);
                        if (lane == 1) next = hit.getLocation().y + 0.04;
                    }
                }
                heights[row * 3 + lane] = height;
            }
            previous = next;
        }
        return heights;
    }

    public static Vec3 side(Vec3 axis) {
        Vec3 reference = Math.abs(axis.y) > 0.98 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        return axis.cross(reference).normalize();
    }

    // 对齐 GLSL uint 溢出及低 24 位，施放瞬间固定形态。
    public static double random(int seed, int index, int channel) {
        int v = seed ^ ((index + 1) * 0x9e3779b9) ^ ((channel + 1) * 0x85ebca6b);
        v ^= v >>> 16; v *= 0x7feb352d; v ^= v >>> 15; v *= 0x846ca68b; v ^= v >>> 16;
        return (v & 0xffffff) / 16777216.0;
    }

    public static List<Crystal> crystals(Vec3 center, Vec3 axis, int seed, boolean air, float[] terrain) {
        List<Crystal> result = new ArrayList<>(CRYSTALS);
        Vec3 baseSide = side(axis), baseUp = baseSide.cross(axis).normalize();
        for (int shard = 0; shard < CRYSTALS; shard++) {
            double along = Math.pow((shard + 0.12 + random(seed, shard, 31) * 0.76) / CRYSTALS, 0.75);
            double roll = air ? random(seed, shard, 50) * Math.PI * 2 : 0;
            Vec3 side = baseSide.scale(Math.cos(roll)).add(baseUp.scale(Math.sin(roll)));
            Vec3 up = baseUp.scale(Math.cos(roll)).subtract(baseSide.scale(Math.sin(roll)));
            double lane = (random(seed, shard, 32) * 2 - 1) * 0.92;
            double offset = 0;
            if (!air) {
                int row = Math.min(32, (int) Math.floor(along * 32 + 0.5));
                int col = Math.max(0, Math.min(2, (int) Math.floor(lane + 1.5)));
                offset = terrain[row * 3 + col];
                if (offset <= NO_GROUND + 1) continue;
            }
            Vec3 root = center.add(axis.scale(along * WAVE_LENGTH)).add(side.scale(lane * halfWidth(along)))
                    .add(0, offset, 0).subtract(up.scale(0.16));
            if (air) {
                double axial = 0.5 + along * (WAVE_LENGTH - 4.5);
                root = center.add(axis.scale(axial)).add(up.scale((lane + 1) * 0.10 * axial * CONE_SLOPE));
            }
            Vec3 grow = axis.scale(0.35 + random(seed, shard, 34) * 0.5).add(up.scale(0.82))
                    .add(side.scale((random(seed, shard, 33) - 0.5) * 1.05)).normalize();
            double scale = 0.60 + 2.85 * Math.pow(along, 1.12);
            double height = (0.62 + 0.80 * random(seed, shard, 35)) * scale;
            double radius = (0.15 + 0.16 * random(seed, shard, 36)) * scale;
            if (air) {
                double z = root.subtract(center).dot(axis);
                double radial = root.subtract(center).subtract(axis.scale(z)).length();
                double allowance = Math.min(WAVE_LENGTH - z, (z * CONE_SLOPE - radial) / Math.sqrt(1 + CONE_SLOPE * CONE_SLOPE));
                double fit = Math.min(1, Math.max(0, allowance) / (height + radius * 1.2));
                height *= fit;
                radius *= fit;
            }
            double birth = 0.12 + along * PROPAGATION_SECONDS + (random(seed, shard, 30) - 0.5) * 0.08;
            result.add(new Crystal(root, grow, height, radius, birth));
        }
        return result;
    }

    /** 固定 32 格长、末端半径 9.0 格的实心圆锥；前沿按传播时间展开。 */
    public static boolean coneCovers(Vec3 origin, Vec3 axis, AABB box, double age) {
        if (age <= 0.12 || age >= 5) return false;
        double length = WAVE_LENGTH * Math.min(1, (age - 0.12) / PROPAGATION_SECONDS);
        Vec3 p = box.getCenter();
        for (int i = 0; i < 64; i++) {
            Vec3 q = projectCone(p.subtract(origin), axis, length).add(origin);
            Vec3 next = new Vec3(Math.max(box.minX, Math.min(box.maxX, q.x)),
                    Math.max(box.minY, Math.min(box.maxY, q.y)), Math.max(box.minZ, Math.min(box.maxZ, q.z)));
            if (q.distanceToSqr(next) <= 0.0001) return true;
            if (next.distanceToSqr(p) < 1.0E-14) return false;
            p = next;
        }
        return false;
    }

    private static Vec3 projectCone(Vec3 point, Vec3 axis, double length) {
        double z = point.dot(axis);
        Vec3 transverse = point.subtract(axis.scale(z));
        double radius = transverse.length();
        if (z >= 0 && z <= length && radius <= z * CONE_SLOPE) return point;
        double bestZ = Math.max(0, Math.min(length, z)), bestR = 0;
        double best = (z - bestZ) * (z - bestZ) + radius * radius;
        double capR = Math.max(0, Math.min(length * CONE_SLOPE, radius));
        double capD = (z - length) * (z - length) + (radius - capR) * (radius - capR);
        if (capD < best) { best = capD; bestZ = length; bestR = capR; }
        double sideZ = Math.max(0, Math.min(length, (z + radius * CONE_SLOPE) / (1 + CONE_SLOPE * CONE_SLOPE)));
        double sideR = sideZ * CONE_SLOPE;
        double sideD = (z - sideZ) * (z - sideZ) + (radius - sideR) * (radius - sideR);
        if (sideD < best) { bestZ = sideZ; bestR = sideR; }
        return axis.scale(bestZ).add(radius > 1.0E-10 ? transverse.scale(bestR / radius) : Vec3.ZERO);
    }

    public static AABB coneBounds(Vec3 origin, Vec3 axis) {
        Vec3 end = origin.add(axis.scale(WAVE_LENGTH));
        double x = AIR_CONE_RADIUS * Math.sqrt(Math.max(0, 1 - axis.x * axis.x));
        double y = AIR_CONE_RADIUS * Math.sqrt(Math.max(0, 1 - axis.y * axis.y));
        double z = AIR_CONE_RADIUS * Math.sqrt(Math.max(0, 1 - axis.z * axis.z));
        return new AABB(Math.min(origin.x, end.x - x), Math.min(origin.y, end.y - y), Math.min(origin.z, end.z - z),
                Math.max(origin.x, end.x + x), Math.max(origin.y, end.y + y), Math.max(origin.z, end.z + z));
    }

    /** 扩张晶轴与实体包围盒相交，覆盖随固定 0.3 秒射出阶段增长。 */
    public record Crystal(Vec3 root, Vec3 axis, double height, double radius, double birth) {
        public boolean covers(AABB box, double age) {
            if (age <= birth || age >= 5) return false;
            double t = Math.min(1, (age - birth) / 0.30), growth = t * t * (3 - 2 * t);
            double scale = 0.06 + 0.94 * growth;
            Vec3 start = root.subtract(axis.scale((1 - growth) * (height * 0.58 + 0.48)));
            Vec3 end = start.add(axis.scale(height * scale));
            AABB expanded = box.inflate(radius * scale);
            return expanded.contains(start) || expanded.contains(end) || expanded.clip(start, end).isPresent();
        }
        public AABB bounds() {
            return new AABB(root.subtract(axis.scale(height * 0.58 + 0.48)),
                    root.add(axis.scale(height))).inflate(radius * 1.2);
        }
    }
}
