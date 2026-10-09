

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform mat4 InvViewProj;
uniform vec3 CameraPosition;
uniform vec2 ScreenSize;
uniform float EffectTime;
uniform float SkyTime;
uniform int RepeatPreview;
uniform int InstanceCount;
uniform int ReverseOrder;
uniform mat4 Rift0;
uniform mat4 Rift1;
uniform mat4 Rift2;
uniform mat4 Rift3;
uniform mat4 Rift4;
uniform mat4 Rift5;
uniform mat4 Rift6;
uniform mat4 Rift7;
uniform mat4 Rift8;
uniform mat4 Rift9;
uniform mat4 Rift10;
uniform mat4 Rift11;
uniform mat4 Rift12;
uniform mat4 Rift13;
uniform mat4 Rift14;
uniform mat4 Rift15;
uniform mat4 Rift16;
uniform mat4 Rift17;
uniform mat4 Rift18;
uniform mat4 Rift19;
uniform mat4 Rift20;
uniform mat4 Rift21;
uniform mat4 Rift22;
uniform mat4 Rift23;
uniform mat4 Rift24;
uniform mat4 Rift25;
uniform mat4 Rift26;
uniform mat4 Rift27;
uniform mat4 Rift28;
uniform mat4 Rift29;
uniform mat4 Rift30;
uniform mat4 Rift31;
uniform vec3 RiftColor0;
uniform vec3 RiftColor1;
uniform vec3 RiftColor2;
uniform vec3 RiftColor3;
uniform vec3 RiftColor4;
uniform vec3 RiftColor5;
uniform vec3 RiftColor6;
uniform vec3 RiftColor7;
uniform vec3 RiftColor8;
uniform vec3 RiftColor9;
uniform vec3 RiftColor10;
uniform vec3 RiftColor11;
uniform vec3 RiftColor12;
uniform vec3 RiftColor13;
uniform vec3 RiftColor14;
uniform vec3 RiftColor15;
uniform vec3 RiftColor16;
uniform vec3 RiftColor17;
uniform vec3 RiftColor18;
uniform vec3 RiftColor19;
uniform vec3 RiftColor20;
uniform vec3 RiftColor21;
uniform vec3 RiftColor22;
uniform vec3 RiftColor23;
uniform vec3 RiftColor24;
uniform vec3 RiftColor25;
uniform vec3 RiftColor26;
uniform vec3 RiftColor27;
uniform vec3 RiftColor28;
uniform vec3 RiftColor29;
uniform vec3 RiftColor30;
uniform vec3 RiftColor31;
uniform float LeakStrength;
uniform float Seed;
uniform float Intensity;
uniform float StarDensity;
uniform float NebulaStrength;
uniform float PlanetStrength;
uniform float Distortion;



// 每列依次为中心/实际出生秒、长轴/半长、法线/半宽、半厚/形状种子/总寿命秒。
vec3 center;
mat3 basis;
vec4 size;
vec3 edgeColor;
float age,opening,cutHead,distanceScale,lifeFade;
float realAge,duration;
vec3 localCamera;
int count;

// 参数只在小型数据 pass 使用，主 pass 从纹理按需读取，避免 32 组私有数组压垮寄存器。
mat4 shapeAt(int i) {
    if(i==0)return Rift0;
    if(i==1)return Rift1;
    if(i==2)return Rift2;
    if(i==3)return Rift3;
    if(i==4)return Rift4;
    if(i==5)return Rift5;
    if(i==6)return Rift6;
    if(i==7)return Rift7;
    if(i==8)return Rift8;
    if(i==9)return Rift9;
    if(i==10)return Rift10;
    if(i==11)return Rift11;
    if(i==12)return Rift12;
    if(i==13)return Rift13;
    if(i==14)return Rift14;
    if(i==15)return Rift15;
    if(i==16)return Rift16;
    if(i==17)return Rift17;
    if(i==18)return Rift18;
    if(i==19)return Rift19;
    if(i==20)return Rift20;
    if(i==21)return Rift21;
    if(i==22)return Rift22;
    if(i==23)return Rift23;
    if(i==24)return Rift24;
    if(i==25)return Rift25;
    if(i==26)return Rift26;
    if(i==27)return Rift27;
    if(i==28)return Rift28;
    if(i==29)return Rift29;
    if(i==30)return Rift30;
    return Rift31;
}
vec3 colorAt(int i) {
    if(i==0)return max(RiftColor0,vec3(0));
    if(i==1)return max(RiftColor1,vec3(0));
    if(i==2)return max(RiftColor2,vec3(0));
    if(i==3)return max(RiftColor3,vec3(0));
    if(i==4)return max(RiftColor4,vec3(0));
    if(i==5)return max(RiftColor5,vec3(0));
    if(i==6)return max(RiftColor6,vec3(0));
    if(i==7)return max(RiftColor7,vec3(0));
    if(i==8)return max(RiftColor8,vec3(0));
    if(i==9)return max(RiftColor9,vec3(0));
    if(i==10)return max(RiftColor10,vec3(0));
    if(i==11)return max(RiftColor11,vec3(0));
    if(i==12)return max(RiftColor12,vec3(0));
    if(i==13)return max(RiftColor13,vec3(0));
    if(i==14)return max(RiftColor14,vec3(0));
    if(i==15)return max(RiftColor15,vec3(0));
    if(i==16)return max(RiftColor16,vec3(0));
    if(i==17)return max(RiftColor17,vec3(0));
    if(i==18)return max(RiftColor18,vec3(0));
    if(i==19)return max(RiftColor19,vec3(0));
    if(i==20)return max(RiftColor20,vec3(0));
    if(i==21)return max(RiftColor21,vec3(0));
    if(i==22)return max(RiftColor22,vec3(0));
    if(i==23)return max(RiftColor23,vec3(0));
    if(i==24)return max(RiftColor24,vec3(0));
    if(i==25)return max(RiftColor25,vec3(0));
    if(i==26)return max(RiftColor26,vec3(0));
    if(i==27)return max(RiftColor27,vec3(0));
    if(i==28)return max(RiftColor28,vec3(0));
    if(i==29)return max(RiftColor29,vec3(0));
    if(i==30)return max(RiftColor30,vec3(0));
    return max(RiftColor31,vec3(0));
}

vec3 hash23(vec2 p) {
    vec3 q=fract(vec3(p.xyx)*vec3(0.1031,0.1030,0.0973));
    q+=dot(q,q.yxz+33.33);
    return fract((q.xxy+q.yzz)*q.zyx);
}
float noise(vec2 p) {
    vec2 c=floor(p),f=fract(p);f=f*f*(3.0-2.0*f);
    return mix(mix(hash23(c).x,hash23(c+vec2(1,0)).x,f.x),
        mix(hash23(c+vec2(0,1)).x,hash23(c+vec2(1,1)).x,f.x),f.y);
}
float fbm(vec2 p) {
    float n=0.0,a=0.53;
    for(int i=0;i<4;i++){n+=noise(p)*a;p=mat2(1.64,-1.18,1.18,1.64)*p+vec2(7.1,13.7);a*=0.47;}
    return n;
}
vec3 unit(vec3 v,vec3 fallback) {return dot(v,v)>0.0001?normalize(v):fallback;}
float noise3(vec3 p) {
    vec3 c=floor(p),f=fract(p);f=f*f*(3.0-2.0*f);
    vec2 key=c.xy+c.z*vec2(37.0,113.0);
    float a=mix(mix(hash23(key).x,hash23(key+vec2(1,0)).x,f.x),
        mix(hash23(key+vec2(0,1)).x,hash23(key+vec2(1,1)).x,f.x),f.y);
    key+=vec2(37.0,113.0);
    float b=mix(mix(hash23(key).x,hash23(key+vec2(1,0)).x,f.x),
        mix(hash23(key+vec2(0,1)).x,hash23(key+vec2(1,1)).x,f.x),f.y);
    return mix(a,b,f.z);
}
float cosmicCloud(vec3 p) {
    float n=0.0,a=0.57;
    for(int i=0;i<3;i++) {
        n+=noise3(p)*a;
        p=p.yzx*2.07+vec3(11.7,3.1,7.3);a*=0.46;
    }
    return n;
}
float shard(float u,float center,float halfSpan) {
    return max(1.0-abs(u-center)/halfSpan,0.0);
}

// 同一固定种子决定刺角、凹口、折线拐点和法向曲折；出生轮廓与求交共享同一函数。
vec4 riftProfile(float u,int i) {
    vec4 r=fract(size.w*vec4(0.137,0.071,0.113,0.193));
    float taper=max(1.0-abs(u),0.0);
    float shift=(r.x-0.5)*0.16;
    float upper=taper*0.70+shard(u,0.16+shift,0.095)*mix(0.40,0.58,r.y)
        +shard(u,-0.43+shift,0.13)*mix(0.25,0.38,r.z)-shard(u,-0.12-shift,0.09)*0.22;
    float lower=taper*0.58+shard(u,-0.28-shift,0.10)*mix(0.37,0.54,r.w)
        +shard(u,0.53-shift,0.075)*mix(0.22,0.34,r.x)-shard(u,0.32+shift,0.07)*0.18;
    float scale=size.x/3.1;
    float bend=(abs(u+mix(0.18,0.34,r.y))-abs(u-mix(0.23,0.39,r.w)))
        *mix(0.09,0.15,r.x)*(r.z<0.5?-1.0:1.0)*scale;
    float warp=(abs(u+mix(0.30,0.44,r.z))-abs(u-mix(0.10,0.23,r.x)))
        *mix(0.12,0.18,r.w)*(r.y<0.5?-1.0:1.0)*scale;
    return vec4(max(upper,0.0)*size.y,max(lower,0.0)*size.y,bend,warp);
}

float shapeDistanceLocal(vec3 q,int i) {
    if(age<=0.0 || age>=2.35)return 1.0e30;
    float lengthLimit=size.x;
    float u=q.x/lengthLimit;
    // 折线中心与线性尖端，三角形齿取代光滑杏仁轮廓。
    float taper=max(1.0-abs(u),0.0);
    vec4 profile=riftProfile(u,i);
    float upper=profile.x*opening;
    float lower=profile.y*opening;
    float width=(upper+lower)*0.5;
    // 原型弯折按半长同比缩放，短裂口不会被固定格数的弯折切断。
    float bend=profile.z;
    float center=bend*opening+(upper-lower)*0.5;
    // 沿长轴弯折法向坐标，横截面是有棱角的楔体，侧视仍有体积。
    float warp=profile.w*opening+q.y*u*0.17;
    float thickness=size.z*taper*max(opening,0.055);
    float y=abs(q.y-center),z=abs(q.z-warp);
    float mainCut=max(y-width,z-thickness);
    float bevel=(y+z*0.8-width-thickness*0.5)*0.60;
    float d=max(mainCut,bevel);
    d=max(d,abs(q.x)-lengthLimit);
    d=max(d,(u-cutHead)*lengthLimit);
    return d*distanceScale;
}

float shapeDistance(vec3 world,int i) {
    return shapeDistanceLocal(transpose(basis)*(world-center),i);
}

// 原型阶段比例保留，展开、闭合和末尾余辉各自最多 1 秒；短寿命仍按原百分比。
float phaseAge(float seconds,float life) {
    float openDuration=min(life*(0.40/2.9),1.0);
    float tailDuration=min(life*(0.55/2.9),1.0);
    float closeDuration=min(life*(0.80/2.9),1.0);
    float closeEnd=life-tailDuration,closeStart=closeEnd-closeDuration;
    if(seconds<openDuration)return seconds/max(openDuration,0.000001)*0.40;
    if(seconds<closeStart)return 0.40+(seconds-openDuration)/max(closeStart-openDuration,0.000001)*1.15;
    if(seconds<closeEnd)return 1.55+(seconds-closeStart)/max(closeDuration,0.000001)*0.80;
    return 2.35+(seconds-closeEnd)/max(tailDuration,0.000001)*0.55;
}

void initializeRift(int i,float time) {
    mat4 shape=shapeAt(i);
    edgeColor=colorAt(i);
    center=shape[0].xyz-CameraPosition;
    vec3 n=unit(shape[2].xyz,vec3(0,0,1));
    vec3 a=shape[1].xyz-n*dot(shape[1].xyz,n);
    a=unit(a,cross(abs(n.y)<0.9?vec3(0,1,0):vec3(1,0,0),n));
    basis=mat3(a,cross(n,a),n);
    // 尺寸按端点距离同比上传，不设长宽厚上限；极小正值仅防止非法预览输入除零。
    size=vec4(max(vec3(shape[1].w,shape[2].w,shape[3].x),vec3(1.0e-20)),shape[3].y);
    realAge=time-shape[0].w;
    duration=shape[3].z>0.0?shape[3].z:2.9;
    age=phaseAge(realAge,duration);
    opening=smoothstep(0.05,0.40,age)*(1.0-smoothstep(1.55,2.30,age));
    float progress=clamp(age/0.21,0.0,1.0);
    cutHead=mix(-1.0,1.0,progress*progress*(3.0-2.0*progress));
    float slope=(size.y*8.0+size.z+0.30*size.x/3.1)/size.x;
    distanceScale=min(0.43,inversesqrt(1.0+slope*slope));
    lifeFade=(1.0-smoothstep(2.02,2.35,age))*smoothstep(0.0,0.07,age);
}

vec3 leakPosition(int i,int k,float birthSeconds,float elapsed,vec3 h) {
    float u=mix(-0.82,0.82,h.x);
    float birth=phaseAge(birthSeconds,duration);
    float opening=smoothstep(0.05,0.40,birth)*(1.0-smoothstep(1.55,2.30,birth));
    vec4 profile=riftProfile(u,i);
    float side=k%2==0?1.0:-1.0;
    float y=(profile.z+side*(side>0.0?profile.x:profile.y))*opening;
    float z=profile.w*opening+y*u*0.17;
    vec3 p=vec3(u*size.x,y,z);
    // 固定种子决定出生位置，两侧向外喷出，保留法向运动与轻微上浮。
    vec3 velocity=vec3((h.y-0.5)*0.35,side*(0.45+h.z*0.45),
        (h.y>0.5?1.0:-1.0)*(0.55+h.x*0.75));
    return center+basis*(p+velocity*elapsed)+vec3(0,0.14*elapsed*elapsed,0);
}

// 黄金角球面锚点只由公共宇宙种子决定；种子旋转整球，保持景观之间的角间距。
vec3 sceneryDirection(int index) {
    float y=1.0-2.0*(float(index)+0.5)/16.0;
    float radius=sqrt(max(1.0-y*y,0.0));
    float azimuth=float(index)*2.39996323+Seed*0.731;
    vec3 axis=vec3(cos(azimuth)*radius,y,sin(azimuth)*radius);
    float tilt=fract(Seed*0.61803399)*6.2831853;
    return vec3(axis.x,axis.y*cos(tilt)-axis.z*sin(tilt),axis.y*sin(tilt)+axis.z*cos(tilt));
}
