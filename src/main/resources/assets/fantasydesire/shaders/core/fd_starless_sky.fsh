#version 150
uniform sampler2D DepthSampler;
uniform mat4 InvViewProj;
uniform mat4 ViewProj;
uniform vec2 ScreenSize;
uniform vec3 OpeningCenter; // 固定施放中心相对实际透视原点的世界坐标，格。
uniform float OpeningRadius; // 水平裂口的基准半径，格。
uniform float EffectAge; // 施放后的游戏秒。
uniform float SkyTime; // 与 cosmic_cleave 共用的单调动画秒数。
uniform float LifeOpacity;
uniform float Seed;
const float StarDensity = 0.67;
const float NebulaStrength = 1.0;
const float PlanetStrength = 1.0;
#moj_import <fantasydesire:fd_cosmic_sky_common.glsl>
#moj_import <fantasydesire:fd_cosmic_sky.glsl>
#moj_import <fantasydesire:fd_charged_rim.glsl>
out vec4 fragColor;
// 不等距宽断面、细裂尖和向内残留的玻璃共用同一条闭合轮廓。
const float GLASS_TAU = 6.28318530718;
const float OPENING_SCALE = 1.16;
const int RIM_COUNT = 36;
const vec2 RIM[RIM_COUNT] = vec2[RIM_COUNT](
    vec2(0.00,0.72), vec2(0.20,0.89), vec2(0.30,0.76), vec2(0.46,0.99),
    vec2(0.55,0.79), vec2(0.69,0.61), vec2(0.87,0.75), vec2(0.96,0.91),
    vec2(1.10,0.83), vec2(1.43,0.65), vec2(1.59,0.89), vec2(1.76,0.76),
    vec2(1.97,0.84), vec2(2.18,0.72), vec2(2.36,0.96), vec2(2.49,0.76),
    vec2(2.69,0.80), vec2(2.80,0.99), vec2(2.96,0.69), vec2(3.23,0.73),
    vec2(3.48,0.90), vec2(3.69,0.77), vec2(3.84,0.63), vec2(4.11,0.75),
    vec2(4.29,0.98), vec2(4.44,0.81), vec2(4.62,0.68), vec2(4.86,0.84),
    vec2(5.09,0.95), vec2(5.20,0.70), vec2(5.43,0.73), vec2(5.62,0.93),
    vec2(5.73,0.81), vec2(5.89,0.77), vec2(6.04,0.64), vec2(6.19,0.82)
);
float glassRandom(float id, float channel) {
    return hash23(vec2(id,channel)).x;
}
vec2 rimVertex(int index) {
    vec2 polar = RIM[index];
    return vec2(cos(polar.x),sin(polar.x))*polar.y;
}
float cross2(vec2 a, vec2 b) { return a.x*b.y-a.y*b.x; }
float segmentDistance(vec2 p, vec2 a, vec2 b) {
    vec2 v = b - a;
    return length(p - a - v * clamp(dot(p - a, v) / max(dot(v, v), 0.000001), 0.0, 1.0));
}
float crackStroke(vec2 p, vec2 a, vec2 b, float wa, float wb, float aa) {
    vec2 v = b-a;
    float t = clamp(dot(p-a,v)/dot(v,v),0.0,1.0);
    float width = mix(wa,wb,t);
    float d = length(p-a-v*t);
    return (1.0-smoothstep(max(0.0,width-aa),width+aa,d))*smoothstep(0.0,0.0025,width);
}
float fracture(vec2 p, float aa, int index, vec2 elbow, vec2 end, vec2 fork, float power) {
    vec2 root = rimVertex(index), start = vec2(-0.018,0.022);
    vec2 lo = min(min(start,elbow),min(end,fork)), hi = max(max(start,elbow),max(end,fork));
    if (any(lessThan(p,lo-aa-0.01)) || any(greaterThan(p,hi+aa+0.01))) return 0.0;
    // 主裂沿真实崩口尖端延伸，在折点分出较细的支线，末端自然收尖。
    float main = max(crackStroke(p,start,root,0.0046,0.0036,aa),
                     crackStroke(p,root,elbow,0.0036,0.0025,aa));
    main = max(main,crackStroke(p,elbow,end,0.0025,0.0,aa));
    return max(main,crackStroke(p,elbow,fork,0.0020,0.0,aa)*0.66)*power;
}
float crackedGlass(vec2 p, float aa) {
    float crack = fracture(p,aa,1,vec2(1.06,0.21),vec2(1.46,0.16),vec2(1.25,0.00),0.68);
    crack = max(crack,fracture(p,aa,3,vec2(1.04,0.59),vec2(1.15,0.88),vec2(0.85,0.88),1.0));
    crack = max(crack,fracture(p,aa,10,vec2(-0.02,1.03),vec2(-0.19,1.37),vec2(0.52,1.13),0.72));
    crack = max(crack,fracture(p,aa,17,vec2(-1.10,0.35),vec2(-1.46,0.20),vec2(-0.87,0.86),1.0));
    crack = max(crack,fracture(p,aa,20,vec2(-1.04,-0.43),vec2(-1.33,-0.59),vec2(-0.89,-0.78),0.74));
    crack = max(crack,fracture(p,aa,24,vec2(-0.46,-1.04),vec2(-0.48,-1.44),vec2(-0.80,-1.10),0.92));
    crack = max(crack,fracture(p,aa,28,vec2(0.44,-1.07),vec2(0.45,-1.42),vec2(0.80,-1.17),0.72));
    // 少数横裂截出完整玻璃多边形；不绕洞口画一整圈网。
    crack = max(crack,crackStroke(p,vec2(-1.04,-0.43),vec2(-0.46,-1.04),0.0018,0.0012,aa)*0.48);
    return max(crack,crackStroke(p,vec2(-0.02,1.03),vec2(-0.87,0.86),0.0013,0.0008,aa)*0.40);
}
float triangleDepth(vec2 p, vec2 a, vec2 b, vec2 c) {
    vec2 ab = b - a, bc = c - b, ca = a - c;
    float orientation = cross2(ab,c-a) < 0.0 ? -1.0 : 1.0;
    return min(min(cross2(ab,p-a)*orientation/max(length(ab),0.0001),
                   cross2(bc,p-b)*orientation/max(length(bc),0.0001)),
                   cross2(ca,p-c)*orientation/max(length(ca),0.0001));
}
vec4 glassFacet(float d, float aa, vec3 face, float flash) {
    float alpha = smoothstep(-aa,aa,d);
    float bevel = 1.0-smoothstep(0.0015,0.003+aa,d);
    return vec4((face+bevel*vec3(0.55,0.68,1.0)*flash)*alpha,alpha);
}
float glassBirth(float sector, float layer) {
    return 0.16+layer*0.25+glassRandom(sector,53.0+layer)*0.16;
}
float glassExpansion(int index) {
    if (EffectAge >= 1.18) return 1.0;
    float delay = glassRandom(float(index),53.0)*0.15;
    return dot(smoothstep(vec4(0),vec4(0.10),EffectAge-delay-vec4(0.14,0.36,0.62,0.92)),vec4(0.25));
}
vec4 flyingGlass(vec2 p, float aa, vec2 direction, vec2 anchor, float sector, float layer) {
    float age = EffectAge-glassBirth(sector,layer)-0.04;
    float variation = glassRandom(sector,89.0+layer);
    float life = 0.41+variation*0.23;
    if (age <= 0.0 || age >= life) return vec4(0);
    float t = age/life;
    vec2 tangent = vec2(-direction.y,direction.x), offset = p-anchor;
    vec2 q = vec2(dot(offset,direction),dot(offset,tangent));
    q -= vec2((0.12+0.23*variation)*t,(variation-0.5)*0.085*t);
    if (max(abs(q.x),abs(q.y)) > 0.10+aa) return vec4(0);
    // 平面内的投影翻折，碎片沿用裂口的世界深度。
    float phase = sector*2.31+layer*4.2;
    float tilt = sin(t*8.0+phase)*0.73;
    float fold = 0.16+0.84*abs(cos(t*8.5+phase));
    float size = (0.65+0.56*variation)*(1.0-0.26*t);
    q = mat2(cos(tilt),-sin(tilt),sin(tilt),cos(tilt))*q;
    float d = triangleDepth(q,vec2(-0.046,-0.044*fold)*size,
            vec2(0.075,-0.009*fold)*size,vec2(-0.021,0.048*fold)*size);
    float flash = 0.45+1.05*pow(0.5+0.5*cos(t*15.0+phase),6.0);
    vec3 face = mix(vec3(0.045,0.025,0.15),vec3(0.28,0.48,0.85),0.42*flash);
    return glassFacet(d,aa,face,flash)*smoothstep(0.0,0.12,t)*(1.0-smoothstep(0.58,1.0,t))*0.88;
}

void main() {
    vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1));
    vec4 farPoint = InvViewProj * vec4(uv * 2.0 - 1.0, 1, 1);
    vec3 ray = unit(farPoint.xyz*(farPoint.w < 0.0 ? -1.0 : 1.0)/max(abs(farPoint.w),0.000001),vec3(0,0,-1));
    float pixelAngle = max(length(fwidth(ray)), 0.0001);
    float planeDistance = OpeningCenter.y/((ray.y < 0.0 ? -1.0 : 1.0)*max(abs(ray.y),0.001));
    vec3 planePoint = ray * planeDistance;
    vec2 p = (planePoint.xz-OpeningCenter.xz)/max(OpeningRadius*OPENING_SCALE,0.001);
    float aa = clamp(length(fwidth(p))*0.63,0.00075,0.028);
    float r = length(p);
    if (LifeOpacity <= 0.0001 || EffectAge <= 0.0 || abs(farPoint.w) < 0.000001 ||
            abs(ray.y) <= 0.001 || planeDistance <= 0.0 || r > 1.55) discard;
    vec4 planeClip = ViewProj * vec4(planePoint, 1.0);
    if (planeClip.w <= 0.000001) discard;
    // 按裂口所在世界平面比较实际场景深度，允许在远处地形前显示，近处方块仍遮挡。
    float sceneDepth = texture(DepthSampler, uv).r;
    if (sceneDepth < 0.999999) {
        vec4 scenePoint = InvViewProj * vec4(uv * 2.0 - 1.0, sceneDepth * 2.0 - 1.0, 1.0);
        if (abs(scenePoint.w) < 0.000001) discard;
        float sceneDistance = dot(scenePoint.xyz / scenePoint.w, ray);
        if (planeDistance > sceneDistance + 0.02) discard;
    }
    float angle = mod(atan(p.y,abs(p.x)<0.000001 ? 0.000001 : p.x)+GLASS_TAU,GLASS_TAU);
    int index = 0, high = RIM_COUNT;
    for (int i = 0; i < 6 && high-index > 1; i++) {
        int mid = (index+high)/2;
        if (angle >= RIM[mid].x) index = mid;
        else high = mid;
    }
    int next = (index+1)%RIM_COUNT;
    vec2 a = rimVertex(index), b = rimVertex(next);
    vec2 left = a/RIM[index].y, right = b/RIM[next].y;
    float scaleA = glassExpansion(index), scaleB = glassExpansion(next);
    float nextAngle = next == 0 ? GLASS_TAU : RIM[next].x;
    float expansion = mix(scaleA,scaleB,smoothstep(RIM[index].x,nextAngle,angle));
    float openAmount = smoothstep(0.002,0.04,expansion);
    vec2 edgeA = a*max(scaleA,0.001), edgeB = b*max(scaleB,0.001);
    float edgeDistance = segmentDistance(p,edgeA,edgeB);
    if (openAmount > 0.0 && edgeDistance < 0.075+aa) {
        // 尖端附近，取相接线段的真实距离，避免径向宽度拉伸成发光尖刺。
        int prev = (index+RIM_COUNT-1)%RIM_COUNT, following = (next+1)%RIM_COUNT;
        vec2 prevPoint = rimVertex(prev)*max(glassExpansion(prev),0.001);
        vec2 nextPoint = rimVertex(following)*max(glassExpansion(following),0.001);
        edgeDistance = min(edgeDistance,min(segmentDistance(p,prevPoint,edgeA),segmentDistance(p,edgeB,nextPoint)));
    }
    edgeDistance *= cross2(edgeB-edgeA,p-edgeA) > 0.0 ? -1.0 : 1.0;
    // 星空只采样实际破开的区域；抗锯齿向内过渡，不渗到未碎裂的玻璃。
    float hole = smoothstep(0.0,aa,-edgeDistance)*openAmount;
    vec3 color = vec3(0);
    if (hole > 0.0001) color = universe(ray,pixelAngle,max(SkyTime,0.0))*hole;
    float alpha = hole;

    if (hole < 0.9999 && EffectAge > 0.018) {
        float front = smoothstep(0.01,0.41,EffectAge)*1.55;
        float fractured = (1.0-smoothstep(front-0.09,front+0.09,r))*smoothstep(0.018,0.086,EffectAge);
        if (fractured > 0.0) {
            float impact = 1.0-0.43*smoothstep(0.30,1.45,EffectAge);
            float crack = crackedGlass(p,aa*0.75)*fractured*impact*(1.0-hole);
            float nearRim = openAmount*(1.0-smoothstep(0.0,0.075,edgeDistance));
            color += mix(vec3(0.66,0.76,1.0),vec3(0.93,0.92,1.3),nearRim)*crack;
            alpha += crack*0.67;
        }
    }

    // 残留玻璃是轮廓向内的缺口；冷色切面沿未脱落一侧反光。
    float sector = float(index);
    if (edgeDistance >= 0.0 && edgeDistance < 0.11+aa &&
            openAmount > 0.0 && (index == 4 || index == 18 || index == 22 || index == 33)) {
        vec2 baseA = edgeA, baseB = edgeB;
        vec2 tip = mix(edgeA,edgeB,0.73)*1.13;
        float d = triangleDepth(p,baseA,baseB,tip);
        float gleam = 0.61+0.39*sin(EffectAge*7.0+sector*2.45);
        vec3 face = mix(vec3(0.035,0.015,0.10),vec3(0.18,0.24,0.48),
                clamp(gleam*(0.3+segmentDistance(p,baseA,baseB)*6.0),0.0,1.0));
        vec4 shard = glassFacet(d,aa,face,0.24+0.42*gleam)*smoothstep(0.06,0.28,expansion)*0.62;
        color = color*(1.0-shard.a)+shard.rgb;
        alpha = alpha*(1.0-shard.a)+shard.a;
    }

    if (EffectAge > 0.45 && EffectAge < 1.75 && r > 0.12 && r < 1.44 && index%4 == 1) {
        vec2 middle = mix(a,b,0.37+glassRandom(sector,77.0)*0.28);
        vec2 direction = normalize(middle);
        // 两拨崩片沿扇区飞出，向扇区边界柔和退隐，避免翻折时露出裁切线。
        float sectorFade = smoothstep(0.0,0.022,min(abs(cross2(p,left)),abs(cross2(p,right))));
        vec4 early = flyingGlass(p,aa,direction,middle*0.51,sector,1.0)*sectorFade;
        vec4 late = flyingGlass(p,aa,direction,middle*0.94,sector,3.0)*sectorFade;
        vec4 fragments = early*(1.0-late.a)+late;
        color = color*(1.0-fragments.a)+fragments.rgb;
        alpha = alpha*(1.0-fragments.a)+fragments.a;
    }

    // 电弧噪声只在断口窄带运行；外围裂纹不再计算星海。
    if (openAmount > 0.0)
        color += chargedRim(p,edgeDistance,aa*0.65,EffectAge)*openAmount;
    if (max(alpha,max(max(color.r,color.g),color.b))*LifeOpacity < 0.002) discard;
    // 全屏四边形固定在近裁面；把裂口所在世界平面的深度写回主深度，
    // 使后续特效和实体可以按真实平面遮挡它，而不是把天空贴在最顶层。
    gl_FragDepth = clamp(planeClip.z / planeClip.w * 0.5 + 0.5, 0.0, 1.0);
    fragColor = vec4(color * LifeOpacity,alpha * LifeOpacity);
}
