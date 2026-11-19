package lab;

import com.google.gson.JsonObject;

/** ShaderLab 内置顶点色网格预览；它不加载作品 shader，但仍由宿主通用 shader 执行绘制。 */
final class ProceduralEffect {
    record Config(boolean enabled,String mode,String shape,String color,float alpha,float radius,
                  double lifetime,double startTime,int seed,int segments,int instances) { }

    Config config=new Config(false,"only","ring","43D9D0",.8f,2,1,0,1,64,1);

    double generate(Mesh mesh,double time){
        long start=System.nanoTime();
        Config c=config;
        if(!c.enabled())mesh.vertices.clear();
        else{
            float progress=(float)((time-c.startTime())/c.lifetime());
            int color=(Math.round(c.alpha()*255)<<24)|Integer.parseInt(c.color(),16);
            mesh.procedural(c.shape(),progress,c.radius(),c.segments(),color,c.seed(),c.instances());
        }
        return (System.nanoTime()-start)/1_000_000.0;
    }

    JsonObject status(double generationCpuMs,double uploadCpuMs,double gpuMs,int vertices){
        Config c=config;JsonObject result=new JsonObject();
        result.addProperty("enabled",c.enabled());result.addProperty("mode",c.mode());
        result.addProperty("shape",c.shape());result.addProperty("color",c.color());
        result.addProperty("alpha",c.alpha());result.addProperty("radius",c.radius());
        result.addProperty("lifetime",c.lifetime());result.addProperty("startTime",c.startTime());
        result.addProperty("seed",c.seed());result.addProperty("segments",c.segments());
        result.addProperty("instances",c.instances());result.addProperty("vertices",vertices);
        result.addProperty("generationCpuMs",generationCpuMs);result.addProperty("uploadCpuMs",uploadCpuMs);
        result.addProperty("gpuDrawMs",gpuMs<0?null:gpuMs);
        result.addProperty("customShaderRequired",false);
        result.addProperty("builtinShaderUsed",true);
        return result;
    }
}
