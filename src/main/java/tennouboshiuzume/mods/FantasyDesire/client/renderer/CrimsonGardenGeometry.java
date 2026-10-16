package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;

/** 低细分能量花庭网格。无 Minecraft/GL 依赖，正式渲染与 ShaderLab 参考网格共用。 */
public final class CrimsonGardenGeometry {
    private CrimsonGardenGeometry() { }
    private static final P[] MOTE_SPHERE=moteSphere();
    public record P(double x, double y, double z) {
        public P add(P p) { return new P(x+p.x,y+p.y,z+p.z); }
        public P add(double a,double b,double c) { return new P(x+a,y+b,z+c); }
        public P sub(P p) { return new P(x-p.x,y-p.y,z-p.z); }
        public P mul(double n) { return new P(x*n,y*n,z*n); }
        public double dot(P p) { return x*p.x+y*p.y+z*p.z; }
        public P cross(P p) { return new P(y*p.z-z*p.y,z*p.x-x*p.z,x*p.y-y*p.x); }
        public double length() { return Math.sqrt(dot(this)); }
        public P unit() { double n=length(); return n<1e-9?new P(0,1,0):mul(1/n); }
        public P mix(P p,double t) { return mul(1-t).add(p.mul(t)); }
    }
    public interface Ground { P sample(double x,double z); }
    public record Mesh(float[] data) { public int vertices() { return data.length/9; } }
    public static final class Builder {
        private float[] data=new float[65536]; private int count, node;
        public void node(int id) { if(id<0||id>=25)throw new IllegalArgumentException("节点越界");node=id; }
        public void vertex(P p,P normal,P root,int kind,double weight) {
            if(count+9>9_000_000)throw new IllegalStateException("血庭顶点预算越界");
            if(count+9>data.length)data=Arrays.copyOf(data,Math.min(9_000_000,data.length*2));
            int y=(int)Math.round((root.y+32)*512);
            if(y<0||y>65535)throw new IllegalArgumentException("血庭根部高度越界");
            int color=(node<<24)|(kind<<16)|((y>>8)<<8)|(y&255);
            data[count++]=(float)p.x;data[count++]=(float)p.y;data[count++]=(float)p.z;
            data[count++]=(float)normal.x;data[count++]=(float)normal.y;data[count++]=(float)normal.z;
            data[count++]=(float)root.x;data[count++]=(float)root.z;data[count++]=Float.intBitsToFloat(color);
        }
        public void tri(P a,P b,P c,P root,int kind) {
            P n=b.sub(a).cross(c.sub(a)); if(n.length()<1e-9)return;n=n.unit();
            vertex(a,n,root,kind,1);vertex(b,n,root,kind,1);vertex(c,n,root,kind,1);
        }
        public Mesh finish() { return new Mesh(Arrays.copyOf(data,count)); }
        public int vertices() { return count/9; }
    }
    private static double smooth(double a,double b,double x){double t=Math.max(0,Math.min(1,(x-a)/(b-a)));return t*t*(3-2*t);}
    private static P bezier(P a,P b,P c,P d,double t){double u=1-t;return a.mul(u*u*u).add(b.mul(3*u*u*t)).add(c.mul(3*u*t*t)).add(d.mul(t*t*t));}
    /** 每朵花固定的形态采样；与帧时间、展开进度和 LOD 无关，缓存重建时不跳变。 */
    private static double variation(double seed,int lane){
        long bits=Double.doubleToLongBits(seed)+0x9E3779B97F4A7C15L*(lane+1L);
        bits=(bits^(bits>>>30))*0xBF58476D1CE4E5B9L;
        bits=(bits^(bits>>>27))*0x94D049BB133111EBL;
        return ((bits^(bits>>>31))>>>11)*0x1.0p-53;
    }

    /** 平行输运截面；圆管/椭圆花被均有闭合侧面、端盖和连续法线。 */
    public static void tube(Builder out,List<P> path,double[] radius,double flatten,int sides,int kind,P root) {
        if(path.size()<2||path.size()!=radius.length||sides<3||sides>16)return;
        P[][] points=new P[path.size()][sides],normals=new P[path.size()][sides];
        P frame=new P(1,0,0);
        for(int i=0;i<path.size();i++){
            P tangent=path.get(Math.min(i+1,path.size()-1)).sub(path.get(Math.max(0,i-1))).unit();
            frame=frame.sub(tangent.mul(frame.dot(tangent)));
            if(frame.length()<0.05)frame=tangent.cross(Math.abs(tangent.y)<0.9?new P(0,1,0):new P(0,0,1));
            frame=frame.unit();P binormal=tangent.cross(frame).unit();
            for(int j=0;j<sides;j++){
                double a=j*Math.PI*2/sides,c=Math.cos(a),s=Math.sin(a);
                points[i][j]=path.get(i).add(frame.mul(c*radius[i])).add(binormal.mul(s*radius[i]*flatten));
                normals[i][j]=frame.mul(c).add(binormal.mul(s/flatten)).unit();
            }
        }
        for(int i=0;i<path.size()-1;i++)for(int j=0;j<sides;j++){
            int k=(j+1)%sides;
            out.vertex(points[i][j],normals[i][j],root,kind,1);
            out.vertex(points[i][k],normals[i][k],root,kind,1);
            out.vertex(points[i+1][k],normals[i+1][k],root,kind,1);
            out.vertex(points[i][j],normals[i][j],root,kind,1);
            out.vertex(points[i+1][k],normals[i+1][k],root,kind,1);
            out.vertex(points[i+1][j],normals[i+1][j],root,kind,1);
        }
        for(int j=0;j<sides;j++){
            int k=(j+1)%sides;
            out.tri(path.get(0),points[0][k],points[0][j],root,kind);
            int last=path.size()-1;out.tri(path.get(last),points[last][j],points[last][k],root,kind);
        }
    }
    private static void curve(Builder b,P a,P c1,P c2,P end,double radius,int segments,int sides,int kind,P root,double flatten){
        List<P> path=new ArrayList<>();double[] widths=new double[segments+1];
        for(int i=0;i<=segments;i++){double t=(double)i/segments;path.add(bezier(a,c1,c2,end,t));widths[i]=Math.max(0.0004,radius*Math.pow(1-t,0.8));}
        tube(b,path,widths,flatten,sides,kind,root);
    }
    /** 多层错落的外卷花被、向上回弯的尖细花丝；每朵花独立形态，没有末端球体。 */
    public static void flower(Builder b,P base,double scale,double seed,double open,boolean detailed){
        if(scale<.015)return;
        int segments=detailed?(scale>1.2?14:8):4;
        int petals=9+(int)(variation(seed,0)*3),filaments=7+(int)(variation(seed,1)*3);
        P head=base.add((variation(seed,2)-.5)*.16*scale,(.54+.16*variation(seed,3))*scale,
                (variation(seed,4)-.5)*.16*scale);
        curve(b,base,base.add(0,.2*scale,0),head.add(0,-.2*scale,0),head,.018*scale,detailed?5:3,3,2,base,1);
        for(int j=0;j<petals;j++){
            int lane=16+j*10;
            double a=seed+(j+(variation(seed,lane)-.5)*.65)*Math.PI*2/petals;
            P radial=new P(Math.cos(a),0,Math.sin(a)),side=new P(-radial.z,0,radial.x);
            // 长短花被交错，卷曲方向与垂落程度分别变化；下层稍加宽，尖端仍然收细。
            double reach=(.65+.37*variation(seed,lane+1))*(j%3==0?.82:1)*scale*open;
            double curl=(variation(seed,lane+2)-.5)*.48*scale;
            double width=(.043+.012*variation(seed,lane+3))*scale;
            P start=head.add(0,(variation(seed,lane+4)-.5)*.10*scale,0);
            P end=start.add(radial.mul(reach)).add(side.mul(curl)).add(0,(.06+.27*variation(seed,lane+5))*scale,0);
            P c1=start.add(radial.mul(reach*.17)).add(side.mul(-curl*.7)).add(0,(.12+.24*variation(seed,lane+6))*scale,0);
            P c2=start.add(radial.mul(reach*.88)).add(side.mul(-curl)).add(0,-(.24+.28*variation(seed,lane+7))*scale,0);
            List<P> path=new ArrayList<>();double[] widths=new double[segments+1];
            for(int i=0;i<=segments;i++){
                double t=(double)i/segments;
                path.add(bezier(start,c1,c2,end,t));
                widths[i]=.0007*scale+width*Math.pow(Math.sin(Math.PI*t),.72+.28*variation(seed,lane+8));
            }
            tube(b,path,widths,.48,3,3,base);
        }
        for(int j=0;j<filaments;j++){
            int lane=160+j*8;
            double a=seed+.28+(j+(variation(seed,lane)-.5)*.6)*Math.PI*2/filaments;
            P radial=new P(Math.cos(a),0,Math.sin(a)),side=new P(-radial.z,0,radial.x);
            double reach=scale*(.76+.36*variation(seed,lane+1))*open;
            double height=scale*(.65+.37*variation(seed,lane+2));
            double lean=(variation(seed,lane+3)-.5)*.25*scale;
            P tip=head.add(radial.mul(reach*(.52+.24*variation(seed,lane+4)))).add(side.mul(lean)).add(0,height,0);
            curve(b,head,head.add(radial.mul(reach*.8)).add(side.mul(-lean*.5)).add(0,-.02*scale,0),
                    head.add(radial.mul(reach*(1.10+.20*variation(seed,lane+5)))).add(side.mul(lean)).add(0,height*.8,0),
                    tip,(.024+.006*variation(seed,lane+6))*scale,segments+2,3,4,base,.65);
        }
    }
    public static void tether(Builder b,P anchor,P target,double width,double age,boolean detailed){
        double extend=smooth(0,8,age),retract=1-smooth(20,24,age);
        P end=anchor.mix(target,extend),dir=target.sub(anchor),side=new P(-dir.z,0,dir.x).unit();
        for(int strand=0;strand<2;strand++){
            double offset=strand==0?1:-1;
            curve(b,anchor,anchor.add(dir.mul(.25)).add(side.mul(.4*offset)).add(0,.9,0),
                    end.sub(dir.mul(.18)).add(side.mul(-.2*offset)).add(0,.5,0),end,
                    (.035+.012*width)*retract,detailed?18:12,3,1,anchor,1);
        }
        if(age>6){
            List<P> wrap=new ArrayList<>();double[] radii=new double[13];
            for(int i=0;i<=12;i++){double t=i/12.0,a=t*Math.PI*2.2*extend;
                wrap.add(target.add(Math.cos(a)*(width*.55+.08),t*.3,Math.sin(a)*(width*.55+.08)));
                radii[i]=(.025*(1-t)+.002)*retract;
            }
            tube(b,wrap,radii,1,3,1,anchor);
        }
    }
    public static void soul(Builder b,P from,P to,double age,double seed){
        double t=Math.max(0,Math.min(1,age/24));
        P bend=new P(Math.cos(seed)*.3,.8+seed%3*.12,Math.sin(seed)*.3);
        List<P> trail=new ArrayList<>();
        for(int i=0;i<=8;i++) {
            double u=Math.max(0,t-(8-i)*.018);
            trail.add(from.mix(to,u).add(bend.mul(Math.sin(Math.PI*u))));
        }
        moteTrail(b,trail,.04*Math.sin(Math.PI*t),from);
    }
    /** 离线参考地面导出；游戏内地面改用深度投影，不调用此网格任务。 */
    private static final class GroundBuild {
        private final Builder out=new Builder();
        private final Ground ground;
        private final List<Node> nodes;
        private final double step,minX,minZ;
        private final int columns,rows;
        private final List<double[]> regions=new ArrayList<>();
        private int cell,root=1;
        public GroundBuild(Ground ground,List<Node> nodes,Shape shape,double step,double originX,double originZ) {
            if(!Double.isFinite(step)||step<.25||step>1)throw new IllegalArgumentException("无效地面步长");
            this.ground=ground;this.nodes=List.copyOf(nodes);this.step=step;
            double lowX=0,highX=0,lowZ=0,highZ=0;
            for(Node n:nodes) {
                double r=CrimsonGardenState.captureRadius(n,shape);
                regions.add(new double[]{n.position().x(),n.position().z(),n.position().x(),n.position().z(),r});
                lowX=Math.min(lowX,n.position().x()-r-1);highX=Math.max(highX,n.position().x()+r+1);
                lowZ=Math.min(lowZ,n.position().z()-r-1);highZ=Math.max(highZ,n.position().z()+r+1);
            }
            minX=originX+Math.floor((lowX-originX)/step)*step;
            minZ=originZ+Math.floor((lowZ-originZ)/step)*step;
            columns=(int)Math.ceil((highX-minX)/step);rows=(int)Math.ceil((highZ-minZ)/step);
        }
        private boolean near(double x,double z) {
            for(double[] r:regions) {
                double pad=r[4]+step*.72;
                if(x<Math.min(r[0],r[2])-pad||x>Math.max(r[0],r[2])+pad
                        ||z<Math.min(r[1],r[3])-pad||z>Math.max(r[1],r[3])+pad)continue;
                double dx=r[2]-r[0],dz=r[3]-r[1],len=dx*dx+dz*dz;
                double t=len<1e-10?0:Math.max(0,Math.min(1,((x-r[0])*dx+(z-r[1])*dz)/len));
                double qx=x-r[0]-dx*t,qz=z-r[1]-dz*t;
                if(qx*qx+qz*qz<=pad*pad)return true;
            }
            return false;
        }
        public boolean done() {return cell>=columns*rows&&root>=nodes.size();}
        /** 一次只推进有限个单元；调用方可在单元之间检查共享的帧时间预算。 */
        public void advance(int units) {
            for(int work=0;work<units&&!done();work++) {
                if(cell<columns*rows) {
                    double x=minX+(cell%columns)*step,z=minZ+(cell/columns)*step;cell++;
                    if(!near(x+step*.5,z+step*.5))continue;
                    double inset=.001;
                    P a=ground.sample(x+inset,z+inset),c=ground.sample(x+step-inset,z+step-inset);
                    P d=ground.sample(x+inset,z+step-inset),e=ground.sample(x+step-inset,z+inset);
                    P middle=ground.sample(x+step*.5,z+step*.5);
                    if(a==null||c==null||d==null||e==null||middle==null)continue;
                    double high=Math.max(middle.y,Math.max(Math.max(a.y,c.y),Math.max(d.y,e.y)));
                    double low=Math.min(middle.y,Math.min(Math.min(a.y,c.y),Math.min(d.y,e.y)));
                    if(high-low>.09)continue;
                    // 只将碰撞查询点内缩；实际顶点共享精确边界，不留下半格拼缝。
                    a=new P(x,a.y,z);c=new P(x+step,c.y,z+step);
                    d=new P(x,d.y,z+step);e=new P(x+step,e.y,z);
                    out.node(0);out.tri(a,d,c,middle,6);out.tri(a,c,e,middle,6);
                } else { root=nodes.size(); }
            }
        }
        public Mesh finish() {
            if(!done())throw new IllegalStateException("地面任务尚未完成");
            return out.finish();
        }
    }
    /** ShaderLab 和独立检查使用同一任务，离线一次性导出。 */
    public static Mesh networkGround(Ground ground,List<Node> nodes,Shape shape,double step) {
        GroundBuild task=new GroundBuild(ground,nodes,shape,step,0,0);
        while(!task.done())task.advance(1024);
        return task.finish();
    }
    public static P point(Point p) { return new P(p.x(),p.y(),p.z()); }
    /** 固定种子的花冠，尺寸随阶段变化；中心初始就是巨花，分支从幼芽开始。 */
    public static void nodeFlower(Builder b,Node node,double age,double finale,boolean cancelled,boolean detailed) {
        b.node(node.id());P root=point(node.position()).add(0,.035,0);
        double growth=Math.min(1,Math.max(0,age/12));
        double size=node.id()==0?4.6*(1+node.stage()*.08):(.42+node.stage()*.34)*growth;
        double open=node.id()==0?.8+.2*growth:.22+.26*node.stage();
        if(finale>=0) {
            if(cancelled || node.id()!=0) size*=1-smooth(0,10,finale);
            else {
                if(finale>=20)return;
                size*=1-.48*smooth(0,20,finale);
                open*=1-.7*smooth(0,20,finale);
            }
        }
        flower(b,root,size,node.id()*17.17+1.7,open,detailed);
    }
    /** 离开地表的三维弧形根须；与沿链汇聚粒子使用完全相同的路径。 */
    public static void networkRoot(Builder b,Node child,Node parent,boolean detailed) {
        b.node(child.id());List<P> path=new ArrayList<>();
        int count=detailed?CrimsonGardenState.ROOT_SEGMENTS:6;
        double[] widths=new double[count+1];
        for(int i=0;i<=count;i++) {
            path.add(point(CrimsonGardenState.rootPoint(child.position(),parent.position(),child.id(),i/(double)count)).add(0,.28,0));
            widths[i]=.035+.015*Math.sin(Math.PI*i/count);
        }
        tube(b,path,widths,1,3,7,point(child.position()));
    }
    public static void networkTether(Builder b,P root,P target,double width,double age,boolean detailed) {
        // 永久链接仅在最初八刻伸展；复用原有双股几何的完全伸展状态。
        tether(b,root,target,width,Math.min(12,age),detailed);
    }
    /** 小型圆头与短细拖尾，不再生成长臂星芒或尖刺碎片。 */
    private static void moteTrail(Builder b,List<P> trail,double size,P root) {
        if(size<.001||trail.size()<2)return;
        double[] widths=new double[trail.size()];
        for(int i=0;i<widths.length;i++)widths[i]=.001+size*.22*Math.pow(i/(double)(widths.length-1),1.5);
        for(int i=1;i<trail.size();i++) {
            P from=trail.get(i-1),to=trail.get(i),delta=to.sub(from);
            if(delta.length()<.001)continue;
            P side=delta.cross(Math.abs(delta.unit().y)<.9?new P(0,1,0):new P(1,0,0)).unit();
            for(int plane=0;plane<2;plane++) {
                P u=plane==0?side:delta.unit().cross(side).unit();
                P a=from.add(u.mul(widths[i-1])),c=to.sub(u.mul(widths[i]));
                P d=from.sub(u.mul(widths[i-1])),e=to.add(u.mul(widths[i]));
                b.tri(a,d,c,root,5);b.tri(a,c,e,root,5);
                b.tri(a,c,d,root,5);b.tri(a,e,c,root,5);
            }
        }
        P head=trail.get(trail.size()-1);
        for(P p:MOTE_SPHERE)b.vertex(head.add(p.mul(size)),p,root,5,1);
    }
    private static P[] moteSphere() {
        int rings=3,sides=6;List<P> vertices=new ArrayList<>();
        for(int j=0;j<rings;j++)for(int i=0;i<sides;i++) {
            P a=roundPoint(i,sides,j,rings),c=roundPoint(i+1,sides,j+1,rings);
            P d=roundPoint(i,sides,j+1,rings),e=roundPoint(i+1,sides,j,rings);
            vertices.addAll(List.of(a,c,d,a,e,c));
        }
        return vertices.toArray(P[]::new);
    }
    private static P roundPoint(int i,int sides,int j,int rings) {
        double a=i*Math.PI*2/sides,t=j*Math.PI/rings;
        return new P(Math.cos(a)*Math.sin(t),Math.cos(t),Math.sin(a)*Math.sin(t));
    }
    private static List<P> rootPath(List<Node> nodes,Node flower) {
        List<P> path=new ArrayList<>();path.add(point(flower.position()).add(0,.28,0));
        for(Node n=flower;n.parent()>=0;n=nodes.get(n.parent())) {
            for(int i=1;i<=CrimsonGardenState.ROOT_SEGMENTS;i++)
                path.add(point(CrimsonGardenState.rootPoint(n.position(),nodes.get(n.parent()).position(),n.id(),
                        i/(double)CrimsonGardenState.ROOT_SEGMENTS)).add(0,.28,0));
        }
        path.add(new P(0,1.5,0));return path;
    }
    private static P along(List<P> path,double[] distances,double t) {
        double target=Math.max(0,Math.min(1,t))*distances[distances.length-1];
        for(int i=1;i<distances.length;i++)if(distances[i]>=target)
            return path.get(i-1).mix(path.get(i),(target-distances[i-1])/Math.max(1e-9,distances[i]-distances[i-1]));
        return path.get(path.size()-1);
    }
    /** 环境粒子沿固定直线射向花心，每朵分支另沿完整父链输送粒子。 */
    public static void gathering(Builder b,List<Node> nodes,double finale,boolean detailed) {
        if(finale<0||finale>=20)return;
        for(Node n:nodes)if(n.parent()>=0) {
            b.node(n.id());P from=point(n.position());List<P> path=rootPath(nodes,n);
            double[] distances=new double[path.size()];
            for(int i=1;i<path.size();i++)distances[i]=distances[i-1]+path.get(i).sub(path.get(i-1)).length();
            double flight=Math.min(16,8+distances[distances.length-1]*.15);
            for(int k=0;k<(detailed?4:2);k++) {
                double head=(finale-k*.9)/flight;
                if(head<=0||head>=1)continue;
                List<P> trail=new ArrayList<>();
                for(int j=0;j<=6;j++)trail.add(along(path,distances,head-(6-j)*.012));
                moteTrail(b,trail,.045,from);
            }
        }
        b.node(0);
        for(int i=0;i<(detailed?48:24);i++)for(int wave=0;wave<2;wave++) {
            double birth=wave*7+(i%8)*.55,flight=Math.min(8+variation(i,8)*4,20-birth);
            double head=(finale-birth)/flight;
            if(head<=0||head>=1)continue;
            double angle=i*2.399963+wave*.3,r=8+variation(i,4)*7;
            P from=new P(Math.cos(angle)*r,.4+variation(i,5)*7,Math.sin(angle)*r),to=new P(0,1.5,0);
            List<P> trail=new ArrayList<>();
            for(int j=0;j<=6;j++) {
                double t=Math.max(0,head-(6-j)*.012);
                trail.add(from.mix(to,t));
            }
            moteTrail(b,trail,.035+variation(i,6)*.025,new P(0,0,0));
        }
    }
    /** 三维闭合的膨胀暗核与多瓣焰云；爆发不再生成尖锐碎屑。 */
    public static void rupture(Builder b,double finale,double radius,boolean detailed) {
        if(finale<20||finale>=40)return;
        b.node(0);double age=finale-20;
        P root=new P(0,.1,0);
        double expansion=1-Math.exp(-(age+.3)*.24),size=(3+radius*.22)*expansion;
        // 外层先画，暗核后画；每层封闭，近距离镜头进入时仍有内侧表面。
        for(int layer=2;layer>=0;layer--) {
            int lat=detailed?16:9,lon=detailed?48:24;
            for(int j=0;j<lat;j++)for(int i=0;i<lon;i++) {
                P a=cloud(i/(double)lon,j/(double)lat,size,age,layer);
                P c=cloud((i+1.0)/lon,(j+1.0)/lat,size,age,layer);
                P d=cloud(i/(double)lon,(j+1.0)/lat,size,age,layer);
                P e=cloud((i+1.0)/lon,j/(double)lat,size,age,layer);
                int kind=layer==0?8:11;
                cloudTri(b,a,d,c,root,kind,age);cloudTri(b,a,c,e,root,kind,age);
            }
        }
        int count=detailed?128:64;double r=1+radius*age/20,width=.3+age*.04;
        for(int i=0;i<count;i++) {
            double a=i*Math.PI*2/count,c=(i+1)*Math.PI*2/count;
            P p=new P(Math.cos(a)*r,.25,Math.sin(a)*r),q=new P(Math.cos(c)*r,.25,Math.sin(c)*r);
            P v=new P(Math.cos(a)*(r+width),.25,Math.sin(a)*(r+width)),w=new P(Math.cos(c)*(r+width),.25,Math.sin(c)*(r+width));
            b.tri(p,q,w,root,9);b.tri(p,w,v,root,9);
        }
    }
    private static void cloudTri(Builder b,P a,P c,P d,P root,int kind,double age) {
        P center=new P(0,1.5+age*.055,0);
        for(int side=0;side<2;side++) {
            double sign=side==0?-1:1;
            for(P p:side==0?List.of(a,c,d):List.of(a,d,c)) {
                P n=p.sub(center);n=new P(n.x,n.y/(.82*.82),n.z).unit().mul(sign);
                b.vertex(p,n,root,kind,1);
            }
        }
    }
    private static P cloud(double u,double v,double size,double age,int layer) {
        double a=u*Math.PI*2,t=v*Math.PI,s=Math.sin(t);
        double lobes=1+.08*Math.sin(a*7+t*5-age*.22)*s+.04*Math.cos(a*11-t*8+age*.15)*s;
        double r=size*(layer==0?.52:layer==1?.84:1.10)*lobes;
        return new P(Math.cos(a)*s*r,1.5+Math.cos(t)*r*.82+age*.055,Math.sin(a)*s*r);
    }
}
