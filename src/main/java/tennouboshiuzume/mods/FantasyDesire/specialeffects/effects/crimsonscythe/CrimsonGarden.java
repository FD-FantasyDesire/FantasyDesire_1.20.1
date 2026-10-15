package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe;

import java.util.*;
import mods.flammpfeil.slashblade.util.TargetSelector;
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
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight.StarlessConstellation;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import tennouboshiuzume.mods.FantasyDesire.utils.FDAttackManager;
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
                        Point root=branch(s,owner,d);
                        if (root!=null) s.state.append(d.parent(),root,now);
                        pulse(s,Pulse.GROW,world(s,d.position()),world(s,s.state.nodes().get(d.parent()).position()),1);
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
        List<LivingEntity> targets=targets(s,owner);
        float share=s.pool.release(targets.size());
        for (LivingEntity target:targets) attack(s,owner,target,s.finaleBase,share,true);
        pulse(s,Pulse.FINALE,s.center,s.center,(float)s.state.shape.reach());
        s.level.playSound(null,BlockPos.containing(s.center),SoundEvents.GENERIC_EXPLODE,SoundSource.PLAYERS,2,.55F);
        sync(s);
    }
    private static void attack(Session s,ServerPlayer owner,LivingEntity target,float ratio,float share,boolean finale) {
        if (!Float.isFinite(ratio) || ratio<0 || ratio==0 && share<=0 || !eligible(s,owner,target)) return;
        int derived=DERIVED_DEPTH.get(), release=FINALE_DEPTH.get();
        Vec3 velocity=target.getDeltaMovement();
        DERIVED_DEPTH.set(derived+1); if (finale) FINALE_DEPTH.set(release+1);
        try {
            FDAttackManager.doMeleeAttackWithSource(owner,target,true,false,ratio,
                    FDDamageSource.getEntityDamageSource(s.level,FDDamageSource.ABSORB,owner),share,amount->{});
        } finally {
            target.setDeltaMovement(velocity);
            if (derived==0) DERIVED_DEPTH.remove(); else DERIVED_DEPTH.set(derived);
            if (release==0) FINALE_DEPTH.remove(); else FINALE_DEPTH.set(release);
        }
    }
    private static void updateLinks(Session s,ServerPlayer owner,long now) {
        for (Link link:s.state.links()) {
            if (s.state.pending(link.target())) continue;
            LivingEntity target=living(s,link.target()); Node node=s.state.nodes().get(link.node());
            if (target==null || !capturable(s,owner,node,target,true)) { s.state.unlink(link.target()); s.dirty=true; }
        }
        if (s.state.links().size()>=s.state.rules.maxLinks()) return;
        if (now-s.lastScan<5 && !s.dirty) return;
        s.lastScan=now;
        Set<UUID> used=new HashSet<>(); Set<Integer> occupied=new HashSet<>();
        for (Link link:s.state.links()) { used.add(link.target()); occupied.add(link.node()); }
        double r=s.state.shape.reach()+s.state.shape.branchRadius()+s.pullReach+4;
        List<LivingEntity> candidates=s.level.getEntitiesOfClass(LivingEntity.class,
                new AABB(s.center.add(-r,-s.state.shape.height()*2,-r),s.center.add(r,s.state.shape.height()*2+4,r)));
        record Pair(Node node,LivingEntity target,double distance) { }
        List<Pair> pairs=new ArrayList<>();
        for (Node node:s.state.nodes()) if (!occupied.contains(node.id()))
            for (LivingEntity target:candidates) if (!used.contains(target.getUUID()) && capturable(s,owner,node,target,false))
                pairs.add(new Pair(node,target,target.position().distanceToSqr(world(s,node.position()))));
        pairs.sort(Comparator.comparingDouble(Pair::distance).thenComparingInt(p->p.node.id())
                .thenComparingInt(p->p.target.getId()));
        for (Pair pair:pairs) if (s.state.link(pair.node.id(),pair.target.getUUID(),now)) s.dirty=true;
    }
    private static LivingEntity living(Session s,UUID id) {
        var entity=s.level.getEntity(id); return entity instanceof LivingEntity living?living:null;
    }
    private static boolean legal(Session s,ServerPlayer owner,LivingEntity target) {
        return target.level()==s.level && s.level.hasChunkAt(target.blockPosition())
                && StarlessConstellation.canAttackEnemy(owner,target) && TargetSelector.test.test(owner,target);
    }
    private static boolean capturable(Session s,ServerPlayer owner,Node node,LivingEntity target,boolean retained) {
        Vec3 root=world(s,node.position()),d=target.position().subtract(root);
        double radius=(node.id()==0?s.state.shape.radius():s.state.shape.branchRadius())+s.pullReach+(retained?4:0);
        return CrimsonGardenState.disk(d.x,d.y,d.z,radius,s.state.shape.height()) && legal(s,owner,target)
                && sight(s,owner,root,target);
    }
    private static boolean eligible(Session s,ServerPlayer owner,LivingEntity target) {
        if (target.level()!=s.level || !s.state.contains(local(s,target.position())) || !legal(s,owner,target)) return false;
        Point p=local(s,target.position());
        for (Node node:s.state.nodes()) {
            Point a=node.position(); double r=node.id()==0?s.state.shape.radius():s.state.shape.branchRadius();
            if (CrimsonGardenState.disk(p.x()-a.x(),p.y()-a.y(),p.z()-a.z(),r,s.state.shape.height())
                    && sight(s,owner,world(s,a),target)) return true;
            if (node.parent()>=0) {
                Point b=s.state.nodes().get(node.parent()).position(); double t=CrimsonGardenState.segmentParameter(a,b,p);
                Point q=new Point(a.x()+(b.x()-a.x())*t,a.y()+(b.y()-a.y())*t,a.z()+(b.z()-a.z())*t);
                if (CrimsonGardenState.disk(p.x()-q.x(),p.y()-q.y(),p.z()-q.z(),s.state.shape.bandWidth()*.5,s.state.shape.height())
                        && (clear(s,owner,world(s,a).add(0,1,0),world(s,q).add(0,1,0))
                        || clear(s,owner,world(s,b).add(0,1,0),world(s,q).add(0,1,0)))
                        && sight(s,owner,world(s,q),target)) return true;
            }
        }
        return false;
    }
    private static List<LivingEntity> targets(Session s,ServerPlayer owner) {
        double r=s.state.shape.reach()+Math.max(s.state.shape.bandWidth()*.5,s.state.shape.branchRadius());
        return s.level.getEntitiesOfClass(LivingEntity.class,
                new AABB(s.center.add(-r,-s.state.shape.height()*2,-r),s.center.add(r,s.state.shape.height()*2+4,r)))
                .stream().filter(t->eligible(s,owner,t)).sorted(Comparator.comparingInt(LivingEntity::getId)).toList();
    }
    private static boolean sight(Session s,ServerPlayer owner,Vec3 root,LivingEntity target) {
        Vec3 from=root.add(0,1,0);
        for (Vec3 to:List.of(target.position().add(0,.2,0),target.getBoundingBox().getCenter(),target.getEyePosition()))
            if (clear(s,owner,from,to)) return true;
        return false;
    }
    /** 在 clip 之前逐格检查，禁止射线间接读取未加载区块。 */
    private static boolean clear(Session s,ServerPlayer owner,Vec3 from,Vec3 to) {
        int steps=(int)Math.ceil(from.distanceTo(to)*2);
        if (steps>256) return false;
        for (int i=0;i<=steps;i++) if (!s.level.hasChunkAt(BlockPos.containing(from.lerp(to,i/(double)Math.max(1,steps))))) return false;
        return s.level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,owner))
                .getType()==HitResult.Type.MISS;
    }
    private static void pull(Session s,ServerPlayer owner) {
        for (Link link:s.state.links()) {
            LivingEntity target=living(s,link.target()); if (target==null || !target.isAlive()) continue;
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
    private static Point branch(Session s,ServerPlayer owner,Death death) {
        if (s.state.nodes().size()>s.state.rules.maxBranches()) return null;
        Point parent=s.state.nodes().get(death.parent()).position();
        Vec3 direction=new Vec3(death.position().x()-parent.x(),0,death.position().z()-parent.z());
        if (direction.lengthSqr()<1e-6) direction=new Vec3(Math.cos(death.parent()*2.399),0,Math.sin(death.parent()*2.399));
        direction=direction.normalize();
        double edge=0;
        for (double d=.5;d<=64;d+=.5) {
            Point p=new Point(parent.x()+direction.x*d,parent.y(),parent.z()+direction.z*d);
            if (p.x()*p.x()+p.z()*p.z()>s.state.shape.reach()*s.state.shape.reach()) break;
            if (s.state.contains(p)) edge=d;
        }
        for (double extra:new double[]{1.5,1,.5,0,-.5}) {
            double d=Math.max(0,edge+extra);
            Vec3 desired=s.center.add(parent.x()+direction.x*d,parent.y(),parent.z()+direction.z*d);
            if (desired.subtract(s.center).horizontalDistance()>s.state.shape.reach()) continue;
            if (!s.level.hasChunkAt(BlockPos.containing(desired))) continue;
            BlockHitResult hit=s.level.clip(new ClipContext(new Vec3(desired.x,s.center.y+s.state.shape.height(),desired.z),
                    new Vec3(desired.x,s.center.y-s.state.shape.height(),desired.z),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,owner));
            if (hit.getType()!=HitResult.Type.BLOCK || hit.getDirection()!=Direction.UP) continue;
            Vec3 root=hit.getLocation();
            if (!s.level.noCollision(new AABB(root.x-.3,root.y+.02,root.z-.3,root.x+.3,root.y+1.3,root.z+.3))
                    || !clear(s,owner,world(s,parent).add(0,.5,0),root.add(0,.5,0))) continue;
            Point p=local(s,root);
            if (s.state.nodes().stream().anyMatch(n->{
                double x=n.position().x()-p.x(),z=n.position().z()-p.z(); return x*x+z*z<1;
            })) continue;
            return p;
        }
        return null;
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
        final float pulseDamage,finaleBase; final double pullReach,pullSpeed;
        final Map<UUID,LivingEntity> dead=new HashMap<>(); final Set<UUID> viewers=new HashSet<>();
        long lastScan=-10,lastSync=-1; int revision,phase; boolean dirty=true; float frozenCharge;
        Session(ServerPlayer p) {
            level=p.serverLevel(); owner=p.getUUID(); blade=p.getMainHandItem(); slot=p.getInventory().selected;
            center=p.position(); var c=FDConfig.CRIMSON_GARDEN;
            state=new CrimsonGardenState(level.getGameTime(),c.rules(),c.shape());
            pool=new CrimsonGardenPool(c.storageRatio.get(),c.storageCap.get());
            pulseDamage=c.pulseDamage.get().floatValue(); finaleBase=c.finaleBase.get().floatValue();
            pullReach=c.pullReach.get(); pullSpeed=c.pullSpeed.get();
        }
    }
}
