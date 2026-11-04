#version 150
in vec3 Position;
in vec2 UV0;
out vec2 texCoord;
uniform mat4 InverseViewProjection;
uniform vec3 Source0, Source1, Source2, Source3, Source4, Source5, Source6;
uniform vec3 Entry0, Entry1, Entry2, Entry3, Entry4, Entry5, Entry6;
uniform vec4 Convergence;
uniform vec3 TrunkEnd;
flat out vec4 Bounds0, Bounds1, Bounds2, Bounds3, Bounds4, Bounds5, Bounds6, TrunkBounds;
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
void main() {
    texCoord=UV0; gl_Position=vec4(Position.xy,0.0,1.0);
    mat4 vp=inverse(InverseViewProjection);
    Bounds0=bounds(vp,Source0,Entry0,.95);Bounds1=bounds(vp,Source1,Entry1,.95);
    Bounds2=bounds(vp,Source2,Entry2,.95);Bounds3=bounds(vp,Source3,Entry3,.95);
    Bounds4=bounds(vp,Source4,Entry4,.95);Bounds5=bounds(vp,Source5,Entry5,.95);
    Bounds6=bounds(vp,Source6,Entry6,.95);
    TrunkBounds=bounds(vp,Convergence.xyz,TrunkEnd,1.4);
}
