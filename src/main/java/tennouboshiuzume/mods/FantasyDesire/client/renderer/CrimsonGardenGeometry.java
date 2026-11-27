package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;

/**
 * 永恒庭院三维异界血花、魔树克利弗荆棘根须、红绳悬星链接与百合星几何生成器。
 * 无 Minecraft/GL 依赖，与 shaderDev/CrimsonGarden/bake_assets.py 共享同一数学造型契约：
 *   - 桶 A（写深度实体暗核）：2=暗血荆棘茎与基爪、3=底层暗血泼墨肉萼、9=中心纯黑吞光虚无奇点核、
 *     15=外展锯齿上升黑墨刺背衬、7=克利弗荆棘根须外皮（18=湮灭奇点球由静态 OBJ 加载）
 *   - 桶 B（预乘半透明+加色发光）：4=荧光猩红向上锋利倒钩血丝冠、1=紧绷猩红缚灵细绳、
 *     16=缠绕痉挛黑影触须、17=猎物胸口黑芯猩红裂星死印、5=百合星/飞散星屑/余烬、
 *     10=黑红泼墨残影拖尾、14=魔树根须高压血浆流（19/11/20 由静态 OBJ 加载）
 */
public final class CrimsonGardenGeometry {
    private static final double TAU = Math.PI * 2.0;

    private CrimsonGardenGeometry() { }

    public record P(double x, double y, double z) {
        public P add(P p) { return new P(x + p.x, y + p.y, z + p.z); }
        public P add(double a, double b, double c) { return new P(x + a, y + b, z + c); }
        public P sub(P p) { return new P(x - p.x, y - p.y, z - p.z); }
        public P mul(double n) { return new P(x * n, y * n, z * n); }
        public double dot(P p) { return x * p.x + y * p.y + z * p.z; }
        public P cross(P p) { return new P(y * p.z - z * p.y, z * p.x - x * p.z, x * p.y - y * p.x); }
        public double length() { return Math.sqrt(dot(this)); }
        public P unit() { double n = length(); return n < 1e-9 ? new P(0, 1, 0) : mul(1.0 / n); }
        public P mix(P p, double t) { return mul(1.0 - t).add(p.mul(t)); }
    }

    public interface Ground { P sample(double x, double z); }

    public record Mesh(float[] data) {
        public int vertices() { return data.length / 9; }
    }

    /** 按桶 A（写深度实体）与桶 B（预乘半透明+发光）切分后的顶点缓存，供每帧零分配上传。 */
    public record SplitMesh(float[] solid, float[] energy) {
        public static final SplitMesh EMPTY = new SplitMesh(new float[0], new float[0]);
        public int totalVertices() { return (solid.length + energy.length) / 9; }
    }

    public static boolean isSolidMaterial(int kind) {
        return kind == 2 || kind == 3 || kind == 7 || kind == 9 || kind == 15 || kind == 18;
    }

    public static SplitMesh splitByBucket(Mesh mesh) {
        if (mesh == null || mesh.data().length == 0) return SplitMesh.EMPTY;
        float[] src = mesh.data();
        int solidFloats = 0;
        int energyFloats = 0;
        for (int i = 0; i + 26 < src.length; i += 27) {
            int color = Float.floatToRawIntBits(src[i + 8]);
            int kind = (color >> 16) & 255;
            if (isSolidMaterial(kind)) solidFloats += 27;
            else energyFloats += 27;
        }
        float[] solid = new float[solidFloats];
        float[] energy = new float[energyFloats];
        int si = 0, ei = 0;
        for (int i = 0; i + 26 < src.length; i += 27) {
            int color = Float.floatToRawIntBits(src[i + 8]);
            int kind = (color >> 16) & 255;
            if (isSolidMaterial(kind)) {
                System.arraycopy(src, i, solid, si, 27);
                si += 27;
            } else {
                System.arraycopy(src, i, energy, ei, 27);
                ei += 27;
            }
        }
        return new SplitMesh(solid, energy);
    }

    public static final class Builder {
        private float[] data = new float[65536];
        private int count;
        private int node;
        private P camera = new P(16, 19, 26);

        /** 动态粒子与胸口死印公告板朝向实际镜头；离线参考默认匹配预览相机。 */
        public void camera(P position) {
            if (position == null || !Double.isFinite(position.x) || !Double.isFinite(position.y) || !Double.isFinite(position.z)) {
                throw new IllegalArgumentException("非有限粒子相机");
            }
            camera = position;
        }

        public void node(int id) {
            if (id < 0 || id >= 25) throw new IllegalArgumentException("节点越界");
            node = id;
        }

        private static int toByte(double v) {
            return (int) Math.round(Math.max(0.0, Math.min(1.0, v)) * 255.0);
        }

        /** 新版统一顶点写入：UV0 为真实二维贴图坐标，Color 编码 (material, p1, p2, nodeId)。 */
        public void vertexUv(P p, P normal, double u, double v, int kind, double p1, double p2) {
            if (count + 9 > 9_000_000) throw new IllegalStateException("血庭顶点预算越界");
            if (count + 9 > data.length) data = Arrays.copyOf(data, Math.min(9_000_000, data.length * 2));
            int color = ((node & 255) << 24) | ((kind & 255) << 16) | (toByte(p1) << 8) | toByte(p2);
            data[count++] = (float) p.x;
            data[count++] = (float) p.y;
            data[count++] = (float) p.z;
            data[count++] = (float) normal.x;
            data[count++] = (float) normal.y;
            data[count++] = (float) normal.z;
            data[count++] = (float) u;
            data[count++] = (float) v;
            data[count++] = Float.intBitsToFloat(color);
        }

        /** 兼容旧调用签名的顶点写入。 */
        public void vertex(P p, P normal, P root, int kind, double weight) {
            vertexUv(p, normal, root.x, root.z, kind, weight, 0.0);
        }

        public void triUv(P a, P b, P c, P na, P nb, P nc,
                          double ua, double va, double ub, double vb, double uc, double vc,
                          int kind, double p1a, double p1b, double p1c, double p2) {
            P fn = b.sub(a).cross(c.sub(a));
            if (fn.length() < 1e-8) return;
            P unitFn = fn.unit();
            vertexUv(a, na != null ? na : unitFn, ua, va, kind, p1a, p2);
            vertexUv(b, nb != null ? nb : unitFn, ub, vb, kind, p1b, p2);
            vertexUv(c, nc != null ? nc : unitFn, uc, vc, kind, p1c, p2);
        }

        public void quadUv(P a, P b, P c, P d, P na, P nb, P nc, P nd,
                           double ua, double va, double ub, double vb, double uc, double vc, double ud, double vd,
                           int kind, double p1a, double p1b, double p1c, double p1d, double p2) {
            triUv(a, b, c, na, nb, nc, ua, va, ub, vb, uc, vc, kind, p1a, p1b, p1c, p2);
            triUv(a, c, d, na, nc, nd, ua, va, uc, vc, ud, vd, kind, p1a, p1c, p1d, p2);
        }

        public void tri(P a, P b, P c, P root, int kind) {
            P n = b.sub(a).cross(c.sub(a));
            if (n.length() < 1e-8) return;
            n = n.unit();
            vertexUv(a, n, 0, 0, kind, 0.5, 0.0);
            vertexUv(b, n, 1, 0, kind, 0.5, 0.0);
            vertexUv(c, n, 0.5, 1, kind, 0.5, 0.0);
        }

        public Mesh finish() { return new Mesh(Arrays.copyOf(data, count)); }
        public int vertices() { return count / 9; }
    }

    private static double smooth(double a, double b, double x) {
        double t = Math.max(0.0, Math.min(1.0, (x - a) / (b - a)));
        return t * t * (3.0 - 2.0 * t);
    }

    private static P bezier(P a, P b, P c, P d, double t) {
        double u = 1.0 - t;
        return a.mul(u * u * u).add(b.mul(3.0 * u * u * t)).add(c.mul(3.0 * u * t * t)).add(d.mul(t * t * t));
    }

    /** 每朵花固定的确定性形态采样；与帧时间、展开进度和 LOD 无关，缓存重建不跳变。 */
    private static double variation(double seed, int lane) {
        long bits = Double.doubleToLongBits(seed) + 0x9E3779B97F4A7C15L * (lane + 1L);
        bits = (bits ^ (bits >>> 30)) * 0xBF58476D1CE4E5B9L;
        bits = (bits ^ (bits >>> 27)) * 0x94D049BB133111EBL;
        return ((bits ^ (bits >>> 31)) >>> 11) * 0x1.0p-53;
    }

    /** 平行输运封闭圆/棱管：带真实纵向 UV、可选螺旋棱脊与双端封口，仰视绝不镂空。 */
    private static void closedTube(Builder out, List<P> path, double[] radii, double flatten, int sides,
                                   int kind, double p2, double vRepeat, double ribAmp, int ribFreq) {
        int n = path.size();
        if (n < 2 || n != radii.length || sides < 3 || sides > 16) return;
        P[][] pts = new P[n][sides];
        P[][] nrms = new P[n][sides];
        P frame = new P(1, 0, 0);
        for (int i = 0; i < n; i++) {
            P tang = path.get(Math.min(i + 1, n - 1)).sub(path.get(Math.max(0, i - 1))).unit();
            frame = frame.sub(tang.mul(frame.dot(tang)));
            if (frame.length() < 0.05) {
                frame = tang.cross(Math.abs(tang.y) < 0.9 ? new P(0, 1, 0) : new P(0, 0, 1));
            }
            frame = frame.unit();
            P binorm = tang.cross(frame).unit();
            double t = (double) i / (n - 1);
            for (int j = 0; j < sides; j++) {
                double ang = j * TAU / sides;
                double rib = ribAmp > 0.0 ? (1.0 + ribAmp * Math.sin(ang * ribFreq + t * 14.0)) : 1.0;
                double ca = Math.cos(ang), sa = Math.sin(ang);
                double r = radii[i] * rib;
                pts[i][j] = path.get(i).add(frame.mul(ca * r)).add(binorm.mul(sa * r * flatten));
                nrms[i][j] = frame.mul(ca).add(binorm.mul(sa / Math.max(flatten, 0.15))).unit();
            }
        }
        for (int i = 0; i < n - 1; i++) {
            double t0 = (double) i / (n - 1);
            double t1 = (double) (i + 1) / (n - 1);
            for (int j = 0; j < sides; j++) {
                int k = (j + 1) % sides;
                double u0 = (double) j / sides, u1 = (double) (j + 1) / sides;
                out.quadUv(
                        pts[i][j], pts[i][k], pts[i + 1][k], pts[i + 1][j],
                        nrms[i][j], nrms[i][k], nrms[i + 1][k], nrms[i + 1][j],
                        u0, t0 * vRepeat, u1, t0 * vRepeat, u1, t1 * vRepeat, u0, t1 * vRepeat,
                        kind, t0, t0, t1, t1, p2
                );
            }
        }
        // 双端封口（确保近景与仰视无空洞）
        P pStart = path.get(0), pEnd = path.get(n - 1);
        for (int j = 0; j < sides; j++) {
            int k = (j + 1) % sides;
            out.triUv(pStart, pts[0][k], pts[0][j], null, null, null, 0.5, 0, 0, 0, 1, 0, kind, 0, 0, 0, p2);
            out.triUv(pEnd, pts[n - 1][j], pts[n - 1][k], null, null, null, 0.5, 1, 0, 1, 1, 1, kind, 1, 1, 1, p2);
        }
    }

    /** 宽面立体封边肉萼 / 上升黑墨背刺：上表面 + 下表面 + 厚侧封边，绝非单薄纸片。 */
    private static void beveledBlade(Builder out, P p0, P c1, P c2, P p3, double halfWidth, double thickness,
                                     P sideHint, int segs, int across, int kind, double p2,
                                     double cup, double widthPower) {
        P[][] top = new P[segs + 1][across + 1];
        P[][] bot = new P[segs + 1][across + 1];
        P[][] topN = new P[segs + 1][across + 1];
        P[][] botN = new P[segs + 1][across + 1];
        for (int i = 0; i <= segs; i++) {
            double t = (double) i / segs;
            P pos = bezier(p0, c1, c2, p3, t);
            P fwd = bezier(p0, c1, c2, p3, Math.min(1.0, t + 0.005));
            P bwd = bezier(p0, c1, c2, p3, Math.max(0.0, t - 0.005));
            P tang = fwd.sub(bwd).unit();
            P side = sideHint.sub(tang.mul(sideHint.dot(tang)));
            if (side.length() < 1e-5) side = tang.cross(new P(0, 1, 0));
            side = side.unit();
            P up = side.cross(tang).unit();
            double env = Math.max(0.015, Math.pow(Math.max(0.0, Math.sin(Math.PI * (0.06 + 0.94 * t))), widthPower));
            double hw = halfWidth * env;
            double ht = thickness * Math.max(0.12, 1.0 - 0.82 * t);
            for (int j = 0; j <= across; j++) {
                double s = (double) j / across * 2.0 - 1.0;
                double arch = (s * s - 0.45) * cup * hw;
                P mid = pos.add(side.mul(s * hw)).add(up.mul(arch));
                double edgeT = ht * Math.max(0.18, 1.0 - 0.68 * s * s);
                top[i][j] = mid.add(up.mul(edgeT * 0.55));
                bot[i][j] = mid.add(up.mul(-edgeT * 0.45));
                topN[i][j] = up.add(side.mul(s * 0.35)).unit();
                botN[i][j] = up.mul(-1.0).add(side.mul(s * 0.35)).unit();
            }
        }
        for (int i = 0; i < segs; i++) {
            double t0 = (double) i / segs, t1 = (double) (i + 1) / segs;
            for (int j = 0; j < across; j++) {
                double u0 = (double) j / across, u1 = (double) (j + 1) / across;
                out.quadUv(
                        top[i][j], top[i][j + 1], top[i + 1][j + 1], top[i + 1][j],
                        topN[i][j], topN[i][j + 1], topN[i + 1][j + 1], topN[i + 1][j],
                        u0, t0, u1, t0, u1, t1, u0, t1, kind, t0, t0, t1, t1, p2
                );
                out.quadUv(
                        bot[i][j], bot[i + 1][j], bot[i + 1][j + 1], bot[i][j + 1],
                        botN[i][j], botN[i + 1][j], botN[i + 1][j + 1], botN[i][j + 1],
                        u0, t0, u0, t1, u1, t1, u1, t0, kind, t0, t1, t1, t0, p2
                );
            }
            for (int edge = 0; edge < 2; edge++) {
                int j = edge == 0 ? 0 : across;
                double u = edge;
                out.quadUv(
                        top[i][j], bot[i][j], bot[i + 1][j], top[i + 1][j],
                        null, null, null, null,
                        u, t0, u, t0, u, t1, u, t1, kind, t0, t0, t1, t1, p2
                );
            }
        }
    }

    private static P flowerCrown(P base, double scale, double seed) {
        // 提高花冠相对高度，确保最底层全部向下弯曲的花瓣自然悬离地面，绝不沉入地板。
        return base.add(
                (variation(seed, 2) - 0.5) * 0.12 * scale,
                (0.86 + 0.08 * variation(seed, 3)) * scale,
                (variation(seed, 4) - 0.5) * 0.12 * scale
        );
    }

    /** 花体、花冠焦点与地表血脉共用固定形态种子。 */
    public static double nodeSeed(Node node) { return node.id() * 17.17 + 1.7; }

    /** 与花瓣实际起点共用固定种子，终幕奇点球、汇流与爆发始终聚焦在母花 Crown。 */
    public static P nodeCrown(Node node) {
        double scale = node.id() == 0 ? 2.85 * (1.0 + node.stage() * 0.08) : 0.58 + node.stage() * 0.24;
        return flowerCrown(point(node.position()).add(0, 0.03, 0), scale, nodeSeed(node));
    }

    public static P point(Point p) { return new P(p.x(), p.y(), p.z()); }

    /**
     * 四层精准比例雕塑感彼岸花（同源笔触，稳稳悬离地面绝不沉地）：
     *   设中心花瓣基准高度 H_center = 1.12 * scale：
     *   1) 纤细扎地暗血主茎 + 4 根贴地锚爪（桶 A, mat=2）
     *   2) 第 1 层 · 中心主峰花瓣（饱满高昂上弯，高度 ≈ 1.00 * H_center）
     *   3) 第 2 层 · 靠外一层细瓣（显著收细，柔和上弯，高度 ≈ 0.72 * H_center）
     *   4) 第 3 层 · 靠外二层加长细瓣（显著收细且更长，弯曲后高度 ≈ 0.50 * H_center）
     *   5) 第 4 层 · 最底层细反曲花瓣（收细 S 反曲：先朝下弯垂，近边缘折转朝上翘起，尖端高度 ≈ 0.25 * H_center）
     *   6) 中心细腻发光花蕊点缀（桶 B, mat=4，随第 1 层主峰柔和上扬）
     */
    public static void nodeFlower(Builder b, Node node, double age, double finale, boolean cancelled, boolean detailed) {
        b.node(node.id());
        int stage = node.stage();
        boolean isCenter = node.id() == 0;
        double seed = nodeSeed(node);
        double scale = isCenter ? 2.85 * (1.0 + stage * 0.08) : 0.58 + stage * 0.24;
        if (scale < 0.015) return;

        P root = point(node.position()).add(0, 0.03, 0);
        P head = flowerCrown(root, scale, seed);
        double hCenter = 1.12 * scale;

        // 1. 纤细暗血主茎 + 贴地 4 根根爪（桶 A, mat=2）
        int stemSegs = detailed ? (isCenter ? 7 : 5) : 3;
        List<P> stemPath = new ArrayList<>(stemSegs + 1);
        double[] stemR = new double[stemSegs + 1];
        for (int i = 0; i <= stemSegs; i++) {
            double t = (double) i / stemSegs;
            stemPath.add(bezier(root, root.add(0, 0.30 * scale, 0), head.add(0, -0.26 * scale, 0), head, t));
            stemR[i] = scale * (0.036 * (1.0 - 0.52 * t) + 0.036 * t * t * t * t);
        }
        closedTube(b, stemPath, stemR, 1.0, detailed ? (isCenter ? 6 : 4) : 3, 2, 0.3, 2.0, 0.08, 3);
        if (detailed || isCenter) {
            for (int claw = 0; claw < 4; claw++) {
                double ca = seed + claw * TAU / 4.0;
                P cd = new P(Math.cos(ca), 0, Math.sin(ca));
                P cStart = root.add(0, 0.10 * scale, 0);
                P cEnd = root.add(cd.mul(0.22 * scale));
                P cMid = root.add(cd.mul(0.12 * scale)).add(0, 0.04 * scale, 0);
                List<P> cPath = new ArrayList<>(5);
                double[] cRad = new double[5];
                for (int i = 0; i <= 4; i++) {
                    double t = i / 4.0;
                    cPath.add(bezier(cStart, cMid, cMid, cEnd, t));
                    cRad[i] = scale * (0.022 * (1.0 - 0.80 * t));
                }
                closedTube(b, cPath, cRad, 1.0, 3, 2, 0.7, 1.0, 0.0, 1);
            }
        }

        // 2. 第 1 层（中心主峰：最纤细修长、最高昂上弯，高度 ≈ 1.00 * H_center；每往外一层依次略微变粗）
        int centerCount = isCenter ? (8 + stage) : (detailed ? (5 + stage / 2) : 4);
        int centerSegs = detailed ? (isCenter ? 8 : 5) : 4;
        for (int j = 0; j < centerCount; j++) {
            int lane = 16 + j * 10;
            double a = seed + (j + (variation(seed, lane) - 0.5) * 0.42) * TAU / centerCount;
            P rad = new P(Math.cos(a), 0, Math.sin(a));
            P side = new P(-rad.z, 0, rad.x);
            double sway = (variation(seed, lane + 1) - 0.5) * 0.22 * scale;
            double reach = scale * (0.58 + 0.22 * variation(seed, lane + 2)) * (1.0 + stage * 0.04);
            double height = hCenter * (0.88 + 0.22 * variation(seed, lane + 3)) * (1.0 + stage * 0.04);
            double halfW = scale * (0.015 + 0.003 * variation(seed, lane + 4));
            P start = head.add(rad.mul(0.04 * scale)).add(0, 0.02 * scale, 0);
            P c1 = start.add(rad.mul(reach * 0.58)).add(side.mul(-sway * 0.3)).add(0, height * 0.16, 0);
            P c2 = start.add(rad.mul(reach * 1.02)).add(side.mul(sway * 0.7)).add(0, height * 0.62, 0);
            P end = start.add(rad.mul(reach * 0.62)).add(side.mul(sway * 1.05)).add(0, height, 0);
            beveledBlade(b, start, c1, c2, end, halfW, scale * 0.006, side, centerSegs, 2, 3, 0.95, 0.14, 0.80);
        }

        // 3. 第 2 层（靠外一层：比第 1 层略微变粗一点点，柔和上弯，高度 ≈ 0.72 * H_center）
        int ring2Count = isCenter ? (10 + stage) : (detailed ? (6 + stage / 2) : 4);
        int ring2Segs = detailed ? (isCenter ? 8 : 5) : 4;
        for (int j = 0; j < ring2Count; j++) {
            int lane = 140 + j * 10;
            double a = seed + 0.26 + (j + (variation(seed, lane) - 0.5) * 0.42) * TAU / ring2Count;
            P rad = new P(Math.cos(a), 0, Math.sin(a));
            P side = new P(-rad.z, 0, rad.x);
            double sway = (variation(seed, lane + 1) - 0.5) * 0.24 * scale;
            double reach = scale * (0.86 + 0.22 * variation(seed, lane + 2)) * (1.0 + stage * 0.04);
            double height = hCenter * (0.64 + 0.16 * variation(seed, lane + 3)) * (1.0 + stage * 0.04);
            double halfW = scale * (0.020 + 0.004 * variation(seed, lane + 4));
            P start = head.add(rad.mul(0.06 * scale));
            P c1 = start.add(rad.mul(reach * 0.54)).add(side.mul(-sway * 0.25)).add(0, -0.02 * scale, 0);
            P c2 = start.add(rad.mul(reach * 1.02)).add(side.mul(sway * 0.70)).add(0, height * 0.56, 0);
            P end = start.add(rad.mul(reach * 0.84)).add(side.mul(sway * 1.05)).add(0, height, 0);
            beveledBlade(b, start, c1, c2, end, halfW, scale * 0.0075, side, ring2Segs, 2, 3, 0.70, 0.14, 0.78);
        }

        // 4. 第 3 层（靠外二层：再略微变粗一点且明显更长，弯曲后尖端高度 ≈ 0.50 * H_center）
        int ring3Count = isCenter ? (11 + stage) : (detailed ? (6 + stage) : 5);
        int ring3Segs = detailed ? (isCenter ? 9 : 6) : 4;
        for (int j = 0; j < ring3Count; j++) {
            int lane = 280 + j * 10;
            double a = seed + 0.52 + (j + (variation(seed, lane) - 0.5) * 0.42) * TAU / ring3Count;
            P rad = new P(Math.cos(a), 0, Math.sin(a));
            P side = new P(-rad.z, 0, rad.x);
            double sway = (variation(seed, lane + 1) - 0.5) * 0.30 * scale;
            double reach = scale * (1.22 + 0.28 * variation(seed, lane + 2)) * (1.0 + stage * 0.04);
            double height = hCenter * (0.46 + 0.09 * variation(seed, lane + 3)) * (1.0 + stage * 0.04);
            double halfW = scale * (0.026 + 0.005 * variation(seed, lane + 4));
            P start = head.add(rad.mul(0.07 * scale)).add(0, -0.02 * scale, 0);
            P c1 = start.add(rad.mul(reach * 0.50)).add(side.mul(-sway * 0.2)).add(0, -0.10 * scale, 0);
            P c2 = start.add(rad.mul(reach * 0.98)).add(side.mul(sway * 0.75)).add(0, height * 0.45, 0);
            P end = start.add(rad.mul(reach * 1.00)).add(side.mul(sway * 1.05)).add(0, height, 0);
            beveledBlade(b, start, c1, c2, end, halfW, scale * 0.009, side, ring3Segs, 2, 3, 0.45, 0.14, 0.76);
        }

        // 5. 第 4 层（最底层：再略微变粗一点、反曲 S 形——先朝下弯曲，近边缘折转朝上弯曲，尖端高度 ≈ 0.25 * H_center）
        int ring4Count = isCenter ? (12 + stage) : (detailed ? (6 + stage) : 5);
        int ring4Segs = detailed ? (isCenter ? 10 : 6) : 5;
        for (int j = 0; j < ring4Count; j++) {
            int lane = 420 + j * 10;
            double a = seed + 0.14 + (j + (variation(seed, lane) - 0.5) * 0.42) * TAU / ring4Count;
            P rad = new P(Math.cos(a), 0, Math.sin(a));
            P side = new P(-rad.z, 0, rad.x);
            double sway = (variation(seed, lane + 1) - 0.5) * 0.32 * scale;
            double reach = scale * (1.28 + 0.28 * variation(seed, lane + 2)) * (1.0 + stage * 0.03);
            double dip = scale * (0.36 + 0.12 * variation(seed, lane + 3));
            double tipH = hCenter * (0.22 + 0.06 * variation(seed, lane + 4)) * (1.0 + stage * 0.03);
            double halfW = scale * (0.032 + 0.006 * variation(seed, lane + 5));
            P start = head.add(rad.mul(0.06 * scale)).add(0, -0.04 * scale, 0);
            P c1 = start.add(rad.mul(reach * 0.40)).add(side.mul(sway * 0.20)).add(0, -dip, 0);
            P c2 = start.add(rad.mul(reach * 0.94)).add(side.mul(sway * 0.78)).add(0, -dip * 0.55, 0);
            P end = start.add(rad.mul(reach * 1.04)).add(side.mul(sway * 1.08)).add(0, tipH, 0);
            beveledBlade(b, start, c1, c2, end, halfW, scale * 0.0105, side, ring4Segs, 2, 3, 0.20, 0.12, 0.74);
        }

        // 6. 中心细长发光花蕊微芒（桶 B, mat=4；极纤细，不抢第 1 层轮廓）
        int stamenCount = isCenter ? (6 + stage) : (detailed ? (3 + stage / 2) : 2);
        int stSegs = detailed ? (isCenter ? 9 : 6) : 4;
        for (int j = 0; j < stamenCount; j++) {
            int lane = 560 + j * 9;
            double a = seed + 0.45 + (j + (variation(seed, lane) - 0.5) * 0.40) * TAU / stamenCount;
            P rad = new P(Math.cos(a), 0, Math.sin(a));
            P side = new P(-rad.z, 0, rad.x);
            double sway = (variation(seed, lane + 1) - 0.5) * 0.18 * scale;
            double reach = scale * (0.42 + 0.20 * variation(seed, lane + 2));
            double height = hCenter * (0.92 + 0.20 * variation(seed, lane + 3)) * (1.0 + stage * 0.04);
            P start = head.add(0, 0.03 * scale, 0);
            P c1 = start.add(rad.mul(reach * 0.55)).add(0, height * 0.22, 0);
            P c2 = start.add(rad.mul(reach * 0.92)).add(side.mul(sway * 0.7)).add(0, height * 0.68, 0);
            P tip = start.add(rad.mul(reach * 0.52)).add(side.mul(sway)).add(0, height, 0);
            List<P> path = new ArrayList<>(stSegs + 1);
            double[] radii = new double[stSegs + 1];
            double baseR = scale * (0.009 + 0.002 * variation(seed, lane + 4));
            for (int i = 0; i <= stSegs; i++) {
                double t = (double) i / stSegs;
                path.add(bezier(start, c1, c2, tip, t));
                radii[i] = Math.max(0.0020 * scale, baseR * Math.pow(1.0 - t * 0.86, 0.80));
            }
            closedTube(b, path, radii, 0.65, 3, 4, variation(seed, lane + 5), 1.4, 0.0, 1);
        }
    }

    /**
     * 魔树克利弗三维弧形活体荆棘根须桥（单层闭合实体，内部血脉脉动统一在 fd_crimson_solid 着色，彻底杜绝 Z-fighting 闪烁）：
     *   - 桶 A (mat=7): 6 边棱脊暗黑凝血荆棘外皮 + 沿弧 8 枚锯齿骨棘
     */
    public static void networkRoot(Builder b, Node child, Node parent, boolean detailed) {
        b.node(child.id());
        int segs = detailed ? CrimsonGardenState.ROOT_SEGMENTS : 6;
        List<P> path = new ArrayList<>(segs + 1);
        double[] radii = new double[segs + 1];
        for (int i = 0; i <= segs; i++) {
            double t = (double) i / segs;
            path.add(point(CrimsonGardenState.rootPoint(child.position(), parent.position(), child.id(), t)).add(0, 0.24, 0));
            radii[i] = 0.095 + 0.042 * Math.sin(Math.PI * t);
        }
        closedTube(b, path, radii, 0.92, detailed ? 6 : 4, 7, (child.id() % 7) / 7.0, 4.0, 0.22, 3);

        if (detailed) {
            for (int k = 1; k <= 8; k++) {
                double t = k / 9.0;
                int idx = Math.min(segs - 1, (int) (t * segs));
                P pos = path.get(idx);
                P tang = path.get(Math.min(segs, idx + 1)).sub(path.get(Math.max(0, idx - 1))).unit();
                P sa = tang.cross(Math.abs(tang.y) < 0.85 ? new P(0, 1, 0) : new P(1, 0, 0)).unit();
                P sb = tang.cross(sa).unit();
                double ang = child.id() * 1.9 + k * 2.15;
                P outDir = sa.mul(Math.cos(ang)).add(sb.mul(Math.sin(ang))).unit();
                P tip = pos.add(outDir.mul(0.30)).add(tang.mul(0.14));
                closedTube(b, List.of(pos, pos.mix(tip, 0.55), tip), new double[]{0.044, 0.022, 0.003},
                        0.8, 3, 7, 0.9, 1.0, 0.0, 1);
            }
        }
    }

    /**
     * 猎物链接三件套（桶 B）：
     *   1) mat=1:  笔直紧绷的刺目猩红缚灵细绳
     *   2) mat=16: 3 股缠绕痉挛的纯黑反影触须
     *   3) mat=17: 猎物胸口黑芯猩红裂星死印（内层黑瞳百合星 + 外层旋转棘刃锁环）
     */
    public static void networkTether(Builder b, P anchor, P target, double width, double age, boolean detailed) {
        double extend = smooth(0.0, 5.5, Math.max(0.0, age));
        if (extend <= 0.01) return;
        P end = anchor.mix(target, extend);
        P delta = end.sub(anchor);
        double dist = Math.max(0.01, delta.length());
        P dir = delta.unit();
        P sa = dir.cross(Math.abs(dir.y) < 0.88 ? new P(0, 1, 0) : new P(1, 0, 0)).unit();
        P sb = dir.cross(sa).unit();

        // 1. 笔直紧绷猩红细绳
        int segs = detailed ? 12 : 6;
        List<P> strPath = new ArrayList<>(segs + 1);
        double[] strRad = new double[segs + 1];
        for (int i = 0; i <= segs; i++) {
            double u = (double) i / segs;
            strPath.add(anchor.mix(end, u));
            strRad[i] = 0.026 * (1.0 - 0.15 * Math.abs(u - 0.5));
        }
        closedTube(b, strPath, strRad, 1.0, detailed ? 4 : 3, 1, 0.5, Math.max(1.0, dist * 0.6), 0.0, 1);

        // 2. 缠绕痉挛的纯黑反影触须
        int tendrils = detailed ? 3 : 2;
        int tSegs = detailed ? 16 : 10;
        for (int st = 0; st < tendrils; st++) {
            List<P> tp = new ArrayList<>(tSegs + 1);
            double[] tr = new double[tSegs + 1];
            double phase = st * TAU / tendrils + b.node * 1.1;
            double turns = 2.6 + st * 0.7;
            for (int i = 0; i <= tSegs; i++) {
                double u = (double) i / tSegs;
                double env = Math.pow(Math.sin(Math.PI * u), 0.75);
                double spasm = 1.0 + 0.42 * Math.sin(u * 23.0 + phase * 3.0);
                double rCoil = (0.11 + 0.065 * st) * env * spasm;
                double ang = u * TAU * turns + phase;
                P base = anchor.mix(end, u);
                tp.add(base.add(sa.mul(Math.cos(ang) * rCoil)).add(sb.mul(Math.sin(ang) * rCoil)));
                tr[i] = 0.028 * (0.3 + 0.7 * env);
            }
            closedTube(b, tp, tr, 0.72, 3, 16, st / (double) tendrils, Math.max(1.0, dist * 0.4), 0.0, 1);
        }

        // 3. 猎物胸口黑芯猩红裂星死印（伸展到位后点亮锁定）
        if (extend > 0.75) {
            P toCam = b.camera.sub(target).unit();
            P right = new P(0, 1, 0).cross(toCam);
            if (right.length() < 1e-5) right = new P(1, 0, 0);
            right = right.unit();
            P up = toCam.cross(right).unit();
            double baseSz = Math.max(0.72, Math.min(1.85, width * 1.32));
            double lockScale = smooth(0.75, 1.0, extend);
            for (int layer = 0; layer < 2; layer++) {
                double sz = (layer == 0 ? baseSz : baseSz * 1.24) * lockScale;
                double p1 = layer == 0 ? 0.0 : 1.0;
                P center = target.add(toCam.mul(layer == 0 ? 0.16 : 0.11));
                P q0 = center.add(right.mul(-sz)).add(up.mul(-sz));
                P q1 = center.add(right.mul(sz)).add(up.mul(-sz));
                P q2 = center.add(right.mul(sz)).add(up.mul(sz));
                P q3 = center.add(right.mul(-sz)).add(up.mul(sz));
                double p2 = b.node / 24.0;
                b.quadUv(q0, q1, q2, q3, toCam, toCam, toCam, toCam, 0, 0, 1, 0, 1, 1, 0, 1, 17, p1, p1, p1, p1, p2);
                P neg = toCam.mul(-1.0);
                b.quadUv(q0, q3, q2, q1, neg, neg, neg, neg, 0, 0, 0, 1, 1, 1, 1, 0, 17, p1, p1, p1, p1, p2);
            }
        }
    }

    /** 噬魂殖生（Pulse.GROW 0-24t）：迸出三枚黑芯猩红长芒百合星拖着黑红泼墨残影归流。 */
    public static void soul(Builder b, P from, P to, double age, double seed) {
        if (age <= 0 || age >= 24) return;
        for (int star = 0; star < 3; star++) {
            double t = Math.max(0.0, Math.min(1.0, (age - star * 2.0) / (24.0 - star * 2.0)));
            if (t <= 0.001 || t >= 0.999) continue;
            P bend = new P(Math.cos(seed + star * 1.45) * (0.95 + star * 0.45),
                    1.6 + star * 0.55,
                    Math.sin(seed + star * 1.45) * (0.95 + star * 0.45));
            List<P> trail = new ArrayList<>(9);
            for (int i = 0; i <= 8; i++) {
                double u = Math.max(0.0, t - (8 - i) * 0.042);
                trail.add(from.mix(to, u).add(bend.mul(Math.sin(Math.PI * u))));
            }
            double sz = (0.86 - star * 0.12) * Math.pow(Math.sin(Math.PI * t), 0.35);
            lilyStarTrail(b, trail, sz, 0.0, 0.2 + star * 0.3);
        }
    }

    /** 面向相机的黑芯猩红长芒百合星 (mat=5) + 黑红泼墨残影拖尾 (mat=10)。 */
    private static void lilyStarTrail(Builder b, List<P> trail, double size, double p1Kind, double seedP2) {
        if (size < 0.005 || trail.size() < 2) return;
        int n = trail.size();
        for (int i = 1; i < n; i++) {
            P p0 = trail.get(i - 1), p1 = trail.get(i), delta = p1.sub(p0);
            if (delta.length() < 0.0005) continue;
            P side = delta.cross(b.camera.sub(p0.mix(p1, 0.5)));
            if (side.length() < 1e-6) side = delta.cross(Math.abs(delta.unit().y) < 0.9 ? new P(0, 1, 0) : new P(1, 0, 0));
            side = side.unit();
            double t0 = (double) (i - 1) / (n - 1), t1 = (double) i / (n - 1);
            double w0 = size * 0.28 * Math.pow(t0, 1.2), w1 = size * 0.28 * Math.pow(t1, 1.2);
            P a = p0.add(side.mul(-w0)), bb = p0.add(side.mul(w0));
            P c = p1.add(side.mul(w1)), d = p1.add(side.mul(-w1));
            b.quadUv(a, bb, c, d, null, null, null, null, 0, t0, 1, t0, 1, t1, 0, t1, 10, t0, t0, t1, t1, seedP2);
            b.quadUv(a, d, c, bb, null, null, null, null, 0, t0, 0, t1, 1, t1, 1, t0, 10, t0, t1, t1, t0, seedP2);
        }
        P head = trail.get(n - 1);
        P toCam = b.camera.sub(head).unit();
        P fwd = head.sub(trail.get(n - 2));
        fwd = fwd.sub(toCam.mul(fwd.dot(toCam)));
        if (fwd.length() < 1e-6) fwd = toCam.cross(Math.abs(toCam.y) < 0.85 ? new P(0, 1, 0) : new P(1, 0, 0));
        fwd = fwd.unit();
        P side = toCam.cross(fwd).unit();
        P q0 = head.add(fwd.mul(-size)).add(side.mul(-size));
        P q1 = head.add(fwd.mul(size)).add(side.mul(-size));
        P q2 = head.add(fwd.mul(size)).add(side.mul(size));
        P q3 = head.add(fwd.mul(-size)).add(side.mul(size));
        P neg = toCam.mul(-1.0);
        b.quadUv(q0, q1, q2, q3, toCam, toCam, toCam, toCam, 0, 0, 1, 0, 1, 1, 0, 1, 5, p1Kind, p1Kind, p1Kind, p1Kind, seedP2);
        b.quadUv(q0, q3, q2, q1, neg, neg, neg, neg, 0, 0, 0, 1, 1, 1, 1, 0, 5, p1Kind, p1Kind, p1Kind, p1Kind, seedP2);
    }

    private static List<P> rootPath(List<Node> nodes, Node flower) {
        List<P> path = new ArrayList<>();
        path.add(point(flower.position()).add(0, 0.28, 0));
        for (Node n = flower; n.parent() >= 0; n = nodes.get(n.parent())) {
            for (int i = 1; i <= CrimsonGardenState.ROOT_SEGMENTS; i++) {
                path.add(point(CrimsonGardenState.rootPoint(n.position(), nodes.get(n.parent()).position(),
                        n.id(), i / (double) CrimsonGardenState.ROOT_SEGMENTS)).add(0, 0.28, 0));
            }
        }
        path.add(nodeCrown(nodes.get(0)));
        return path;
    }

    private static P along(List<P> path, double[] distances, double t) {
        double target = Math.max(0.0, Math.min(1.0, t)) * distances[distances.length - 1];
        for (int i = 1; i < distances.length; i++) {
            if (distances[i] >= target) {
                return path.get(i - 1).mix(path.get(i), (target - distances[i - 1]) / Math.max(1e-9, distances[i] - distances[i - 1]));
            }
        }
        return path.get(path.size() - 1);
    }

    /** Act 4 终幕蓄极（FinaleAge 0-19t）：沿完整父链向母花高速倒灌红星流 + 四方汇入百合星。 */
    public static void gathering(Builder b, List<Node> nodes, double finale, boolean detailed) {
        if (finale < 0.0 || finale >= 20.0) return;
        P crown0 = nodeCrown(nodes.get(0));
        for (Node n : nodes) {
            if (n.parent() < 0) continue;
            b.node(n.id());
            List<P> path = rootPath(nodes, n);
            double[] dist = new double[path.size()];
            for (int i = 1; i < path.size(); i++) dist[i] = dist[i - 1] + path.get(i).sub(path.get(i - 1)).length();
            double flight = Math.min(15.0, 7.5 + dist[dist.length - 1] * 0.14);
            int stars = detailed ? 4 : 2;
            for (int k = 0; k < stars; k++) {
                double head = (finale - k * 1.1) / flight;
                if (head <= 0.0 || head >= 1.0) continue;
                List<P> trail = new ArrayList<>(7);
                for (int j = 0; j <= 6; j++) trail.add(along(path, dist, head - (6 - j) * 0.032));
                lilyStarTrail(b, trail, 0.56, 0.0, (k + n.id()) / 8.0);
            }
        }
        b.node(0);
        int ambient = detailed ? 36 : 18;
        for (int i = 0; i < ambient; i++) {
            for (int wave = 0; wave < 2; wave++) {
                double birth = wave * 6.5 + (i % 8) * 0.55;
                double flight = Math.min(7.5 + variation(i, 8) * 3.5, 20.0 - birth);
                double head = (finale - birth) / Math.max(1.0, flight);
                if (head <= 0.0 || head >= 1.0) continue;
                double angle = i * 2.399963 + wave * 0.35;
                double r = 7.5 + variation(i, 4) * 7.5;
                P from = new P(Math.cos(angle) * r, 0.5 + variation(i, 5) * 6.8, Math.sin(angle) * r);
                List<P> trail = new ArrayList<>(7);
                for (int j = 0; j <= 6; j++) {
                    double t = Math.max(0.0, head - (6 - j) * 0.034);
                    trail.add(from.mix(crown0, t));
                }
                lilyStarTrail(b, trail, 0.42 + variation(i, 6) * 0.24, 0.0, (i % 9) / 9.0);
            }
        }
    }

    /**
     * Act 5 终幕破界与抹除（FinaleAge 20-40t）动态飞散百合星屑与碎解黑墨/猩红余烬。
     * 注：奇点球/黑核/倒钩裂痕罩/贴地血浪激波环由静态正式网格 annihilation_dome.obj 直接零分配渲染；
     * 本方法发射的星屑与余烬均位于冻结中心花真实伤害半径内，且随顶点着色器在 20-40t 辐射飞散并干净归零。
     */
    public static void rupture(Builder b, List<Node> nodes, Shape shape, double finale, boolean detailed) {
        if (finale < 20.0 || finale >= 40.0) return;
        Node centerNode = nodes.get(0);
        b.node(0);
        P crown = nodeCrown(centerNode);
        double maxR = CrimsonGardenState.radius(centerNode, shape);
        double scaleRatio = maxR / 19.5;

        int shardCount = detailed ? 36 : 18;
        for (int k = 0; k < shardCount; k++) {
            double ang = k * 2.399963 + (variation(k, 11) - 0.5) * 0.3;
            double elev = 0.02 + variation(k, 12) * 0.80;
            double ce = Math.cos(elev), se = Math.sin(elev);
            P dir = new P(Math.cos(ang) * ce, se, Math.sin(ang) * ce);
            double dist = (7.5 + variation(k, 13) * 14.5) * scaleRatio;
            P pHead = crown.add(dir.mul(dist));
            P pTail = crown.add(dir.mul(Math.max(0.3, dist - 3.4 * Math.max(0.45, scaleRatio))));
            List<P> trail = new ArrayList<>(5);
            for (int s = 0; s <= 4; s++) trail.add(pTail.mix(pHead, s / 4.0));
            double starSz = (0.85 + variation(k, 14) * 0.60) * Math.max(0.55, Math.min(1.2, scaleRatio));
            lilyStarTrail(b, trail, starSz, 0.5, variation(k, 15));
        }

        int emberCount = detailed ? 64 : 28;
        for (int k = 0; k < emberCount; k++) {
            double ang = k * 2.399963 + (variation(k, 21) - 0.5) * 0.4;
            double dist = (4.8 + variation(k, 22) * 16.5) * scaleRatio;
            double h = (0.6 + variation(k, 23) * 10.5) * Math.max(0.5, scaleRatio);
            P pos = new P(Math.cos(ang) * dist, h, Math.sin(ang) * dist);
            double sz = (0.34 + variation(k, 24) * 0.44) * Math.max(0.55, Math.min(1.2, scaleRatio));
            P toCam = b.camera.sub(pos).unit();
            P right = new P(0, 1, 0).cross(toCam);
            if (right.length() < 1e-5) right = new P(1, 0, 0);
            right = right.unit();
            P up = toCam.cross(right).unit();
            P q0 = pos.add(right.mul(-sz)).add(up.mul(-sz * 0.7));
            P q1 = pos.add(right.mul(sz)).add(up.mul(-sz * 0.5));
            P q2 = pos.add(right.mul(sz * 0.8)).add(up.mul(sz));
            P q3 = pos.add(right.mul(-sz * 0.7)).add(up.mul(sz * 0.9));
            double seedE = variation(k, 25);
            P neg = toCam.mul(-1.0);
            b.quadUv(q0, q1, q2, q3, toCam, toCam, toCam, toCam, 0, 0, 1, 0, 1, 1, 0, 1, 5, 1.0, 1.0, 1.0, 1.0, seedE);
            b.quadUv(q0, q3, q2, q1, neg, neg, neg, neg, 0, 0, 0, 1, 1, 1, 1, 0, 5, 1.0, 1.0, 1.0, 1.0, seedE);
        }
    }

    /** 保留离线参考地面任务（供旧性能对比基准调用，正式地面使用 fd_crimson_ground 深度投影）。 */
    private static final class GroundBuild {
        private final Builder out = new Builder();
        private final Ground ground;
        private final double step, minX, minZ;
        private final int columns, rows;
        private final List<double[]> regions = new ArrayList<>();
        private int cell;

        public GroundBuild(Ground ground, List<Node> nodes, Shape shape, double step, double originX, double originZ) {
            if (!Double.isFinite(step) || step < 0.25 || step > 1) throw new IllegalArgumentException("无效地面步长");
            this.ground = ground;
            this.step = step;
            double lowX = 0, highX = 0, lowZ = 0, highZ = 0;
            for (Node n : nodes) {
                double r = CrimsonGardenState.captureRadius(n, shape);
                regions.add(new double[]{n.position().x(), n.position().z(), n.position().x(), n.position().z(), r});
                lowX = Math.min(lowX, n.position().x() - r - 1);
                highX = Math.max(highX, n.position().x() + r + 1);
                lowZ = Math.min(lowZ, n.position().z() - r - 1);
                highZ = Math.max(highZ, n.position().z() + r + 1);
            }
            minX = originX + Math.floor((lowX - originX) / step) * step;
            minZ = originZ + Math.floor((lowZ - originZ) / step) * step;
            columns = (int) Math.ceil((highX - minX) / step);
            rows = (int) Math.ceil((highZ - minZ) / step);
        }

        private boolean near(double x, double z) {
            for (double[] r : regions) {
                double pad = r[4] + step * 0.72;
                double dx = x - r[0], dz = z - r[1];
                if (dx * dx + dz * dz <= pad * pad) return true;
            }
            return false;
        }

        public boolean done() { return cell >= columns * rows; }

        public void advance(int units) {
            for (int work = 0; work < units && !done(); work++) {
                double x = minX + (cell % columns) * step, z = minZ + (cell / columns) * step;
                cell++;
                if (!near(x + step * 0.5, z + step * 0.5)) continue;
                double inset = 0.001;
                P a = ground.sample(x + inset, z + inset), c = ground.sample(x + step - inset, z + step - inset);
                P d = ground.sample(x + inset, z + step - inset), e = ground.sample(x + step - inset, z + inset);
                P mid = ground.sample(x + step * 0.5, z + step * 0.5);
                if (a == null || c == null || d == null || e == null || mid == null) continue;
                double high = Math.max(mid.y, Math.max(Math.max(a.y, c.y), Math.max(d.y, e.y)));
                double low = Math.min(mid.y, Math.min(Math.min(a.y, c.y), Math.min(d.y, e.y)));
                if (high - low > 0.09) continue;
                a = new P(x, a.y, z);
                c = new P(x + step, c.y, z + step);
                d = new P(x, d.y, z + step);
                e = new P(x + step, e.y, z);
                out.node(0);
                out.tri(a, d, c, mid, 6);
                out.tri(a, c, e, mid, 6);
            }
        }

        public Mesh finish() {
            if (!done()) throw new IllegalStateException("地面任务尚未完成");
            return out.finish();
        }
    }

    public static Mesh networkGround(Ground ground, List<Node> nodes, Shape shape, double step) {
        GroundBuild task = new GroundBuild(ground, nodes, shape, step, 0, 0);
        while (!task.done()) task.advance(1024);
        return task.finish();
    }
}
