#version 150
// 一次源冲击的 60 Hz 轨迹；位置为局部格，LayerAge 为经寿命缩放后的源秒数。
in vec3 Position;
in vec4 Color;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D TrackTex;
uniform float LayerAge;
uniform float Stride;
uniform float RenderMode;
uniform float LengthScale;
uniform float VelocityScale;
uniform vec3 Pivot;
uniform vec3 CenterPoint; // 相机相对世界坐标；仅此处添加一次。
uniform float EffectScale;
uniform int LayerKind; // 0 闪光、1/2 方块碎片、3 水平环、4 Tech 球壳、5 Arcane 球壳、6 Arcane 子粒子。
uniform vec4 Variation; // 水平角、旋转正反、种子低/高 16 位。
out vec2 uv;
out vec3 normalView;
out vec3 viewPosition;
out vec3 worldPosition;
out vec4 particleColor;
out vec4 customData;
flat out float alive;
vec2 pairAt(int id,int frame,int row) {
    vec4 b=round(texelFetch(TrackTex,ivec2(id,frame*11+row),0)*255.0);
    return vec2(b.r*256.0+b.g,b.b*256.0+b.a)/65535.0*64.0-32.0;
}
vec2 pair(int id,int row) {
    float f=clamp(LayerAge*60.0,0.0,192.0);
    int a=int(floor(f)),b=min(a+1,192);
    return mix(pairAt(id,a,row),pairAt(id,b,row),fract(f));
}
mat3 euler(vec3 a) {
    vec3 c=cos(a),s=sin(a);
    mat3 rx=mat3(1,0,0,0,c.x,s.x,0,-s.x,c.x);
    mat3 ry=mat3(c.y,0,-s.y,0,1,0,s.y,0,c.y);
    mat3 rz=mat3(c.z,s.z,0,-s.z,c.z,0,0,0,1);
    return ry*rx*rz;
}
vec3 yawTurn(vec3 p,float a) {
    float c=cos(a),s=sin(a);
    return vec3(c*p.x+s*p.z,p.y,-s*p.x+c*p.z);
}
uint scramble(uint v) {
    v^=v>>16u;v*=0x7feb352du;v^=v>>15u;v*=0x846ca68bu;return v^(v>>16u);
}
float randomAt(uint seed,uint stream) {
    return float(scramble(seed+stream*0x9e3779b9u)&0x00ffffffu)/16777216.0;
}
void main() {
    int id=gl_VertexID/max(int(round(Stride)),1);
    vec2 p0=pair(id,0),p1=pair(id,1),s0=pair(id,2),s1=pair(id,3);
    vec3 center=vec3(p0,p1.x),size=vec3(s0,s1.x);
    vec3 rotation=vec3(pair(id,4),pair(id,5).x);
    // 消除定点纹理对源零中心的半量化偏移。
    if(dot(center,center)<0.000001)center=vec3(0);
    float yaw=Variation.x;
    if(LayerKind==1||LayerKind==2) {
        uint seed=uint(Variation.z)|(uint(Variation.w)<<16u);
        seed=scramble(seed^uint(id+1)^uint(LayerKind)*0x85ebca6bu);
        yaw+=randomAt(seed,1u)*6.28318530718;
        center.xz*=mix(0.85,1.0,randomAt(seed,2u));
        float spin=randomAt(seed,3u)<0.5?-1.0:1.0;
        rotation.z=rotation.z*spin+randomAt(seed,4u)*6.28318530718+spin*LayerAge*1.2;
    } else if(LayerKind==4)yaw+=Variation.y*LayerAge*1.25;
    vec3 velocity=vec3(0);
    if(RenderMode>0.5 && RenderMode<1.5)velocity=yawTurn(vec3(pair(id,9),pair(id,10).x),yaw);
    center=yawTurn(center,yaw);
    customData=vec4(pair(id,6),pair(id,7));
    float f=clamp(LayerAge*60.0,0.0,192.0);
    particleColor=mix(texelFetch(TrackTex,ivec2(id,int(floor(f))*11+8),0),
                      texelFetch(TrackTex,ivec2(id,min(int(floor(f))+1,192)*11+8),0),fract(f));
    alive=step(0.5,p1.y);
    uv=UV0;
    // Unity 拉伸粒子的纹理横轴与速度同向，四边形本地长轴为 Y。
    if(RenderMode>0.5 && RenderMode<1.5)uv=vec2(1.0-UV0.y,UV0.x);
    vec4 view;
    normalView=vec3(0,0,1);
    if(RenderMode>3.5) {
        vec3 p=(Position-Pivot)*size;
        // 环源网格在 XY 平面；精确转到 XZ 后只改变平面内旋转，禁止附加倾斜。
        if(LayerKind==3)p=euler(vec3(1.57079632679,0,rotation.z*Variation.y))*p;
        if(LayerKind==5) {
            mat3 basis=euler(rotation);
            vec3 n=basis*((Position-Pivot)/max(size,vec3(0.001)));
            normalView=mat3(ModelViewMat)*yawTurn(n,yaw);
            p=basis*p;
        }
        p=yawTurn(p,yaw);
        worldPosition=CenterPoint+(center+p)*EffectScale;
        view=ModelViewMat*vec4(worldPosition,1);
    } else {
        worldPosition=CenterPoint+center*EffectScale;
        view=ModelViewMat*vec4(worldPosition,1);
        vec2 q=Position.xy*0.5;
        vec2 axis=vec2(-sin(rotation.z),cos(rotation.z));
        float height=size.y;
        if(RenderMode>0.5 && RenderMode<1.5) {
            vec2 v=(mat3(ModelViewMat)*velocity).xy;
            if(dot(v,v)>1e-8)axis=normalize(v);
            height=size.x*LengthScale+VelocityScale*length(velocity);
        }
        vec2 side=vec2(axis.y,-axis.x);
        view.xy+=(side*q.x*size.x+axis*q.y*height)*EffectScale;
    }
    viewPosition=view.xyz;
    gl_Position=ProjMat*view;
    if(alive<0.5)gl_Position=vec4(2,2,2,1);
}
