package lab;

import com.google.gson.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** 无历史状态的片段编排：同一时间可重复取样，各组件保留自己的材质和资源。 */
final class LayerSequence implements AutoCloseable {
    record Key(double time, float[] value) { }
    record Curve(String uniform, String interpolation, List<Key> keys) {
        JsonArray sample(double age) {
            Key left=keys.get(0),right=left;
            for(Key key:keys) { right=key; if(age<key.time)break; left=key; }
            double t=right.time==left.time?0:Math.max(0,Math.min(1,(age-left.time)/(right.time-left.time)));
            if(interpolation.equals("step"))t=0;
            if(interpolation.equals("smooth"))t=t*t*(3-2*t);
            JsonArray result=new JsonArray();
            for(int i=0;i<left.value.length;i++)result.add(left.value[i]+(right.value[i]-left.value[i])*t);
            return result;
        }
    }
    record Clip(String id, double start, double duration, Renderer renderer, JsonObject uniforms, List<Curve> curves) { }
    final List<Clip> clips=new ArrayList<>();
    final Map<Path,String> watched=new LinkedHashMap<>();
    final double duration;
    final boolean loop;
    Renderer postprocess;
    Target hdrOutput;
    Set<String> solo=Set.of(), muted=Set.of();

    LayerSequence(Renderer owner, Project project) throws IOException {
        JsonObject config=project.preview.getAsJsonObject("sequence");
        only(config,"duration","loop","layers","postprocess");
        duration=number(config,"duration",0.001,3600);
        if(config.has("loop")&&(!config.get("loop").isJsonPrimitive()||!config.getAsJsonPrimitive("loop").isBoolean()))throw new IOException("sequence.loop 必须是布尔值");
        loop=Project.bool(config,"loop",false);
        JsonArray layers=config.getAsJsonArray("layers");
        if(layers==null||layers.isEmpty()||layers.size()>16)throw new IOException("sequence.layers 需要 1 到 16 个片段");
        Set<String> ids=new HashSet<>();
        try {
            if(config.has("postprocess")) {
                if(!config.get("postprocess").isJsonPrimitive()||!config.getAsJsonPrimitive("postprocess").isString())throw new IOException("sequence.postprocess 需要组件路径");
                Path path=project.input.getParent().resolve(config.get("postprocess").getAsString()).normalize();
                if(!path.toString().endsWith(".preview.json"))throw new IOException("sequence.postprocess 需要 .preview.json");
                watched.put(path,Project.stamp(path));
                postprocess=new Renderer(owner.root,owner.minecraftJar,false);
                try {
                    postprocess.load(path);
                    if(!postprocess.target.equals("screen")||postprocess.volumeScale!=1||postprocess.dataProgram!=null||postprocess.geometryProgram!=null)throw new IOException("sequence.postprocess 需要独立全分辨率 screen pass");
                    if(postprocess.depthTest||postprocess.depthWrite)throw new IOException("sequence.postprocess 必须关闭深度测试和写入");
                } finally { watched.putAll(postprocess.watched); }
            }
            for(JsonElement element:layers) {
                JsonObject layer=element.getAsJsonObject();
                only(layer,"id","preview","start","duration","uniforms","curves");
                String id=layer.get("id").getAsString();
                if(!id.matches("[A-Za-z0-9_-]{1,48}")||!ids.add(id))throw new IOException("片段 id 无效或重复: "+id);
                double start=number(layer,"start",0,duration),length=number(layer,"duration",0.001,duration);
                if(start+length>duration+1e-9)throw new IOException("片段超出 sequence.duration: "+id);
                Path path=project.input.getParent().resolve(layer.get("preview").getAsString()).normalize();
                if(!path.toString().endsWith(".preview.json"))throw new IOException("片段需要组件 .preview.json");
                watched.put(path,Project.stamp(path));
                Renderer child=new Renderer(owner.root,owner.minecraftJar,false);
                try {
                    child.load(path);
                    if(!Set.of("quad","screen","volume").contains(child.target))throw new IOException("片段 target 支持 quad / screen / volume");
                    if(Project.string(child.project.preview,"quadStage","after_entities").equals("before_entities"))throw new IOException("片段不支持重绘基准场景的 before_entities");
                    JsonObject uniforms=Project.object(layer,"uniforms");
                    child.program.use();child.program.overrides(uniforms);
                    for(String name:List.of("LayerAge","LayerProgress"))if(child.program.uniforms.containsKey(name)) {
                        var u=child.program.uniforms.get(name);
                        if(!u.type().equals("float")||u.count()!=1)throw new IOException(name+" 必须是 float 标量");
                    }
                    List<Curve> curves=new ArrayList<>();
                    for(var entry:Project.object(layer,"curves").entrySet()) {
                        String name=entry.getKey();var u=child.program.uniforms.get(name);
                        if(u==null||!u.type().equals("float")||u.count()>4||Set.of("LayerAge","LayerProgress").contains(name))throw new IOException("曲线只支持非内建 float / vec2–4: "+name);
                        JsonObject curve=entry.getValue().getAsJsonObject();only(curve,"interpolation","keys");
                        String interpolation=Project.string(curve,"interpolation","linear");
                        if(!Set.of("linear","smooth","step").contains(interpolation))throw new IOException("未知曲线插值: "+interpolation);
                        JsonArray keys=curve.getAsJsonArray("keys");
                        if(keys==null||keys.size()<2||keys.size()>256)throw new IOException("曲线需要 2 到 256 个关键帧");
                        List<Key> parsed=new ArrayList<>();double previous=-1;
                        for(JsonElement item:keys) {
                            JsonObject key=item.getAsJsonObject();only(key,"time","value");
                            double time=number(key,"time",0,length);
                            if(time<=previous)throw new IOException("曲线时间必须严格递增");
                            parsed.add(new Key(time,ShaderProgram.values(key.get("value"),u.count())));previous=time;
                        }
                        curves.add(new Curve(name,interpolation,List.copyOf(parsed)));
                    }
                    clips.add(new Clip(id,start,length,child,uniforms.deepCopy(),List.copyOf(curves)));
                } catch(Exception e) { child.close();throw e; }
                finally { watched.putAll(child.watched); }
            }
        } catch(Exception e) {
            project.watched.putAll(watched);close();
            if(e instanceof IOException io)throw io;throw new IOException("sequence 配置无效: "+e.getMessage(),e);
        }
        project.watched.putAll(watched);
    }
    Set<String> selection(JsonElement value) throws IOException {
        if(value==null||!value.isJsonArray())throw new IOException("soloLayers / mutedLayers 必须是 id 数组");
        Set<String> result=new LinkedHashSet<>();
        for(JsonElement item:value.getAsJsonArray()) {
            if(!item.isJsonPrimitive()||!item.getAsJsonPrimitive().isString())throw new IOException("片段 id 必须是字符串");
            String id=item.getAsString();
            if(clips.stream().noneMatch(c->c.id.equals(id)))throw new IOException("未知片段: "+id);
            if(!result.add(id))throw new IOException("重复片段: "+id);
        }
        return Set.copyOf(result);
    }
    double timeline(double seconds) { return loop?seconds%duration:seconds; }
    boolean active(Clip c,double time) { return time>=c.start&&time<c.start+c.duration&&(!loop?time<duration:true)&&!muted.contains(c.id)&&(solo.isEmpty()||solo.contains(c.id)); }
    void render(Renderer parent,int w,int h,Matrix4f view,Matrix4f projection,Vector3f eye,float yaw) throws IOException {
        double time=timeline(parent.seconds);
        Target destination=parent.output;
        if(postprocess!=null) {
            if(hdrOutput==null||hdrOutput.width!=w||hdrOutput.height!=h) {
                if(hdrOutput!=null)hdrOutput.close();
                hdrOutput=new Target(w,h,true);
            }
            // 场景与所有组件先在浮点附件累积，最终 pass 读取该附件并写回独立输出。
            parent.output.copyTo(hdrOutput);
            destination=hdrOutput;
        }
        for(Clip clip:clips)if(active(clip,time)) {
            Renderer child=clip.renderer;double age=time-clip.start;
            child.seconds=age;child.overrides.entrySet().clear();
            clip.uniforms.entrySet().forEach(e->child.overrides.add(e.getKey(),e.getValue()));
            for(Curve curve:clip.curves)child.overrides.add(curve.uniform,curve.sample(age));
            if(child.program.uniforms.containsKey("LayerAge"))child.overrides.addProperty("LayerAge",age);
            if(child.program.uniforms.containsKey("LayerProgress"))child.overrides.addProperty("LayerProgress",age/clip.duration);
            // 基准场景只绘制一次；所有层读取相同的干净场景，按列表顺序写入共享输出。
            child.blocks=parent.blocks;child.scene=parent.scene;child.output=destination;
            child.renderWidth=w;child.renderHeight=h;child.resolvePass=0;
            child.measureGpu=parent.measureGpu;child.customGpuMs=0;child.geometryGpuMs=0;
            try { destination.bind();child.renderEffect(w,h,view,projection,eye,yaw); }
            finally { child.blocks=null;child.scene=null;child.output=null; }
            if(parent.customGpuMs>=0)parent.customGpuMs+=child.customGpuMs;
            if(parent.geometryGpuMs>=0)parent.geometryGpuMs+=child.geometryGpuMs;
        }
        if(postprocess!=null) {
            postprocess.blocks=parent.blocks;postprocess.scene=hdrOutput;postprocess.output=parent.output;
            postprocess.seconds=time;postprocess.renderWidth=w;postprocess.renderHeight=h;postprocess.resolvePass=0;
            postprocess.measureGpu=parent.measureGpu;postprocess.customGpuMs=0;postprocess.geometryGpuMs=0;
            try { parent.output.bind();postprocess.renderEffect(w,h,view,projection,eye,yaw); }
            finally { postprocess.blocks=null;postprocess.scene=null;postprocess.output=null; }
            if(parent.customGpuMs>=0)parent.customGpuMs+=postprocess.customGpuMs;
        }
    }
    JsonObject status(double seconds) {
        JsonObject result=new JsonObject();result.addProperty("duration",duration);result.addProperty("loop",loop);
        result.addProperty("timeline",timeline(seconds));result.addProperty("postprocess",postprocess!=null);JsonArray layers=new JsonArray();
        for(Clip c:clips) { JsonObject layer=new JsonObject();layer.addProperty("id",c.id);layer.addProperty("start",c.start);layer.addProperty("duration",c.duration);
            layer.addProperty("active",active(c,timeline(seconds)));layer.addProperty("solo",solo.contains(c.id));layer.addProperty("muted",muted.contains(c.id));layers.add(layer); }
        result.add("layers",layers);return result;
    }
    private static void only(JsonObject object,String... names) throws IOException {
        Set<String> allowed=Set.of(names);for(String key:object.keySet())if(!allowed.contains(key))throw new IOException("未知 sequence 字段: "+key);
    }
    private static double number(JsonObject object,String key,double min,double max) throws IOException {
        JsonElement value=object.get(key);
        if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isNumber())throw new IOException(key+" 必须是数值");
        double n=value.getAsDouble();if(!Double.isFinite(n)||n<min||n>max)throw new IOException(key+" 超出范围");return n;
    }
    @Override public void close() { for(Clip clip:clips)clip.renderer.close();if(postprocess!=null)postprocess.close();if(hdrOutput!=null)hdrOutput.close(); }
}
