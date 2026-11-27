package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe;

import java.util.*;
import java.util.function.Predicate;

/** 庭院的纯服务端状态；位置相对固定中心，时间统一为游戏 tick。 */
public final class CrimsonGardenState {
    public static final int MAX_NODES = 25, MAX_LINKS = 4, FINALE_TICKS = 40, BURST_TICK = 20;
    public static final int ROOT_SEGMENTS = 12;
    public static final int MAX_STAGE = 4;
    public static final double MAX_RADIUS = 16, MAX_CAPTURE_RADIUS = 24;
    public static final double CENTER_RANGE_SCALE = 1.5;
    // 分支预留到四阶的完整花冠空间，避免幼芽合法、长大后却钻进邻近方块。
    public static final double BRANCH_CLEARANCE_RADIUS = 3, BRANCH_CLEARANCE_HEIGHT = 3.4;
    // 花间最小三维间距与单跳地形高差上限，防止子花扎堆或跨悬崖硬连。
    public static final double MIN_FLOWER_SPACING = 9.0, MAX_BRANCH_STEP_HEIGHT = 5.5;
    public record Rules(int opening, int duration, int maximum, int deathExtension, int pulseInterval,
                        int maxBranches, int maxLinks) {
        public Rules {
            if (opening < 1 || opening > 100 || duration < 1 || maximum < duration || maximum > 2400
                    || deathExtension < 0 || deathExtension > 200 || pulseInterval < 4 || pulseInterval > 200
                    || maxBranches < 0 || maxBranches >= MAX_NODES || maxLinks < 1 || maxLinks > MAX_LINKS)
                throw new IllegalArgumentException("无效庭院规则");
        }
        public static Rules defaults() { return new Rules(12, 240, 600, 20, 4, 10, 4); }
    }
    /** 分支的基础半径、每阶增量及捕获比例；中心另乘固定系数，height 限制新花相对中心的地形高差。 */
    public record Shape(double radius, double growth, double captureScale, double height, double reach) {
        public Shape {
            if (!Double.isFinite(radius) || radius < 2 || radius > MAX_RADIUS
                    || !Double.isFinite(growth) || growth < 0 || growth > 3
                    || !Double.isFinite(captureScale) || captureScale < 1 || captureScale > 1.5
                    || !Double.isFinite(height) || height < 1 || height > 16
                    || !Double.isFinite(reach) || reach < 24 || reach > 48)
                throw new IllegalArgumentException("无效网络范围");
        }
        public static Shape defaults() { return new Shape(4, 3, 1.5, 8, 32); }
    }
    public record Point(double x, double y, double z) {
        public Point {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("非有限坐标");
        }
    }
    public record Node(int id, int parent, Point position, int stage, long birth) {
        public Node {
            if (id < 0 || id >= MAX_NODES || parent < -1 || parent >= id || (id == 0) != (parent == -1)
                    || position == null || stage < 0 || stage > MAX_STAGE || birth < 0)
                throw new IllegalArgumentException("无效花节点");
        }
    }
    public record Link(int node, UUID target, long start) { }
    public record Death(UUID target, int parent, Point position, long tick) { }
    private final List<Node> nodes = new ArrayList<>();
    private final Map<UUID, Link> links = new LinkedHashMap<>();
    private final Map<UUID, Death> deaths = new LinkedHashMap<>();
    public final Rules rules;
    public final Shape shape;
    public final long start, activeStart, hardEnd;
    private long end, nextPulse, finaleStart = -1;
    private boolean cancelled, released;

    public CrimsonGardenState(long start, Rules rules) { this(start, rules, Shape.defaults()); }
    public CrimsonGardenState(long start, Rules rules, Shape shape) {
        if (start < 0 || start > Long.MAX_VALUE - 3000) throw new IllegalArgumentException("无效庭院时间");
        this.rules = Objects.requireNonNull(rules); this.shape = Objects.requireNonNull(shape); this.start = start;
        activeStart = start + rules.opening; end = activeStart + rules.duration;
        hardEnd = activeStart + rules.maximum; nextPulse = activeStart + rules.pulseInterval;
        nodes.add(new Node(0, -1, new Point(0, 0, 0), 0, start));
    }
    public List<Node> nodes() { return List.copyOf(nodes); }
    public Collection<Link> links() { return List.copyOf(links.values()); }
    public long end() { return end; }
    public long finaleStart() { return finaleStart; }
    public boolean cancelled() { return cancelled; }
    public boolean active(long now) { return finaleStart < 0 && now >= activeStart && now < end; }
    public boolean expired(long now) { return finaleStart < 0 && now >= end; }
    public boolean done(long now) { return finaleStart >= 0 && now >= finaleStart + FINALE_TICKS; }
    public void finish(long now, boolean cancel) {
        if (finaleStart < 0 || cancel && !cancelled && !released) finaleStart = now;
        cancelled |= cancel; links.clear(); deaths.clear();
    }
    public boolean burst(long now) {
        if (cancelled || released || finaleStart < 0 || now < finaleStart + BURST_TICK) return false;
        released = true; return true;
    }
    public boolean link(int node, UUID target, long now) {
        if (!active(now) || target == null || node < 0 || node >= nodes.size() || links.size() >= rules.maxLinks
                || links.containsKey(target) || links.values().stream().anyMatch(l -> l.node == node)) return false;
        links.put(target, new Link(node, target, now)); return true;
    }
    public void unlink(UUID target) { links.remove(target); }
    public boolean pending(UUID target) { return deaths.containsKey(target); }
    /** 事件期间只登记；已链接的死亡位置不要求仍处于网络内。 */
    public boolean queueDeath(UUID target, Point position, long now) {
        Link link = links.get(target);
        return active(now) && position != null && link != null && deaths.putIfAbsent(target, new Death(target, link.node, position, now)) == null;
    }
    public List<Death> drainDeaths(long now, Predicate<UUID> actuallyDead) {
        if (!active(now)) { deaths.clear(); return List.of(); }
        List<Death> result = new ArrayList<>();
        for (Death death : List.copyOf(deaths.values())) {
            if (death.tick >= now) continue;
            deaths.remove(death.target);
            if (actuallyDead.test(death.target)) { links.remove(death.target); result.add(death); }
        }
        // 按供应链结算成长：每次吞噬仅沿「触发花 -> 父链 -> 中心母花」整条链 +1 阶；
        // 若该供应链已全部满阶（无任何可继续成长的节点），则自动转供给网络中另一条仍可成长的供应链。
        // 调用方在之后才追加本次诞生的幼芽，因此同批新花始终为零阶。
        if (!result.isEmpty()) {
            for (Death death : result) {
                growSupplyChain(death.parent());
            }
            end = Math.min(hardEnd, end + (long) rules.deathExtension * result.size());
        }
        return result;
    }

    /** 沿供应链（startNode -> ... -> 0）整体 +1 阶；若整条链均已满阶，转供其他未满阶的供应链。 */
    private void growSupplyChain(int startNode) {
        int source = (startNode >= 0 && startNode < nodes.size()) ? startNode : 0;
        if (applyChainGrowth(source)) return;
        int fallback = findOverflowChainLeaf();
        if (fallback >= 0) applyChainGrowth(fallback);
    }

    private boolean applyChainGrowth(int leafId) {
        List<Integer> chain = new ArrayList<>();
        boolean anyGrowable = false;
        for (int cur = leafId; cur >= 0 && cur < nodes.size(); ) {
            chain.add(cur);
            if (nodes.get(cur).stage() < MAX_STAGE) anyGrowable = true;
            int parent = nodes.get(cur).parent();
            if (parent == cur) break;
            cur = parent;
        }
        if (!anyGrowable) return false;
        for (int id : chain) {
            Node n = nodes.get(id);
            if (n.stage() < MAX_STAGE) {
                nodes.set(id, new Node(n.id(), n.parent(), n.position(), n.stage() + 1, n.birth()));
            }
        }
        return true;
    }

    /** 寻找仍存在未满阶节点的其他供应链末端：优先选未满阶、深度更深、阶数更低的叶分支，确保养分均匀流向全网。 */
    private int findOverflowChainLeaf() {
        boolean[] hasUnmaxedChild = new boolean[nodes.size()];
        for (Node n : nodes) {
            if (n.parent() >= 0 && n.stage() < MAX_STAGE) hasUnmaxedChild[n.parent()] = true;
        }
        int best = -1;
        int bestStage = Integer.MAX_VALUE;
        int bestDepth = -1;
        for (Node n : nodes) {
            if (n.stage() >= MAX_STAGE || hasUnmaxedChild[n.id()]) continue;
            int depth = 0;
            for (int cur = n.id(); cur > 0 && depth < MAX_NODES; cur = nodes.get(cur).parent()) depth++;
            if (n.stage() < bestStage || (n.stage() == bestStage && depth > bestDepth)) {
                best = n.id();
                bestStage = n.stage();
                bestDepth = depth;
            }
        }
        return best;
    }
    public boolean append(int parent, Point position, long now) {
        if (!active(now) || position == null || nodes.size() > rules.maxBranches || parent < 0 || parent >= nodes.size()
                || position.x * position.x + position.z * position.z > shape.reach * shape.reach
                || Math.abs(position.y) > shape.height) return false;
        nodes.add(new Node(nodes.size(), parent, position, 0, now)); return true;
    }
    public boolean pulse(long now) {
        if (!active(now) || now < nextPulse) return false;
        nextPulse = now + rules.pulseInterval; return true;
    }
    public boolean contains(Point p) { return contains(nodes, shape, p); }
    /** 球形伤害域；根须只传递能量，不额外形成伤害带。 */
    public static double radius(Node node, Shape shape) {
        return Math.min(MAX_RADIUS, shape.radius + shape.growth * node.stage) * rangeScale(node);
    }
    public static double captureRadius(Node node, Shape shape) {
        return Math.min(MAX_CAPTURE_RADIUS, Math.min(MAX_RADIUS, shape.radius + shape.growth * node.stage)
                * shape.captureScale) * rangeScale(node);
    }
    public static double rangeScale(Node node) { return node.id == 0 ? CENTER_RANGE_SCALE : 1; }
    /** 终幕只覆盖冻结后的初始中心花球域，分支仅输送能量。 */
    public static boolean containsFinale(List<Node> nodes, Shape shape, Point p) {
        Node center = nodes.get(0);
        return distanceSquared(p, center.position) <= Math.pow(radius(center, shape), 2);
    }
    /** 确定性弧形根须，固定细分供服务端、网格与 GLSL 使用。 */
    public static Point rootPoint(Point a, Point b, int child, double t) {
        double dx=b.x-a.x, dz=b.z-a.z, length=Math.sqrt(dx*dx+dz*dz);
        double bend=Math.min(3, length*.18)*(child%2==0?-1:1)*4*t*(1-t);
        return new Point(a.x+dx*t-dz/Math.max(length,1e-9)*bend,
                a.y+(b.y-a.y)*t+Math.min(4,.65+length*.15)*4*t*(1-t),a.z+dz*t+dx/Math.max(length,1e-9)*bend);
    }
    public static Point closestRoot(List<Node> nodes, Node child, Point p) {
        Point a=child.position, b=nodes.get(child.parent).position, best=a, previous=a;
        double distance=Double.POSITIVE_INFINITY;
        for(int i=1;i<=ROOT_SEGMENTS;i++) {
            Point next=rootPoint(a,b,child.id,i/(double)ROOT_SEGMENTS);
            double t=segmentParameter(previous,next,p);
            Point q=new Point(previous.x+(next.x-previous.x)*t,previous.y+(next.y-previous.y)*t,
                    previous.z+(next.z-previous.z)*t);
            double d=Math.pow(p.x-q.x,2)+Math.pow(p.y-q.y,2)+Math.pow(p.z-q.z,2);
            if(d<distance) {distance=d;best=q;}
            previous=next;
        }
        return best;
    }
    /** 落点连接最近球形花域的所属花，重叠时优先较近的花心。 */
    public static int nearestOwner(List<Node> nodes, Shape shape, Point p) {
        int owner=0;double best=Double.POSITIVE_INFINITY, tie=Double.POSITIVE_INFINITY;
        for(Node n:nodes) {
            double center=Math.sqrt(distanceSquared(p,n.position));
            double d=Math.max(0,center-radius(n,shape));
            if(d<best-1e-8 || Math.abs(d-best)<1e-8 && center<tie-1e-8) {best=d;tie=center;owner=n.id;}
        }
        return owner;
    }
    public static double distanceSquared(Point a,Point b) {
        double x=a.x-b.x,y=a.y-b.y,z=a.z-b.z;return x*x+y*y+z*z;
    }
    public static double segmentParameter(Point a, Point b, Point p) {
        double x=b.x-a.x,y=b.y-a.y,z=b.z-a.z,length=x*x+y*y+z*z;
        return length<1e-10?0:Math.max(0,Math.min(1,((p.x-a.x)*x+(p.y-a.y)*y+(p.z-a.z)*z)/length));
    }
    public static boolean contains(List<Node> nodes, Shape shape, Point p) {
        for(Node n:nodes) if(distanceSquared(p,n.position)<=Math.pow(radius(n,shape),2))return true;
        return false;
    }
    public static boolean sphere(double x,double y,double z,double radius) {
        return Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(z)&&x*x+y*y+z*z<=radius*radius;
    }
}
