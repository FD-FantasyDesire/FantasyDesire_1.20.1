// 共用完整效果公式；静态版本用于前 32 道，动态版本遍历纹理中的全部可见实例。
#ifdef COSMIC_DYNAMIC
#define RIFT_LOOP_LIMIT count
#else
#define RIFT_LOOP_LIMIT 32
#endif
uniform sampler2D LeakSampler;
uniform sampler2D RiftMaskSampler;
uniform int UseRiftMask;
in vec2 screenUV;
out vec4 fragColor;


// 位掩码先按屏幕 tile 粗剔除，再由逐像素有向包围盒构造真正的追踪集合。
int candidateMask,traceMask;
vec3 worldRay;
float sceneLimit;
bool selected(int mask,int i) { return (mask & (1<<i))!=0; }
int candidateWord(int group) {
    if(UseRiftMask==0)return -1;
    int tileRows=(int(ScreenSize.y)+63)/64;
    ivec2 tile=ivec2(gl_FragCoord.xy)/64+ivec2(0,group*tileRows);
    ivec4 bytes=ivec4(texelFetch(RiftMaskSampler,tile,0)*255.0+0.5);
    return bytes.x | (bytes.y<<8) | (bytes.z<<16) | (bytes.w<<24);
}
bool candidate(int i) {
    #ifdef COSMIC_DYNAMIC
    return selected(i<32?candidateMask:candidateWord(i/32),i%32);
#else
    return selected(candidateMask,i);
#endif
}
vec4 dataAt(int column,int i) {
#ifdef COSMIC_DYNAMIC
    if(i>=32) {
        int rows=textureSize(LeakSampler,0).y;
        return texelFetch(LeakSampler,ivec2((i/rows)*99+column,i%rows),0);
    }
#endif
    return texelFetch(LeakSampler,ivec2(column,i),0);
}
void loadRift(int i) {
    vec4 c=dataAt(60,i);
    center=c.xyz;age=c.w;
    basis=mat3(dataAt(61,i).xyz,dataAt(62,i).xyz,dataAt(63,i).xyz);
    size=dataAt(64,i);
    vec4 clocks=dataAt(65,i);
    opening=clocks.x;cutHead=clocks.y;distanceScale=clocks.z;lifeFade=clocks.w;
}
bool rayBounds(out float entry,out float exit) {
    if(age<=0.0 || age>=2.35)return false;
    vec3 origin=transpose(basis)*(localCamera-center),ray=transpose(basis)*worldRay;
    vec3 safeRay=vec3(ray.x<0.0?-1.0:1.0,ray.y<0.0?-1.0:1.0,ray.z<0.0?-1.0:1.0)*max(abs(ray),vec3(0.000001));
    float shapeScale=size.x/3.1;
    vec3 bound=vec3(size.x+0.08,size.y*1.5+0.20*shapeScale,size.z+0.30*shapeScale);
    vec3 t0=(-bound-origin)/safeRay,t1=(bound-origin)/safeRay;
    vec3 lo=min(t0,t1),hi=max(t0,t1);
    entry=max(max(lo.x,lo.y),max(lo.z,0.02));exit=min(min(hi.x,hi.y),hi.z);
    return entry<exit && entry<sceneLimit;
}
float field(vec3 p) {
    float distance=1.0e30;
    for(int j=0;j<RIFT_LOOP_LIMIT;j++) {
        if(j>=count)break;
        int i=ReverseOrder!=0?count-1-j:j;
#ifdef COSMIC_DYNAMIC
        if(i<32) {if(!selected(traceMask,i))continue;}
        else if(!candidate(i))continue;
#else
        if(!selected(traceMask,i))continue;
#endif
        loadRift(i);
        // 第一字保持旧的低开销快路径；额外实例按需重新检查有向包围，不扩张私有数组。
#ifdef COSMIC_DYNAMIC
        if(i>=32) {float entry,exit;if(!rayBounds(entry,exit))continue;}
#endif
        distance=min(distance,shapeDistance(p,i));
    }
    return distance;
}
float fieldAlong(float travel) {return field(localCamera+worldRay*travel);}

vec3 leakingStars(vec3 ray,float pixelAngle,float limit) {
    vec3 emission=vec3(0);
    if(LeakStrength<=0.0)return emission;
    for(int i=0;i<RIFT_LOOP_LIMIT;i++) {
        if(i>=count)break;
        if(!candidate(i))continue;
        vec4 c=dataAt(60,i);
        if(c.w<0.0 || c.w>=2.9)continue;
        vec4 s=dataAt(64,i);
        float centerTravel=dot(c.xyz,ray),clusterRadius=s.x+2.0;
        if(centerTravel+clusterRadius<0.0 || centerTravel-clusterRadius>limit)continue;
        if(length(c.xyz-ray*centerTravel)>clusterRadius)continue;
        for(int k=0;k<20;k++) {
            vec4 current=dataAt(k*3,i);
            if(current.w<=0.0)continue;
            vec3 p=current.xyz;
            float radius=current.w,travel=dot(p,ray);
            if(travel<=0.02 || travel>=limit-0.004)continue;
            float footprint=max(travel*pixelAngle,0.001);
            float soft=max(radius,footprint*0.7);
            vec3 perp=p-ray*travel;
            float bound=soft*4.5+0.18;
            if(dot(perp,perp)>bound*bound)continue;
            vec4 tail=dataAt(k*3+1,i);
            vec3 segment=tail.xyz-ray*dot(tail.xyz,ray);
            float fraction=clamp(dot(perp,segment)/max(dot(segment,segment),0.000001),0.0,1.0);
            float distance=length(perp-segment*fraction);
            if(distance>soft*4.5)continue;
            vec3 color=dataAt(k*3+2,i).rgb;
            float glow=exp(-distance*distance/(soft*soft))*0.9
                +exp(-distance*distance/(soft*soft*6.0))*0.16;
            float energy=min(1.0,radius*radius/(soft*soft));
            emission+=color*glow*tail.w*energy*(1.0-fraction*0.70);
        }
    }
    return emission*clamp(LeakStrength,0.0,2.0);
}

#define FD_COSMIC_SKY_CACHED
#moj_import <fantasydesire:fd_cosmic_sky.glsl>
void main() {
    vec2 uv=gl_FragCoord.xy/max(ScreenSize,vec2(1));
    // 距离场也使用玩家相对位置；大坐标须在 CPU double 中先减共同原点。
    localCamera=vec3(0.0);
    vec4 farPoint=InvViewProj*vec4(uv*2.0-1.0,1,1);
    // 宿主将完整投影视图的逆重新居中到有效眼点，包含行走晃动，重建世界方向。
    vec3 direction=unit(farPoint.xyz,vec3(0,0,-1));
    float pixelAngle=max(length(fwidth(direction)),0.0001);
#ifdef COSMIC_DYNAMIC
    ivec2 dataSize=textureSize(LeakSampler,0);
    count=clamp(InstanceCount,0,(dataSize.x/99)*dataSize.y);
#else
    count=clamp(InstanceCount,0,32);
#endif
    candidateMask=candidateWord(0);
    // 单字时保留旧的立即丢弃；额外字中的实例也必须参与绘制。
    if(count<=32 && candidateMask==0)discard;
    traceMask=0;worldRay=direction;
    if(count==0 || Intensity<=0.0)discard;
    vec4 scenePoint=InvViewProj*vec4(uv*2.0-1.0,texture(DepthSampler,uv).r*2.0-1.0,1);
    float sceneDistance=length(scenePoint.xyz/max(abs(scenePoint.w),0.000001));
    sceneLimit=sceneDistance;
    float nearDistance=1.0e30,farDistance=0.0;
    for(int i=0;i<RIFT_LOOP_LIMIT;i++) {
        if(i>=count)break;
        if(!candidate(i))continue;
        loadRift(i);
        float entry,exit;
        if(!rayBounds(entry,exit))continue;
        #ifdef COSMIC_DYNAMIC
        if(i<32)traceMask |= 1<<i;
#else
        traceMask |= 1<<i;
#endif
        nearDistance=min(nearDistance,entry);
        farDistance=max(farDistance,exit);
    }
    farDistance=min(farDistance,sceneDistance-0.004);
    bool canTrace=nearDistance<farDistance;
    float travel=nearDistance,minDistance=1.0e30,closestTravel=travel;
    bool hit=false;
    float epsilon=0.006;
    // 距离是保守下界；固定上限，在场景深度或包围范围之前终止。
    for(int stepIndex=0;stepIndex<96;stepIndex++) {
        if(!canTrace)break;
        epsilon=max(0.003,travel*pixelAngle*0.48);
        float d=fieldAlong(travel);
        if(d<minDistance){minDistance=d;closestTravel=travel;}
        if(d<epsilon){hit=true;break;}
        travel+=max(d,epsilon*0.45);
        if(travel>farDistance)break;
    }
    float aura=exp(-minDistance*36.0);
    vec3 leak=leakingStars(direction,pixelAngle,hit?travel:sceneDistance);
    if(!hit && aura<0.012 && max(max(leak.r,leak.g),leak.b)<0.001)discard;
    if(!hit && aura<0.012) {
        fragColor=vec4(texture(SceneSampler,uv).rgb+leak*clamp(Intensity,0.0,3.0),1);
        return;
    }
    vec3 position=localCamera+direction*(hit?travel:closestTravel);
    float e=max(epsilon,0.008);
    vec3 normal=unit(vec3(field(position+vec3(e,0,0))-field(position-vec3(e,0,0)),
        field(position+vec3(0,e,0))-field(position-vec3(0,e,0)),
        field(position+vec3(0,0,e))-field(position-vec3(0,0,e))),-direction);
    vec2 warp=vec2(normal.x,-normal.y)*clamp(Distortion,0.0,2.0)*0.009*aura;
    vec2 distortedUV=clamp(uv+warp,vec2(0.001),vec2(0.999));
    // 前景深度不满足时取消折射，避免把遮挡物拉入裂口。
    float sourceDepth=texture(DepthSampler,uv).r;
    float warpedDepth=texture(DepthSampler,distortedUV).r;
    if(warpedDepth<sourceDepth-0.0007)distortedUV=uv;
    vec3 scene=texture(SceneSampler,distortedUV).rgb;
    vec3 rgb=scene;
    float fade=0.0;
    float closestShape=10000.0;
    vec3 closestColor=vec3(0);
    for(int i=0;i<RIFT_LOOP_LIMIT;i++) {
        if(i>=count)break;
        if(!candidate(i))continue;
        loadRift(i);
        float d=shapeDistance(position,i);
        if(d<closestShape){closestShape=d;closestColor=dataAt(66,i).rgb;}
        float f=lifeFade;
        fade=max(fade,f*exp(-max(d,0.0)*20.0));
    }
    if(hit) {
        float facing=clamp(abs(dot(normal,-direction)),0.0,1.0);
        // 沿视线探测后方并集，压低交叉裂口内部的假轮廓。
        // 探测只影响边缘光，不改变命中、星空和深度遮挡。
        float innerDepth=0.0;
        for(int probe=0;probe<6;probe++) {
            float offset=0.075*pow(1.8,float(probe));
            if(travel+offset<farDistance)
                innerDepth=max(innerDepth,max(-fieldAlong(travel+offset),0.0));
        }
        float rim=exp(-innerDepth*150.0)*(0.75+pow(max(1.0-facing,0.0),1.4)*0.25);
        // 世界方向定义同一星海，局部裂口法线不会偏移星空造成交叠接缝。
        vec3 sky=universe(direction,pixelAngle,max(SkyTime,0.0));
        vec3 shell=closestColor*(rim*0.48+rim*rim*1.35);
        rgb=mix(scene,sky*clamp(Intensity,0.0,3.0)+shell,fade);
    } else {
        rgb+=closestColor*aura*0.16*fade*clamp(Intensity,0.0,3.0);
    }
    fragColor=vec4(rgb+leak*clamp(Intensity,0.0,3.0),1);
}
