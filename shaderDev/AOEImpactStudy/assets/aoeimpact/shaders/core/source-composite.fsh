#version 150
// 源 Volume：Bloom threshold=0.9 / intensity=2 / scatter=0.7，ACES。
// 此处以有限 Gaussian 核模拟 Bloom，不等同 URP 的 mip pyramid 实现。
uniform sampler2D SceneColor;
uniform vec2 ScreenSize;
uniform mat4 InverseCamera;
uniform vec3 Eye;
uniform float BloomIntensity; // 默认 2；Tech 在独立 preview 中校准为 0.6。
in vec2 uv;
out vec4 fragColor;
vec3 bright(vec2 p){vec3 c=texture(SceneColor,p).rgb;return c*max(0.0,max(max(c.r,c.g),c.b)-0.9)/max(0.0001,max(max(c.r,c.g),c.b));}
vec3 aces(vec3 c){return clamp((c*(2.51*c+0.03))/(c*(2.43*c+0.59)+0.14),0.0,1.0);}
vec3 srgb(vec3 c){return mix(12.92*c,1.055*pow(max(c,vec3(0)),vec3(1.0/2.4))-0.055,step(vec3(0.0031308),c));}
void main(){
    vec4 scene=texture(SceneColor,uv);
    vec3 bloom=vec3(0);
    float weightSum=0.0;
    for(int y=-5;y<=5;y++)for(int x=-5;x<=5;x++){
        float weight=exp(-float(x*x+y*y)/12.5);
        bloom+=bright(uv+vec2(x,y)/ScreenSize)*weight;
        weightSum+=weight;
    }
    bloom/=weightSum;
    // 预览环境独立于效果寿命：结束帧仍保留无限灰色地面。
    vec4 rayView=InverseCamera*vec4(uv*2.0-1.0,1.0,1.0);
    vec3 ray=normalize(rayView.xyz/rayView.w);
    vec3 environment=vec3(ray.y<0.0&&Eye.y>0.0?0.14:0.025);
    vec3 base=scene.rgb+environment*(1.0-scene.a);
    fragColor=vec4(srgb(aces(base+bloom*BloomIntensity)),1);
}
