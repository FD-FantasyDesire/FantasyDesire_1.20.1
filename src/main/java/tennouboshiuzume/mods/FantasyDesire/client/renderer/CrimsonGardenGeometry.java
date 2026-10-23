package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.*;

/** 低细分能量花庭网格。无 Minecraft/GL 依赖，正式渲染与 ShaderLab 参考网格共用。 */
public final class CrimsonGardenGeometry {
    private CrimsonGardenGeometry() { }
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
        private P camera=new P(15,21,26);
        /** 动态粒子面向实际镜头；离线参考默认匹配预览相机。 */
        public void camera(P position) {
            if(position==null||!Double.isFinite(position.x)||!Double.isFinite(position.y)||!Double.isFinite(position.z))
                throw new IllegalArgumentException("非有限粒子相机");
            camera=position;
        }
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
    private static P flowerCrown(P base,double scale,double seed) {
        return base.add((variation(seed,2)-.5)*.16*scale,(.54+.16*variation(seed,3))*scale,
                (variation(seed,4)-.5)*.16*scale);
    }
    /** 花体、花冠焦点与地表根脉使用同一个固定形态种子。 */
    public static double nodeSeed(Node node) { return node.id()*17.17+1.7; }
    /** 与花瓣实际起点共用固定种子，终幕各项效果始终聚焦在展开的花冠。 */
    public static P nodeCrown(Node node) {
        double scale=node.id()==0?4.6*(1+node.stage()*.08):.42+node.stage()*.34;
        return flowerCrown(point(node.position()).add(0,.035,0),scale,nodeSeed(node));
    }
    /** 多层错落的外卷花被、向上回弯的尖细花丝；每朵花独立形态，没有末端球体。 */
    public static void flower(Builder b,P base,double scale,double seed,double open,boolean detailed){
        if(scale<.015)return;
        int segments=detailed?(scale>1.2?14:8):4;
        int petals=14+(int)(variation(seed,0)*4),filaments=12+(int)(variation(seed,1)*4);
        P head=flowerCrown(base,scale,seed);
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
            int lane=256+j*8;
            double a=seed+.28+(j+(variation(seed,lane)-.5)*.6)*Math.PI*2/filaments;
            P radial=new P(Math.cos(a),0,Math.sin(a)),side=new P(-radial.z,0,radial.x);
            double reach=scale*(.76+.36*variation(seed,lane+1))*open;
            double height=scale*(.65+.37*variation(seed,lane+2));
            double lean=(variation(seed,lane+3)-.5)*.25*scale;
            P tip=head.add(radial.mul(reach*(.28+.16*variation(seed,lane+4)))).add(side.mul(lean)).add(0,height,0);
            curve(b,head,head.add(radial.mul(reach*.58)).add(side.mul(-lean*.5)).add(0,-.02*scale,0),
                    head.add(radial.mul(reach*(.74+.15*variation(seed,lane+5)))).add(side.mul(lean)).add(0,height*.8,0),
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
        if(age<=0||age>=24)return;
        for(int star=0;star<3;star++) {
            double t=Math.max(0,Math.min(1,(age-star*1.8)/(24-star*1.8)));
            P bend=new P(Math.cos(seed+star)*(.3+star*.16),.8+star*.22,Math.sin(seed+star)*(.3+star*.16));
            List<P> trail=new ArrayList<>();
            for(int i=0;i<=8;i++) {
                double u=Math.max(0,t-(8-i)*.032);
                trail.add(from.mix(to,u).add(bend.mul(Math.sin(Math.PI*u))));
            }
            moteTrail(b,trail,(.22-star*.035)*Math.pow(Math.sin(Math.PI*t),.45),from);
        }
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
        flower(b,root,size,nodeSeed(node),open,detailed);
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
    /** 面向镜头的三臂星：红色长臂、亮核和柔光，双层细拖尾沿实际飞行路径延伸。 */
    private static void moteTrail(Builder b,List<P> trail,double size,P root) {
        if(size<.001||trail.size()<2)return;
        size*=1.7;
        double[] widths=new double[trail.size()];
        for(int i=0;i<widths.length;i++)widths[i]=size*.13*Math.pow(i/(double)(widths.length-1),1.5);
        for(int i=1;i<trail.size();i++) {
            P from=trail.get(i-1),to=trail.get(i),delta=to.sub(from);
            if(delta.length()<.001)continue;
            P side=delta.cross(b.camera.sub(from.mix(to,.5)));
            if(side.length()<1e-6)side=delta.cross(Math.abs(delta.unit().y)<.9?new P(0,1,0):new P(1,0,0));
            side=side.unit();
            for(int layer=0;layer<2;layer++) {
                P u=side.mul(layer==0?2.8:1);int kind=layer==0?10:5;
                P a=from.add(u.mul(widths[i-1])),c=to.sub(u.mul(widths[i]));
                P d=from.sub(u.mul(widths[i-1])),e=to.add(u.mul(widths[i]));
                b.tri(a,d,c,root,kind);b.tri(a,c,e,root,kind);
                b.tri(a,c,d,root,kind);b.tri(a,e,c,root,kind);
            }
        }
        P head=trail.get(trail.size()-1);
        P normal=b.camera.sub(head).unit(),forward=head.sub(trail.get(trail.size()-2));
        forward=forward.sub(normal.mul(forward.dot(normal)));
        if(forward.length()<1e-6)forward=normal.cross(Math.abs(normal.y)<.9?new P(0,1,0):new P(1,0,0));
        forward=forward.unit();P side=normal.cross(forward).unit();
        star(b,head,forward,side,size*1.65,root,12);
        star(b,head,forward,side,size,root,5);
        star(b,head,forward,side,size*.28,root,13);
    }
    private static void star(Builder b,P center,P forward,P side,double size,P root,int kind) {
        P[] outline=new P[6];
        for(int i=0;i<6;i++) {
            double angle=i*Math.PI/3,r=size*(i%2==0?1:.18);
            outline[i]=center.add(forward.mul(Math.cos(angle)*r)).add(side.mul(Math.sin(angle)*r));
        }
        for(int i=0;i<6;i++) {
            b.tri(center,outline[i],outline[(i+1)%6],root,kind);
            b.tri(center,outline[(i+1)%6],outline[i],root,kind);
        }
    }
    private static List<P> rootPath(List<Node> nodes,Node flower) {
        List<P> path=new ArrayList<>();path.add(point(flower.position()).add(0,.28,0));
        for(Node n=flower;n.parent()>=0;n=nodes.get(n.parent())) {
            for(int i=1;i<=CrimsonGardenState.ROOT_SEGMENTS;i++)
                path.add(point(CrimsonGardenState.rootPoint(n.position(),nodes.get(n.parent()).position(),n.id(),
                        i/(double)CrimsonGardenState.ROOT_SEGMENTS)).add(0,.28,0));
        }
        path.add(nodeCrown(nodes.get(0)));return path;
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
                for(int j=0;j<=6;j++)trail.add(along(path,distances,head-(6-j)*.026));
                moteTrail(b,trail,.16,from);
            }
        }
        b.node(0);
        for(int i=0;i<(detailed?48:24);i++)for(int wave=0;wave<2;wave++) {
            double birth=wave*7+(i%8)*.55,flight=Math.min(8+variation(i,8)*4,20-birth);
            double head=(finale-birth)/flight;
            if(head<=0||head>=1)continue;
            double angle=i*2.399963+wave*.3,r=8+variation(i,4)*7;
            P from=new P(Math.cos(angle)*r,.4+variation(i,5)*7,Math.sin(angle)*r),to=nodeCrown(nodes.get(0));
            List<P> trail=new ArrayList<>();
            for(int j=0;j<=6;j++) {
                double t=Math.max(0,head-(6-j)*.026);
                trail.add(from.mix(to,t));
            }
            moteTrail(b,trail,.13+variation(i,6)*.055,new P(0,0,0));
        }
    }
    /** 只有初始中心花从原花冠起爆，膨胀到中心的冻结伤害球域。 */
    public static void rupture(Builder b,List<Node> nodes,Shape shape,double finale,boolean detailed) {
        if(finale<20||finale>=40)return;
        Node n=nodes.get(0);b.node(0);
        double age=finale-20,expansion=smooth(0,11,age+.5);
        P root=point(n.position()),center=nodeCrown(n).mix(root,expansion);
        double size=CrimsonGardenState.radius(n,shape)*expansion;
        if(size<.002)return;
        int lat=detailed?12:5,lon=detailed?32:12;
        // 外层先画；分支仅参与汇流，不生成爆炸云或额外冲击波。
        for(int layer=2;layer>=0;layer--) {
            P[][] grid=new P[lat+1][lon+1];
            for(int j=0;j<=lat;j++)for(int i=0;i<=lon;i++)
                grid[j][i]=cloud(i/(double)lon,j/(double)lat,size,age,layer,center);
            for(int j=0;j<lat;j++)for(int i=0;i<lon;i++) {
                P a=grid[j][i],c=grid[j+1][i+1],d=grid[j+1][i],e=grid[j][i+1];
                int kind=layer==0?8:11;
                cloudTri(b,a,d,c,root,kind,center);
                cloudTri(b,a,c,e,root,kind,center);
            }
        }
    }
    private static void cloudTri(Builder b,P a,P c,P d,P root,int kind,P center) {
        for(int side=0;side<2;side++) {
            double sign=side==0?-1:1;
            for(P p:side==0?List.of(a,c,d):List.of(a,d,c)) {
                P n=p.sub(center).unit().mul(sign);
                b.vertex(p,n,root,kind,1);
            }
        }
    }
    private static P cloud(double u,double v,double size,double age,int layer,P crown) {
        double a=u*Math.PI*2,t=v*Math.PI,s=Math.sin(t);
        double lobes=.92+.055*Math.sin(a*7+t*5-age*.22)*s+.025*Math.cos(a*11-t*8+age*.15)*s;
        double r=size*(layer==0?.54:layer==1?.80:1.0)*lobes;
        return crown.add(Math.cos(a)*s*r,Math.cos(t)*r,Math.sin(a)*s*r);
    }
}
