import java.util.*;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenGeometry;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenGeometry.*;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;

/** 正式几何有限数、法线、台阶/悬空及最大拓扑预算检查。 */
public final class CrimsonGardenGeometryCheck {
    static void validate(Mesh mesh) {
        float[] v=mesh.data();if(v.length%27!=0)throw new AssertionError("非三角形");
        for(int i=0;i<v.length;i+=27) {
            for(int k=0;k<27;k++)if(k%9!=8&&!Float.isFinite(v[i+k]))throw new AssertionError("非有限几何");
            P a=new P(v[i],v[i+1],v[i+2]),b=new P(v[i+9],v[i+10],v[i+11]),c=new P(v[i+18],v[i+19],v[i+20]);
            P normal=b.sub(a).cross(c.sub(a)),shading=new P(v[i+3]+v[i+12]+v[i+21],v[i+4]+v[i+13]+v[i+22],v[i+5]+v[i+14]+v[i+23]);
            if(normal.length()>1e-9&&normal.unit().dot(shading.unit())<-.1)throw new AssertionError("绕序与法线相反");
            int node=Float.floatToRawIntBits(v[i+8])>>>24;if(node>24)throw new AssertionError("节点属性越界");
        }
    }
    static Mesh dynamic(List<Node> nodes,double finale,boolean detail) {
        Builder b=new Builder();
        for(int i=0;i<4;i++) {
            Node n=nodes.get(i);P root=CrimsonGardenGeometry.point(n.position());b.node(i);
            CrimsonGardenGeometry.networkTether(b,root,root.add(3,1,2),.6,12,detail);
        }
        CrimsonGardenGeometry.gathering(b,nodes,finale,detail);CrimsonGardenGeometry.rupture(b,finale,32,detail);
        return b.finish();
    }
    public static void main(String[] args) {
        var nodes=CrimsonGardenReference.nodes(25,3);
        Ground split=(x,z)->x>1&&x<3?null:new P(x,z<0?.018:.518,z);
        Mesh ground=CrimsonGardenGeometry.networkGround(split,nodes,Shape.defaults(),.5);validate(ground);
        float[] v=ground.data();
        for(int i=0;i<v.length;i+=27) {
            double x=(v[i]+v[i+9]+v[i+18])/3;
            if(x>1.03&&x<2.97)throw new AssertionError("跨越悬空");
            double min=Math.min(v[i+1],Math.min(v[i+10],v[i+19])),max=Math.max(v[i+1],Math.max(v[i+10],v[i+19]));
            if(max-min>.11)throw new AssertionError("跨越台阶");
        }
        int vertices=ground.vertices();
        for(Node n:nodes) {Builder b=new Builder();CrimsonGardenGeometry.nodeFlower(b,n,100,-1,false,true);Mesh m=b.finish();validate(m);vertices+=m.vertices();}
        if(vertices+dynamic(nodes,20,true).vertices()>560000)throw new AssertionError("单网络总顶点预算");
        for(int age:new int[]{0,10,19,20,25,40})validate(dynamic(nodes,age,true));
        double[] ms=new double[60];for(int i=0;i<80;i++)dynamic(nodes,10,true);
        for(int i=0;i<ms.length;i++){long t=System.nanoTime();dynamic(nodes,10,true);ms[i]=(System.nanoTime()-t)/1e6;}
        Arrays.sort(ms);System.out.printf(Locale.ROOT,"CrimsonGardenGeometryCheck PASS nodes=25 vertices=%d dynamic CPU median=%.3f p95=%.3f ms%n",vertices,ms[30],ms[57]);
    }
}