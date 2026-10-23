import java.util.*;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenGeometry;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenGeometry.*;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;

/** 正式几何有限数、法线、台阶/悬空及最大拓扑预算检查。 */
public final class CrimsonGardenGeometryCheck {
    static void validate(Mesh mesh) {
        float[] v=mesh.data();if(v.length%27!=0)throw new AssertionError("非三角形");
        for(int i=0;i<v.length;i+=27) {
            for(int k=0;k<27;k++)if(k%9!=8&&!Float.isFinite(v[i+k]))throw new AssertionError("非有限几何");
            P a=new P(v[i],v[i+1],v[i+2]),b=new P(v[i+9],v[i+10],v[i+11]),c=new P(v[i+18],v[i+19],v[i+20]);
            P normal=b.sub(a).cross(c.sub(a)),shading=new P(v[i+3]+v[i+12]+v[i+21],v[i+4]+v[i+13]+v[i+22],v[i+5]+v[i+14]+v[i+23]);
            if(normal.length()>1e-9&&normal.unit().dot(shading.unit())<-.1)throw new AssertionError("绕序与法线相反 material="+(Float.floatToRawIntBits(v[i+8])>>16&255));
            int node=Float.floatToRawIntBits(v[i+8])>>>24;if(node>24)throw new AssertionError("节点属性越界");
        }
    }
    static Mesh dynamic(List<Node> nodes,double finale,boolean detail) {
        Builder b=new Builder();
        for(int i=0;i<4;i++) {
            Node n=nodes.get(i);P root=CrimsonGardenGeometry.point(n.position());b.node(i);
            CrimsonGardenGeometry.networkTether(b,root,root.add(3,1,2),.6,12,detail);
        }
        CrimsonGardenGeometry.gathering(b,nodes,finale,detail);CrimsonGardenGeometry.rupture(b,nodes,tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Shape.defaults(),finale,detail);
        return b.finish();
    }
    public static void main(String[] args) {
        var nodes=CrimsonGardenReference.nodes(25,4);
        Ground split=(x,z)->x>1&&x<3?null:new P(x,z<0?.018:.518,z);
        Mesh ground=CrimsonGardenGeometry.networkGround(split,nodes,Shape.defaults(),.5);validate(ground);
        int[] samples={0};Ground counted=(x,z)->{samples[0]++;return new P(x,.018,z);};
        Mesh incremental=CrimsonGardenGeometry.networkGround(counted,nodes,Shape.defaults(),.5);validate(incremental);
        float[] flat=incremental.data();
        for(int i=0;i<flat.length;i+=9)if((Float.floatToRawIntBits(flat[i+8])>>16&255)==6) {
            if(Math.abs(flat[i]*2-Math.rint(flat[i]*2))>1e-5||Math.abs(flat[i+2]*2-Math.rint(flat[i+2]*2))>1e-5)
                throw new AssertionError("地面顶点存在内缩拼缝");
        }
        float[] v=ground.data();
        for(int i=0;i<v.length;i+=27) {
            double x=(v[i]+v[i+9]+v[i+18])/3;
            if(x>1.03&&x<2.97)throw new AssertionError("跨越悬空");
            double min=Math.min(v[i+1],Math.min(v[i+10],v[i+19])),max=Math.max(v[i+1],Math.max(v[i+10],v[i+19]));
            if(max-min>.11)throw new AssertionError("跨越台阶");
        }
        int vertices=ground.vertices();
        for(Node n:nodes) {Builder b=new Builder();CrimsonGardenGeometry.nodeFlower(b,n,100,-1,false,true);Mesh m=b.finish();validate(m);vertices+=m.vertices();
            if(n.id()>0)for(int at=0;at<m.data().length;at+=9) {
                float[] f=m.data();
                if(Math.abs(f[at]-n.position().x())>CrimsonGardenState.BRANCH_CLEARANCE_RADIUS
                        ||Math.abs(f[at+2]-n.position().z())>CrimsonGardenState.BRANCH_CLEARANCE_RADIUS
                        ||f[at+1]-n.position().y()>CrimsonGardenState.BRANCH_CLEARANCE_HEIGHT)
                    throw new AssertionError("四阶花冠超出服务端预留空间");
            }}
        Builder roots=new Builder();
        for(Node n:nodes)if(n.parent()>=0)CrimsonGardenGeometry.networkRoot(roots,n,nodes.get(n.parent()),true);
        Mesh rootMesh=roots.finish();validate(rootMesh);vertices+=rootMesh.vertices();
        if(rootMesh.vertices()==0)throw new AssertionError("空间根须为空");
        for(int i=0;i<rootMesh.data().length;i+=9)if(!Float.isFinite(rootMesh.data()[i+1]))throw new AssertionError("空间根须高度非法");
        int peak=0;
        for(int age:new int[]{0,10,19,20,25,30,35,39,40}) {
            Mesh mesh=dynamic(nodes,age,true);validate(mesh);peak=Math.max(peak,mesh.vertices());
            if(vertices+mesh.vertices()>560000)throw new AssertionError("单网络总顶点预算 age="+age);
        }
        for(int age:new int[]{20,25,30,35,39})for(boolean detail:new boolean[]{true,false}) {
            Builder network=new Builder(),single=new Builder();
            CrimsonGardenGeometry.rupture(network,nodes,Shape.defaults(),age,detail);
            CrimsonGardenGeometry.rupture(single,List.of(nodes.get(0)),Shape.defaults(),age,detail);
            Mesh cloud=network.finish();
            if(!Arrays.equals(cloud.data(),single.finish().data()))throw new AssertionError("分支不应产生额外爆炸几何");
            for(int i=8;i<cloud.data().length;i+=9)
                if(Float.floatToRawIntBits(cloud.data()[i])>>>24!=0)throw new AssertionError("爆炸顶点必须归属于初始中心花");
        }
        P crown=CrimsonGardenGeometry.nodeCrown(nodes.get(0));
        Builder volume=new Builder();CrimsonGardenGeometry.rupture(volume,List.of(nodes.get(0)),Shape.defaults(),35,true);
        float minY=Float.POSITIVE_INFINITY,maxY=Float.NEGATIVE_INFINITY;
        float[] data=volume.finish().data();
        for(int i=0;i<data.length;i+=9) {
            int kind=Float.floatToRawIntBits(data[i+8])>>16&255;
            if(kind==5||kind==10||kind==9)throw new AssertionError("爆发不应保留尖锐粒子或碎屑");
            if(kind==8||kind==11){minY=Math.min(minY,data[i+1]);maxY=Math.max(maxY,data[i+1]);}
        }
        if(maxY-minY<6)throw new AssertionError("爆发必须有三维高度");
        if(Math.abs((minY+maxY)*.5-nodes.get(0).position().y())>.3)throw new AssertionError("完全展开后的爆炸云未对齐真实伤害球域");
        for(int stage:new int[]{0,4}) {
            var flower=CrimsonGardenReference.nodes(1,stage).get(0);
            double radius=CrimsonGardenState.radius(flower,Shape.defaults()),maxDistance=0;
            Builder extent=new Builder();CrimsonGardenGeometry.rupture(extent,List.of(flower),Shape.defaults(),35,true);
            float[] cloud=extent.finish().data();
            for(int i=0;i<cloud.length;i+=9) {
                int kind=Float.floatToRawIntBits(cloud[i+8])>>16&255;
                if(kind==9)throw new AssertionError("不应生成圆环震波");
                double distance=new P(cloud[i],cloud[i+1],cloud[i+2]).sub(CrimsonGardenGeometry.point(flower.position())).length();
                if(distance>radius+.001)throw new AssertionError("爆炸云超出实际伤害球域");
                maxDistance=Math.max(maxDistance,distance);
            }
            if(maxDistance<radius*.95)throw new AssertionError("爆炸云没有扩展到实际伤害范围");
        }
        Builder stars=new Builder();stars.camera(new P(0,5,12));
        CrimsonGardenGeometry.soul(stars,new P(4,1,3),crown,12,1.7);Mesh starMesh=stars.finish();validate(starMesh);
        Set<Integer> materials=new HashSet<>();
        for(int i=8;i<starMesh.data().length;i+=9)materials.add(Float.floatToRawIntBits(starMesh.data()[i])>>16&255);
        if(!materials.containsAll(Set.of(5,10,12,13)))throw new AssertionError("三角星缺少长臂、亮核、柔光或拖尾");
        Builder ended=new Builder();CrimsonGardenGeometry.gathering(ended,nodes,40,true);CrimsonGardenGeometry.rupture(ended,nodes,Shape.defaults(),40,true);
        if(ended.vertices()!=0)throw new AssertionError("终幕40刻动态残留");
        double[] ms=new double[60];for(int i=0;i<80;i++)dynamic(nodes,10,true);
        for(int i=0;i<ms.length;i++){long t=System.nanoTime();dynamic(nodes,10,true);ms[i]=(System.nanoTime()-t)/1e6;}
        Arrays.sort(ms);System.out.printf(Locale.ROOT,"CrimsonGardenGeometryCheck PASS nodes=25 vertices=%d peakDynamic=%d dynamic CPU median=%.3f p95=%.3f ms%n",vertices,peak,ms[30],ms[57]);
        for(int i=0;i<30;i++)dynamic(nodes,35,true);
        for(int i=0;i<ms.length;i++){long t=System.nanoTime();dynamic(nodes,35,true);ms[i]=(System.nanoTime()-t)/1e6;}
        Arrays.sort(ms);System.out.printf(Locale.ROOT,"CrimsonGardenGeometryCheck cloud CPU median=%.3f p95=%.3f ms%n",ms[30],ms[57]);
    }
}
