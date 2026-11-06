#version 150
#moj_import <fantasydesire:fd_rainbow_beam.glsl>
#moj_import <fantasydesire:fd_rainbow_common.glsl>
#moj_import <fantasydesire:fd_rainbow_impact.glsl>
uniform sampler2D GeometrySampler;
uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform int RainbowActive;
uniform int GeometryEnabled;
uniform sampler2D DepthSampler;
uniform mat4 InverseViewProjection;
uniform vec3 CameraPosition;
// Age、Time 均为游戏秒；生命周期与表面流动分别上传。
uniform float Age;
uniform float Time;
uniform float Duration;
uniform float Focus;
uniform float PrismScale;
uniform vec4 Target0;
uniform vec4 Target1;
uniform vec4 Target2;
uniform vec4 Target3;
uniform vec4 Target4;
uniform vec4 Target5;
uniform vec4 Target6;
uniform vec4 Meeting0;
uniform vec4 Meeting1;
uniform vec4 Meeting2;
uniform vec4 Meeting3;
uniform vec4 Meeting4;
uniform vec4 Meeting5;
uniform vec4 Meeting6;
uniform vec3 Entry0;
uniform vec3 Entry1;
uniform vec3 Entry2;
uniform vec3 Entry3;
uniform vec3 Entry4;
uniform vec3 Entry5;
uniform vec3 Entry6;
uniform vec3 Source0;
uniform vec3 Source1;
uniform vec3 Source2;
uniform vec3 Source3;
uniform vec3 Source4;
uniform vec3 Source5;
uniform vec3 Source6;
uniform vec3 Normal0;
uniform vec3 Normal1;
uniform vec3 Normal2;
uniform vec3 Normal3;
uniform vec3 Normal4;
uniform vec3 Normal5;
uniform vec3 Normal6;
in vec2 texCoord;
flat in vec4 Bounds0, Bounds1, Bounds2, Bounds3, Bounds4, Bounds5, Bounds6, RainbowBounds;
out vec4 fragColor;
bool covers(vec4 bounds) { return all(greaterThanEqual(texCoord,bounds.xy))&&all(lessThanEqual(texCoord,bounds.zw)); }
vec4 slotBounds(int i) {
    if(i==0)return Bounds0;if(i==1)return Bounds1;if(i==2)return Bounds2;
    if(i==3)return Bounds3;if(i==4)return Bounds4;if(i==5)return Bounds5;return Bounds6;
}

vec3 color(int i) {
    if(i==0)return vec3(1.0,.10,.075);
    if(i==1)return vec3(1.0,.48,.06);
    if(i==2)return vec3(1.0,.90,.16);
    if(i==3)return vec3(.18,1.0,.32);
    if(i==4)return vec3(.12,.72,1.0);
    if(i==5)return vec3(.35,.22,1.0);
    return vec3(.86,.12,1.0);
}
vec4 endpoint(int i) {
    if(i==0)return Target0;if(i==1)return Target1;if(i==2)return Target2;
    if(i==3)return Target3;if(i==4)return Target4;if(i==5)return Target5;return Target6;
}
vec3 source(int i) {
    if(i==0)return Source0;if(i==1)return Source1;if(i==2)return Source2;
    if(i==3)return Source3;if(i==4)return Source4;if(i==5)return Source5;return Source6;
}
vec3 entry(int i) {
    if(i==0)return Entry0;if(i==1)return Entry1;if(i==2)return Entry2;
    if(i==3)return Entry3;if(i==4)return Entry4;if(i==5)return Entry5;return Entry6;
}
vec3 prismNormal(int i) {
    if(i==0)return Normal0;if(i==1)return Normal1;if(i==2)return Normal2;
    if(i==3)return Normal3;if(i==4)return Normal4;if(i==5)return Normal5;return Normal6;
}
vec3 unproject(float depth) {
    vec4 p=InverseViewProjection*vec4(texCoord*2.0-1.0,depth*2.0-1.0,1.0);
    return p.xyz/(abs(p.w)<.000001?(p.w<0.0?-.000001:.000001):p.w);
}
vec4 meeting(int i) {
    if(i==0)return Meeting0;if(i==1)return Meeting1;if(i==2)return Meeting2;
    if(i==3)return Meeting3;if(i==4)return Meeting4;if(i==5)return Meeting5;return Meeting6;
}
// mask 是实际抵达同一交点的颜色槽位；同一公共束只由最低有效槽绘制。
vec3 mixedColor(int mask, out float count) {
    vec3 sum=vec3(0);count=0.0;
    for(int j=0;j<7;j++)if((mask&(1<<j))!=0){sum+=color(j);count+=1.0;}
    vec3 mean=sum/max(count,1.0);
    return mean/max(max(mean.r,mean.g),max(mean.b,.001));
}
// 三个宽切面、三个削角与两端锥形切面构成有厚度的三棱晶体。
// 固定十四个凸平面做解析求交，不使用逐像素体积步进。
vec4 cutPlane(int i) {
    if(i==12)return vec4(0,1,0,.34);
    if(i==13)return vec4(0,-1,0,.27);
    int face=i%3;float angle=float(face)*2.0943951;
    vec3 n=vec3(cos(angle),0,sin(angle));
    if(i<3)return vec4(n,.08);
    if(i<6)return vec4(-n,.14);
    return vec4(cos(angle),i<9?.43:-.50,sin(angle),i<9?.15:.135);
}
vec3 prismLight(vec3 ro,vec3 rd,float limit,float pixelAngle,vec3 p,vec3 tint,int slot,vec3 normal) {
    float scale=clamp(PrismScale,.25,2.0);
    float closest=max(0.0,dot(p-ro,rd));
    if(closest>limit+.4*scale||length(ro+rd*closest-p)>.4*scale)return vec3(0);
    normal=length(normal)<.001?vec3(0,0,1):normalize(normal);
    // 径向正交基保留极点保护。
    vec3 right=normalize(cross(abs(normal.y)<.99999?vec3(0,1,0):vec3(1,0,0),normal));
    vec3 up=cross(normal,right);
    float roll=Time*(.22+float(slot)*.023)+float(slot)*1.7;
    vec3 r=right*cos(roll)+up*sin(roll),u=up*cos(roll)-right*sin(roll);
    vec3 localRo=vec3(dot(ro-p,r),dot(ro-p,u),dot(ro-p,normal))/scale;
    vec3 localRd=vec3(dot(rd,r),dot(rd,u),dot(rd,normal))/scale;
    float nearHit=-1e6,farHit=1e6;int face=-1;vec3 faceNormal=vec3(0,1,0);
    for(int j=0;j<14;j++) {
        vec4 plane=cutPlane(j);float denom=dot(plane.xyz,localRd);
        float gap=plane.w-dot(plane.xyz,localRo);
        if(abs(denom)<1e-6){if(gap<0.0)return vec3(0);continue;}
        float hit=gap/denom;
        if(denom<0.0){if(hit>nearHit){nearHit=hit;face=j;faceNormal=normalize(plane.xyz);}}
        else farHit=min(farHit,hit);
    }
    if(nearHit>farHit||farHit<0.0||nearHit>limit||face<0)return vec3(0);
    float hit=max(nearHit,0.0);vec3 q=localRo+localRd*hit;
    float edgeDistance=1e3;
    for(int j=0;j<14;j++) {
        if(j==face)continue;vec4 plane=cutPlane(j);
        edgeDistance=min(edgeDistance,max(0.0,plane.w-dot(plane.xyz,q))/length(plane.xyz));
    }
    float aa=max(.0015,pixelAngle*max(hit,.1)/scale);
    float edge=exp(-edgeDistance/max(.0025,aa*.65));
    vec3 viewDir=normalize(-localRd);
    float fresnel=pow(1.0-abs(dot(faceNormal,viewDir)),3.0);
    vec3 lightDir=normalize(vec3(-.35,.8,.5));
    float diffuse=max(dot(faceNormal,lightDir),0.0);
    float specular=pow(max(dot(reflect(-lightDir,faceNormal),viewDir),0.0),36.0);
    float thickness=clamp((min(farHit,limit)-hit)/scale,0.0,.5);
    float facetTone=.18+.46*diffuse+(face>=6?.12:0.0);
    vec3 glass=tint*(.38+facetTone*.75);
    float innerCore=exp(-dot(q.xz,q.xz)/.0012)*(1.0-smoothstep(.14,.29,abs(q.y)));
    float sweep=pow(.5+.5*sin(q.y*18.0-Time*2.2+float(slot)),14.0);
    return glass*(.65+thickness*.9)+tint*(fresnel*.3+innerCore*(.2+.08*Focus))
            +mix(tint,vec3(1),.64)*(edge*.32+specular*.6+sweep*.10);
}
vec3 flare(vec3 ro,vec3 rd,float limit,float pixelAngle,vec3 p,vec3 tint,float strength) {
    float t=dot(p-ro,rd);if(t<0.0||t>limit+.035)return vec3(0);
    vec3 delta=p-ro-rd*t;
    float radius=max(.14,pixelAngle*t*2.0),d=length(delta);
    float core=exp(-d*d/(radius*radius));
    float glow=exp(-d*d/(radius*radius*6.0));
    return (mix(tint,vec3(1),.45)*core*.65+tint*glow*.12)*strength;
}
void main() {
    vec3 ro=CameraPosition,nearPoint=unproject(0.0),farPoint=unproject(.99999);
    vec3 rd=normalize(farPoint-nearPoint);
    float depth=texture(DepthSampler,texCoord).r;
    float limit=depth>=.999999?180.0:max(0.0,dot(unproject(depth)-ro,rd)-.008);
    float pixelAngle=max(length(dFdx(rd)),length(dFdy(rd)));
    float duration=max(Duration,.35);
    float envelope=smoothstep(0.0,.25,Age)*(1.0-smoothstep(duration-.35,duration,Age));
    vec3 light=vec3(0);
    for(int i=0;i<7;i++) {
        if(!covers(slotBounds(i)))continue;
        vec3 p=source(i),tint=color(i);vec4 target=endpoint(i);
        light+=prismLight(ro,rd,limit,pixelAngle,p,tint,i,prismNormal(i));
        if(target.w>.5) {
            light+=fdRainbowBeam(ro,rd,limit,p,entry(i),.36,Time,tint,0.0,48)*.20;
            vec4 joint=meeting(i);int mask=int(joint.w+.5);
            if(mask==0)light+=flare(ro,rd,limit,pixelAngle,entry(i),tint,.65);
            else if((mask&((1<<i)-1))==0) {
                float count;vec3 mixed=mixedColor(mask,count);
                if(mask!=127) {
                    light+=fdRainbowBeam(ro,rd,limit,joint.xyz,target.xyz,.36*sqrt(count),Time,mixed,0.0,48)*.20;
                    light+=flare(ro,rd,limit,pixelAngle,joint.xyz,mixed,.65+.12*count);
                    light+=flare(ro,rd,limit,pixelAngle,target.xyz,mixed,.65);
                }
            }
        }
    }
    if(RainbowActive!=0&&covers(RainbowBounds)) {
        vec3 surface=unproject(depth);
        float aa=max(length(dFdx(surface)),length(dFdy(surface)))/safeScale();
        float t=effectTime();
        // 完整七色独立使用原型的束宽、束芯/气旋/轰击比例与照射时钟，不套用细束的0.20视觉缩放。
        light+=fdRainbowBeam(ro,rd,limit,Source,mix(Source,Target,travelAt(t)),safeScale(),
                animationTime(t),vec3(1),1.0,RaySteps)*firingAt(t)*clamp(Intensity,0.0,3.0);
        light+=fdRainbowImpact(ro,rd,limit,t,surface,depth,aa)*clamp(Intensity,0.0,3.0);
    }
    if(RainbowActive!=0&&GeometryEnabled!=0) {
        vec2 pixel=1.0/max(ScreenSize,vec2(1));
        light+=texture(GeometrySampler,texCoord).rgb;
        // 复用原虹彩合成的双尺度气旋光晕，几何只从独立 HDR 附件采样。
        for(int j=0;j<12;j++) {
            float angle=float(j)*2.39996323,radius=sqrt((float(j)+.5)/12.0);
            vec2 d=vec2(cos(angle),sin(angle))*radius*pixel;
            light+=texture(GeometrySampler,clamp(texCoord+d*7.0,vec2(0),vec2(1))).rgb*.040;
            light+=texture(GeometrySampler,clamp(texCoord+d*28.0,vec2(0),vec2(1))).rgb*.018;
        }
    }
    light*=envelope;
    vec3 mapped=1.0-exp(-max(light,vec3(0))*1.15);
    if(RainbowActive!=0&&depth<.999999) {
        // 世界版原型也有落点彩光照明。由独立场景快照换算为screen发光，不压暗/替换世界。
        vec3 surface=unproject(depth),scene=texture(SceneSampler,texCoord).rgb;
        float pool=gauss(length((surface-Target).xz)/safeScale(),5.0)*hitAt(effectTime());
        vec3 illumination=scene*spectrum(length((surface-Target).xz)*.085-animationTime(effectTime())*.08)*pool*.20*envelope;
        vec3 emission=clamp(illumination/max(vec3(1)-scene,vec3(.0001)),vec3(0),vec3(1));
        mapped=emission+mapped*(1.0-emission);
    }
    // 由 JSON 的 screen 混合统一合成，预览与游戏均只输出发光，避免重复叠加场景。
    fragColor=vec4(mapped,0);
}
