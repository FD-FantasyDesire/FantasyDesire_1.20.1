#version 150
in vec3 Position;
in vec2 UV0;
out vec2 texCoord;
uniform mat4 InverseViewProjection;
uniform vec3 Source0, Source1, Source2, Source3, Source4, Source5, Source6;
uniform vec3 Entry0, Entry1, Entry2, Entry3, Entry4, Entry5, Entry6;
uniform vec3 Source,Target;
uniform float EffectScale;
uniform int RainbowActive;
uniform vec4 Target0, Target1, Target2, Target3, Target4, Target5, Target6;
uniform vec4 Meeting0, Meeting1, Meeting2, Meeting3, Meeting4, Meeting5, Meeting6;
flat out vec4 Bounds0, Bounds1, Bounds2, Bounds3, Bounds4, Bounds5, Bounds6, RainbowBounds;
// 每顶点只投影一次保守包围盒；片元在昂贵解析发光之前排除空屏区域。
// 遇到近裁面退回全屏，保留进入光路内部和第一人称的完整显示。
vec4 bounds(mat4 vp,vec3 a,vec3 b,float padding) {
    vec3 lo=min(a,b)-padding,hi=max(a,b)+padding;
    vec2 minimum=vec2(1),maximum=vec2(0);
    for(int i=0;i<8;i++) {
        vec3 p=vec3((i&1)==0?lo.x:hi.x,(i&2)==0?lo.y:hi.y,(i&4)==0?lo.z:hi.z);
        vec4 clip=vp*vec4(p,1);
        if(clip.w<.001||clip.z<-clip.w)return vec4(0,0,1,1);
        vec2 uv=clip.xy/clip.w*.5+.5;
        minimum=min(minimum,uv);maximum=max(maximum,uv);
    }
    return vec4(minimum-vec2(.018),maximum+vec2(.018));
}
vec4 slotBounds(mat4 vp,vec3 source,vec3 entry,vec4 target,vec4 meeting,int slot) {
    vec4 result=bounds(vp,source,entry,.95);
    int mask=int(meeting.w+.5);
    if(target.w>.5&&mask!=0&&(mask&((1<<slot)-1))==0) {
        vec4 trunk=bounds(vp,meeting.xyz,target.xyz,2.4);
        result=vec4(min(result.xy,trunk.xy),max(result.zw,trunk.zw));
    }
    return result;
}
void main() {
    texCoord=UV0; gl_Position=vec4(Position.xy,0.0,1.0);
    mat4 vp=inverse(InverseViewProjection);
    RainbowBounds=RainbowActive!=0?bounds(vp,Source,Target,12.0*clamp(EffectScale,.25,3.0)):vec4(1,1,0,0);
    Bounds0=slotBounds(vp,Source0,Entry0,Target0,Meeting0,0);
    Bounds1=slotBounds(vp,Source1,Entry1,Target1,Meeting1,1);
    Bounds2=slotBounds(vp,Source2,Entry2,Target2,Meeting2,2);
    Bounds3=slotBounds(vp,Source3,Entry3,Target3,Meeting3,3);
    Bounds4=slotBounds(vp,Source4,Entry4,Target4,Meeting4,4);
    Bounds5=slotBounds(vp,Source5,Entry5,Target5,Meeting5,5);
    Bounds6=slotBounds(vp,Source6,Entry6,Target6,Meeting6,6);
}
