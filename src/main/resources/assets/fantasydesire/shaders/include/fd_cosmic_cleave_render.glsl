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

vec3 stars(vec2 p,float footprint,float time,float level,float period) {
    vec2 cell=floor(p),f=fract(p);vec3 rgb=vec3(0);
    float aa=max(footprint,0.0015);
    for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++) {
        vec2 offset=vec2(x,y),key=cell+offset;
        key.x=mod(key.x,period);
        vec3 h=hash23(key+Seed*vec2(2.13,1.73)+level*19.1);
        // 密度筛选原本在全部着色后乘零；先筛选不会改变保留下来的星点。
        if(h.z<1.0-clamp(StarDensity,0.0,1.0))continue;
        vec2 delta=offset+h.xy*0.82+0.09-f;
        float size=mix(0.012,0.045,pow(h.z,12.0));
        float core=(1.0-smoothstep(size,size+aa,length(delta)))*min(1.0,size*size/(aa*aa));
        float bright=pow(h.z,28.0);
        float halo=exp(-length(delta)*23.0)*bright*0.65;
        float crossStar=exp(-abs(delta.x)*max(80.0,1.0/aa)-abs(delta.y)*14.0)
            +exp(-abs(delta.y)*max(80.0,1.0/aa)-abs(delta.x)*14.0);
        float sparkle=0.85+0.15*sin(time*(1.3+h.x*2.0)+h.y*31.0);
        rgb+=mix(vec3(0.46,0.66,1),vec3(1,0.83,0.59),h.x)*
            (core*2.1+halo+crossStar*bright*0.70)*sparkle;
    }
    return rgb;
}

vec3 stellarBody(vec3 ray,vec3 axis,float radius,vec3 color,float pixelAngle,float time,bool giant) {
    float alignment=dot(ray,axis);
    if(alignment<0.90)return vec3(0.0);
    vec3 east=normalize(cross(axis,vec3(0,1,0))),north=cross(east,axis);
    vec2 p=vec2(dot(ray,east),dot(ray,north));
    float r=length(p),aa=max(pixelAngle*0.7,0.0002);
    float coverage=1.0-smoothstep(radius-aa,radius+aa,r);
    float surface=1.0;
    if(coverage>0.0) {
        vec2 xy=p/radius;
        vec3 sphere=vec3(xy,sqrt(max(1.0-dot(xy,xy),0.0)));
        float grain=noise3(sphere*12.0+vec3(Seed,time*0.08,0));
        surface=giant?(0.65+grain*0.60)*(0.38+sphere.z*0.62)
            :(0.85+grain*0.20)*(0.48+sphere.z*0.75);
    }
    float halo=exp(-r*r/(radius*radius*9.0));
    float corona=exp(-max(r-radius,0.0)/(radius*1.2))*(1.0-coverage);
    float jets=0.0;
    if(!giant)jets=(exp(-abs(p.x)/aa-abs(p.y)/(radius*6.0))
        +exp(-abs(p.y)/aa-abs(p.x)/(radius*6.0)))*0.36;
    // 恒星拥有独立的角位置、尺度与材质；蓝星细光芒，红巨星颗粒表面。
    return color*(coverage*surface*2.0+halo*0.22+corona*0.25+jets);
}

vec2 sceneryPlane(vec3 ray,vec3 axis) {
    vec3 east=unit(cross(axis,vec3(0,1,0)),vec3(1,0,0));
    return vec2(dot(ray,east),dot(ray,cross(east,axis)));
}
vec3 sceneryColor(float hue) {
    return 0.52+0.48*cos(6.2831853*(hue+vec3(0,0.67,0.33)));
}
vec3 spiralGalaxy(vec3 ray,vec3 axis,float arms,vec3 variation,float pixelAngle,float time) {
    float alignment=dot(ray,axis);
    if(alignment<0.91 || NebulaStrength<=0.0)return vec3(0);
    vec2 p=sceneryPlane(ray,axis)*mix(5.8,7.8,variation.x);
    float rotation=variation.y*6.2831853;
    p=mat2(cos(rotation),-sin(rotation),sin(rotation),cos(rotation))*p;
    vec2 disk=p*vec2(1.0,mix(1.25,1.80,variation.z));
    float radius=length(disk);
    float angle=radius>0.00001?atan(disk.y,disk.x):0.0;
    float seedPhase=Seed*0.173+variation.z*17.0;
    float turbulence=fbm(disk*3.2+seedPhase);
    float filaments=fbm(disk*15.0+vec2(turbulence*3.0,seedPhase));
    float wisps=fbm(disk*36.0+filaments*2.0);
    float phase=angle*arms+log(max(radius,0.025))*arms*2.05
        +turbulence*2.8+seedPhase-time*0.055;
    // 高频旋臂按像素足迹衰减，远处四/六臂模板避免闪烁。
    float armAA=clamp(pixelAngle*arms*9.0/max(radius,0.12),0.0,1.0);
    float arm=pow(max(0.5+0.5*cos(phase),0.0),5.0)*(1.0-armAA*0.7);
    float fineArm=pow(max(0.5+0.5*cos(phase+0.65),0.0),12.0)*(1.0-armAA);
    float envelope=exp(-radius*1.45)*smoothstep(0.015,0.15,radius);
    float dust=smoothstep(0.38,0.72,filaments)*0.82;
    float knots=pow(max(filaments*wisps*2.1,0.0),2.0);
    vec3 cold=sceneryColor(variation.y)*vec3(0.85,1.0,1.3);
    vec3 warm=sceneryColor(variation.y+0.23)*vec3(1.15,0.85,1.0);
    vec3 galaxy=mix(cold,warm,smoothstep(0.27,0.72,turbulence))*arm*envelope
        *(0.24+knots*3.2)*(1.0-dust)*2.6;
    galaxy+=mix(cold,vec3(0.12,0.78,1.30),0.4)*fineArm*envelope*pow(max(wisps,0.0),3.0)*2.1;
    galaxy+=warm*exp(-radius*radius*0.80)*(0.10+turbulence*0.16);
    vec3 coreColor=mix(vec3(1.7,0.78,0.32),warm*1.8,variation.x*0.6);
    galaxy+=coreColor*exp(-radius*8.5)*0.95+mix(vec3(2.8,2.1,1.3),cold*2.8,0.3)*exp(-radius*radius*105.0);
    galaxy+=cold*exp(-abs(p.y)*120.0-abs(p.x)*3.3)*0.40;
    return galaxy*smoothstep(0.91,0.97,alignment)*max(NebulaStrength,0.0);
}
vec3 compactStar(vec3 ray,vec3 axis,vec3 variation,float pixelAngle,float time,bool pulsar) {
    if(dot(ray,axis)<0.97)return vec3(0);
    vec2 p=sceneryPlane(ray,axis);
    float radius=mix(0.006,0.010,variation.x),r=length(p);
    float aa=max(pixelAngle*0.7,0.0002);
    float coverage=1.0-smoothstep(radius-aa,radius+aa,r);
    vec3 color=mix(vec3(0.20,0.65,1.7),vec3(0.8,0.35,1.4),variation.y);
    float pulse=1.0,beams=0.0;
    if(pulsar) {
        float spin=time*mix(6.0,10.0,variation.z)+variation.x*6.2831853;
        pulse=0.55+0.45*pow(0.5+0.5*sin(spin),4.0);
        vec2 jet=mat2(cos(spin),-sin(spin),sin(spin),cos(spin))*p;
        beams=exp(-abs(jet.x)/max(aa,radius*0.28)-abs(jet.y)/0.07)*pulse;
    } else {
        // 中子星保留热表面与倾斜吸积盘，区别于脉冲星的旋转双束。
        vec2 disk=mat2(0.82,-0.57,0.57,0.82)*p;
        float ring=length(disk*vec2(1,3.6));
        beams=exp(-abs(ring-radius*2.9)/max(aa,radius*0.36))*0.4;
    }
    float halo=exp(-r*r/(radius*radius*16.0));
    return mix(color,vec3(1.4,1.65,2.0),0.4)*coverage*2.4*pulse+color*(halo*0.36+beams*0.65);
}
vec3 ringedPlanet(vec3 background,vec3 ray,vec3 axis,vec3 variation,float pixelAngle) {
    float facing=smoothstep(0.97,0.99,dot(ray,axis))*clamp(PlanetStrength,0.0,1.0);
    if(facing<=0.0)return background;
    vec2 body=sceneryPlane(ray,axis);
    float rotation=variation.z*6.2831853;
    body=mat2(cos(rotation),-sin(rotation),sin(rotation),cos(rotation))*body;
    float bodyRadius=mix(0.020,0.033,variation.x),bodyDistance=length(body);
    float aa=max(pixelAngle,0.0001);
    float coverage=1.0-smoothstep(bodyRadius-aa,bodyRadius+aa,bodyDistance);
    vec2 ringUV=mat2(0.94,-0.342,0.342,0.94)*body;
    float ringRadius=length(ringUV*vec2(1.0,3.9))/bodyRadius;
    float ringAA=aa/bodyRadius;
    float ring=smoothstep(1.42-ringAA,1.50+ringAA,ringRadius)
        *(1.0-smoothstep(2.25-ringAA,2.34+ringAA,ringRadius));
    float footprint=ringAA*29.0*0.5;
    float bands=0.72+0.28*cos(ringRadius*29.0)*exp(-footprint*footprint);
    vec3 color=sceneryColor(variation.y);
    vec3 ringLight=mix(vec3(0.70,0.49,0.34),color,0.6)*ring*bands*0.62;
    vec3 rgb=background+ringLight*facing;
    if(coverage>0.0) {
        vec2 xy=body/bodyRadius;
        vec3 sphere=vec3(xy,sqrt(max(1.0-dot(xy,xy),0.0)));
        float daylight=max(dot(sphere,normalize(vec3(0.65,0.45,0.55))),0.0);
        float belts=noise(vec2(xy.x*3.5+Seed,xy.y*19.0+sin(xy.x*5.0)*0.6));
        vec3 surface=mix(color*0.08,color*0.58+vec3(0.04,0.1,0.15),belts);
        vec3 bodyColor=surface*(0.08+daylight*1.9)+color*pow(max(1.0-sphere.z,0.0),3.0)*daylight*0.6;
        rgb=mix(rgb,bodyColor,coverage*facing);
    }
    rgb+=ringLight*smoothstep(-aa,aa,-ringUV.y)*coverage*facing;
    rgb+=color*exp(-abs(bodyDistance-bodyRadius)/max(bodyRadius*0.07,aa))*(1.0-coverage)*facing*0.35;
    return rgb;
}

vec3 universe(vec3 ray,float pixelAngle,float time) {
    // 玩家视点为天空盒原点，只按世界朝向取景，不受技能坐标或平移影响。
    float seedPhase=Seed*0.173;
    float broad=cosmicCloud(ray*3.8+vec3(seedPhase,2.7,5.1));
    float detail=cosmicCloud(ray*17.0+broad*2.5+vec3(7.3,seedPhase,1.9));
    float ribbon=exp(-abs(sin(dot(ray,vec3(2.1,4.3,3.2))+broad*3.0))*3.0);
    float emission=(0.15+pow(max(broad,0.0),2.0)*1.6)*(0.25+detail*detail*1.8);
    vec3 distantCloud=mix(vec3(0.40,0.025,0.55),vec3(0.025,0.42,0.80),smoothstep(0.23,0.68,broad));
    distantCloud*=emission*(0.55+ribbon*1.1);
    distantCloud+=vec3(0.055,0.26,0.44)*pow(max(1.0-abs(detail*2.0-1.0),0.0),5.0)*ribbon*0.24;
    vec3 milkyNormal=normalize(vec3(0.10,0.97,0.22));
    float latitude=dot(ray,milkyNormal)+(broad-0.44)*0.085;
    float belt=exp(-latitude*latitude*65.0);
    float lane=exp(-pow((latitude+(detail-0.45)*0.04)*30.0,2.0));
    float bulge=pow(max(dot(ray,normalize(vec3(0.06,-0.15,0.99))),0.0),7.0);
    float clusters=pow(max(detail*1.6,0.0),3.0);
    float milkyDetail=cosmicCloud(ray*65.0+vec3(seedPhase,1.7,8.1));
    vec3 milkyColor=mix(vec3(0.12,0.30,0.65),vec3(0.85,0.45,0.23),bulge);
    vec3 milky=milkyColor*belt*(0.15+clusters*0.75)*(0.40+milkyDetail*milkyDetail*2.8)*(1.0-lane*0.85);
    milky+=vec3(0.30,0.46,0.65)*belt*pow(max(milkyDetail-0.30,0.0),3.0)*2.8;
    milky+=vec3(0.68,0.44,0.29)*bulge*exp(-latitude*latitude*24.0)*0.36;
    vec3 rgb=vec3(0.002,0.003,0.013)+(distantCloud*0.65+milky)*max(NebulaStrength,0.0);
    float longitude=dot(ray.xz,ray.xz)>0.00000001?atan(ray.x,-ray.z):0.0;
    vec2 uv=vec2(longitude/6.2831853+0.5,asin(clamp(ray.y,-1.0,1.0))/3.1415927+0.5);
    rgb+=stars(uv*vec2(75,37.5),pixelAngle*12.0,time,0,75)*0.90;
    rgb+=stars(uv*vec2(230,115),pixelAngle*37.0,time,1,230)*0.65;
    rgb+=stars(uv*vec2(420,210),pixelAngle*67.0,time,2,420)*0.45;
    // 16 个分离锚点，共用模板但尺寸、颜色和旋臂数不同；昂贵材质只在各自角域求值。
    for(int k=0;k<16;k++) {
        vec3 axis=dataAt(67+k*2,0).xyz;
        float alignment=dot(ray,axis);
        if(alignment<0.90)continue;
        vec3 variation=dataAt(68+k*2,0).xyz;
        int kind=k%4;
        if(kind==0) {
            float arms=k==0?2.0:k==4?4.0:k==8?6.0:4.0;
            rgb+=spiralGalaxy(ray,axis,arms,variation,pixelAngle,time);
        } else if(kind==1) {
            bool giant=k==9 || k==13;
            vec3 color=sceneryColor(variation.y)*1.5+vec3(0.05,0.08,0.15);
            rgb+=stellarBody(ray,axis,giant?0.033:0.017,color,pixelAngle,time,giant);
        } else if(kind==2) {
            rgb+=compactStar(ray,axis,variation,pixelAngle,time,k==2 || k==10);
        } else rgb=ringedPlanet(rgb,ray,axis,variation,pixelAngle);
    }
    return vec3(1.0)-exp(-max(rgb,vec3(0.0))*1.45);
}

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
