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
        double t=Math.max(0,Math.min(1,age/24)),tail=Math.max(0,t-.14);
        P bend=new P(Math.cos(seed)*.3,.8+seed%3*.12,Math.sin(seed)*.3);
        P head=from.mix(to,t).add(bend.mul(Math.sin(Math.PI*t)));
        P start=from.mix(to,tail).add(bend.mul(Math.sin(Math.PI*tail)));
        curve(b,start,start.mix(head,.3),start.mix(head,.7),head,.022*Math.sin(Math.PI*t),3,3,5,from,1);
    }
    /** 与战斗完全相同的并集范围；每个地面小格仅绘制一次，台阶与悬空不跨接。 */
    public static Mesh networkGround(Ground ground,List<Node> nodes,Shape shape,double step) {
        Builder b=new Builder();
        double minX=-shape.radius(),maxX=shape.radius(),minZ=-shape.radius(),maxZ=shape.radius();
        for(Node n:nodes) {
            minX=Math.min(minX,n.position().x()-shape.branchRadius());maxX=Math.max(maxX,n.position().x()+shape.branchRadius());
            minZ=Math.min(minZ,n.position().z()-shape.branchRadius());maxZ=Math.max(maxZ,n.position().z()+shape.branchRadius());
        }
        minX=Math.floor(minX/step)*step;minZ=Math.floor(minZ/step)*step;
        for(double x=minX;x<maxX;x+=step)for(double z=minZ;z<maxZ;z+=step) {
            double inset=.008;
            P a=ground.sample(x+inset,z+inset),c=ground.sample(x+step-inset,z+step-inset);
            P d=ground.sample(x+inset,z+step-inset),e=ground.sample(x+step-inset,z+inset);
            P middle=ground.sample(x+step*.5,z+step*.5);
            if(a==null||c==null||d==null||e==null||middle==null)continue;
            if(Math.max(Math.max(a.y,c.y),Math.max(d.y,e.y))-Math.min(Math.min(a.y,c.y),Math.min(d.y,e.y))>.09)continue;
            boolean intersects=false;
            for(P p:List.of(a,c,d,e,middle)) if(CrimsonGardenState.contains(nodes,shape,new Point(p.x,p.y-.018,p.z))) {intersects=true;break;}
            if(!intersects)continue;
            b.tri(a,d,c,middle,6);b.tri(a,c,e,middle,6);
        }
        // 根须逐段贴地，断崖、墙顶及孔洞处中止。
        for(Node n:nodes) if(n.parent()>=0) {
            b.node(n.id());P a=point(n.position()),p=point(nodes.get(n.parent()).position()),previous=null;
            int count=Math.max(2,(int)Math.ceil(a.sub(p).length()/.4));
            for(int i=0;i<=count;i++) {
                P q=a.mix(p,i/(double)count),current=ground.sample(q.x,q.z);
                if(current!=null && previous!=null && Math.abs(current.y-previous.y)<.1)
                    tube(b,List.of(previous.add(0,.025,0),current.add(0,.025,0)),new double[]{.045,.045},.55,3,7,a);
                previous=current;
            }
        }
        return b.finish();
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
    public static void networkTether(Builder b,P root,P target,double width,double age,boolean detailed) {
        // 永久链接仅在最初八刻伸展；复用原有双股几何的完全伸展状态。
        tether(b,root,target,width,Math.min(12,age),detailed);
    }
    /** 终幕汇流按节点深度排程，父节点的能量更晚抵达中心。 */
    public static void gathering(Builder b,List<Node> nodes,double finale,boolean detailed) {
        if(finale<0||finale>=20)return;
        int maxDepth=1;int[] depths=new int[nodes.size()];
        for(Node n:nodes)if(n.parent()>=0) {depths[n.id()]=depths[n.parent()]+1;maxDepth=Math.max(maxDepth,depths[n.id()]);}
        for(Node n:nodes)if(n.parent()>=0) {
            b.node(n.id());P from=point(n.position()).add(0,.2,0),to=point(nodes.get(n.parent()).position()).add(0,.2,0);
            double slot=20.0/maxDepth,delay=(maxDepth-depths[n.id()])*slot;
            double progress=(finale-delay)/slot;
            if(progress<0||progress>1)continue;
            double tail=Math.max(0,progress-.18);
            tube(b,List.of(from.mix(to,tail),from.mix(to,progress)),new double[]{.035,.16},1,5,5,from);
        }
        b.node(0);
        for(int i=0;i<(detailed?12:6);i++) {
            double a=i*2.399963+finale*.16,r=(1-finale/20)*7+.2;
            P start=new P(Math.cos(a)*r,1+Math.sin(a*2)*.5,Math.sin(a)*r);
            tube(b,List.of(start,start.mul(.65).add(0,.3,0)),new double[]{.01,.06},1,3,5,new P(0,0,0));
        }
    }
    /** 爆发局限于世界空间：带黑色核心的闪光、扩散圆环和碎屑。 */
    public static void rupture(Builder b,double finale,double radius,boolean detailed) {
        if(finale<20||finale>=40)return;
        b.node(0);double age=finale-20,fade=1-age/20;
        P root=new P(0,.1,0);
        if(age<5) {
            double size=(3+age*.5)*fade;
            int segments=48;
            for(int i=0;i<segments;i++) {
                double a=i*Math.PI*2/segments,c=(i+1)*Math.PI*2/segments;
                P p=new P(Math.cos(a)*size,2+Math.sin(a)*size,0),q=new P(Math.cos(c)*size,2+Math.sin(c)*size,0);
                b.tri(new P(0,2,0),p,q,root,8);b.tri(new P(0,2,0),q,p,root,8);
                P p2=new P(0,2+Math.sin(a)*size,Math.cos(a)*size),q2=new P(0,2+Math.sin(c)*size,Math.cos(c)*size);
                b.tri(new P(0,2,0),p2,q2,root,8);b.tri(new P(0,2,0),q2,p2,root,8);
            }
        }
        int count=detailed?128:64;double r=1+radius*age/20,width=.3+age*.04;
        for(int i=0;i<count;i++) {
            double a=i*Math.PI*2/count,c=(i+1)*Math.PI*2/count;
            P p=new P(Math.cos(a)*r,.25,Math.sin(a)*r),q=new P(Math.cos(c)*r,.25,Math.sin(c)*r);
            P v=new P(Math.cos(a)*(r+width),.25,Math.sin(a)*(r+width)),w=new P(Math.cos(c)*(r+width),.25,Math.sin(c)*(r+width));
            b.tri(p,q,w,root,9);b.tri(p,w,v,root,9);
        }
        for(int i=0;i<(detailed?32:12);i++) {
            double a=i*2.399963,r2=age*(.16+.12*variation(i,2));
            P p=new P(Math.cos(a)*r2,1+age*.15-age*age*.006,Math.sin(a)*r2);
            tube(b,List.of(p,p.add(Math.cos(a)*.35,.18,Math.sin(a)*.35)),new double[]{.02,.07*fade},1,3,10,root);
        }
    }}
