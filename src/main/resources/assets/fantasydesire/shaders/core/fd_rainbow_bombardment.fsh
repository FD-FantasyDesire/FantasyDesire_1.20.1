#version 150
#moj_import <fantasydesire:fd_rainbow_common.glsl>

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D GeometrySampler;
uniform mat4 InverseViewProjection;
uniform vec3 CameraPosition;
uniform vec2 ScreenSize;
uniform int RaySteps;
uniform int PreviewComposite;

uniform int InstanceCount;
in vec2 texCoord;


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
        float ripple = sin(z * 10.0 / sc - animationTime(t) * 43.0);
        float width = 0.57 + 0.04 * ripple + 0.025 * sin(z * 23.0 / sc + animationTime(t) * 19.0);
        float core = gauss(radius, width * 0.28);
        float body = gauss(radius, width) * (0.82 + 0.18 * sin(z * 65.0 / sc - animationTime(t) * 110.0));
        float mantle = gauss(radius - 0.62, 0.21);
        vec3 color = spectrum(q.x * 0.58 + z * 0.055 / sc - animationTime(t) * 0.12);
        float edgeFade = (1.0 - smoothstep(1.7, 2.4, radius));
        float cap = smoothstep(0.0, 0.15 * sc, z) * (1.0 - smoothstep(extent - 0.18 * sc, extent, z));
        sum += (vec3(1.0,0.97,0.91) * core * 24.0 + color * (body * 5.5 + mantle * 1.4)
              + spectrum(z * 0.04 - animationTime(t) * 0.08) * gauss(radius, 1.45) * 0.075)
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
        vec3 flow = q * 2.9 + vec3(Seed, -animationTime(t) * 3.6, animationTime(t) * 0.8);
        float n = noise3(flow) * 0.68 + noise3(flow * 2.05) * 0.32;
        float inner = gauss(r, impact ? 0.60 : 0.23);
        float fog = gauss(r, radius * 0.64) * smoothstep(0.24,0.73,n);
        float envelope = 1.0 - smoothstep(radius * 0.75, radius, r);
        vec3 hue = spectrum(r * 0.31 + n * 0.55 - animationTime(t) * 0.12);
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
    float ticks = pow(max(cos(a * 24.0 + animationTime(t) * 0.7),0.0),22.0);
    vec3 light = spectrum(a / TAU + animationTime(t) * 0.09) * charge * (annulus * 1.8 + ticks * gauss(r - 2.4,0.12) * 0.9);
    for (int i = 0; i < 4; ++i) {
        float age = waveAge(t,i), life = waveLife(age);
        float radius = waveRadius(age) / safeScale();
        float width = max(aa, 0.07 + max(age,0.0)*0.035);
        float front = gauss(r - radius, width);
        float trail = gauss(r - radius + 0.18,0.30) * 0.16;
        light += spectrum(a / TAU + float(i)*0.18 - animationTime(t) * 0.08) * (front*3.5 + trail) * life;
    }
    // 稳定角向热裂纹和近区受热；只作用于目标参考平面附近的表面。
    float angular = abs(sin(a * 13.0 + sin(r * 2.5 + Seed)*0.9));
    float cracks = 1.0 - smoothstep(0.018,0.055+aa,angular);
    float scar = cracks * smoothstep(0.35,0.9,r) * (1.0 - smoothstep(2.0,4.0,r));
    light += spectrum(a / TAU - r*0.10 + animationTime(t) * 0.06) * (gauss(r,1.7)*0.32 + scar*1.2) * hit;
    return light * receive;
}

// 预览只读独立工具附件；游戏内为零，光束与流束累加到同一个独立 HDR 目标。
void main() {
    vec2 uv = gl_FragCoord.xy / max(ScreenSize,vec2(1));
    float t = effectTime();
    vec3 light = vec3(0);
    if (t > 0.0 && t < END_TIME && Intensity > 0.0 && InstanceCount > 0 && length(Target-Source) >= 0.01) {
        vec3 ro = CameraPosition, rd = normalize(unproject(uv,0.9999)-ro);
        float depth = texture(DepthSampler,uv).r;
        vec3 surface = unproject(uv,depth);
        float limit = depth < 0.999999 ? max(dot(surface-ro,rd)-0.008,0.0) : 180.0;
        vec3 axis, side, up;
        float extent;
        beamBasis(axis,side,up,extent);
        float charge = chargeAt(t), fire = firingAt(t), hit = hitAt(t);
        light = beamLight(ro,rd,limit,t,axis,side,up,extent*travelAt(t));
        light += plasmaLight(ro,rd,limit,t,Source,1.75,charge*1.1+fire*0.40,false);
        float age = max(animationTime(t)-HIT_TIME,0.0);
        float pulse = exp(-age*6.0)*smoothstep(HIT_TIME,HIT_TIME+0.035,t);
        light += plasmaLight(ro,rd,limit,t,Target+vec3(0,0.55*safeScale(),0),2.7,hit*0.55+pulse*2.0,true);
        if (age > 0.0 && age < 1.15) {
            float radius = (0.4+age*5.2)*safeScale();
            vec2 interval = sphereInterval(ro,rd,Target,radius);
            float entry = interval.x > 0.0 ? interval.x : interval.y;
            if (interval.y > interval.x && entry > 0.0 && entry < limit) {
                vec3 q = (ro+rd*entry-Target)/max(radius,0.001);
                float rim = pow(sat(1.0-abs(dot(q,rd))),3.0);
                float pattern = 0.55+0.45*sin(angle2(q.xz)*23.0+q.y*19.0-animationTime(t) * 12.0);
                light += spectrum(q.y*0.5+angle2(q.xz)/TAU)*rim*pattern
                       *(1.0-smoothstep(0.22,1.15,age))*1.3;
            }
        }
        float aa = max(length(dFdx(surface)),length(dFdy(surface)))/safeScale();
        if (depth < 0.999999) light += groundLight(surface,t,clamp(aa,0.015,0.16));
        light *= clamp(Intensity,0.0,3.0);
    }
    if (PreviewComposite != 0) {
        vec4 scene = texture(SceneSampler,uv);
        light += texture(GeometrySampler,uv).rgb;
        vec2 pixel = 1.0/max(ScreenSize,vec2(1));
        for (int i=0;i<12;++i) {
            float angle=float(i)*2.39996323, radius=sqrt((float(i)+0.5)/12.0);
            vec2 d=vec2(cos(angle),sin(angle))*radius*pixel;
            light += texture(GeometrySampler,clamp(uv+d*7.0,vec2(0),vec2(1))).rgb*0.040;
            light += texture(GeometrySampler,clamp(uv+d*28.0,vec2(0),vec2(1))).rgb*0.018;
        }
        vec3 mapped=1.0-exp(-max(light,vec3(0))*1.15);
        // JSON 为加法混合，工具已绘制场景；这里只输出新增光，零强度时精确返回基线。
        fragColor=vec4(mapped*(1.0-scene.rgb),0);
    } else fragColor=vec4(light,0);
}
