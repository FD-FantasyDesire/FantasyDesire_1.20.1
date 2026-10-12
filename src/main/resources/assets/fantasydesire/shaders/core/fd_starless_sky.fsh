#version 150
uniform sampler2D DepthSampler;
uniform mat4 InvViewProj;
uniform mat4 ViewProj;
uniform vec2 ScreenSize;
uniform vec3 OpeningCenter; // 固定施放中心相对实际透视原点的世界坐标，格。
uniform float OpeningRadius; // 水平裂口的世界半径，格。
uniform float EffectAge; // 施放后的游戏秒。
uniform float SkyTime; // 与 cosmic_cleave 共用的单调动画秒数。
uniform float LifeOpacity;
uniform float Seed;
const float StarDensity = 0.67;
const float NebulaStrength = 1.0;
const float PlanetStrength = 1.0;
#moj_import <fantasydesire:fd_cosmic_sky_common.glsl>
#moj_import <fantasydesire:fd_cosmic_sky.glsl>
out vec4 fragColor;
// 固定世界水平面上的放射碎玻璃：共享角顶点保证衔接，中心不覆盖网格。
const float GLASS_TAU = 6.28318530718;
const float GLASS_SECTORS = 22.0;
const float GLASS_STEP = GLASS_TAU / GLASS_SECTORS;
float glassRandom(float id, float channel) {
    return hash23(vec2(mod(id + GLASS_SECTORS, GLASS_SECTORS), channel)).x;
}
float spokeAngle(float id) {
    return id * GLASS_STEP + (glassRandom(id, 19.0) - 0.5) * GLASS_STEP * 0.86;
}
vec2 angularPoint(float angle, float radius) {
    return vec2(cos(angle), sin(angle)) * radius;
}
float segmentDistance(vec2 p, vec2 a, vec2 b) {
    vec2 v = b - a;
    return length(p - a - v * clamp(dot(p - a, v) / max(dot(v, v), 0.000001), 0.0, 1.0));
}
// 射线与有限扇区边相交得到多边形边界，不能用平滑径向噪声替代锯齿断口。
float polygonRadius(float angle, vec2 a, vec2 b) {
    vec2 ray = vec2(cos(angle), sin(angle)), v = b - a;
    float denominator = ray.x * v.y - ray.y * v.x;
    if (abs(denominator) < 0.000001) return length(a);
    return max(0.001, (a.x * v.y - a.y * v.x) / denominator);
}
float crackRingRadius(float vertex, float ring) {
    return 1.16 + (glassRandom(vertex, 31.0 + ring) - 0.5) * 0.20;
}
float triangleCoverage(vec2 p, vec2 a, vec2 b, vec2 c, float aa) {
    vec2 ab = b - a, bc = c - b, ca = a - c;
    float orientation = ab.x * (c.y-a.y) - ab.y * (c.x-a.x);
    float signValue = orientation < 0.0 ? -1.0 : 1.0;
    float d = min(min((ab.x*(p.y-a.y)-ab.y*(p.x-a.x))/max(length(ab),0.0001),
                      (bc.x*(p.y-b.y)-bc.y*(p.x-b.x))/max(length(bc),0.0001)),
                      (ca.x*(p.y-c.y)-ca.y*(p.x-c.x))/max(length(ca),0.0001));
    // 三角形按调用端的逆时针顶点构造；反向时单独反转三个边。
    if (signValue < 0.0) {
        d = min(min(-(ab.x*(p.y-a.y)-ab.y*(p.x-a.x))/max(length(ab),0.0001),
                     -(bc.x*(p.y-b.y)-bc.y*(p.x-b.x))/max(length(bc),0.0001)),
                     -(ca.x*(p.y-c.y)-ca.y*(p.x-c.x))/max(length(ca),0.0001));
    }
    return smoothstep(-aa, aa, d);
}
void main() {
    vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1));
    vec4 farPoint = InvViewProj * vec4(uv * 2.0 - 1.0, 1, 1);
    if (abs(farPoint.w) < 0.000001) discard;
    vec3 ray = unit(farPoint.xyz / farPoint.w, vec3(0,0,-1));
    float pixelAngle = max(length(fwidth(ray)), 0.0001);
    if (LifeOpacity <= 0.0001 || EffectAge <= 0.0 || abs(ray.y) <= 0.001) discard;
    float planeDistance = OpeningCenter.y / ray.y;
    if (planeDistance <= 0.0) discard;
    vec3 planePoint = ray * planeDistance;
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
    vec2 p = (ray.xz * planeDistance - OpeningCenter.xz) / max(OpeningRadius, 0.001);
    float r = length(p);
    if (r > 1.55) discard; // 包围域在裂纹自然退场范围外，无可见裁切边。
    float aa = max(length(fwidth(p)), 0.0008);
    float angle = mod(atan(p.y,p.x) + GLASS_TAU, GLASS_TAU);
    float approximate = floor(angle / GLASS_STEP);
    float sector = approximate;
    float leftAngle = 0.0, rightAngle = GLASS_STEP;
    // 只查相邻三扇区，角扰动小于半扇区；首尾按展开角匹配，无接缝。
    for (int j = -1; j <= 1; j++) {
        float candidate = approximate + float(j);
        float left = spokeAngle(candidate), right = spokeAngle(candidate + 1.0);
        if (angle >= left && angle < right) {
            sector = candidate; leftAngle = left; rightAngle = right;
        }
    }
    float middleAngle = mix(leftAngle, rightAngle, 0.38 + glassRandom(sector, 23.0) * 0.24);
    float ra = 0.64 + glassRandom(sector, 41.0) * 0.36;
    float rb = 0.64 + glassRandom(sector + 1.0, 41.0) * 0.36;
    float rm = 0.52 + glassRandom(sector, 43.0) * 0.48;
    vec2 a = angularPoint(leftAngle, ra), b = angularPoint(rightAngle, rb);
    vec2 middle = angularPoint(middleAngle, rm);
    float finalEdge = angle < middleAngle ? polygonRadius(angle,a,middle) : polygonRadius(angle,middle,b);
    // 每扇区四段玻璃从撞击中心向外脱落，错时且仅短暂过渡，最终边界固定。
    float expansion = 0.0;
    for (int layer = 0; layer < 4; layer++) {
        float birth = 0.16 + float(layer) * 0.25 + glassRandom(sector, 53.0 + float(layer)) * 0.16;
        expansion += smoothstep(birth, birth + 0.11, EffectAge) * 0.25;
    }
    float edge = finalEdge * expansion;
    float hole = (1.0 - smoothstep(edge-aa,edge+aa,r)) * step(0.001,expansion);
    float crackWidth = 0.0035 + glassRandom(sector, 61.0) * 0.005;
    float crackDistance = min(segmentDistance(p,vec2(0),angularPoint(leftAngle,1.48)),
                              segmentDistance(p,vec2(0),angularPoint(rightAngle,1.48)));
    // 只保留一道非同心连接折线和少量短斜裂口，减少外围碎裂覆盖。
    for (int ring = 0; ring < 1; ring++) {
        float ringValue = float(ring);
        vec2 start = angularPoint(leftAngle,crackRingRadius(sector,ringValue));
        vec2 end = angularPoint(rightAngle,crackRingRadius(sector+1.0,ringValue));
        crackDistance = min(crackDistance,segmentDistance(p,start,end));
        if (ring == 0 && glassRandom(sector,67.0) > 0.42)
            crackDistance = min(crackDistance,segmentDistance(p,middle,end));
    }
    // 开场裂纹先冲向外围，再破出空洞；外围宽度/强度自然衰减，没有圆形硬边。
    float fractureFront = smoothstep(0.02,0.46,EffectAge) * 1.55;
    float fractured = 1.0 - smoothstep(fractureFront-0.12,fractureFront+0.12,r);
    float outerFade = 1.0 - smoothstep(1.08,1.48,r);
    float crack = (1.0-smoothstep(crackWidth,crackWidth+aa,crackDistance)) * fractured * outerFade * (1.0-hole);
    float edgeDistance = abs(r-edge);
    float brokenRim = (1.0-smoothstep(0.003,0.003+aa,edgeDistance)) * step(0.001,expansion);
    // 断口附近保留附着的三角残片，尖端从不伸入中心半径 0.45；空洞内部完全无玻璃。
    float shard = 0.0;
    if (glassRandom(sector,71.0) > 0.35 && expansion > 0.001) {
        vec2 baseA = a * expansion * 1.025, baseB = middle * expansion * 1.025;
        vec2 tip = angularPoint(mix(leftAngle,middleAngle,0.35+glassRandom(sector,73.0)*0.4),
                max(0.45, min(ra,rm)-0.10-glassRandom(sector,75.0)*0.13)) * expansion;
        shard = triangleCoverage(p,baseA,baseB,tip,aa) * smoothstep(0.1,0.3,expansion);
        float shardEdge = min(segmentDistance(p,baseA,tip),segmentDistance(p,baseB,tip));
        brokenRim = max(brokenRim,(1.0-smoothstep(0.002,0.002+aa,shardEdge))*step(0.001,shard));
    }
    vec3 tint = mix(vec3(0.36,0.22,0.65),vec3(0.7,0.85,1.0),glassRandom(sector,81.0));
    // 裂缝露出同一宇宙；玻璃残片在上层，中心 hole 内不再叠加裂纹网格。
    float opening = max(hole,crack * 0.85);
    vec3 color = vec3(0);
    if (opening > 0.0001) color = universe(ray,pixelAngle,max(SkyTime,0.0)) * opening;
    color = mix(color,vec3(0.025,0.018,0.045),shard * 0.92);
    color += tint * (crack * 0.52 + brokenRim * 0.6);
    float alpha = max(opening,max(shard*0.92,max(crack*0.72,brokenRim*0.65)));
    if (alpha < 0.0001) discard;
    // 全屏四边形固定在近裁面；把裂口所在世界平面的深度写回主深度，
    // 使后续特效和实体可以按真实平面遮挡它，而不是把天空贴在最顶层。
    gl_FragDepth = clamp(planeClip.z / planeClip.w * 0.5 + 0.5, 0.0, 1.0);
    fragColor = vec4(color * LifeOpacity,alpha * LifeOpacity);
}
