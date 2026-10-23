#version 150
#moj_import <rainbowbombardment:common.glsl>

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D GeometrySampler;
uniform mat4 InverseViewProjection;
uniform vec3 CameraPosition;
uniform vec2 ScreenSize;
uniform int RaySteps;
uniform float Cinematic;
uniform float Feedback;
uniform int InstanceCount;
in vec2 texCoord;
flat in vec4 emitterProjection;
flat in vec4 impactProjection;
out vec4 fragColor;

vec3 unproject(vec2 uv, float depth) {
    vec4 p = InverseViewProjection * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return p.xyz / (abs(p.w) < 1e-7 ? 1e-7 : p.w);
}
vec2 sphereInterval(vec3 ro, vec3 rd, vec3 center, float radius) {
    vec3 p = ro - center;
    float b = dot(p, rd), h = b * b - dot(p, p) + radius * radius;
    if (h <= 0.0) return vec2(1.0, -1.0);
    h = sqrt(h);
    return vec2(-b - h, -b + h);
}
// 有限圆柱：侧面和端面同时求交，处理沿轴观察及相机进入束体。
vec2 cylinderInterval(vec3 ro, vec3 rd, vec3 axis, float extent, float radius) {
    vec3 p = ro - Source;
    float u = dot(p, axis), v = dot(rd, axis);
    vec3 radialP = p - axis * u, radialD = rd - axis * v;
    float a = dot(radialD, radialD), b = dot(radialP, radialD);
    float c = dot(radialP, radialP) - radius * radius;
    vec2 range = vec2(-10000, 10000);
    if (a < 1e-8) { if (c > 0.0) return vec2(1,-1); }
    else {
        float h = b * b - a * c;
        if (h <= 0.0) return vec2(1,-1);
        range = vec2(-b - sqrt(h), -b + sqrt(h)) / a;
    }
    if (abs(v) < 1e-7) { if (u < 0.0 || u > extent) return vec2(1,-1); }
    else {
        vec2 caps = vec2(-u, extent - u) / v;
        range = vec2(max(range.x, min(caps.x,caps.y)), min(range.y, max(caps.x,caps.y)));
    }
    return range;
}

vec3 beamLight(vec3 ro, vec3 rd, float limit, float t, vec3 axis, vec3 side, vec3 up, float extent) {
    float fire = firingAt(t), sc = safeScale();
    if (fire <= 0.0 || extent < 0.001) return vec3(0);
    vec2 range = cylinderInterval(ro, rd, axis, extent, 2.4 * sc);
    range = vec2(max(range.x, 0.0), min(range.y, limit));
    if (range.y <= range.x) return vec3(0);
    int steps = clamp(RaySteps, 32, 128);
    float stride = (range.y - range.x) / float(steps);
    vec3 sum = vec3(0);
    for (int i = 0; i < 128; ++i) {
        if (i >= steps) break;
        vec3 p = ro + rd * (range.x + (float(i) + 0.5) * stride) - Source;
        float z = dot(p, axis);
        vec2 q = vec2(dot(p, side), dot(p, up)) / sc;
        // 层流、细纹和向地面高速运动的压缩节；形状始终围绕有限主轴。
        float radius = length(q);
        float ripple = sin(z * 10.0 / sc - t * 43.0);
        float width = 0.57 + 0.04 * ripple + 0.025 * sin(z * 23.0 / sc + t * 19.0);
        float core = gauss(radius, width * 0.28);
        float body = gauss(radius, width) * (0.82 + 0.18 * sin(z * 65.0 / sc - t * 110.0));
        float mantle = gauss(radius - 0.62, 0.21);
        vec3 color = spectrum(q.x * 0.58 + z * 0.055 / sc - t * 0.12);
        float edgeFade = (1.0 - smoothstep(1.7, 2.4, radius));
        float cap = smoothstep(0.0, 0.15 * sc, z) * (1.0 - smoothstep(extent - 0.18 * sc, extent, z));
        sum += (vec3(1.0,0.97,0.91) * core * 24.0 + color * (body * 5.5 + mantle * 1.4)
              + spectrum(z * 0.04 - t * 0.08) * gauss(radius, 1.45) * 0.075)
              * edgeFade * cap * stride / sc;
    }
    return sum * fire;
}

vec3 plasmaLight(vec3 ro, vec3 rd, float limit, float t, vec3 center, float radius, float strength, bool impact) {
    if (strength <= 0.0) return vec3(0);
    float sc = safeScale();
    vec2 range = sphereInterval(ro, rd, center, radius * sc);
    range = vec2(max(range.x,0.0), min(range.y, limit));
    if (range.y <= range.x) return vec3(0);
    int count = clamp(RaySteps / 2, 20, 56);
    float stride = (range.y - range.x) / float(count);
    vec3 sum = vec3(0);
    for (int i = 0; i < 56; ++i) {
        if (i >= count) break;
        vec3 q = (ro + rd * (range.x + (float(i)+0.5)*stride) - center) / sc;
        float r = length(q);
        float heightMask = impact ? smoothstep(-0.18,0.02,q.y + 0.55) : 1.0;
        vec3 flow = q * 2.9 + vec3(Seed, -t * 3.6, t * 0.8);
        float n = noise3(flow) * 0.68 + noise3(flow * 2.05) * 0.32;
        float inner = gauss(r, impact ? 0.60 : 0.23);
        float fog = gauss(r, radius * 0.64) * smoothstep(0.24,0.73,n);
        float envelope = 1.0 - smoothstep(radius * 0.75, radius, r);
        vec3 hue = spectrum(r * 0.31 + n * 0.55 - t * 0.12);
        sum += (hue * fog * (impact ? 3.5 : 2.0) + vec3(1.0,0.86,0.68) * inner * 12.0)
             * envelope * heightMask * strength * stride / sc;
    }
    return sum;
}

vec3 groundLight(vec3 p, float t, float aa) {
    vec3 q = (p - Target) / safeScale();
    float r = length(q.xz), a = angle2(q.xz);
    float receive = 1.0 - smoothstep(0.10,0.36,abs(q.y));
    float charge = chargeAt(t), hit = hitAt(t);
    float annulus = gauss(r - mix(3.1,1.2,smoothstep(0.0,1.25,t)), max(0.025,aa));
    float ticks = pow(max(cos(a * 24.0 + t * 0.7),0.0),22.0);
    vec3 light = spectrum(a / TAU + t * 0.09) * charge * (annulus * 1.8 + ticks * gauss(r - 2.4,0.12) * 0.9);
    for (int i = 0; i < 4; ++i) {
        float age = waveAge(t,i), life = waveLife(age);
        float radius = waveRadius(age) / safeScale();
        float width = max(aa, 0.07 + max(age,0.0)*0.035);
        float front = gauss(r - radius, width);
        float trail = gauss(r - radius + 0.18,0.30) * 0.16;
        light += spectrum(a / TAU + float(i)*0.18 - t*0.08) * (front*3.5 + trail) * life;
    }
    // 稳定角向热裂纹和近区受热；只作用于目标参考平面附近的表面。
    float angular = abs(sin(a * 13.0 + sin(r * 2.5 + Seed)*0.9));
    float cracks = 1.0 - smoothstep(0.018,0.055+aa,angular);
    float scar = cracks * smoothstep(0.35,0.9,r) * (1.0 - smoothstep(2.0,4.0,r));
    light += spectrum(a / TAU - r*0.10 + t*0.06) * (gauss(r,1.7)*0.32 + scar*1.2) * hit;
    return light * receive;
}

vec3 geometryBloom(vec2 uv) {
    vec2 pixel = 1.0 / max(ScreenSize,vec2(1));
    vec3 sum = vec3(0);
    // 从独立 RGBA16F 发光层取双尺度光晕；不读取当前写入目标。
    for (int i = 0; i < 12; ++i) {
        float a = float(i) * 2.39996323;
        float r = sqrt((float(i)+0.5)/12.0);
        vec2 d = vec2(cos(a),sin(a))*r;
        sum += texture(GeometrySampler, clamp(uv+d*pixel*7.0,vec2(0),vec2(1))).rgb * 0.040;
        sum += texture(GeometrySampler, clamp(uv+d*pixel*28.0,vec2(0),vec2(1))).rgb * 0.018;
    }
    return sum;
}

vec3 opticalFlare(vec2 uv, vec4 projected, float strength, float angle) {
    if (strength <= 0.0 || projected.w <= 0.01) return vec3(0);
    vec3 ndc = projected.xyz / projected.w;
    vec2 center = ndc.xy*0.5+0.5;
    if (any(lessThan(center,vec2(0))) || any(greaterThan(center,vec2(1)))) return vec3(0);
    // 光源中心先接受深度检验；被墙挡住时不绘制屏幕光学眩光。
    float occluder = texture(DepthSampler,center).r;
    if (ndc.z*0.5+0.5 > occluder+0.000001) return vec3(0);
    vec2 q = uv-center;
    q.x *= ScreenSize.x/max(ScreenSize.y,1.0);
    float size = clamp(24.0/projected.w,0.3,2.5);
    q /= size;
    vec2 rotated = vec2(q.x*cos(angle)-q.y*sin(angle),q.x*sin(angle)+q.y*cos(angle));
    float horizontal = gauss(q.y,0.0012)*gauss(q.x,0.18);
    float crossRay = gauss(rotated.x,0.0016)*gauss(rotated.y,0.075)
                   + gauss(rotated.y,0.0016)*gauss(rotated.x,0.075);
    float halo = gauss(length(q),0.043)*0.16;
    vec3 hue = spectrum(q.x*2.4+angle*0.18);
    return (vec3(0.72,0.90,1.0)*horizontal*1.7+mix(hue,vec3(1),0.4)*crossRay*0.7+hue*halo)*strength;
}

void main() {
    vec2 uv = gl_FragCoord.xy / max(ScreenSize,vec2(1));
    vec4 original = texture(SceneSampler,uv);
    float t = effectTime();
    if (t <= 0.0 || t >= END_TIME || Intensity <= 0.0 || InstanceCount < 1 || length(Target-Source) < 0.01) {
        fragColor = original;
        return;
    }
    vec3 ro = CameraPosition, rd = normalize(unproject(uv,0.9999)-ro);
    float depth = texture(DepthSampler,uv).r;
    vec3 surface = unproject(uv,depth);
    float limit = depth < 0.999999 ? max(dot(surface-ro,rd)-0.008,0.0) : 180.0;
    vec3 axis, side, up;
    float beamLength;
    beamBasis(axis,side,up,beamLength);
    float charge = chargeAt(t), fire = firingAt(t), hit = hitAt(t), life = alive(t);
    float grade = sat(Cinematic) * life;
    vec3 scene = original.rgb;
    if (depth >= 0.999999) {
        vec3 night = mix(vec3(0.007,0.013,0.035),vec3(0.022,0.048,0.085),sat(0.5-rd.y));
        vec3 cell = floor(rd*560.0);
        float star = smoothstep(0.9982,1.0,hash13(cell));
        night += vec3(0.35,0.54,0.8)*star*0.22;
        scene = mix(scene,night,grade);
    } else {
        scene = mix(scene,scene*vec3(0.075,0.105,0.19),grade);
        float pool = gauss(length((surface-Target).xz)/safeScale(),5.0) * hit;
        scene += original.rgb * spectrum(length((surface-Target).xz)*0.085-t*0.08) * pool * 0.20;
    }
    vec3 light = beamLight(ro,rd,limit,t,axis,side,up,beamLength*travelAt(t));
    light += plasmaLight(ro,rd,limit,t,Source,1.75,charge*1.1 + fire*0.40,false);
    float blastAge = max(t-HIT_TIME,0.0);
    float blastPulse = exp(-blastAge*6.0)*smoothstep(HIT_TIME,HIT_TIME+0.035,t);
    vec3 plumeCenter = Target+vec3(0,0.55*safeScale(),0);
    light += plasmaLight(ro,rd,limit,t,plumeCenter,2.7,hit*0.55+blastPulse*2.0,true);
    // 二次球壳冲击：解析交点，不在体积循环中搜索薄壳。
    if (blastAge > 0.0 && blastAge < 1.15) {
        float radius = (0.4+blastAge*5.2)*safeScale();
        vec2 range = sphereInterval(ro,rd,Target,radius);
        float entry = range.x > 0.0 ? range.x : range.y;
        if (range.y > range.x && entry > 0.0 && entry < limit) {
            vec3 q = (ro+rd*entry-Target)/max(radius,0.001);
            float rim = pow(sat(1.0-abs(dot(q,rd))),3.0);
            float pattern = 0.55+0.45*sin(angle2(q.xz)*23.0+q.y*19.0-t*12.0);
            light += spectrum(q.y*0.5+angle2(q.xz)/TAU) * rim * pattern
                   * (1.0-smoothstep(0.22,1.15,blastAge))*1.3;
        }
    }
    float aa = max(length(dFdx(surface)),length(dFdy(surface))) / safeScale();
    if (depth < 0.999999) light += groundLight(surface,t,clamp(aa,0.015,0.16));
    light += texture(GeometrySampler,uv).rgb + geometryBloom(uv);
    light += opticalFlare(uv,emitterProjection,(charge*0.8+fire*0.42)*sat(Feedback),t*0.25+0.45);
    light += opticalFlare(uv,impactProjection,(hit*0.75+blastPulse*2.2)*sat(Feedback),-0.45);
    light *= clamp(Intensity,0.0,3.0);
    vec3 mapped = 1.0 - exp(-max(light,vec3(0))*1.15);
    vec3 color = scene + mapped*(1.0-scene);
    float flash = blastPulse*0.16*sat(Feedback);
    color = mix(color,vec3(0.85,0.94,1.0),flash);
    float vignette = 1.0 - sat(Feedback)*life*0.22*pow(length((uv-0.5)*1.25),1.5);
    fragColor = vec4(color*vignette,original.a);
}
