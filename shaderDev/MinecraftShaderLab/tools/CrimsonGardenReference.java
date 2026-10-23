import java.nio.file.*;
import java.io.*;
import java.util.*;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenGeometry;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.CrimsonGardenGeometry.*;

/** 将正式几何导出为 ShaderLab 参考数据，避免维护与游戏不同的展示模型。 */
public final class CrimsonGardenReference {
    static final Ground GROUND=(x,z)->{
        double y=0;
        if(x>=-3&&x< -2&&z>=-2&&z< -1)y=1;
        if(x>=-3&&x< -2&&z>=-3&&z< -2)y=2;
        if(x>=-2&&x< -1&&z>=-3&&z< -2)y=3;
        if(x>=2&&x<3&&z>=-2&&z< -1)y=2.5;
        if(x>=1&&x<2&&z>=1&&z<2)y=.6;
        return new P(x,y+.018,z);
    };
    static void write(Path file,Mesh... meshes)throws Exception{
        // 按完整顶点去重，保持法线硬边和颜色数据；跳过球极点等零面积三角形。
        Map<String,Integer> ids=new LinkedHashMap<>();List<int[]> faces=new ArrayList<>();
        for(Mesh mesh:meshes){float[] v=mesh.data();for(int at=0;at<v.length;at+=27){
            P a=new P(v[at],v[at+1],v[at+2]),b=new P(v[at+9],v[at+10],v[at+11]),c=new P(v[at+18],v[at+19],v[at+20]);
            if(b.sub(a).cross(c.sub(a)).length()<1e-10)continue;
            int[] face=new int[3];
            for(int k=0;k<3;k++){int i=at+k*9,color=Float.floatToRawIntBits(v[i+8]);
                String key=String.format(Locale.ROOT,"v %.6f %.6f %.6f %.8f %.8f %.8f %.8f\nvt %.6f %.6f\nvn %.6f %.6f %.6f\n",
                    v[i],v[i+1],v[i+2],(color>>16&255)/255.0,(color>>8&255)/255.0,(color&255)/255.0,(color>>>24)/255.0,
                    v[i+6],1-v[i+7],v[i+3],v[i+4],v[i+5]);
                face[k]=ids.computeIfAbsent(key,key2->ids.size()+1);
            }faces.add(face);
        }}
        // 先完整写入临时文件再替换，避免 Windows 文件映射占用时截断现有参考数据。
        Path pending=Path.of(file+".gz.tmp");
        try(var out=new BufferedWriter(new OutputStreamWriter(new java.util.zip.GZIPOutputStream(Files.newOutputStream(pending)),java.nio.charset.StandardCharsets.UTF_8))){out.write("# 正式 CrimsonGardenGeometry 参考网格；不要手工修改\n");for(String v:ids.keySet())out.write(v);
            for(int[] f:faces)out.write("f "+f[0]+"/"+f[0]+"/"+f[0]+" "+f[1]+"/"+f[1]+"/"+f[1]+" "+f[2]+"/"+f[2]+"/"+f[2]+"\n");}
        Files.move(pending,Path.of(file+".gz"),StandardCopyOption.REPLACE_EXISTING);
        System.out.println(file.getFileName()+" vertices="+faces.size()*3+" unique="+ids.size());
    }
    static List<tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Node> nodes(int count,int stage) {
        var list=new ArrayList<tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Node>();
        list.add(new tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Node(0,-1,
                new tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Point(0,0,0),stage,0));
        for(int i=1;i<count;i++) {
            double a=(i-1)*2.399963,r=14+(i-1)/8.0*5;
            list.add(new tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Node(i,
                    i<=8?0:i-8,new tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Point(
                    Math.cos(a)*r,0,Math.sin(a)*r),stage,12));
        }
        return list;
    }
    static void export(Path dest,String name,int count,int stage,int finale,boolean detail,Ground ground)throws Exception {
        var nodes=nodes(count,stage);
        var b=new Builder();
        for(var n:nodes) {CrimsonGardenGeometry.nodeFlower(b,n,100,-1,false,detail);
            if(n.parent()>=0)CrimsonGardenGeometry.networkRoot(b,n,nodes.get(n.parent()),detail);
        }
        if(finale<0) {
            for(int i=0;i<Math.min(4,count);i++) {
                b.node(i);P root=CrimsonGardenGeometry.point(nodes.get(i).position());
                CrimsonGardenGeometry.networkTether(b,root.add(0,.2,0),root.add(3,1.2,3),.6,12,detail);
            }
        } else {
            CrimsonGardenGeometry.gathering(b,nodes,finale,detail);
            CrimsonGardenGeometry.rupture(b,nodes,tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Shape.defaults(),finale,detail);
        }
        Mesh floor=CrimsonGardenGeometry.networkGround(ground,nodes,
                tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.Shape.defaults(),detail?.5:1);
        write(dest.resolve(name+".obj"),floor,b.finish());
        var json=new com.google.gson.JsonObject();
        json.addProperty("shader","../../src/main/resources/assets/fantasydesire/shaders/core/fd_crimson_garden.json");
        json.addProperty("target","quad");json.addProperty("scale",1);
        var mesh=new com.google.gson.JsonObject();mesh.addProperty("model",name+".obj.gz");json.add("mesh",mesh);
        var camera=new com.google.gson.JsonObject();camera.addProperty("fov",60);camera.addProperty("distance",36);
        camera.addProperty("pitch",35);camera.addProperty("yaw",30);json.add("camera",camera);
        var state=new com.google.gson.JsonObject();state.addProperty("depthTest",true);state.addProperty("depthWrite",false);state.addProperty("cull",true);json.add("state",state);
        var scene=new com.google.gson.JsonObject();scene.addProperty("terrainRadius",32);scene.addProperty("terrain",true);
        scene.addProperty("background",true);scene.addProperty("entity",true);json.add("scene",scene);
        var bindings=new com.google.gson.JsonObject();bindings.addProperty("TimeSeconds","seconds");json.add("bindings",bindings);
        var uniforms=new com.google.gson.JsonObject();uniforms.addProperty("NodeCount",count);uniforms.addProperty("CenterRangeScale",
                tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.crimsonscythe.CrimsonGardenState.CENTER_RANGE_SCALE);uniforms.addProperty("Charge",.65);
        uniforms.addProperty("FinaleAge",finale);uniforms.addProperty("Reveal",1);
        P crown=CrimsonGardenGeometry.nodeCrown(nodes.get(0));
        uniforms.add("Crown",new com.google.gson.Gson().toJsonTree(new float[]{(float)crown.x(),(float)crown.y(),(float)crown.z()}));
        uniforms.add("FieldMat",new com.google.gson.Gson().toJsonTree(new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,-1.5f,0,1}));
        for(String uniform:List.of("NodeX","NodeY","NodeZ","NodeStages","NodeAges","NodeParents","NodeSeeds")) {
            float[] values=new float[25];
            for(var n:nodes)values[n.id()]=switch(uniform) {
                case "NodeX"->(float)n.position().x();case "NodeY"->(float)n.position().y();case "NodeZ"->(float)n.position().z();
                case "NodeStages"->n.stage();case "NodeParents"->n.parent();case "NodeSeeds"->(float)CrimsonGardenGeometry.nodeSeed(n);default->100;
            };
            uniforms.add(uniform,new com.google.gson.Gson().toJsonTree(values));
        }
        json.add("uniforms",uniforms);
        writeJson(dest.resolve(name+".preview.json"),json);
    }
    static void writeJson(Path file,com.google.gson.JsonObject json)throws Exception {
        Path pending=Path.of(file+".tmp");
        Files.writeString(pending,new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(json));
        Files.move(pending,file,StandardCopyOption.REPLACE_EXISTING);
    }
    public static void main(String[] args)throws Exception {
        Path dest=Path.of(args[0]);Files.createDirectories(dest);
        export(dest,"main",1,0,-1,true,GROUND);
        for(int i=0;i<=4;i++)export(dest,"stage-"+i,4,i,-1,true,GROUND);
        for(int age:new int[]{0,10,19,20,25,30,35,40})export(dest,"finale-"+age,8,3,age,true,GROUND);
        export(dest,"burst-stage-0",1,0,35,true,GROUND);
        export(dest,"burst-stage-4",1,4,35,true,GROUND);
        export(dest,"burst-maximum",25,4,35,true,GROUND);
        export(dest,"maximum",25,4,-1,true,GROUND);
        export(dest,"maximum-lod",25,4,-1,false,GROUND);
        export(dest,"gap",4,2,-1,true,(x,z)->x>2&&x<4?null:GROUND.sample(x,z));
        var four=com.google.gson.JsonParser.parseString(Files.readString(dest.resolve("maximum-lod.preview.json"))).getAsJsonObject();
        var instances=new com.google.gson.JsonArray();
        for(int i=0;i<4;i++) {
            var item=new com.google.gson.JsonObject();item.add("translation",new com.google.gson.Gson().toJsonTree(new float[]{(i%2==0?-1:1)*9,0,(i<2?-1:1)*9}));
            instances.add(item);
        }
        four.getAsJsonObject("mesh").add("instances",instances);
        four.getAsJsonObject("camera").addProperty("distance",58);
        writeJson(dest.resolve("four.preview.json"),four);
    }
}
