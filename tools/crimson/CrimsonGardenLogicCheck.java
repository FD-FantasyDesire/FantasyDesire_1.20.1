import java.util.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.*;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;
import tennouboshiuzume.mods.FantasyDesire.network.CrimsonGardenMessages.*;

/** 独立逻辑与协议回归，不加入模组发布包。 */
public final class CrimsonGardenLogicCheck {
    static int checks;
    static void check(boolean ok,String label) {if(!ok)throw new AssertionError(label);checks++;}
    static void reject(Runnable action) {try {action.run();}catch(IllegalArgumentException e){checks++;return;}throw new AssertionError("未拒绝非法输入");}
    static UUID id(){return UUID.randomUUID();}
    static Snapshot snapshot(List<Node> nodes,List<Tether> links,int revision,int phase,long stop) {
        return new Snapshot(new ResourceLocation("minecraft:overworld"),OWNER,CAST,1,revision,
                0,12,252,612,stop,phase,Vec3.ZERO,Shape.defaults(),4,nodes,links,.5F);
    }
    static final UUID OWNER=id(),CAST=id();
    public static void main(String[] args) {
        var s=new CrimsonGardenState(0,Rules.defaults());
        UUID a=id(),b=id(),c=id(),d=id(),e=id();
        check(s.nodes().size()==1&&s.nodes().get(0).stage()==0,"初始单核心");
        check(!s.link(0,a,11)&&s.link(0,a,12)&&!s.link(0,b,12),"开场后仅一链接");
        check(s.queueDeath(a,new Point(17,0,0),12)&&!s.queueDeath(a,new Point(17,0,0),12),"域外链接死亡去重");
        check(s.drainDeaths(12,k->true).isEmpty(),"死亡事件同刻仅登记");
        var deaths=s.drainDeaths(13,k->true);
        check(deaths.size()==1&&deaths.get(0).parent()==0&&s.end()==272&&s.nodes().get(0).stage()==1,"次刻成长续时");
        check(s.append(0,new Point(14,0,0),13)&&s.nodes().get(1).stage()==0,"新花零阶");
        check(s.link(0,b,14)&&s.link(1,c,14)&&!s.link(1,d,14)&&!s.link(0,c,14),"一花一目标，全网去重");
        s.queueDeath(b,new Point(0,0,16),14);s.queueDeath(c,new Point(18,0,0),14);
        check(!s.queueDeath(d,new Point(5,0,5),14),"未链接死亡不登记");
        check(s.drainDeaths(15,k->true).size()==2,"同批两个死亡");
        s.append(0,new Point(0,0,14),15);s.append(1,new Point(18,0,0),15);
        check(s.nodes().get(0).stage()==3&&s.nodes().get(1).stage()==2,"全网成长");
        check(s.nodes().get(2).stage()==0&&s.nodes().get(3).stage()==0,"同批新花均零阶");
        check(s.link(0,a,16)&&s.link(1,b,16)&&s.link(2,c,16)&&s.link(3,d,16),"四链接");
        s.append(0,new Point(-14,0,0),16);
        check(!s.link(4,e,16),"全网最多四链接");
        s.queueDeath(a,new Point(20,0,0),16);
        long previous=s.end();int stage=s.nodes().get(1).stage();
        check(s.drainDeaths(17,k->false).isEmpty()&&s.end()==previous&&s.nodes().get(1).stage()==stage,"取消死亡或复活不成长");
        for(int i=0;i<100;i++) {
            long now=18+i;
            s.queueDeath(b,new Point(18,0,0),now);
            s.drainDeaths(now+1,k->true);
            s.append(0,new Point(14+i%10,0,i%3),now+1);
            s.link(1,b,now+1);
            check(s.nodes().size()<=25&&s.end()<=612,"节点与时长硬上限");
        }
        check(s.nodes().size()==25&&s.end()==612,"达到节点与时长上限");
        check(!s.append(0,new Point(32.01,0,0),120),"中心32格约束");
        var shape=Shape.defaults();
        List<Node> geometry=List.of(new Node(0,-1,new Point(0,0,0),0,0),new Node(1,0,new Point(24,0,0),0,12));
        check(!CrimsonGardenState.contains(geometry,shape,new Point(12,0,0)),"空间根须不额外形成伤害带");
        check(CrimsonGardenState.contains(geometry,shape,new Point(0,4,0)),"零阶球体顶部包含边界");
        check(!CrimsonGardenState.contains(geometry,shape,new Point(5,5,0)),"球体角点不沿用圆柱");
        for(int level=0;level<=4;level++) {
            Node n=new Node(0,-1,new Point(0,0,0),level,0);
            double radius=(4+3*level)*1.5,capture=radius*1.5;
            check(CrimsonGardenState.radius(n,shape)==radius,"每阶段伤害半径");
            check(CrimsonGardenState.captureRadius(n,shape)==capture,"每阶段捕获半径");
            check(CrimsonGardenState.contains(List.of(n),shape,new Point(0,radius,0)),"球形垂直范围随成长扩大");
            check(!CrimsonGardenState.contains(List.of(n),shape,new Point(radius*.8,radius*.8,0)),"球形对角外部排除");
        }
        for(int level=0;level<=4;level++) {
            Node center=new Node(0,-1,new Point(0,0,0),level,0);
            Node branch=new Node(1,0,new Point(24,0,0),level,12);
            check(CrimsonGardenState.radius(branch,shape)==4+3*level,"分支维持原成长范围");
            check(CrimsonGardenState.radius(center,shape)==CrimsonGardenState.radius(branch,shape)*1.5,"中心每阶范围为分支1.5倍");
            check(CrimsonGardenState.captureRadius(center,shape)==CrimsonGardenState.captureRadius(branch,shape)*1.5,"中心捕获范围同步放大");
        }
        check(CrimsonGardenState.contains(geometry,shape,new Point(24,0,0))
                &&!CrimsonGardenState.containsFinale(geometry,shape,new Point(24,0,0)),"分支域正常捕猎但不参与终幕爆炸");
        check(CrimsonGardenState.containsFinale(geometry,shape,new Point(6,0,0))
                &&!CrimsonGardenState.containsFinale(geometry,shape,new Point(6.001,0,0)),"中心初始爆炸六格边界");
        var tree=List.of(geometry.get(0),new Node(1,0,new Point(18,0,0),0,12),new Node(2,1,new Point(18,3,10),0,13));
        check(CrimsonGardenState.nearestOwner(tree,shape,new Point(20,3,11))==2,"子花连接最近球形花域");
        Point curved=CrimsonGardenState.rootPoint(tree.get(2).position(),tree.get(1).position(),2,.5);
        check(curved.y()>3,"根须跨越三维空间");
        check(CrimsonGardenState.nearestOwner(tree,shape,new Point(18,4,10))==2,"最近所属花包含高度距离");
        check(CrimsonGardenState.segmentParameter(new Point(0,0,0),new Point(0,4,0),new Point(0,2,0))==.5,"垂直根须投影合法");
        check(CrimsonGardenState.segmentParameter(new Point(0,0,0),new Point(0,0,0),new Point(1,0,1))==0,"退化根须有限");
        check(s.nodes().get(0).stage()==4,"全网四阶封顶");
        var clock=new CrimsonGardenState(0,Rules.defaults());
        check(!clock.pulse(15)&&clock.pulse(16)&&!clock.pulse(19)&&clock.pulse(20)&&clock.pulse(24)
                &&clock.pulse(28)&&clock.pulse(32),"每秒五次律动");
        check(s.pulse(150)&&!s.pulse(150),"律动去重");
        s.finish(200,false);
        check(!s.active(200)&&s.links().isEmpty()&&!s.append(0,new Point(15,0,0),201),"终幕拓扑冻结");
        check(!s.burst(219)&&s.burst(220)&&!s.burst(221)&&!s.done(239)&&s.done(240),"20刻只爆发一次，40刻结束");
        var cancel=new CrimsonGardenState(0,Rules.defaults());cancel.finish(20,false);cancel.finish(25,true);
        check(!cancel.burst(40)&&cancel.finaleStart()==25,"终幕前取消从取消时刻枯萎");
        var pool=new CrimsonGardenPool(.25,200);pool.record(40);pool.record(Double.NaN);pool.record(-1);
        check(pool.stored()==10,"实际扣血比例与非法输入");
        pool.freeze();pool.record(200);check(pool.stored()==10&&pool.release(2)==5&&pool.release(1)==0,"冻结后不入池，仍可单次均分");
        var capped=new CrimsonGardenPool(.25,200);capped.record(10000);check(capped.stored()==200,"池上限");
        capped.cancel();check(capped.release(1)==0,"取消丢弃池");
        var empty=new CrimsonGardenPool(.25,200);empty.record(40);empty.release(0);check(empty.release(1)==0,"空场消耗池");
        List<Tether> links=List.of(new Tether(0,1,a,new Vec3(15,0,0),.6F,1.8F,12));
        Snapshot first=snapshot(geometry,links,1,0,0);
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try {Snapshot.encode(first,buf);check(first.equals(Snapshot.decode(buf))&&buf.readableBytes()==0,"协议18往返");}
        finally{buf.release();}
        check(snapshot(geometry,List.of(),2,1,252).newerThan(first)&&!first.newerThan(first),"旧快照与重复快照拒绝");
        reject(()->snapshot(List.of(geometry.get(0),new Node(2,0,new Point(14,0,0),0,12)),List.of(),1,0,0));
        reject(()->new Node(1,1,new Point(14,0,0),0,12));
        reject(()->snapshot(List.of(geometry.get(0),new Node(1,0,new Point(33,0,0),0,12)),List.of(),1,0,0));
        reject(()->snapshot(geometry,List.of(links.get(0),links.get(0)),1,0,0));
        reject(()->snapshot(geometry,links,2,1,252));
        reject(()->new Node(0,-1,new Point(0,0,0),5,0));
        System.out.println("CrimsonGardenLogicCheck PASS checks="+checks);
    }
}
