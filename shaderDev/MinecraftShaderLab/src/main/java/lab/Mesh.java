package lab;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;
import java.nio.*;
import java.util.*;
import static org.lwjgl.opengl.GL33C.*;

final class Mesh implements AutoCloseable {
    record Vertex(float x,float y,float z,float u,float v,float nx,float ny,float nz,int color) { }
    final List<Vertex> vertices=new ArrayList<>();
    private final int vao=glGenVertexArrays(),vbo=glGenBuffers();
    private boolean staticBatch=false;
    private ShaderProgram uploadedProgram;
    void quad(float[][] p,float u0,float v0,float u1,float v1,Vector3f normal,int color,Matrix4f pose){
        float[][] uv={{u0,v1},{u1,v1},{u1,v0},{u0,v0}};
        Vector3f n=pose.transformDirection(new Vector3f(normal)).normalize();
        for(int i:new int[]{0,1,2,2,3,0}){Vector3f pos=pose.transformPosition(new Vector3f(p[i]));vertices.add(new Vertex(pos.x,pos.y,pos.z,uv[i][0],uv[i][1],n.x,n.y,n.z,color));}
    }
    void triangle(Vector3f a,Vector3f b,Vector3f c,int colorA,int colorB,int colorC,Matrix4f pose){
        Vector3f normal=new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a)).normalize();
        Vector3f[] points={a,b,c};int[] colors={colorA,colorB,colorC};
        for(int i=0;i<3;i++){Vector3f p=pose.transformPosition(new Vector3f(points[i])),n=pose.transformDirection(new Vector3f(normal)).normalize();vertices.add(new Vertex(p.x,p.y,p.z,0,0,n.x,n.y,n.z,colors[i]));}
    }
    void procedural(String shape,float progress,float radius,int segments,int color,int seed,int instances){
        vertices.clear();
        if(progress<0||progress>=1)return;
        float fade=1-smoothstep(.72f,1,progress),scale=.15f+.85f*progress;
        Random random=new Random(seed);
        for(int copy=0;copy<instances;copy++){
            Matrix4f pose=new Matrix4f().translation(
                (random.nextFloat()-.5f)*radius*.16f,
                (random.nextFloat()-.5f)*radius*.05f,
                (random.nextFloat()-.5f)*radius*.16f);
            if(shape.equals("ring")){
                float outer=radius*scale,inner=Math.max(.001f,outer-radius*(.035f+.025f*(1-progress)));
                int innerColor=withOpacity(color,fade*.28f),outerColor=withOpacity(color,fade);
                for(int i=0;i<segments;i++){
                    float a0=(float)(Math.PI*2*i/segments),a1=(float)(Math.PI*2*(i+1)/segments);
                    Vector3f i0=new Vector3f((float)Math.cos(a0)*inner,0,(float)Math.sin(a0)*inner),i1=new Vector3f((float)Math.cos(a1)*inner,0,(float)Math.sin(a1)*inner);
                    Vector3f o0=new Vector3f((float)Math.cos(a0)*outer,0,(float)Math.sin(a0)*outer),o1=new Vector3f((float)Math.cos(a1)*outer,0,(float)Math.sin(a1)*outer);
                    triangle(i0,i1,o1,innerColor,innerColor,outerColor,pose);triangle(o1,o0,i0,outerColor,outerColor,innerColor,pose);
                }
            }else if(shape.equals("burst")){
                float outer=radius*scale;
                for(int i=0;i<segments;i++){
                    float angle=(float)(Math.PI*2*i/segments)+(random.nextFloat()-.5f)*.12f;
                    float length=outer*(.55f+random.nextFloat()*.45f),width=radius*(.008f+random.nextFloat()*.018f);
                    float y=(random.nextFloat()-.5f)*radius*.12f;
                    Vector3f direction=new Vector3f((float)Math.cos(angle),0,(float)Math.sin(angle));
                    Vector3f side=new Vector3f(-direction.z,0,direction.x).mul(width);
                    Vector3f start=new Vector3f(direction).mul(radius*.06f);
                    Vector3f tip=new Vector3f(direction).mul(length).add(0,y,0);
                    Vector3f left=new Vector3f(start).sub(side),right=new Vector3f(start).add(side);
                    int rayColor=withOpacity(color,fade*(.45f+random.nextFloat()*.55f));
                    triangle(left,right,tip,rayColor,rayColor,withOpacity(rayColor,.5f),pose);
                }
            }else if(shape.equals("shell")){
                float shellRadius=radius*(.2f+.8f*progress);int latitude=Math.max(4,segments/2);
                for(int y=0;y<latitude;y++)for(int x=0;x<segments;x++){
                    float u0=(float)x/segments,u1=(float)(x+1)/segments,v0=(float)y/latitude,v1=(float)(y+1)/latitude;
                    Vector3f a=sphere(u0,v0,shellRadius),b=sphere(u1,v0,shellRadius),c=sphere(u1,v1,shellRadius),d=sphere(u0,v1,shellRadius);
                    int light=withOpacity(color,fade*(.72f+.28f*(float)Math.cos((u0+v0)*Math.PI*4)));
                    triangle(a,b,c,light,light,light,pose);triangle(c,d,a,light,light,light,pose);
                }
            }
        }
    }
    private static Vector3f sphere(float u,float v,float radius){double longitude=u*Math.PI*2,latitude=(v-.5)*Math.PI;float horizontal=(float)Math.cos(latitude);return new Vector3f((float)Math.cos(longitude)*horizontal,(float)Math.sin(latitude),(float)Math.sin(longitude)*horizontal).mul(radius);}
    private static int withOpacity(int color,float opacity){int alpha=Math.max(0,Math.min(255,Math.round(((color>>>24)&255)*Math.max(0,Math.min(1,opacity)))));return (color&0x00ffffff)|(alpha<<24);}
    private static float smoothstep(float a,float b,float x){float t=Math.max(0,Math.min(1,(x-a)/(b-a)));return t*t*(3-2*t);}
    void box(float x,float y,float z,float w,float h,float d,int color,Matrix4f pose){box(x,y,z,w,h,d,color,pose,null);}
    void box(float x,float y,float z,float w,float h,float d,int color,Matrix4f pose,float[][] uv){
        float X=x+w,Y=y+h,Z=z+d;
        float[][][] faces={{{x,y,Z},{X,y,Z},{X,Y,Z},{x,Y,Z}},{{X,y,z},{x,y,z},{x,Y,z},{X,Y,z}},{{X,y,Z},{X,y,z},{X,Y,z},{X,Y,Z}},{{x,y,z},{x,y,Z},{x,Y,Z},{x,Y,z}},{{x,Y,Z},{X,Y,Z},{X,Y,z},{x,Y,z}},{{x,y,z},{X,y,z},{X,y,Z},{x,y,Z}}};
        Vector3f[] normals={new Vector3f(0,0,1),new Vector3f(0,0,-1),new Vector3f(1,0,0),new Vector3f(-1,0,0),new Vector3f(0,1,0),new Vector3f(0,-1,0)};
        for(int i=0;i<6;i++){float[] t=uv==null?new float[]{0,0,1,1}:uv[i];quad(faces[i],t[0],t[1],t[2],t[3],normals[i],color,pose);}
    }
    private void limb(Matrix4f pose,float x,float y,float z,float w,float h,float d,int u,int v,int tw,int th){
        // Minecraft 盒模型贴图展开；尺寸以 1/16 格计，保存每个肢体独立的 UV 岛。
        float[][] px={{u+d,v+d,u+d+w,v+d+h},{u+2*d+w,v+d,u+2*d+2*w,v+d+h},{u,v+d,u+d,v+d+h},{u+d+w,v+d,u+2*d+w,v+d+h},{u+d,v,u+d+w,v+d},{u+d+w,v,u+d+2*w,v+d}};
        for(float[] a:px){a[0]/=tw;a[2]/=tw;a[1]/=th;a[3]/=th;}
        box(x/16,y/16,z/16,w/16,h/16,d/16,0xffffffff,pose,px);
    }
    static Mesh terrain(){
        return terrain(4);
    }
    static Mesh terrain(int radius){
        Mesh m=new Mesh();Matrix4f identity=new Matrix4f();
        for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++)m.box(x,-1,z,1,1,1,(x+z)%2==0?0xffdadde4:0xffa7b4c5,identity);
        m.box(-3,0,-2,1,1,1,0xffffffff,identity);m.box(-3,0,-3,1,2,1,0xffffffff,identity);m.box(-2,0,-3,1,3,1,0xff90c2de,identity);
        m.box(2,0,-2,1,2.5f,1,0xffb1bdd0,identity);m.box(1,0,1,1,0.6f,1,0xffcfb497,identity);
        return m;
    }
    static Mesh entity(double time,String model){
        Mesh m=new Mesh();float swing=(float)java.lang.Math.sin(time*3)*0.6f;
        if(model.equals("creeper")){
            m.limb(new Matrix4f(),-4,16,-4,8,8,8,0,0,64,32);m.limb(new Matrix4f(),-4,6,-2,8,12,4,16,16,64,32);
            for(int side:new int[]{-1,1})for(int front:new int[]{-1,1})m.limb(new Matrix4f().translate(side*.13f,.375f,front*.18f).rotateX(swing*side*front),-2,-6,-2,4,6,4,0,16,64,32);
        }else{
            m.limb(new Matrix4f().translate(0,1.5f,0).rotateY((float)java.lang.Math.sin(time*.7)*.25f),-4,0,-4,8,8,8,0,0,64,64);
            m.limb(new Matrix4f(),-4,12,-2,8,12,4,16,16,64,64);
            m.limb(new Matrix4f().translate(-.375f,1.5f,0).rotateX(swing),-2,-12,-2,4,12,4,40,16,64,64);
            m.limb(new Matrix4f().translate(.375f,1.5f,0).rotateX(-swing),-2,-12,-2,4,12,4,40,16,64,64);
            m.limb(new Matrix4f().translate(-.125f,.75f,0).rotateX(-swing),-2,-12,-2,4,12,4,0,16,64,64);
            m.limb(new Matrix4f().translate(.125f,.75f,0).rotateX(swing),-2,-12,-2,4,12,4,0,16,64,64);
        }
        return m;
    }
    static Mesh plane(){return plane(new float[]{0,0,1,1},2,2);}
    static Mesh plane(float[] uv,float width,float height){Mesh m=new Mesh();float x=width*.5f,y=height*.5f;m.quad(new float[][]{{-x,-y,0},{x,-y,0},{x,y,0},{-x,y,0}},uv[0],uv[3],uv[2],uv[1],new Vector3f(0,0,1),0xffffffff,new Matrix4f());return m;}
    // 六顶点连续面片可通过 gl_VertexID 解码实例；静态批次只在程序替换后上传。
    static Mesh batchPlane(float[] uv,float width,float height,int copies){
        Mesh m=plane(uv,width,height);List<Vertex> quad=List.copyOf(m.vertices);
        for(int i=1;i<copies;i++)m.vertices.addAll(quad);
        m.staticBatch=true;return m;
    }
    static Mesh sky(){Mesh m=new Mesh();m.box(-1,-1,-1,2,2,2,0xffffffff,new Matrix4f());return m;}
    // 内向绕序绘制射线出口面，镜头进入体积后仍覆盖可见区域。
    static Mesh volume(){Mesh m=sky();for(int i=0;i<m.vertices.size();i+=3)Collections.swap(m.vertices,i,i+2);return m;}
    void draw(ShaderProgram program){
        draw(program,vertices.size());
    }
    void draw(ShaderProgram program,int count){
        prepare(program);drawPrepared(count);
    }
    void drawPrepared(int count){
        if(count<0||count>vertices.size())throw new IllegalArgumentException("网格绘制顶点数越界");
        if(count==0)return;
        glBindVertexArray(vao);glDrawArrays(GL_TRIANGLES,0,count);glBindVertexArray(0);
    }
    void prepare(ShaderProgram program){
        if(staticBatch&&uploadedProgram==program)return;
        ByteBuffer data=MemoryUtil.memAlloc(vertices.size()*program.stride);
        try{
            for(Vertex v:vertices){int start=data.position();for(ShaderProgram.Attribute a:program.attributes){data.position(start+a.offset());switch(a.name()){
                case "Position"->data.putFloat(v.x).putFloat(v.y).putFloat(v.z);
                case "Color"->data.put((byte)(v.color>>16)).put((byte)(v.color>>8)).put((byte)v.color).put((byte)(v.color>>24));
                case "UV0","UV"->data.putFloat(v.u).putFloat(v.v);
                case "UV1"->data.putShort((short)0).putShort((short)10);
                case "UV2"->data.putShort((short)240).putShort((short)240);
                case "Normal"->data.put((byte)(v.nx*127)).put((byte)(v.ny*127)).put((byte)(v.nz*127)).put((byte)0);
            }}data.position(start+program.stride);}data.flip();
            glBindVertexArray(vao);glBindBuffer(GL_ARRAY_BUFFER,vbo);glBufferData(GL_ARRAY_BUFFER,data,GL_DYNAMIC_DRAW);
            for(int i=0;i<8;i++)glDisableVertexAttribArray(i);
            for(int i=0;i<program.attributes.size();i++){var a=program.attributes.get(i);glEnableVertexAttribArray(i);if(a.integer())glVertexAttribIPointer(i,a.size(),a.type(),program.stride,a.offset());else glVertexAttribPointer(i,a.size(),a.type(),a.normalized(),program.stride,a.offset());}
            glBindVertexArray(0);uploadedProgram=program;
        }finally{MemoryUtil.memFree(data);}
    }
    @Override public void close(){glDeleteBuffers(vbo);glDeleteVertexArrays(vao);}
}
