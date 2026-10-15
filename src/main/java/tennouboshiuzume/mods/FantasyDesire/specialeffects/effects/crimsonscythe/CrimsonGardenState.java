package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe;

import java.util.*;
import java.util.function.Predicate;

/** 庭院的纯服务端状态；位置相对固定中心，时间统一为游戏 tick。 */
public final class CrimsonGardenState {
    public static final int MAX_NODES = 25, MAX_LINKS = 4, FINALE_TICKS = 40, BURST_TICK = 20;
    public record Rules(int opening, int duration, int maximum, int deathExtension, int pulseInterval,
                        int maxBranches, int maxLinks) {
        public Rules {
            if (opening < 1 || opening > 100 || duration < 1 || maximum < duration || maximum > 2400
                    || deathExtension < 0 || deathExtension > 200 || pulseInterval < 5 || pulseInterval > 200
                    || maxBranches < 0 || maxBranches >= MAX_NODES || maxLinks < 1 || maxLinks > MAX_LINKS)
                throw new IllegalArgumentException("无效庭院规则");
        }
        public static Rules defaults() { return new Rules(12, 240, 600, 20, 40, 24, 4); }
    }
    public record Shape(double radius, double branchRadius, double bandWidth, double height, double reach) {
        public Shape {
            if (!Double.isFinite(radius) || radius < 2 || radius > 24 || !Double.isFinite(branchRadius)
                    || branchRadius < 1 || branchRadius > 4 || !Double.isFinite(bandWidth) || bandWidth < 1
                    || bandWidth > 8 || !Double.isFinite(height) || height < 1 || height > 8
                    || !Double.isFinite(reach) || reach < radius || reach > 32)
                throw new IllegalArgumentException("无效网络范围");
        }
        public static Shape defaults() { return new Shape(12, 2, 4, 4, 32); }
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
                    || position == null || stage < 0 || stage > 3 || birth < 0)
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
        // 整批先成长，调用方随后才追加幼芽，所以同批新花始终为零阶。
        if (!result.isEmpty()) {
            int count = result.size();
            nodes.replaceAll(n -> new Node(n.id, n.parent, n.position, Math.min(3, n.stage + count), n.birth));
            end = Math.min(hardEnd, end + (long)rules.deathExtension * count);
        }
        return result;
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
    public static double segmentParameter(Point a, Point b, Point p) {
        double x = b.x - a.x, z = b.z - a.z, length = x*x + z*z;
        return length < 1e-10 ? 0 : Math.max(0, Math.min(1, ((p.x-a.x)*x + (p.z-a.z)*z) / length));
    }
    public static boolean contains(List<Node> nodes, Shape shape, Point p) {
        for (Node n : nodes) {
            Point a = n.position; double r = n.id == 0 ? shape.radius : shape.branchRadius;
            if (disk(p.x-a.x, p.y-a.y, p.z-a.z, r, shape.height)) return true;
            if (n.parent >= 0) {
                Point b = nodes.get(n.parent).position; double t = segmentParameter(a, b, p);
                if (disk(p.x-a.x-(b.x-a.x)*t, p.y-a.y-(b.y-a.y)*t,
                        p.z-a.z-(b.z-a.z)*t, shape.bandWidth*.5, shape.height)) return true;
            }
        }
        return false;
    }
    public static boolean disk(double x, double y, double z, double radius, double height) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Math.abs(y) <= height && x*x + z*z <= radius*radius;
    }
}
