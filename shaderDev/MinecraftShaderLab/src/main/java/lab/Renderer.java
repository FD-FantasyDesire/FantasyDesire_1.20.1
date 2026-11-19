package lab;

import com.google.gson.*;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.lwjgl.opengl.GL33C.*;

final class Renderer implements AutoCloseable {
    final Path root,minecraftJar;
    Project project;
    ShaderProgram program;
    ShaderProgram geometryProgram;
    Project geometryProject;
    Mesh geometryMesh;
    int geometryQuadsPerInstance;
    ShaderProgram dataProgram;
    Project dataProject;
    Target dataColor;
    int dataWidth,dataHeight;
    Textures textures;
    LayerSequence sequence;
    final boolean allowSequence;
    final ShaderProgram baseline,background;
    final Textures baseTextures=new Textures();
    final ProceduralEffect procedural=new ProceduralEffect();
    final Mesh proceduralMesh=new Mesh();
    final Mesh plane=Mesh.plane(),sky=Mesh.sky(),volume=Mesh.volume();
    Mesh terrain=Mesh.terrain();
    Mesh effectPlane=Mesh.plane();
    record Placement(Vector3f translation,JsonObject uniforms) { }
    List<Placement> placements=List.of(new Placement(new Vector3f(),new JsonObject()));
    Target blocks,scene,output,volumeColor,geometryColor;
    float volumeScale=1;
    int resolvePass=0,renderWidth,renderHeight;
    String target="blocks",entity="zombie";
    boolean depthTest=true,depthWrite=true,cull=true,overlay=false;
    boolean paused=false,showTerrain=true,showEntity=true,showBackground=true;
    double seconds=0,speed=1;
    float yaw=35,pitch=25,distance=9,fov=60;
    final JsonObject overrides=new JsonObject();
    Map<Path,String> watched=new LinkedHashMap<>();
    Path requested;
    String status="请选择 shader";
    long generation=0;
    boolean measureGpu=false;
    final boolean gpuTimersAvailable=GL.getCapabilities().OpenGL33||GL.getCapabilities().GL_ARB_timer_query;
    double customGpuMs=0;
    double geometryGpuMs=0;
    double proceduralGpuMs=0,proceduralGenerationCpuMs=0,proceduralUploadCpuMs=0;

    Renderer(Path root,Path minecraftJar)throws IOException{
        this(root,minecraftJar,true);
    }
    Renderer(Path root,Path minecraftJar,boolean allowSequence)throws IOException{
        this.allowSequence=allowSequence;
        this.root=root;this.minecraftJar=minecraftJar;
        Project bp=new Project(root.resolve("examples/surface.preview.json"),minecraftJar);baseline=new ShaderProgram(bp);
        Project sp=new Project(root.resolve("examples/sky.preview.json"),minecraftJar);background=new ShaderProgram(sp);
    }
    void load(Path path)throws IOException{
        boolean different=requested==null||!requested.equals(path.toAbsolutePath().normalize());
        requested=path.toAbsolutePath().normalize();Project next=null;ShaderProgram compiled=null;Textures loaded=null;
        Project nextGeometry=null;ShaderProgram compiledGeometry=null;Mesh nextGeometryMesh=null;
        Project nextData=null;ShaderProgram compiledData=null;
        Mesh nextEffectMesh=null,nextTerrainMesh=null;
        LayerSequence nextSequence=null;
        try{
            next=new Project(requested,minecraftJar);
            if(next.preview.has("sequence")&&(!allowSequence||!next.target.equals("quad")))throw new IOException("sequence 宿主需要 quad target，且不能嵌套 sequence");
            compiled=new ShaderProgram(next);loaded=new Textures();
            for(var sampler:compiled.samplers.entrySet())if(sampler.getValue()>=0){String source=textureSource(next,sampler.getKey());if(source.equals("@surface")||source.equals("@volume_color")||source.equals("@geometry_color")||source.equals("@data_color"))continue;if(source.startsWith("@scene")||source.equals("@block_depth")){if(!Set.of("screen","volume").contains(next.target))throw new IOException("场景采样只在 screen / volume pass 中有效: "+sampler.getKey());}else loaded.get(next,source);}
            float nextVolumeScale=number(next.preview,"volumeScale",1,.25f,1);
            var renderSize=compiled.uniforms.get("RenderSize");var resolve=compiled.uniforms.get("ResolvePass");
            if(nextVolumeScale!=1&&(!Set.of("screen","volume").contains(next.target)||renderSize==null||!renderSize.type().equals("float")||renderSize.count()!=2||resolve==null||!resolve.type().equals("int")||resolve.count()!=1||!compiled.samplers.containsKey("AuraSampler")||!Project.object(next.preview,"textures").has("AuraSampler")||!textureSource(next,"AuraSampler").equals("@volume_color")))throw new IOException("volumeScale 需要 screen / volume、RenderSize(vec2)、ResolvePass(int) 和 AuraSampler=@volume_color");
            for(var sampler:compiled.samplers.entrySet())if(sampler.getValue()>=0&&textureSource(next,sampler.getKey()).equals("@volume_color")&&!Set.of("screen","volume").contains(next.target))throw new IOException("@volume_color 仅可用于 screen / volume");
            String nextEntity=Project.string(next.preview,"entity","zombie");
            if(!Set.of("zombie","creeper").contains(nextEntity))throw new IOException("entity 支持 zombie / creeper");
            if(next.preview.has("scale")){float scale=next.preview.get("scale").getAsFloat();if(!Float.isFinite(scale)||scale<=0||scale>100)throw new IOException("scale 必须位于 (0,100]");}
            JsonObject state=Project.object(next.preview,"state"),camera=Project.object(next.preview,"camera"),sceneConfig=Project.object(next.preview,"scene");
            boolean nextDepth=Project.bool(state,"depthTest",!Set.of("sky","screen","volume").contains(next.target));
            boolean nextWrite=Project.bool(state,"depthWrite",next.target.equals("blocks")||next.target.equals("entity"));
            boolean nextCull=Project.bool(state,"cull",Set.of("blocks","entity","volume").contains(next.target));
            boolean nextOverlay=Project.bool(next.preview,"overlay",false),nextTerrain=Project.bool(sceneConfig,"terrain",true),nextActor=Project.bool(sceneConfig,"entity",true);
            boolean nextBackground=Project.bool(sceneConfig,"background",true);
            float terrainRadius=number(sceneConfig,"terrainRadius",4,1,32);
            if(terrainRadius!=(int)terrainRadius)throw new IOException("terrainRadius 必须为 1–32 的整数");
            nextTerrainMesh=Mesh.terrain((int)terrainRadius);
            float nextYaw=number(camera,"yaw",35,-3600,3600),nextPitch=number(camera,"pitch",25,-85,85),nextDistance=number(camera,"distance",9,1.5f,60),nextFov=number(camera,"fov",60,15,120);
            JsonObject mesh=Project.object(next.preview,"mesh");float[] uv=mesh.has("uv")?ShaderProgram.values(mesh.get("uv"),4):new float[]{0,0,1,1};
            List<Placement> nextPlacements=new ArrayList<>();
            if(mesh.has("instances")){
                if(!next.target.equals("quad")||!mesh.get("instances").isJsonArray())throw new IOException("mesh.instances 仅适用于 quad 数组");
                var instances=mesh.getAsJsonArray("instances");
                if(instances.isEmpty()||instances.size()>8)throw new IOException("mesh.instances 数量必须为 1–8");
                for(var element:instances){
                    JsonObject item=element.getAsJsonObject();float[] t=ShaderProgram.values(item.get("translation"),3);
                    for(float axis:t)if(!Float.isFinite(axis)||Math.abs(axis)>128)throw new IOException("实例位移必须在 ±128 内");
                    JsonObject values=Project.object(item,"uniforms");
                    for(var value:values.entrySet()){
                        var uniform=compiled.uniforms.get(value.getKey());
                        if(uniform==null)throw new IOException("实例 uniform 未声明: "+value.getKey());
                        ShaderProgram.values(value.getValue(),uniform.count());
                    }
                    nextPlacements.add(new Placement(new Vector3f(t),values.deepCopy()));
                }
            }else nextPlacements.add(new Placement(new Vector3f(),new JsonObject()));
            float meshWidth=number(mesh,"width",2,.001f,100),meshHeight=number(mesh,"height",2,.001f,100);
            number(mesh,"depth",2,.001f,100);
            float copiesValue=number(mesh,"copies",1,1,4096);
            if(copiesValue!=(int)copiesValue)throw new IOException("mesh.copies 必须是 1–4096 的整数");
            int copies=(int)copiesValue;
            if(copies>1&&!next.target.equals("quad"))throw new IOException("mesh.copies 仅适用于 quad");
            Project.bool(mesh,"billboard",false);
            String billboardMode=Project.string(mesh,"billboardMode","spherical");
            if(!Set.of("spherical","vertical").contains(billboardMode))throw new IOException("billboardMode 支持 spherical / vertical");
            String quadStage=Project.string(next.preview,"quadStage","after_entities");
            if(!Set.of("before_entities","after_entities").contains(quadStage))throw new IOException("quadStage 支持 before_entities / after_entities");
            if(mesh.has("model")){
                if(!next.target.equals("quad"))throw new IOException("mesh.model 仅适用于 quad");
                if(Project.bool(mesh,"billboard",false))throw new IOException("OBJ 网格不使用 billboard");
                nextEffectMesh=ObjMesh.load(next,mesh,copies);
            }else nextEffectMesh=copies>1?Mesh.batchPlane(uv,meshWidth,meshHeight,copies):Mesh.plane(uv,meshWidth,meshHeight);
            int nextQuadsPerInstance=0;
            JsonObject geometry=Project.object(next.preview,"geometry");
            if(geometry.has("shader")){
                if(!next.target.equals("screen"))throw new IOException("geometry 叠加层目前只支持 screen");
                float geometryCopies=number(geometry,"copies",1,1,65536);
                float perInstance=number(geometry,"quadsPerInstance",geometryCopies,1,65536);
                if(geometryCopies!=(int)geometryCopies||perInstance!=(int)perInstance||geometryCopies%perInstance!=0)throw new IOException("geometry copies 与 quadsPerInstance 必须为整除的正整数");
                nextGeometry=new Project(next.input.getParent().resolve(geometry.get("shader").getAsString()).normalize(),minecraftJar);
                nextGeometry.roots.addAll(next.roots);
                compiledGeometry=new ShaderProgram(nextGeometry);
                var instanceUniform=compiledGeometry.uniforms.get("InstanceCount");
                if(instanceUniform==null||instanceUniform.location()<0||!instanceUniform.type().equals("int")||instanceUniform.count()!=1)throw new IOException("geometry 需要有效的 InstanceCount(int)");
                for(var uniform:compiledGeometry.uniforms.values()){
                    var shared=compiled.uniforms.get(uniform.name());
                    if(shared!=null&&(!shared.type().equals(uniform.type())||shared.count()!=uniform.count()))throw new IOException("geometry 共享 uniform 类型不同: "+uniform.name());
                }
                for(var sampler:compiledGeometry.samplers.entrySet())if(sampler.getValue()>=0){
                    String source=textureSource(next,sampler.getKey());
                    if(source.equals("@volume_color")||source.equals("@geometry_color")||source.equals("@data_color"))throw new IOException("geometry 不采样中间附件");
                    if(!Set.of("@scene_depth","@block_depth","@scene_color","@surface").contains(source))loaded.get(next,source);
                }
                nextGeometryMesh=Mesh.batchPlane(new float[]{0,0,1,1},2,2,(int)geometryCopies);
                nextQuadsPerInstance=(int)perInstance;
                next.watched.putAll(nextGeometry.watched);
            }
            boolean geometryInput=false;
            JsonObject data=Project.object(next.preview,"dataPass");
            int nextDataWidth=0,nextDataHeight=0;
            if(data.has("shader")){
                if(!next.target.equals("screen"))throw new IOException("dataPass 目前只支持 screen");
                float dw=number(data,"width",1,1,256),dh=number(data,"height",1,1,256);
                if(dw!=(int)dw||dh!=(int)dh)throw new IOException("dataPass 尺寸必须为整数");
                nextDataWidth=(int)dw;nextDataHeight=(int)dh;
                nextData=new Project(next.input.getParent().resolve(data.get("shader").getAsString()).normalize(),minecraftJar);
                nextData.roots.addAll(next.roots);compiledData=new ShaderProgram(nextData);
                for(var uniform:compiledData.uniforms.values()){
                    var shared=compiled.uniforms.get(uniform.name());
                    if(shared!=null&&(!shared.type().equals(uniform.type())||shared.count()!=uniform.count()))throw new IOException("dataPass 共享 uniform 类型不同: "+uniform.name());
                    // 仅在数据 pass 使用的输入也可在公共控件/API 中配置，无需在主 JSON 声明无效槽。
                    if(shared==null)compiled.uniforms.put(uniform.name(),new ShaderProgram.Uniform(
                        uniform.name(),uniform.type(),uniform.count(),uniform.defaults(),-1));
                }
                for(var sampler:compiledData.samplers.entrySet())if(sampler.getValue()>=0){
                    String source=textureSource(next,sampler.getKey());
                    if(source.equals("@data_color")||source.equals("@volume_color")||source.equals("@geometry_color"))throw new IOException("dataPass 不采样中间附件");
                    if(!Set.of("@scene_depth","@block_depth","@scene_color","@surface").contains(source))loaded.get(next,source);
                }
                next.watched.putAll(nextData.watched);
            }
            boolean dataInput=false;
            for(var sampler:compiled.samplers.entrySet())if(sampler.getValue()>=0&&textureSource(next,sampler.getKey()).equals("@data_color"))dataInput=true;
            if(dataInput!=(compiledData!=null))throw new IOException("dataPass 与主程序的 @data_color 输入必须同时提供");
            for(var sampler:compiled.samplers.entrySet())if(sampler.getValue()>=0&&textureSource(next,sampler.getKey()).equals("@geometry_color"))geometryInput=true;
            if(geometryInput!=(compiledGeometry!=null))throw new IOException("geometry 与主程序的 @geometry_color 输入必须同时提供");
            compiled.use();compiled.overrides(Project.object(next.preview,"uniforms"));
            for(var binding:Project.object(next.preview,"bindings").entrySet())validateBinding(compiled,binding.getKey(),binding.getValue());
            if(next.preview.has("sequence"))nextSequence=new LayerSequence(this,next);
            if(sequence!=null)sequence.close();sequence=nextSequence;
            if(program!=null)program.close();if(project!=null)project.close();if(textures!=null)textures.close();
            if(geometryProgram!=null)geometryProgram.close();if(geometryProject!=null)geometryProject.close();if(geometryMesh!=null)geometryMesh.close();
            if(dataProgram!=null)dataProgram.close();if(dataProject!=null)dataProject.close();if(dataColor!=null){dataColor.close();dataColor=null;}
            dataProgram=compiledData;dataProject=nextData;dataWidth=nextDataWidth;dataHeight=nextDataHeight;
            project=next;program=compiled;textures=loaded;target=next.target;entity=nextEntity;overrides.entrySet().clear();
            geometryProject=nextGeometry;geometryProgram=compiledGeometry;geometryMesh=nextGeometryMesh;geometryQuadsPerInstance=nextQuadsPerInstance;
            if(geometryColor!=null){geometryColor.close();geometryColor=null;}
            volumeScale=nextVolumeScale;
            depthTest=nextDepth;depthWrite=nextWrite;cull=nextCull;overlay=nextOverlay;showTerrain=nextTerrain;showEntity=nextActor;
            showBackground=nextBackground;
            if(different){yaw=nextYaw;pitch=nextPitch;distance=nextDistance;fov=nextFov;}
            effectPlane.close();effectPlane=nextEffectMesh;
            placements=List.copyOf(nextPlacements);
            terrain.close();terrain=nextTerrainMesh;
            generation++;status="已加载 · "+project.descriptor.getFileName()+" · "+program.stride+" 字节/顶点";
            watched=new LinkedHashMap<>(next.watched);glUseProgram(0);
        }catch(Exception e){
            Map<Path,String> retry=new LinkedHashMap<>();watched.keySet().forEach(p->retry.put(p,Project.stamp(p)));retry.put(requested,Project.stamp(requested));if(next!=null)retry.putAll(next.watched);
            if(requested.toString().endsWith(".preview.json"))try{JsonObject config=Project.read(requested);Path failedShader=requested.getParent().resolve(config.get("shader").getAsString()).normalize();retry.put(failedShader,Project.stamp(failedShader));}catch(Exception ignored){}
            watched=retry;
            if(nextGeometry!=null)retry.putAll(nextGeometry.watched);
            if(nextData!=null)retry.putAll(nextData.watched);
            if(compiledData!=null)compiledData.close();if(nextData!=null)nextData.close();
            if(compiledGeometry!=null)compiledGeometry.close();if(nextGeometry!=null)nextGeometry.close();if(nextGeometryMesh!=null)nextGeometryMesh.close();
            if(compiled!=null)compiled.close();if(loaded!=null)loaded.close();if(next!=null)next.close();
            if(nextEffectMesh!=null)nextEffectMesh.close();
            if(nextTerrainMesh!=null)nextTerrainMesh.close();
            if(nextSequence!=null)nextSequence.close();
            status="加载失败，保留上一版画面:\n"+e.getMessage();System.err.println(status);
            if(e instanceof IOException io)throw io;throw new IOException(status,e);
        }
    }
    private static float number(JsonObject object,String key,float fallback,float min,float max)throws IOException{float value=object.has(key)?object.get(key).getAsFloat():fallback;if(!Float.isFinite(value)||value<min||value>max)throw new IOException(key+" 必须在 "+min+" 到 "+max+" 之间");return value;}
    boolean changed(){return watched.entrySet().stream().anyMatch(e->!e.getValue().equals(Project.stamp(e.getKey())));}
    void resize(int w,int h){if(output!=null&&output.width==w&&output.height==h)return;if(output!=null){blocks.close();scene.close();output.close();}blocks=new Target(w,h);scene=new Target(w,h);output=new Target(w,h);}
    void render(int w,int h)throws IOException{
        customGpuMs=gpuTimersAvailable?0:-1;
        geometryGpuMs=gpuTimersAvailable?0:-1;
        proceduralGpuMs=gpuTimersAvailable?0:-1;proceduralGenerationCpuMs=0;proceduralUploadCpuMs=0;
        renderWidth=w;renderHeight=h;resolvePass=0;
        resize(w,h);glDisable(GL_FRAMEBUFFER_SRGB);glDisable(GL_SCISSOR_TEST);glColorMask(true,true,true,true);glDepthFunc(GL_LEQUAL);glFrontFace(GL_CCW);glCullFace(GL_BACK);
        float yr=(float)java.lang.Math.toRadians(yaw),pr=(float)java.lang.Math.toRadians(pitch);
        Vector3f eye=new Vector3f((float)(distance*java.lang.Math.cos(pr)*java.lang.Math.sin(yr)),(float)(distance*java.lang.Math.sin(pr))+1,(float)(distance*java.lang.Math.cos(pr)*java.lang.Math.cos(yr)));
        Matrix4f view=new Matrix4f().lookAt(eye,new Vector3f(0,1,0),new Vector3f(0,1,0));Matrix4f projection=new Matrix4f().perspective((float)java.lang.Math.toRadians(fov),(float)w/h,.05f,256);
        if(showBackground)blocks.clear();else blocks.clearTransparent();
        if(showBackground){boolean customSky=target.equals("sky")&&!proceduralOnly();draw(sky,customSky?program:background,new Matrix4f(view).m30(0).m31(0).m32(0),projection,new Matrix4f().scaling(100),eye,"@white",customSky);}
        if(showTerrain){
            if(target.equals("blocks")&&overlay&&!proceduralOnly())draw(terrain,baseline,view,projection,new Matrix4f(),eye,"minecraft:textures/block/stone_bricks.png",false);
            boolean customTerrain=target.equals("blocks")&&!proceduralOnly();
            draw(terrain,customTerrain?program:baseline,view,projection,new Matrix4f(),eye,"minecraft:textures/block/stone_bricks.png",customTerrain);
        }
        blocks.copyTo(scene);
        drawEntity(view,projection,eye);
        scene.copyTo(output);
        if(procedural.config.enabled()&&procedural.config.mode().equals("only")){
            // only 模式跳过用户 shader/sequence，保留工具自带场景和 vertex-color 绘制程序。
        }else if(sequence!=null)sequence.render(this,w,h,view,projection,eye,yr);
        else renderEffect(w,h,view,projection,eye,yr);
        if(procedural.config.enabled())renderProcedural(view,projection,eye);
        glDepthMask(true);glDisable(GL_BLEND);glUseProgram(0);
        int error=glGetError();if(error!=GL_NO_ERROR)throw new IOException("OpenGL 错误: 0x"+Integer.toHexString(error));
    }
    void renderEffect(int w,int h,Matrix4f view,Matrix4f projection,Vector3f eye,float yr)throws IOException{
        if(target.equals("quad")&&project!=null){
            boolean beforeEntities=Project.string(project.preview,"quadStage","after_entities").equals("before_entities");
            // 保留干净的 scene 附件；背景效果在输出中先画，实体随后覆盖，且不修改地形深度。
            if(beforeEntities)blocks.copyTo(output);
            Matrix4f model=new Matrix4f().translation(0,1.5f,0);
            JsonObject mesh=Project.object(project.preview,"mesh");
            if(Project.bool(mesh,"billboard",false)){
                if(Project.string(mesh,"billboardMode","spherical").equals("vertical"))model.rotateY(yr);
                else model.mul(new Matrix4f(view).m30(0).m31(0).m32(0).invert());
            }
            float s=project!=null&&project.preview.has("scale")?project.preview.get("scale").getAsFloat():1.5f;model.scale(s);
            for(Placement placement:placements)
                draw(effectPlane,program,view,projection,new Matrix4f().translation(placement.translation).mul(model),eye,"@checker",true,view,projection,placement.uniforms);
            if(beforeEntities)drawEntity(view,projection,eye);
        }
        if(target.equals("volume")&&project!=null){
            JsonObject mesh=Project.object(project.preview,"mesh");
            Matrix4f model=new Matrix4f().translation(0,1.5f,0).scale(
                number(mesh,"width",2,.001f,100)*.5f,number(mesh,"height",2,.001f,100)*.5f,number(mesh,"depth",2,.001f,100)*.5f);
            // scene 与 output 的附件独立；体积可以读取实体与方块深度。
            if(volumeScale<1){
                int lowWidth=Math.max(1,(int)Math.ceil(w*volumeScale)),lowHeight=Math.max(1,(int)Math.ceil(h*volumeScale));
                if(volumeColor==null||volumeColor.width!=lowWidth||volumeColor.height!=lowHeight){if(volumeColor!=null)volumeColor.close();volumeColor=new Target(lowWidth,lowHeight,true);}
                volumeColor.clearTransparent();
                renderWidth=lowWidth;renderHeight=lowHeight;
                draw(volume,program,view,projection,model,eye,"@checker",true);
                output.bind();renderWidth=w;renderHeight=h;resolvePass=1;
            }
            draw(volume,program,view,projection,model,eye,"@checker",true);
        }
        if(target.equals("screen")&&!proceduralOnly()){
            // 固定尺寸 RGBA32F 数据纹理，每帧预计算一次；共享主程序的参数、时间和相机绑定。
            if(dataProgram!=null){
                if(dataColor==null)dataColor=new Target(dataWidth,dataHeight,GL_RGBA32F);
                dataColor.clearTransparent();renderWidth=dataWidth;renderHeight=dataHeight;
                draw(plane,dataProgram,new Matrix4f(),new Matrix4f(),new Matrix4f(),eye,"@white",true,view,projection);
                output.bind();renderWidth=w;renderHeight=h;
            }
            // 全分辨率浮点附件先累计有限几何的线性亮度，由主程序统一调色。
            if(geometryProgram!=null){
                if(geometryColor==null||geometryColor.width!=w||geometryColor.height!=h){if(geometryColor!=null)geometryColor.close();geometryColor=new Target(w,h,true);}
                geometryColor.clearTransparent();
                draw(geometryMesh,geometryProgram,new Matrix4f(),new Matrix4f(),new Matrix4f(),eye,"@white",true,view,projection);
                output.bind();
            }
            resolvePass=volumeScale<1?0:-1;
            // screen 同样可先积分低分辨率云层，再由原分辨率阶段重建并绘制细节。
            if(volumeScale<1){
                int lowWidth=Math.max(1,(int)Math.ceil(w*volumeScale)),lowHeight=Math.max(1,(int)Math.ceil(h*volumeScale));
                if(volumeColor==null||volumeColor.width!=lowWidth||volumeColor.height!=lowHeight){if(volumeColor!=null)volumeColor.close();volumeColor=new Target(lowWidth,lowHeight,true);}
                volumeColor.clearTransparent();renderWidth=lowWidth;renderHeight=lowHeight;
                draw(plane,program,new Matrix4f(),new Matrix4f(),new Matrix4f(),eye,"@checker",true,view,projection);
                output.bind();renderWidth=w;renderHeight=h;resolvePass=1;
            }
            draw(plane,program,new Matrix4f(),new Matrix4f(),new Matrix4f(),eye,"@checker",true,view,projection);
        }
        glDepthMask(true);glDisable(GL_BLEND);glUseProgram(0);
        int error=glGetError();if(error!=GL_NO_ERROR)throw new IOException("OpenGL 错误: 0x"+Integer.toHexString(error));
    }
    private void drawEntity(Matrix4f view,Matrix4f projection,Vector3f eye)throws IOException{
        if(showEntity)try(Mesh actor=Mesh.entity(seconds,entity)){
            String skin=entity.equals("creeper")?"minecraft:textures/entity/creeper/creeper.png":"minecraft:textures/entity/zombie/zombie.png";
            boolean custom=target.equals("entity")&&!proceduralOnly();
            if(custom&&overlay)draw(actor,baseline,view,projection,new Matrix4f(),eye,skin,false);
            draw(actor,custom?program:baseline,view,projection,new Matrix4f(),eye,skin,custom);
        }
    }
    private boolean proceduralOnly(){return procedural.config.enabled()&&procedural.config.mode().equals("only");}
    private void renderProcedural(Matrix4f view,Matrix4f projection,Vector3f eye)throws IOException{
        proceduralGenerationCpuMs=procedural.generate(proceduralMesh,seconds);
        if(proceduralMesh.vertices.isEmpty())return;
        output.bind();enable(GL_DEPTH_TEST,true);glDepthMask(false);enable(GL_CULL_FACE,false);
        baseline.use();baseline.applyBlend();glEnable(GL_BLEND);glBlendEquation(GL_FUNC_ADD);glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
        baseline.matrix("ModelViewMat",new Matrix4f(view).mul(new Matrix4f().translation(0,1.5f,0)));baseline.matrix("ProjMat",projection);
        baseline.set("ColorModulator",1,1,1,1);baseline.set("Tint",1,1,1);baseline.set("Pulse",0);baseline.set("Time",(float)seconds);
        Vector3f light0=new Vector3f(.2f,1,-.7f).normalize(),light1=new Vector3f(-.2f,1,.7f).normalize();
        baseline.set("Light0_Direction",light0.x,light0.y,light0.z);baseline.set("Light1_Direction",light1.x,light1.y,light1.z);
        int unit=0;
        for(var sampler:baseline.samplers.entrySet()){
            if(sampler.getValue()<0)continue;
            String key=switch(sampler.getKey()){case "Sampler0"->"@white";case "Sampler1"->"@overlay";case "Sampler2"->"@lightmap";default->"@white";};
            glActiveTexture(GL_TEXTURE0+unit);glBindTexture(GL_TEXTURE_2D,baseTextures.get(baseline.project,key));glUniform1i(sampler.getValue(),unit++);
        }
        long uploadStart=System.nanoTime();proceduralMesh.prepare(baseline);proceduralUploadCpuMs=(System.nanoTime()-uploadStart)/1_000_000.0;
        if(measureGpu&&gpuTimersAvailable){
            int query=glGenQueries();try{glBeginQuery(GL_TIME_ELAPSED,query);try{proceduralMesh.drawPrepared(proceduralMesh.vertices.size());}finally{glEndQuery(GL_TIME_ELAPSED);}proceduralGpuMs=glGetQueryObjectui64(query,GL_QUERY_RESULT)/1_000_000.0;}finally{glDeleteQueries(query);}
        }else proceduralMesh.drawPrepared(proceduralMesh.vertices.size());
        glActiveTexture(GL_TEXTURE0);
    }
    private void draw(Mesh mesh,ShaderProgram shader,Matrix4f view,Matrix4f projection,Matrix4f model,Vector3f eye,String surface,boolean custom)throws IOException{draw(mesh,shader,view,projection,model,eye,surface,custom,view,projection);}
    private void draw(Mesh mesh,ShaderProgram shader,Matrix4f view,Matrix4f projection,Matrix4f model,Vector3f eye,String surface,boolean custom,Matrix4f sceneView,Matrix4f sceneProjection)throws IOException{
        draw(mesh,shader,view,projection,model,eye,surface,custom,sceneView,sceneProjection,null);
    }
    private void draw(Mesh mesh,ShaderProgram shader,Matrix4f view,Matrix4f projection,Matrix4f model,Vector3f eye,String surface,boolean custom,Matrix4f sceneView,Matrix4f sceneProjection,JsonObject instanceOverrides)throws IOException{
        if(shader==null)return;
        boolean isSky=mesh==sky;
        boolean geometry=shader==geometryProgram;
        boolean shared=geometry||shader==dataProgram;
        enable(GL_DEPTH_TEST,shared?false:custom?depthTest:!isSky);glDepthMask(shared?false:custom?depthWrite:!isSky);enable(GL_CULL_FACE,shared?false:custom?cull:!isSky);
        shader.use();shader.applyBlend();
        // 缩小积分 pass 写入一份完整的预乘颜色与覆盖率，不能沿用最终合成的 alpha 保留混合。
        if(custom&&!shared&&volumeScale<1&&resolvePass==0)glDisable(GL_BLEND);
        if(shared)for(var uniform:program.uniforms.values())if(shader.uniforms.containsKey(uniform.name()))shader.set(uniform.name(),uniform.defaults());
        shader.matrix("ModelViewMat",new Matrix4f(view).mul(model));shader.matrix("ProjMat",projection);shader.matrix("TextureMat",new Matrix4f());shader.matrix("EffectLocalMat",new Matrix4f());
        shader.matrix("InvProjMat",new Matrix4f(projection).invert());
        shader.set("IViewRotMat",new Matrix3f(sceneView).invert().get(new float[9]));
        shader.set("ColorModulator",1,1,1,1);shader.set("FogStart",128);shader.set("FogEnd",256);shader.set("FogColor",.035f,.05f,.08f,1);shader.set("FogShape",0);
        shader.set("GameTime",(float)((seconds*20%24000)/24000));shader.set("ScreenSize",output.width,output.height);shader.set("ChunkOffset",0,0,0);shader.set("LineWidth",1);shader.set("GlintAlpha",1);
        Vector3f light0=new Vector3f(.2f,1,-.7f).normalize(),light1=new Vector3f(-.2f,1,.7f).normalize();shader.set("Light0_Direction",light0.x,light0.y,light0.z);shader.set("Light1_Direction",light1.x,light1.y,light1.z);
        if(custom){
            applySharedOverrides(shader,Project.object(project.preview,"uniforms"),shared);
            for(var e:Project.object(project.preview,"bindings").entrySet())if(!shared||shader.uniforms.containsKey(e.getKey()))bind(shader,e.getKey(),e.getValue(),sceneView,sceneProjection,eye);
            applySharedOverrides(shader,overrides,shared);
            if(instanceOverrides!=null)shader.overrides(instanceOverrides);
        }
        if(custom){shader.set("RenderSize",renderWidth,renderHeight);shader.set("ResolvePass",resolvePass);}
        Textures pool=custom?textures:baseTextures;Project source=shared?project:shader.project;
        int unit=0;
        for(var sampler:shader.samplers.entrySet()){
            if(sampler.getValue()<0)continue;
            String texture=custom?textureSource(project,sampler.getKey()):defaultTexture(sampler.getKey());
            int textureId=switch(texture){case "@surface"->pool.optional(source,surface);case "@scene_depth"->scene.depth;case "@block_depth"->blocks.depth;case "@scene_color"->scene.color;case "@geometry_color"->geometryColor.color;case "@data_color"->dataColor.color;case "@volume_color"->resolvePass==1?volumeColor.color:pool.get(source,"@white");default->pool.get(source,texture);};
            if(custom&&!Set.of("screen","volume").contains(target)&&(texture.equals("@scene_depth")||texture.equals("@block_depth")||texture.equals("@scene_color")))throw new IOException("采样场景输入需要 screen / volume 模式");
            glActiveTexture(GL_TEXTURE0+unit);glBindTexture(GL_TEXTURE_2D,textureId);glUniform1i(sampler.getValue(),unit++);
        }
        // 隐藏调试模式记录实际 GPU draw 时间，不把截图编码和 HTTP 耗时算进效果成本。
        int vertexCount=mesh.vertices.size();
        if(geometry){
            int[] instances=new int[1];glGetUniformiv(shader.id,shader.uniforms.get("InstanceCount").location(),instances);
            vertexCount=(int)Math.min(vertexCount,(long)Math.max(0,instances[0])*geometryQuadsPerInstance*6);
        }
        if(custom&&measureGpu&&gpuTimersAvailable){
            // 顶点打包和上传在查询外完成，避免 GPU 查询把等待 Java 准备数据的时间算作着色成本。
            mesh.prepare(shader);
            int query=glGenQueries();
            try{glBeginQuery(GL_TIME_ELAPSED,query);try{mesh.drawPrepared(vertexCount);}finally{glEndQuery(GL_TIME_ELAPSED);}
                double elapsed=glGetQueryObjectui64(query,GL_QUERY_RESULT)/1_000_000.0;
                customGpuMs+=elapsed;if(geometry)geometryGpuMs+=elapsed;
            }finally{glDeleteQueries(query);}
        }else mesh.draw(shader,vertexCount);
        glActiveTexture(GL_TEXTURE0);
    }
    private static void applySharedOverrides(ShaderProgram shader,JsonObject values,boolean filter)throws IOException{
        if(!filter){shader.overrides(values);return;}
        JsonObject shared=new JsonObject();for(var entry:values.entrySet())if(shader.uniforms.containsKey(entry.getKey()))shared.add(entry.getKey(),entry.getValue());shader.overrides(shared);
    }
    private static String defaultTexture(String name)throws IOException{return switch(name){case "Sampler0"->"@surface";case "Sampler1"->"@overlay";case "Sampler2"->"@lightmap";case "DepthSampler"->"@scene_depth";case "BlockDepthSampler"->"@block_depth";default->throw new IOException("请在 textures 中绑定 sampler: "+name);};}
    private static String textureSource(Project p,String name)throws IOException{JsonObject textures=Project.object(p.preview,"textures");return textures.has(name)?textures.get(name).getAsString():defaultTexture(name);}
    private static String bindingSource(JsonElement value){return value.isJsonObject()?value.getAsJsonObject().get("source").getAsString():value.getAsString();}
    private static void validateBinding(ShaderProgram s,String name,JsonElement value)throws IOException{
        var u=s.uniforms.get(name);if(u==null)throw new IOException("binding 未在 JSON 声明: "+name);
        String source=bindingSource(value);int count=switch(source){case "seconds","ticks","game_time"->1;case "camera_position","camera_relative"->3;case "view_projection","inverse_view_projection","inverse_view_projection_rotation"->16;default->throw new IOException("未知 binding source: "+source);};
        if(u.count()!=count||!u.type().equals(count==16?"matrix4x4":"float"))throw new IOException("binding 类型不匹配: "+name);
        if(value.isJsonObject())for(String key:List.of("scale","offset"))if(value.getAsJsonObject().has(key)&&!Float.isFinite(value.getAsJsonObject().get(key).getAsFloat()))throw new IOException("binding 参数非有限值");
        if(source.equals("camera_relative")){if(!value.isJsonObject()||!value.getAsJsonObject().has("value"))throw new IOException("camera_relative 需要 value 世界坐标");ShaderProgram.values(value.getAsJsonObject().get("value"),3);}
    }
    private void bind(ShaderProgram s,String name,JsonElement value,Matrix4f view,Matrix4f projection,Vector3f eye){
        String source=bindingSource(value);
        switch(source){
            case "view_projection"->s.matrix(name,new Matrix4f(projection).mul(view));
            case "inverse_view_projection"->s.matrix(name,new Matrix4f(projection).mul(view).invert());
            case "inverse_view_projection_rotation"->s.matrix(name,new Matrix4f(projection).mul(new Matrix4f(view).m30(0).m31(0).m32(0)).invert());
            case "camera_position"->s.set(name,eye.x,eye.y,eye.z);
            case "camera_relative"->{JsonArray a=value.getAsJsonObject().getAsJsonArray("value");s.set(name,a.get(0).getAsFloat()-eye.x,a.get(1).getAsFloat()-eye.y,a.get(2).getAsFloat()-eye.z);}
            default->{double time=source.equals("ticks")?seconds*20:source.equals("game_time")?(seconds*20%24000)/24000:seconds;if(value.isJsonObject()){JsonObject v=value.getAsJsonObject();time=time*(v.has("scale")?v.get("scale").getAsDouble():1)+(v.has("offset")?v.get("offset").getAsDouble():0);}s.set(name,(float)time);}
        }
    }
    void override(String name,String json)throws IOException{if(program==null)throw new IOException("请先打开 shader");var u=program.uniforms.get(name);if(u==null)throw new IOException("未知 uniform");JsonElement value=JsonParser.parseString(json);ShaderProgram.values(value,u.count());overrides.add(name,value);}
    static void enable(int state,boolean enabled){if(enabled)glEnable(state);else glDisable(state);}
    @Override public void close(){if(sequence!=null)sequence.close();if(dataProgram!=null)dataProgram.close();if(dataProject!=null)dataProject.close();if(dataColor!=null)dataColor.close();if(geometryProgram!=null)geometryProgram.close();if(geometryProject!=null)geometryProject.close();if(geometryMesh!=null)geometryMesh.close();if(geometryColor!=null)geometryColor.close();if(program!=null)program.close();if(project!=null)project.close();if(textures!=null)textures.close();if(volumeColor!=null)volumeColor.close();baseline.close();baseline.project.close();background.close();background.project.close();baseTextures.close();terrain.close();plane.close();effectPlane.close();sky.close();volume.close();proceduralMesh.close();if(output!=null){blocks.close();scene.close();output.close();}}
}
