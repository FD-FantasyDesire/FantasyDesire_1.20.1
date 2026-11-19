#version 150
// 源粒子按 60 Hz 烘焙；位置/尺寸/旋转/CustomData 为 16 位定点，帧间线性重建。
in vec3 Position;
in vec2 UV0;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D TrackTex;
uniform sampler2D TrailTex;
uniform float LayerAge;
uniform float Stride;
uniform float RenderMode;
uniform float Alignment;
uniform float LengthScale;
uniform float VelocityScale;
uniform float TrailLifetime;
uniform vec3 Pivot;
uniform vec2 Tiles;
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
mat3 along(vec3 direction) {
    vec3 z=normalize(direction+vec3(0.000001,0.0,0.0));
    vec3 x=normalize(cross(abs(z.y)>0.99?vec3(0,0,1):vec3(0,1,0),z));
    return mat3(x,cross(z,x),z);
}
void main() {
    int copy=int(float(gl_VertexID)/Stride);
    int id=RenderMode>8.5?copy/12:copy;
    vec2 p0=pair(id,0),p1=pair(id,1),s0=pair(id,2),s1=pair(id,3);
    vec3 center=vec3(p0,p1.x),size=vec3(s0,s1.x);
    vec3 rotation=vec3(pair(id,4),pair(id,5).x);
    vec3 velocity=vec3(pair(id,9),pair(id,10).x);
    customData=vec4(pair(id,6),pair(id,7));
    float f=clamp(LayerAge*60.0,0.0,192.0);
    particleColor=mix(texelFetch(TrackTex,ivec2(id,int(floor(f))*11+8),0),
                      texelFetch(TrackTex,ivec2(id,min(int(floor(f))+1,192)*11+8),0),fract(f));
    alive=step(0.5,p1.y);
    vec3 p=Position;
    vec3 n=Normal;
    vec4 view;
    // 源 UV 保持原向；PNG 行序差异只在片元采样边界处理。
    uv=UV0;
    // Unity Stretched Billboard 的纹理横轴沿速度；本地几何长轴为 Y。
    if(RenderMode>0.5&&RenderMode<1.5)uv=vec2(1.0-uv.y,uv.x);
    if(Tiles.x*Tiles.y>1.5) {
        float frame=mod(floor(max(0.0,s1.y)),Tiles.x*Tiles.y);
        uv=(uv+vec2(mod(frame,Tiles.x),Tiles.y-1.0-floor(frame/Tiles.x)))/Tiles;
    }
    if(RenderMode>8.5) {
        // TrailModule: 源寿命倍数换算为秒，12 段，源宽度曲线 1 -> 0。
        float u=(float(copy%12)+UV0.y)/12.0;
        vec4 head=ModelViewMat*vec4(center-vec3(0,1.5,0),1);
        vec3 v=mat3(ModelViewMat)*velocity;
        vec2 side=normalize(vec2(-v.y,v.x)+vec2(0.000001,0));
        float history=min(TrailLifetime,pair(id,5).y);
        view=head-vec4(v*history*u,0);
        view.xy+=side*(UV0.x-0.5)*(1.0-u);
        particleColor*=texture(TrailTex,vec2(u,0.5));
        uv=vec2(u,UV0.x);
        n=vec3(0,0,1);
        worldPosition=center-velocity*history*u;
    } else if(RenderMode>3.5) {
        mat3 basis=euler(rotation);
        if(Alignment>3.5)basis=along(velocity)*basis;
        p=basis*((p-Pivot)*size);
        n=basis*normalize(Normal/max(size,vec3(0.001)));
        worldPosition=center+p;
        view=ModelViewMat*vec4(worldPosition-vec3(0,1.5,0),1);
        n=mat3(ModelViewMat)*n;
    } else {
        view=ModelViewMat*vec4(center-vec3(0,1.5,0),1);
        vec2 q=Position.xy*0.5;
        vec2 axis=vec2(-sin(rotation.z),cos(rotation.z));
        float h=size.y;
        if(RenderMode>0.5) {
            vec3 v=mat3(ModelViewMat)*velocity;
            axis=normalize(v.xy+vec2(0.000001,0));
            h=size.x*LengthScale+VelocityScale*length(velocity);
        }
        vec2 side=vec2(axis.y,-axis.x);
        view.xy+=side*q.x*size.x+axis*q.y*h;
        worldPosition=center;
        n=vec3(0,0,1);
    }
    normalView=normalize(n);
    viewPosition=view.xyz;
    gl_Position=ProjMat*view;
    if(alive<0.5)gl_Position=vec4(2,2,2,1);
}
