package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe;

import java.util.*;
import mods.flammpfeil.slashblade.util.TargetSelector;
import mods.flammpfeil.slashblade.util.AttackHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource;
import tennouboshiuzume.mods.FantasyDesire.network.CrimsonGardenMessages;
import tennouboshiuzume.mods.FantasyDesire.network.CrimsonGardenMessages.*;
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.slasharts.CrimsonStrike;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;

/** 固定中心的吞噬网络；死亡事件只入队，所有拓扑变化由下一服务端 tick 处理。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class CrimsonGarden {
    private static final Map<UUID, Session> SESSIONS = new LinkedHashMap<>();
    private static long generation;
    private static final ThreadLocal<Integer> DERIVED_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Integer> FINALE_DEPTH = ThreadLocal.withInitial(() -> 0);
    private CrimsonGarden() { }
    public static boolean isDerivedAttack() { return DERIVED_DEPTH.get() > 0; }

    public static void begin(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer owner) || !owner.isAlive() || owner.isSpectator()
                || !CrimsonStrike.AntiNTR(owner) || !CrimsonGardenMessages.valid(owner.position())) return;
        cancel(owner.getUUID());
        Session s = new Session(owner);
        SESSIONS.put(s.owner, s); sync(s);
        s.level.playSound(null, s.center.x,s.center.y,s.center.z,SoundEvents.RESPAWN_ANCHOR_CHARGE,
                SoundSource.PLAYERS,1,.65F);
    }

    /** 在实际 setHealth 之前记录合法网络；致死目标扣血之后不再满足 alive 选择器。 */
    public record Receipt(float before, Map<UUID,UUID> casts) { }
    public static Receipt beforeHealthLoss(LivingEntity target, DamageSource source) {
        if (target.level().isClientSide() || SESSIONS.isEmpty() || FINALE_DEPTH.get()>0
                || !(source.getEntity() instanceof LivingEntity attacker) || attacker==target) return null;
        Map<UUID,UUID> casts = new LinkedHashMap<>();
        for (Session s:SESSIONS.values()) {
            ServerPlayer owner=s.level.getServer().getPlayerList().getPlayer(s.owner);
            if (owner!=null && usable(s,owner) && s.state.active(s.level.getGameTime()) && eligible(s,owner,target))
                casts.put(s.owner,s.castId);
        }
        return casts.isEmpty()?null:new Receipt(target.getHealth(),casts);
    }
    public static void afterHealthLoss(LivingEntity target, Receipt receipt) {
        if (receipt==null) return;
        float actual=Math.min(receipt.before,Math.max(0,receipt.before-target.getHealth()));
        if (!Float.isFinite(actual) || actual<=0) return;
        receipt.casts.forEach((owner,cast)->{
            Session s=SESSIONS.get(owner);
            if (s!=null && s.castId.equals(cast) && s.state.active(s.level.getGameTime())) {
                s.pool.record(actual); s.dirty=true;
            }
        });
    }
    /** 玩家及庭院对有效链接增伤一次；多网络不会叠乘，其他生物和环境伤害不变。 */
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void linkedDamage(LivingHurtEvent e) {
        if(e.getEntity().level().isClientSide() || !(e.getSource().getEntity() instanceof ServerPlayer)
                || !Float.isFinite(e.getAmount()) || e.getAmount()<=0) return;
        LivingEntity target=e.getEntity();
        for(Session s:SESSIONS.values()) {
            if(s.level!=target.level() || !s.state.active(s.level.getGameTime())
                    || s.state.links().stream().noneMatch(l->l.target().equals(target.getUUID())))continue;
            ServerPlayer owner=s.level.getServer().getPlayerList().getPlayer(s.owner);
            if(owner!=null && usable(s,owner) && legal(s,owner,target)) {
                e.setAmount(Math.min(1.0E6F,e.getAmount()*2));return;
            }
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void death(LivingDeathEvent e) {
        LivingEntity target=e.getEntity();
        if (target.level().isClientSide()) return;
        for (Session s:SESSIONS.values()) if (s.level==target.level()
                && s.state.queueDeath(target.getUUID(),local(s,target.position()),s.level.getGameTime()))
            s.dead.putIfAbsent(target.getUUID(),target);
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        if (e.phase!=TickEvent.Phase.END) return;
        for (Session s:List.copyOf(SESSIONS.values())) {
            ServerPlayer owner=s.level.getServer().getPlayerList().getPlayer(s.owner);
            if (owner==null || !usable(s,owner)) { cancel(s.owner); continue; }
            long now=s.level.getGameTime();
            if (s.state.expired(now)) {
                s.state.finish(now,false); s.pool.freeze(); s.frozenCharge=s.pool.charge(); s.dead.clear();
                s.phase=Snapshot.FINISHED; sync(s);
            }
            if (s.state.finaleStart()>=0) {
                if (s.state.burst(now)) burst(s,owner);
                if (s.state.done(now)) SESSIONS.remove(s.owner);
                continue;
            }
            if (s.state.active(now)) {
                List<Death> deaths=s.state.drainDeaths(now,id->{
                    LivingEntity dead=s.dead.get(id);
                    return dead!=null && dead.getHealth()<=0 && !dead.isAlive()
                            && ((tennouboshiuzume.mods.FantasyDesire.mixin.LivingDeathAccessor)dead).fantasydesire$isDeathCommitted();
                });
                s.dead.keySet().removeIf(id->!s.state.pending(id));
                if (!deaths.isEmpty()) {
                    for (Death d:deaths) {
                        Branch root=branch(s,owner,d);
                        int parent=root==null?CrimsonGardenState.nearestOwner(s.state.nodes(),s.state.shape,d.position()):root.parent();
                        if (root!=null) s.state.append(parent,root.position(),now);
                        pulse(s,Pulse.GROW,world(s,d.position()),world(s,s.state.nodes().get(parent).position()),1);
                    }
                    s.dirty=true;
                    s.level.playSound(null,BlockPos.containing(s.center),SoundEvents.AMETHYST_BLOCK_CHIME,
                            SoundSource.PLAYERS,.8F,.55F);
                }
                updateLinks(s,owner,now);
                pull(s,owner);
                if (s.state.pulse(now)) {
                    for (LivingEntity target:targets(s,owner)) attack(s,owner,target,s.pulseDamage,0,false);
                    pulse(s,Pulse.RHYTHM,s.center,s.center,(float)s.state.shape.radius());
                }
            }
            if (now%20==0 || s.dirty && now-s.lastSync>=5 || !s.state.links().isEmpty() && now-s.lastSync>=5) sync(s);
        }
    }
    private static void burst(Session s,ServerPlayer owner) {
        // 分支只向中心供能；范围与中心爆炸云统一，不再在分支域隐式引爆。
        List<LivingEntity> targets=targets(s,owner).stream()
                .filter(t->CrimsonGardenState.containsFinale(s.state.nodes(),s.state.shape,local(s,t.position()))
                        && sight(s,owner,s.center,t)).toList();
        float share=s.pool.release(targets.size());
        for (LivingEntity target:targets) attack(s,owner,target,s.finaleBase,share,true);
        pulse(s,Pulse.FINALE,s.center,s.center,(float)CrimsonGardenState.radius(s.state.nodes().get(0),s.state.shape));
        s.level.playSound(null,BlockPos.containing(s.center),SoundEvents.GENERIC_EXPLODE,SoundSource.PLAYERS,2,.55F);
        sync(s);
    }
    private static void attack(Session s,ServerPlayer owner,LivingEntity target,float ratio,float share,boolean finale) {
        if (!Float.isFinite(ratio) || ratio<0 || ratio==0 && share<=0 || !eligible(s,owner,target)) return;
        int derived=DERIVED_DEPTH.get(), release=FINALE_DEPTH.get();
        Vec3 velocity=target.getDeltaMovement();
        DERIVED_DEPTH.set(derived+1); if (finale) FINALE_DEPTH.set(release+1);
        try {
            // 仅复用数值公式；不发送近战/命中刀事件，不触发耐久、附魔追击与斩击。
            double damage=AttackHelper.calculateTotalDamage(owner,target,ratio,false)+share;
            if(Double.isFinite(damage)&&damage>0)
                target.hurt(FDDamageSource.source(s.level,FDDamageSource.CRIMSON_GARDEN,owner,owner),
                        (float)Math.min(1.0E6,damage));
        } finally {
            target.setDeltaMovement(velocity);
            if (derived==0) DERIVED_DEPTH.remove(); else DERIVED_DEPTH.set(derived);
            if (release==0) FINALE_DEPTH.remove(); else FINALE_DEPTH.set(release);
        }
    }
    private static void updateLinks(Session s,ServerPlayer owner,long now) {
        // 逐刻判断域内是否有猎物；一旦入域，全网停止外部牵引。
        List<LivingEntity> inside=targets(s,owner);
        s.hasPrey=!inside.isEmpty();
        if(now-s.lastScan<4 && !s.dirty) {
            for(Link link:s.state.links()) if(!s.state.pending(link.target())) {
                LivingEntity target=living(s,link.target());
                if(target==null || !capturable(s,owner,s.state.nodes().get(link.node()),target,true)) {
                    s.state.unlink(link.target());s.dirty=true;
                }
            }
            if(!s.dirty)return;
        }
        s.lastScan=now;
        double r=Math.max(s.state.shape.reach()+CrimsonGardenState.MAX_CAPTURE_RADIUS,
                CrimsonGardenState.captureRadius(s.state.nodes().get(0),s.state.shape))+4;
        List<LivingEntity> candidates=s.hasPrey?inside:s.level.getEntitiesOfClass(LivingEntity.class,
                new AABB(s.center.add(-r,-r,-r),s.center.add(r,r,r)));
        record Pair(Node node,LivingEntity target,double distance) { }
        List<Pair> pairs=new ArrayList<>();
        Map<UUID,Link> previous=new LinkedHashMap<>();
        Set<Integer> occupied=new HashSet<>();Set<UUID> used=new HashSet<>();
        for(Link link:s.state.links()) {
            previous.put(link.target(),link);
            // 死亡队列先于重选处理，晚取消的死亡不会因重选被误吞噬。
            if(s.state.pending(link.target())) {occupied.add(link.node());used.add(link.target());}
        }
        for(Node node:s.state.nodes())if(!occupied.contains(node.id()))
            for(LivingEntity target:candidates)if(!used.contains(target.getUUID())
                    && capturable(s,owner,node,target,previous.containsKey(target.getUUID())))
                pairs.add(new Pair(node,target,target.position().distanceToSqr(world(s,node.position()))));
        Comparator<Pair> order=Comparator.comparingDouble(Pair::distance);
        if(s.hasPrey)order=Comparator.<Pair>comparingDouble(p->p.target.getHealth()).thenComparing(order);
        pairs.sort(order.thenComparingInt(p->p.node.id()).thenComparingInt(p->p.target.getId()));
        Map<UUID,Pair> selected=new LinkedHashMap<>();
        for(Pair pair:pairs)if(used.size()<s.state.rules.maxLinks() && !used.contains(pair.target.getUUID())
                && !occupied.contains(pair.node.id())) {
            used.add(pair.target.getUUID());occupied.add(pair.node.id());selected.put(pair.target.getUUID(),pair);
        }
        for(Link link:previous.values())if(!s.state.pending(link.target())) {
            Pair pair=selected.get(link.target());
            if(pair==null||pair.node.id()!=link.node()) {s.state.unlink(link.target());s.dirty=true;}
        }
        for(Pair pair:selected.values())if(s.state.link(pair.node.id(),pair.target.getUUID(),now))s.dirty=true;
    }
    private static LivingEntity living(Session s,UUID id) {
        var entity=s.level.getEntity(id); return entity instanceof LivingEntity living?living:null;
    }
    private static boolean legal(Session s,ServerPlayer owner,LivingEntity target) {
        return target.level()==s.level && s.level.hasChunkAt(target.blockPosition())
                && FDTargetSelector.canAttackEnemy(owner,target) && TargetSelector.test.test(owner,target);
    }
    private static boolean capturable(Session s,ServerPlayer owner,Node node,LivingEntity target,boolean retained) {
        Vec3 root=world(s,node.position()),d=target.position().subtract(root);
        double radius=CrimsonGardenState.captureRadius(node,s.state.shape)+(retained?4:0);
        return CrimsonGardenState.sphere(d.x,d.y,d.z,radius) && legal(s,owner,target)
                && sight(s,owner,root,target);
    }
    private static boolean eligible(Session s,ServerPlayer owner,LivingEntity target) {
        if (target.level()!=s.level || !s.state.contains(local(s,target.position())) || !legal(s,owner,target)) return false;
        Point p=local(s,target.position());
        for (Node node:s.state.nodes()) {
            Point a=node.position(); double r=CrimsonGardenState.radius(node,s.state.shape);
            if (CrimsonGardenState.sphere(p.x()-a.x(),p.y()-a.y(),p.z()-a.z(),r)
                    && sight(s,owner,world(s,a),target)) return true;
        }
        return false;
    }
    private static List<LivingEntity> targets(Session s,ServerPlayer owner) {
        double r=Math.max(s.state.shape.reach()+CrimsonGardenState.MAX_RADIUS,
                CrimsonGardenState.radius(s.state.nodes().get(0),s.state.shape));
        return s.level.getEntitiesOfClass(LivingEntity.class,
                new AABB(s.center.add(-r,-r,-r),s.center.add(r,r,r)))
                .stream().filter(t->eligible(s,owner,t)).sorted(Comparator.comparingInt(LivingEntity::getId)).toList();
    }
    private static boolean sight(Session s,ServerPlayer owner,Vec3 root,LivingEntity target) {
        return FDTargetSelector.canSee(s.level,owner,root.add(0,1,0),target);
    }
    /** 在 clip 之前逐格检查，禁止射线间接读取未加载区块。 */
    private static boolean clear(Session s,ServerPlayer owner,Vec3 from,Vec3 to) {
        return FDTargetSelector.hasClearLineOfSight(s.level,owner,from,to);
    }
    private static void pull(Session s,ServerPlayer owner) {
        if(s.hasPrey)return;
        for (Link link:s.state.links()) {
            LivingEntity target=living(s,link.target()); if (target==null || !target.isAlive()) continue;
            // 入域后保留吞噬链接和律动伤害，不再改写目标速度。
            if (s.state.contains(local(s,target.position()))) continue;
            Node node=s.state.nodes().get(link.node()); Vec3 root=world(s,node.position());
            if (!sight(s,owner,root,target)) continue;
            Vec3 toward=root.subtract(target.position()).multiply(1,0,1); double distance=toward.length();
            double holding=1+node.stage()*.5;
            if (distance<=holding || distance<1e-6) continue;
            double resistance=Math.max(0,Math.min(1,target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)));
            if (resistance>=1) continue;
            double speed=Math.min(distance-holding,s.pullSpeed*(1+node.stage()*.1)*(1-resistance));
            Vec3 desired=toward.scale(speed/distance),old=target.getDeltaMovement();
            // 使用碰撞形状裁剪，不改变垂直速度，不做穿墙位置传送。
            Vec3 allowed=net.minecraft.world.entity.Entity.collideBoundingBox(target,desired,target.getBoundingBox(),
                    s.level,List.of());
            target.setDeltaMovement(allowed.x,old.y,allowed.z); target.hurtMarked=true;
        }
    }
    private record Branch(int parent, Point position) { }

    /**
     * 方案 A 抗扎堆多扇区扩展选点：
     *   1) 严格保证新花与已有所有花的三维间距 >= MIN_FLOWER_SPACING（9 格），彻底告别紧挨成团；
     *   2) 从死亡方向出发按多角度扇形搜索，遇到已拥挤方向、最远边界或墙体障碍时自动向未覆盖空隙偏转；
     *   3) 支持起伏地形高低差（按父花/死亡点参考高度探测实际可站立地表，避免洞顶/树冠误判，且单跳高差 <= 5.5 格）；
     *   4) 在所有合法落点中优先选择「最大化新增覆盖面积 + 贴近死亡方向 + 地形平缓」的最优点。
     */
    private static Branch branch(Session s, ServerPlayer owner, Death death) {
        if (s.state.nodes().size() > s.state.rules.maxBranches()) return null;
        List<Node> nodes = s.state.nodes();
        Shape shape = s.state.shape;
        int nearest = CrimsonGardenState.nearestOwner(nodes, shape, death.position());
        Point origin = nodes.get(nearest).position();
        Vec3 baseDir = new Vec3(death.position().x() - origin.x(), 0, death.position().z() - origin.z());
        if (baseDir.lengthSqr() < 1e-4) {
            double fallbackAng = (nodes.size() * 2.399963) + death.parent() * 1.1;
            baseDir = new Vec3(Math.cos(fallbackAng), 0, Math.sin(fallbackAng));
        }
        baseDir = baseDir.normalize();

        double[] angleOffsetsDeg = {0, 24, -24, 48, -48, 78, -78, 112, -112, 146, -146, 180};
        double[] extraSteps = {3.5, 6.5, 1.5, 9.5, -1.0};
        double minSpaceSq = CrimsonGardenState.MIN_FLOWER_SPACING * CrimsonGardenState.MIN_FLOWER_SPACING;
        double maxReach = shape.reach();
        double maxReachSq = maxReach * maxReach;

        Branch bestBranch = null;
        double bestScore = Double.NEGATIVE_INFINITY;

        for (double deg : angleOffsetsDeg) {
            double rad = Math.toRadians(deg);
            double cos = Math.cos(rad), sin = Math.sin(rad);
            double dx = baseDir.x * cos - baseDir.z * sin;
            double dz = baseDir.x * sin + baseDir.z * cos;

            // 沿当前扇区射线定位网络已有覆盖外缘（优先从最近花出发，偏角大时亦允许从中心向外填补空区）
            Point anchor = Math.abs(deg) <= 60 ? origin : nodes.get(0).position();
            double edge = 0;
            for (double d = 1.0; d <= maxReach * 2.0; d += 1.0) {
                double px = anchor.x() + dx * d;
                double pz = anchor.z() + dz * d;
                if (px * px + pz * pz > maxReachSq) break;
                if (s.state.contains(new Point(px, anchor.y(), pz))) edge = d;
            }

            for (double extra : extraSteps) {
                double dist = Math.max(CrimsonGardenState.MIN_FLOWER_SPACING, edge + extra);
                double lx = anchor.x() + dx * dist;
                double lz = anchor.z() + dz * dist;
                double horizSq = lx * lx + lz * lz;
                if (horizSq > maxReachSq) {
                    // 逼近最远距离时尝试贴在 maxReach - 1 处（不再回退堆叠进旧花群）
                    double clamped = Math.max(0.0, maxReach - 1.0);
                    double len = Math.sqrt(horizSq);
                    lx = lx / len * clamped;
                    lz = lz / len * clamped;
                }
                Vec3 probeHoriz = new Vec3(s.center.x + lx, s.center.y, s.center.z + lz);
                if (!s.level.hasChunkAt(BlockPos.containing(probeHoriz))) continue;

                // 先快速排除水平距离已小于最小间距的候选点，节省地形射线开销
                double finalLx = lx, finalLz = lz;
                if (nodes.stream().anyMatch(n -> {
                    double ex = n.position().x() - finalLx, ez = n.position().z() - finalLz;
                    return ex * ex + ez * ez < minSpaceSq;
                })) continue;

                double preferY = s.center.y + (Math.abs(deg) <= 60 ? death.position().y() : anchor.y());
                Vec3 root = findGroundSurface(s, owner, probeHoriz.x, probeHoriz.z, preferY);
                if (root == null) continue;
                Point p = local(s, root);
                if (Math.abs(p.y()) > shape.height()) continue;

                // 再次做三维最小间距校验并选取最近可连父花（兼顾高差与单根最远跨度）
                int ownerNode = CrimsonGardenState.nearestOwner(nodes, shape, p);
                Point from = nodes.get(ownerNode).position();
                if (Math.abs(p.y() - from.y()) > CrimsonGardenState.MAX_BRANCH_STEP_HEIGHT) continue;
                double rootSpanSq = CrimsonGardenState.distanceSquared(p, from);
                if (rootSpanSq > 24.0 * 24.0) continue;

                double minNodeDist = Double.POSITIVE_INFINITY;
                for (Node n : nodes) {
                    minNodeDist = Math.min(minNodeDist, Math.sqrt(CrimsonGardenState.distanceSquared(p, n.position())));
                }
                if (minNodeDist < CrimsonGardenState.MIN_FLOWER_SPACING) continue;
                if (!branchClearance(s, root)) continue;

                boolean route = true;
                Point previous = p;
                for (int i = 1; i <= CrimsonGardenState.ROOT_SEGMENTS; i++) {
                    Point q = CrimsonGardenState.rootPoint(p, from, nodes.size(), i / (double) CrimsonGardenState.ROOT_SEGMENTS);
                    if (!clear(s, owner, world(s, previous).add(0, .5, 0), world(s, q).add(0, .5, 0))) {
                        route = false;
                        break;
                    }
                    previous = q;
                }
                if (!route) continue;

                // 评分：最大化新增未覆盖空间 + 保持与已有花的舒展间距 + 适度贴近死亡方向 + 偏好平缓地形
                double outsideDist = Double.POSITIVE_INFINITY;
                for (Node n : nodes) {
                    double d = Math.sqrt(CrimsonGardenState.distanceSquared(p, n.position()))
                            - CrimsonGardenState.radius(n, shape);
                    outsideDist = Math.min(outsideDist, d);
                }
                double expansionGain = Math.max(-2.0, Math.min(8.0, outsideDist));
                double spacingScore = Math.min(16.0, minNodeDist) * 0.65;
                double directionBias = Math.cos(rad) * 3.2;
                double slopePenalty = Math.abs(p.y() - from.y()) * 0.45;
                double score = expansionGain * 1.8 + spacingScore + directionBias - slopePenalty;

                if (score > bestScore) {
                    bestScore = score;
                    bestBranch = new Branch(ownerNode, p);
                }
                // 同一扇区射线已找到合法落点即可切下一扇区，避免重复采样
                break;
            }
        }
        return bestBranch;
    }

    /**
     * 适应高低差地形的地表探测器：优先围绕参考高度（死亡点/父花高度）在合法高差内向下寻找站立面，
     * 避免从高空盲目下打误中树冠或洞顶；若参考高度位于方块内部则小幅向上穿透至地表。
     */
    private static Vec3 findGroundSurface(Session s, ServerPlayer owner, double wx, double wz, double preferY) {
        double maxY = s.center.y + s.state.shape.height();
        double minY = s.center.y - s.state.shape.height();
        double startY = Math.max(minY + 1.0, Math.min(maxY + 2.5, preferY + 4.5));
        double endY = Math.max(minY - 0.5, preferY - 6.5);
        BlockHitResult hit = s.level.clip(new ClipContext(
                new Vec3(wx, startY, wz), new Vec3(wx, endY, wz),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        if (hit.getType() == HitResult.Type.BLOCK && hit.getDirection() == Direction.UP) {
            double y = hit.getLocation().y;
            if (y >= minY && y <= maxY) return hit.getLocation();
        }
        // 备选：从中心允许上限扫到下限，覆盖跨较大坡度的露天地形
        BlockHitResult fallback = s.level.clip(new ClipContext(
                new Vec3(wx, maxY + 1.0, wz), new Vec3(wx, minY - 0.5, wz),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        if (fallback.getType() == HitResult.Type.BLOCK && fallback.getDirection() == Direction.UP) {
            double y = fallback.getLocation().y;
            if (y >= minY && y <= maxY) return fallback.getLocation();
        }
        return null;
    }
    private static boolean branchClearance(Session s,Vec3 root) {
        double r=CrimsonGardenState.BRANCH_CLEARANCE_RADIUS,h=CrimsonGardenState.BRANCH_CLEARANCE_HEIGHT;
        AABB space=new AABB(root.x-r,root.y+.02,root.z-r,root.x+r,root.y+h,root.z+r);
        // 先验证预留空间涉及的区块，再询问碰撞形状，不间接加载邻区块。
        for(int x=net.minecraft.util.Mth.floor(space.minX)>>4;x<=net.minecraft.util.Mth.floor(space.maxX)>>4;x++)
            for(int z=net.minecraft.util.Mth.floor(space.minZ)>>4;z<=net.minecraft.util.Mth.floor(space.maxZ)>>4;z++)
                if(!s.level.hasChunk(x,z))return false;
        return s.level.noCollision(space);
    }
    private static Point local(Session s,Vec3 p) { Vec3 d=p.subtract(s.center); return new Point(d.x,d.y,d.z); }
    private static Vec3 world(Session s,Point p) { return s.center.add(p.x(),p.y(),p.z()); }
    private static boolean usable(Session s,ServerPlayer owner) {
        var blade=CapabilityUtils.getBladeState(s.blade);
        return owner.isAlive() && !owner.isSpectator() && owner.serverLevel()==s.level
                && !s.blade.isEmpty() && owner.getMainHandItem()==s.blade && owner.getInventory().selected==s.slot
                && blade!=null && "item.fantasydesire.crimson_scythe".equals(blade.getTranslationKey())
                && s.level.hasChunkAt(BlockPos.containing(s.center));
    }
    private static Snapshot snapshot(Session s) {
        List<Tether> links=new ArrayList<>();
        for (Link link:s.state.links()) {
            LivingEntity t=living(s,link.target()); if (t==null) continue;
            links.add(new Tether(link.node(),t.getId(),t.getUUID(),t.position(),size(t.getBbWidth()),size(t.getBbHeight()),link.start()));
        }
        return new Snapshot(s.level.dimension().location(),s.owner,s.castId,s.generation,s.revision,
                s.state.start,s.state.activeStart,s.state.end(),s.state.hardEnd,Math.max(0,s.state.finaleStart()),s.phase,
                s.center,s.state.shape,s.state.rules.pulseInterval(),s.state.nodes(),links,
                s.phase==Snapshot.FINISHED?s.frozenCharge:s.pool.charge());
    }
    private static float size(float v) { return net.minecraft.util.Mth.clamp(v,.1F,16); }
    private static void pulse(Session s,int mode,Vec3 p,Vec3 to,float radius) {
        broadcast(s,new Pulse(s.level.dimension().location(),s.owner,s.castId,++s.revision,
                s.level.getGameTime(),mode,p,to,radius));
    }
    private static void sync(Session s) {
        s.revision++; s.lastSync=s.level.getGameTime(); s.dirty=false; broadcast(s,snapshot(s));
    }
    private static void broadcast(Session s,Object message) {
        for (ServerPlayer p:s.level.players()) if (p.getUUID().equals(s.owner)
                || p.position().distanceToSqr(s.center)<=128*128 || s.viewers.contains(p.getUUID())) {
            FDNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(()->p),message); s.viewers.add(p.getUUID());
        }
    }
    private static void cancel(UUID id) {
        Session s=SESSIONS.remove(id); if (s==null) return;
        s.state.finish(s.level.getGameTime(),true); s.pool.cancel(); s.phase=Snapshot.CANCELLED; s.dead.clear(); sync(s);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) { cancel(e.getEntity().getUUID()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) { cancel(e.getEntity().getUUID()); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e) { SESSIONS.clear(); generation=0; }
    @SubscribeEvent public static void tracking(PlayerEvent.StartTracking e) {
        if (!(e.getEntity() instanceof ServerPlayer viewer)) return;
        for (Session s:SESSIONS.values()) if (viewer.serverLevel()==s.level
                && (viewer.position().distanceToSqr(s.center)<=128*128 || e.getTarget().getUUID().equals(s.owner)))
            FDNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(()->viewer),snapshot(s));
    }
    private static final class Session {
        final ServerLevel level; final UUID owner,castId=UUID.randomUUID(); final long generation=++CrimsonGarden.generation;
        final ItemStack blade; final int slot; final Vec3 center; final CrimsonGardenState state; final CrimsonGardenPool pool;
        final float pulseDamage,finaleBase; final double pullSpeed;
        final Map<UUID,LivingEntity> dead=new HashMap<>(); final Set<UUID> viewers=new HashSet<>();
        long lastScan=-10,lastSync=-1; int revision,phase; boolean dirty=true,hasPrey; float frozenCharge;
        Session(ServerPlayer p) {
            level=p.serverLevel(); owner=p.getUUID(); blade=p.getMainHandItem(); slot=p.getInventory().selected;
            center=p.position(); var c=FDConfig.CRIMSON_GARDEN;
            state=new CrimsonGardenState(level.getGameTime(),c.rules(),c.shape());
            pool=new CrimsonGardenPool(c.storageRatio.get(),c.storageCap.get());
            pulseDamage=c.pulseDamage.get().floatValue(); finaleBase=c.finaleBase.get().floatValue();
            pullSpeed=c.pullSpeed.get();
        }
    }
}
