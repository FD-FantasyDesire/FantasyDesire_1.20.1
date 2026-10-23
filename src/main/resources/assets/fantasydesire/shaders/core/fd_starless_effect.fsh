#version 150

uniform sampler2D DepthSampler;
uniform sampler2D AuraSampler;
uniform mat4 InvViewProj;
uniform mat3 IViewRotMat;
uniform vec2 ScreenSize;
uniform vec2 RenderSize;
uniform int ResolvePass;       // -1=直接绘制，0=半分辨率云团，1=原分辨率细节与深度感知重建。
uniform vec3 EffectCenter;
uniform vec3 TailOffset;
uniform float EffectAge;       // 自星辰出生或引爆后的游戏秒数。
uniform float EffectRadius;    // 星核视觉范围或超新星伤害半径，单位格。
uniform float EffectSeed;
uniform float LifeOpacity;
uniform int Selected;
uniform int OwnerMarker;
uniform vec3 SlashRight;
uniform vec3 SlashUp;
uniform float ChargePower;
uniform float ActivationAge; // 激活后的游戏秒数；已有星阵不重播激活闪光。
uniform float SelectionRadius; // 普通星辰外圈及共享斩击判定半径，格。
uniform float FocusFade;     // 准星附近已激活节点的亮度系数。
uniform float RingMultiplier; // 服务器同步的综合伤害倍率，含斩击蓄力与普通 SA 引爆倍率。
uniform float RingRadius;     // 服务端当前最终爆炸半径，格，最多 64。
uniform float RingDamage;     // 存入的攻击伤害总和，尚未乘最终倍率。
uniform float ChargeRemaining; // 服务端截止 tick 减当前 tick，换算为游戏秒。
uniform float ChargeDuration;  // 初始五秒加累计斩星延时，游戏秒。
uniform int EffectMode;        // 0=星辰，1=爆炸，2=连线/光束，3=斩痕，4=汇聚；不得用 shader 决定伤害。
out vec4 fragColor;
const float PI = 3.14159265359;
const float TAU = 6.28318530718;
const int PAIR_COUNT = 7;
const int MAX_VOLUME_STEPS = 24;
const vec3 IVORY = vec3(1.0, 0.92, 0.75);
const vec3 CYAN = vec3(0.12, 0.72, 1.0);
// 汇聚读数只围绕中心十字；EffectRadius 是超新星的整体视觉/伤害范围，不能用作环半径。
const float NOVA_CORE_RING_RADIUS = 0.86;
const float NOVA_READOUT_LAYOUT_RADIUS = 2.5;
#moj_import <fantasydesire:fd_starless_convergence.glsl>
float sceneLimit;
float cloudAlpha = 0.0;
mat3 seedMatrix;
vec3 noiseOffset;

float hash(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float noise(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1,0,0)), f.x),
                   mix(hash(i + vec3(0,1,0)), hash(i + vec3(1,1,0)), f.x), f.y),
               mix(mix(hash(i + vec3(0,0,1)), hash(i + vec3(1,0,1)), f.x),
                   mix(hash(i + vec3(0,1,1)), hash(i + vec3(1,1,1)), f.x), f.y), f.z);
}

vec3 violet = vec3(0.38, 0.10, 1.0);
vec3 cyan = vec3(0.08, 0.70, 1.0);

float gaussian(float x, float width) {
    float w = max(width, 0.0001);
    return exp(-x * x / (w * w));
}

// 到相机正交平面的投影；与第三人称相机、行走晃动及预览相机一致。
bool billboard(vec3 ray, out float t, out vec2 p) {
    vec3 normal = normalize(IViewRotMat[2]);
    float denominator = dot(ray, normal);
    if (abs(denominator) < 0.00001) return false;
    t = dot(EffectCenter, normal) / denominator;
    if (t <= 0.001) return false;
    vec3 delta = ray * t - EffectCenter;
    p = vec2(dot(delta, IViewRotMat[0]), dot(delta, IViewRotMat[1]));
    return true;
}

vec3 star(vec3 ray, float sceneT) {
    float t;
    vec2 p;
    vec3 light = vec3(0);
    bool plane = billboard(ray, t, p);
    if (plane) {
        p /= max(0.01, EffectRadius / 1.6);
        float angle = EffectAge * 0.5 + EffectSeed * 0.01;
        vec2 q = mat2(cos(angle), -sin(angle), sin(angle), cos(angle)) * p;
        float radial = length(p);
        float visible = t <= sceneT + 0.025 ? 1.0 : 0.0;
        float pulse = 0.85 + 0.15 * sin(EffectAge * 4.0 + EffectSeed);
        float settled = ChargePower > 0.5 ? smoothstep(0.12, 0.55, ActivationAge) : 0.0;
        float core = gaussian(radial, mix(0.07, 0.018, settled));
        float narrow = mix(1.0, 0.32, settled);
        float rays = gaussian(q.x, narrow * (0.024 + 0.016 * exp(-abs(q.y) * 6.0))) * exp(-abs(q.y) * 3.4)
                   + gaussian(q.y, narrow * (0.024 + 0.016 * exp(-abs(q.x) * 6.0))) * exp(-abs(q.x) * 3.4);
        float halo = exp(-radial * 6.0) * (1.0 - smoothstep(0.9, 1.5, radial));
        // 十字星光及其亮心独立于场景深度，所有观察者都能在方块后看见；外围光晕仍按深度遮挡。
        float focus = ChargePower > 0.5 ? FocusFade : 1.0;
        light += pulse * focus * (vec3(2.3, 2.5, 3.0) * core * mix(1.0, 0.45, settled)
                          + mix(violet, cyan, 0.3) * rays * mix(1.7, 0.42, settled)
                          + visible * violet * halo * mix(0.35, 0.025, settled));
        // 视线到星辰中心的最短距离与 StarlessStar.select 使用相同的球形边界。
        // 不使用相机平面的 radial，避免近距离或画面边缘的透视误差及 EffectRadius 缩放。
        if (OwnerMarker != 0 && ChargePower < 0.5) {
            float radius = max(SelectionRadius, 0.01);
            float distanceToRay = length(cross(ray, EffectCenter));
            float ring = dot(ray, EffectCenter) > 0.0
                    ? gaussian(distanceToRay - radius, Selected != 0 ? 0.018 : 0.012) : 0.0;
            float bearing = atan(p.y, p.x);
            float segments = smoothstep(-0.3, 0.2, cos(bearing * 6.0 - EffectAge * 0.6));
            float aim = Selected != 0 ? 0.65 : 0.22;
            light += mix(violet, cyan, Selected != 0 ? 0.85 : 0.2) * ring * segments * aim;
        }
    }
    // 有限拖尾：射线与轨迹线段的最近点，退化线段不进入除法。
    vec3 a = EffectCenter, segment = TailOffset;
    float lengthSq = dot(segment, segment);
    if (lengthSq > 0.001) {
        float parallel = dot(ray, segment);
        float denominator = max(0.00001, lengthSq - parallel * parallel);
        float s = clamp((parallel * dot(ray, a) - dot(segment, a)) / denominator, 0.0, 1.0);
        vec3 point = a + segment * s;
        float along = dot(point, ray);
        float distance = length(point - ray * along);
        if (along > 0.0 && along <= sceneT + 0.025)
            light += mix(cyan, violet, s) * gaussian(distance, mix(0.08, 0.025, s)) * (1.0 - s) * 0.8;
    }
    return light * LifeOpacity;
}

// 云团、冲击前沿和中心响应由 SuperNovaConvergence 正式迁移，局部单位通过格数换算。
float hash31(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}
float noise3(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash31(i), hash31(i + vec3(1,0,0)), f.x),
                   mix(hash31(i + vec3(0,1,0)), hash31(i + vec3(1,1,0)), f.x), f.y),
               mix(mix(hash31(i + vec3(0,0,1)), hash31(i + vec3(1,0,1)), f.x),
                   mix(hash31(i + vec3(0,1,1)), hash31(i + vec3(1,1,1)), f.x), f.y), f.z);
}
float fbm(vec3 p) {
    float f = 0.0, a = 0.55;
    for (int i = 0; i < 4; ++i) {
        f += a * noise3(p);
        p = p.yzx * 2.03 + vec3(9.2, 3.8, 7.1);
        a *= 0.48;
    }
    return f;
}
vec4 centralStar(vec2 uv, float t, float seed, float explosionTime) {
    float age = t - explosionTime;
    if (age >= 0.45) return vec4(0.0);
    float charge = 0.0, rotation = 0.0, impact = 0.0;
    float response = explosionTime * 0.045;
    for (int j = 0; j < PAIR_COUNT; ++j) {
        float pair = float(j);
        float arrival = explosionTime - pairSchedule(pair, seed, explosionTime).y;
        // 每对接近并进入中心时推进一次平滑旋转，爆发继续使用同一个角度。
        float received = smoothstep(arrival - response, arrival + response * 0.4, t);
        charge += received;
        rotation += received * (0.35 + hash11(seed + pair * 3.1) * 0.13);
        impact += exp(-max(t - arrival, 0.0) / max(response, 0.001)) * step(arrival, t);
    }
    charge /= float(PAIR_COUNT);
    float angle = 0.13 + (hash11(seed + 41.0) - 0.5) * 0.55 + rotation;
    float blend = smoothstep(0.0, 0.045, age);
    float chargedSize = 0.050 + charge * 0.065 + impact * 0.008;
    float flashSize = 0.10 + 0.58 * (1.0 - exp(-max(age, 0.0) * 28.0));
    float size = mix(chargedSize, flashSize, blend);
    float life = smoothstep(0.0, explosionTime * 0.06, t);
    if (age > 0.0) life *= exp(-age * 9.0) * (1.0 - smoothstep(0.28, 0.45, age));
    float coverage = star(uv, size, angle) * life;
    float brightness = mix(1.6 + charge * 0.8 + impact * 0.15, 4.0, blend);
    return vec4(IVORY * coverage * brightness, coverage);
}

vec2 raySphere(vec3 ro, vec3 rd, float r) {
    float b = dot(ro, rd), h = b * b - dot(ro, ro) + r * r;
    if (h < 0.0) return vec2(-1.0);
    h = sqrt(h);
    return vec2(-b - h, -b + h);
}

// 径向噪声控制云团轮廓；连续三维噪声控制内部卷曲和破碎。
// 所有噪声绑定爆炸的局部空间并随半径膨胀，不绑定屏幕或相机方向。
vec4 cloudSample(vec3 local, vec3 viewRay, float radius, float age, float seed) {
    vec3 p = seedMatrix * local;
    p /= vec3(1.0 + 0.07 * sin(seed), 0.96, 1.04);
    vec3 q = p / max(radius, 0.001);
    float r = length(q);
    vec3 n = q / max(r, 0.001);
    vec3 offset = noiseOffset;
    float cavity = mix(0.12, 0.65, smoothstep(0.12, 1.65, age));
    if (r > 1.15 || r < max(cavity - 0.27, 0.0)) return vec4(0.0);
    float lobes = noise3(n * 4.3 + offset);
float boundary = 0.80 + lobes * 0.28;
    float outside = 1.0 - smoothstep(boundary - 0.085, boundary + 0.015, r);
    if (outside <= 0.0) return vec4(0.0);
    vec3 curl = vec3(noise3(q * 3.1 + offset), noise3(q.yzx * 3.1 + offset + 7.0),
                     noise3(q.zxy * 3.1 + offset + 13.0)) - 0.5;
    vec3 flow = q * 5.5 + curl * 1.65 + offset - n * age * 0.5;
    float cloud = fbm(flow);
    float inside = smoothstep(cavity - 0.15, cavity + 0.12, r + (cloud - 0.5) * 0.24);
    float breakup = smoothstep(1.15, 2.85, age);
    float cloudMask = smoothstep(0.29 + breakup * 0.32, 0.65 + breakup * 0.16, cloud);
    float density = outside * inside * cloudMask;
    density *= 1.0 - smoothstep(2.0, 3.1, age);
    if (density <= 0.0) return vec4(0.0);
    float detail = noise3(flow * 2.2 + curl);

    // 亮的卷边与暗的紫色体积同时存在，避免整团曝光为白球。
    vec3 limbNormal = local + vec3(0.0001);
    limbNormal /= max(length(limbNormal), 0.0001);
    float limb = pow(1.0 - abs(dot(limbNormal, viewRay)), 2.0);
    float hotEdge = exp(-sq((r - boundary + 0.055) / 0.042)) * (0.14 + limb * 1.5);
    float filaments = pow(sat(1.0 - abs(cloud - 0.54) * 13.0), 2.0)
                    * smoothstep(0.25, 0.8, detail);
    float heat = exp(-age * 8.0);
    vec3 hue = mix(vec3(0.045, 0.012, 0.15), vec3(0.22, 0.045, 0.36), cloud);
    hue = mix(hue, vec3(0.015, 0.10, 0.25), smoothstep(0.40, 0.76, noise3(q * 2.7 + offset + 41.0)) * 0.76);
    float lighting = 0.28 + 0.72 * sat(dot(n, normalize(vec3(-0.6, 0.8, 0.5))) * 0.5 + 0.5);
    vec3 emission = hue * (0.24 + detail * 0.72) * lighting;
    emission += mix(vec3(0.35, 0.16, 0.88), vec3(0.12, 0.68, 1.0), detail)
              * (hotEdge * (0.7 + heat * 2.1) + filaments * 0.40);
    emission += IVORY * heat * (hotEdge * 1.3 + filaments * 0.38);
    return vec4(emission, density);
}

// 前向合成使用实际步长的 Beer-Lambert 透射率，调步数不会改变总体亮度。
vec4 integrateCloud(vec3 ro, vec3 rd, float age, float seed) {
    if (age <= 0.015 || age >= 3.1) return vec4(0.0);
    float expansion = 1.0 - exp(-max(age - 0.015, 0.0) * 7.0);
    float radius = 0.12 + 2.24 * expansion + 0.17 * age;
    float bound = radius * 1.22;
    vec2 hit = raySphere(ro, rd, bound);
    if (hit.y <= 0.0) return vec4(0.0);
    float start = max(hit.x, 0.0), end = min(hit.y, sceneLimit);
    if (end <= start) return vec4(0.0);
    int stepCount = MAX_VOLUME_STEPS;
    float stepSize = (end - start) / float(stepCount);
    // 保持原采样网格，只跳过确定为空的球形空腔；0.93 为形变最小轴长。
    float emptyRadius = max(mix(0.12, 0.65, smoothstep(0.12, 1.65, age)) - 0.27, 0.0) * radius * 0.93;
    vec2 emptyHit = raySphere(ro, rd, emptyRadius);
    // 亚像素抖动固定在画布上，只影响采样位置，不改变云形或随机种子。
    float jitter = hash31(vec3(gl_FragCoord.xy, 0.17));
    float transmission = 1.0;
    vec3 result = vec3(0.0);
    for (int k = 0; k < MAX_VOLUME_STEPS; ++k) {
        if (k >= stepCount) break;
        float distanceAlong = start + (float(k) + 0.42 + jitter * 0.16) * stepSize;
        if (emptyRadius > 0.0 && distanceAlong > emptyHit.x && distanceAlong < emptyHit.y) {
            k = max(k, int(ceil((emptyHit.y - start) / stepSize - 0.42 - jitter * 0.16)) - 1);
            continue;
        }
        vec3 p = ro + rd * distanceAlong;
        vec4 sampleValue = cloudSample(p, rd, radius, age, seed);
        float alpha = 1.0 - exp(-sampleValue.a * stepSize * 4.4);
        result += transmission * sampleValue.rgb * alpha;
        transmission *= 1.0 - alpha;
        if (transmission < 0.018) break;
    }
    return vec4(result, 1.0 - transmission);
}

// 有限世界线段的最近点，用于星座连线、汇聚光束和外射碎屑。
vec3 segmentLight(vec3 ray, float sceneT, vec3 a, vec3 segment, float width, float strength, vec3 tint) {
    float lengthSq = dot(segment, segment);
    if (lengthSq < 0.000001) return vec3(0);
    float parallel = dot(ray, segment);
    float denominator = max(0.000001, lengthSq - parallel * parallel);
    float fraction = clamp((parallel * dot(ray, a) - dot(segment, a)) / denominator, 0.0, 1.0);
    vec3 point = a + segment * fraction;
    float along = dot(point, ray);
    if (along <= 0.001 || along > sceneT + 0.025) return vec3(0);
    float d = length(ray * along - point);
    float mask = 1.0 - smoothstep(width * 6.0, width * 8.0, d);
    float core = gaussian(d, width), halo = gaussian(d, width * 3.5) * 0.16;
    float pulse = 0.8 + 0.2 * sin(fraction * 35.0 - EffectAge * 12.0);
    return (mix(tint, IVORY, 0.65) * core + tint * halo) * strength * pulse * mask;
}

void prepareCloud(float scale, float sceneT) {
    sceneLimit = sceneT / scale;
    seedMatrix = mat3(seedRotation(vec3(1,0,0), EffectSeed), seedRotation(vec3(0,1,0), EffectSeed),
                      seedRotation(vec3(0,0,1), EffectSeed));
    noiseOffset = vec3(hash11(EffectSeed + 3.0), hash11(EffectSeed + 7.0), hash11(EffectSeed + 11.0)) * 21.0;
}

vec3 supernova(vec3 ray, float sceneT, bool cloudPass) {
    float age = max(0.0, EffectAge);
    if (age >= 3.6) return vec3(0);
    float scale = max(EffectRadius / 3.6, 0.01);
    vec3 ro = -EffectCenter / scale;
    vec2 bound = raySphere(ro, ray, 4.2);
    bool volumeVisible = bound.y > 0.0 && max(0.0, bound.x) * scale < sceneT;
    if (cloudPass) {
        if (!volumeVisible) return vec3(0);
        prepareCloud(scale, sceneT);
        vec4 cloud = integrateCloud(ro, ray, age, EffectSeed) * LifeOpacity * 0.28;
        cloudAlpha = cloud.a;
        return cloud.rgb;
    }
    vec3 light = vec3(0);
    float t; vec2 p;
    // 中心十字在原分辨率细节 pass 绘制；即使云团包围域完全在墙后也不能提前丢弃。
    if (billboard(ray, t, p)) {
        vec4 core = centralStar(p / (scale * 4.0), 5.0 + age, EffectSeed, 5.0);
        light += core.rgb;
    }
    if (!volumeVisible) return light * LifeOpacity;
    prepareCloud(scale, sceneT);
    if (age > 0.035 && age < 1.55) {
        float life = smoothstep(0.035, 0.075, age) * (1.0 - smoothstep(0.4, 1.55, age));
        for (int i = 0; i < 22; i++) {
            float h = hash11(float(i) * 17.2 + EffectSeed);
            float z = 1.0 - 2.0 * (float(i) + 0.5) / 22.0;
            float phi = float(i) * 2.39996 + h * 0.4;
            vec3 dir = seedRotation(vec3(cos(phi) * sqrt(max(0.0, 1.0-z*z)), z,
                                        sin(phi) * sqrt(max(0.0, 1.0-z*z))), EffectSeed);
            float r = 0.2 + (2.6 + h * 0.8) * (1.0 - exp(-age * 6.0)) + age * 0.16;
            vec3 a = EffectCenter + dir * max(0.0, r - (0.1 + h * 0.24) * life) * scale;
            vec3 b = EffectCenter + dir * r * scale;
            light += segmentLight(ray, sceneT, a, b - a, 0.012 * scale, life, mix(CYAN, IVORY, h));
        }
    }
    return light * LifeOpacity;
}

// 世界空间环上的七段数字；保留场景深度与 owner 提示权限，不经过 HUD。
float digitSegment(vec2 p, vec2 a, vec2 b) {
    vec2 edge = b - a;
    float u = clamp(dot(p - a, edge) / max(dot(edge, edge), 0.00001), 0.0, 1.0);
    return 1.0 - smoothstep(0.07, 0.11, length(p - a - u * edge));
}
float ringDigit(vec2 p, int digit) {
    int mask = 0;
    if (digit == 0) mask = 63;
    else if (digit == 1) mask = 6;
    else if (digit == 2) mask = 91;
    else if (digit == 3) mask = 79;
    else if (digit == 4) mask = 102;
    else if (digit == 5) mask = 109;
    else if (digit == 6) mask = 125;
    else if (digit == 7) mask = 7;
    else if (digit == 8) mask = 127;
    else if (digit == 9) mask = 111;
    float light = 0.0;
    if ((mask & 1) != 0) light = max(light, digitSegment(p, vec2(-0.32,0.6), vec2(0.32,0.6)));
    if ((mask & 2) != 0) light = max(light, digitSegment(p, vec2(0.36,0.56), vec2(0.36,0.04)));
    if ((mask & 4) != 0) light = max(light, digitSegment(p, vec2(0.36,-0.04), vec2(0.36,-0.56)));
    if ((mask & 8) != 0) light = max(light, digitSegment(p, vec2(-0.32,-0.6), vec2(0.32,-0.6)));
    if ((mask & 16) != 0) light = max(light, digitSegment(p, vec2(-0.36,-0.56), vec2(-0.36,-0.04)));
    if ((mask & 32) != 0) light = max(light, digitSegment(p, vec2(-0.36,0.04), vec2(-0.36,0.56)));
    if ((mask & 64) != 0) light = max(light, digitSegment(p, vec2(-0.32,0), vec2(0.32,0)));
    return light;
}
float ringInteger(vec2 p, float amount) {
    int value = int(floor(clamp(amount, 0.0, 2000000.0) + 0.5));
    int digits = value >= 1000000 ? 7 : value >= 100000 ? 6 : value >= 10000 ? 5
               : value >= 1000 ? 4 : value >= 100 ? 3 : value >= 10 ? 2 : 1;
    float text = 0.0;
    int divisor = 1;
    for (int i = 0; i < 7; i++) {
        if (i >= digits) break;
        float offset = (float(digits - 1) * 0.5 - float(i)) * 1.1;
        text += ringDigit(p - vec2(offset,0), (value / divisor) % 10);
        divisor *= 10;
    }
    return min(1.0, text);
}
float ringReadout(vec2 p) {
    float remaining = clamp(ChargeRemaining, 0.0, 9999.9);
    int tenths = int(floor(remaining * 10.0 + 0.001));
    vec2 top = (p - vec2(0,2.5)) / 0.25;
    int seconds = tenths / 10;
    int secondDigits = seconds >= 1000 ? 4 : seconds >= 100 ? 3 : seconds >= 10 ? 2 : 1;
    top *= secondDigits >= 3 ? 1.35 : 1.0;
    float text = ringInteger(top + vec2(0.8, 0), float(seconds));
    float decimal = float(secondDigits - 1) * 0.55;
    text += gaussian(length(top - vec2(decimal,-0.55)), 0.12);
    text += ringDigit(top - vec2(decimal + 0.7,0), tenths % 10);
    int tenthsMultiplier = int(floor(clamp(RingMultiplier, 1.0, 9999.9) * 10.0 + 0.5));
    int value = tenthsMultiplier / 10;
    int digits = value >= 1000 ? 4 : value >= 100 ? 3 : value >= 10 ? 2 : 1;
    vec2 bottom = (p - vec2(0,-2.5)) / 0.25;
    float left = -float(digits + 1) * 0.55;
    vec2 x = bottom - vec2(left - 0.6, 0);
    text += digitSegment(x,vec2(-0.25,-0.3),vec2(0.25,0.3))
          + digitSegment(x,vec2(-0.25,0.3),vec2(0.25,-0.3));
    int divisor = 1;
    for (int i = 0; i < 4; i++) {
        if (i >= digits) break;
        float offset = float(digits - i - 1) * 1.1 + left + 0.5;
        text += ringDigit(bottom - vec2(offset,0), (value / divisor) % 10);
        divisor *= 10;
    }
    float decimalX = left + float(digits) * 1.1;
    text += gaussian(length(bottom - vec2(decimalX,-0.55)),0.12);
    text += ringDigit(bottom - vec2(decimalX + 0.7,0),tenthsMultiplier % 10);
    // 左侧 R 表示半径（格），右侧 D 表示存入伤害；保持正向屏幕基底，不翻转文字。
    vec2 leftReadout = (p - vec2(-2.5,0)) / 0.22;
    vec2 rightReadout = (p - vec2(2.5,0)) / 0.18;
    text += ringInteger(leftReadout, RingRadius) + ringInteger(rightReadout, RingDamage);
    vec2 radiusLabel = (p - vec2(-2.5,0.38)) / 0.16;
    text += digitSegment(radiusLabel,vec2(-0.35,-0.6),vec2(-0.35,0.6))
          + digitSegment(radiusLabel,vec2(-0.35,0.6),vec2(0.35,0.6))
          + digitSegment(radiusLabel,vec2(0.35,0.6),vec2(0.35,0))
          + digitSegment(radiusLabel,vec2(-0.35,0),vec2(0.35,0))
          + digitSegment(radiusLabel,vec2(0,0),vec2(0.35,-0.6));
    vec2 damageLabel = (p - vec2(2.5,0.35)) / 0.16;
    text += digitSegment(damageLabel,vec2(-0.35,-0.6),vec2(-0.35,0.6))
          + digitSegment(damageLabel,vec2(-0.35,0.6),vec2(0.2,0.6))
          + digitSegment(damageLabel,vec2(0.2,0.6),vec2(0.4,0.35))
          + digitSegment(damageLabel,vec2(0.4,0.35),vec2(0.4,-0.35))
          + digitSegment(damageLabel,vec2(0.4,-0.35),vec2(0.2,-0.6))
          + digitSegment(damageLabel,vec2(0.2,-0.6),vec2(-0.35,-0.6));
    return min(1.0, text);
}

vec3 chargingNova(vec3 ray, float sceneT) {
    vec2 bound = raySphere(-EffectCenter, ray, EffectRadius * 1.2);
    if (bound.y <= 0.0) return vec3(0);
    float t; vec2 p;
    float scale = max(EffectRadius / 3.6, 0.01);
    vec3 light = vec3(0);
    if (billboard(ray, t, p)) {
        p /= max(EffectRadius / 4.0, 0.01);
        vec2 coreP = p / ((4.0 / 3.6) * 4.0);
        vec4 core = centralStar(coreP, min(EffectAge, 4.999), EffectSeed, 5.0);
        light += core.rgb * ChargePower;
        light += IVORY * gaussian(length(p), 0.1 + ChargePower * 0.045) * (ChargePower - 1.0) * 0.3;
        // 汇聚星核的十字也穿过方块；环、读数和星流保留原有观察者深度规则。
        if (ChargeRemaining > 0.0 && (t <= sceneT + 0.025 || OwnerMarker != 0)) {
            float r = length(p);
            float ringScale = NOVA_CORE_RING_RADIUS / NOVA_READOUT_LAYOUT_RADIUS;
            float ring = gaussian(r - NOVA_CORE_RING_RADIUS, 0.022 * ringScale);
            float angle = mod(atan(p.x, p.y) + TAU, TAU) / TAU;
            float progress = clamp(1.0 - ChargeRemaining / max(ChargeDuration, 0.001), 0.0, 1.0);
            float remaining = step(progress, angle);
            float gap = max((1.0 - smoothstep(0.55 * ringScale, 0.75 * ringScale, abs(p.x)))
                                    * smoothstep(2.25 * ringScale, 2.38 * ringScale, abs(p.y)),
                            (1.0 - smoothstep(0.25 * ringScale, 0.5 * ringScale, abs(p.y)))
                                    * smoothstep(2.15 * ringScale, 2.3 * ringScale, abs(p.x)));
            ring *= 1.0 - gap;
            light += mix(violet * 0.18, CYAN * 0.9, remaining) * ring * (Selected != 0 ? 1.3 : 1.0);
            vec2 readoutP = p / ringScale;
            light += IVORY * ringReadout(readoutP) * 1.8;
            float tickMarks = pow(max(0.0,cos(angle * TAU * 20.0)), 18.0);
            light += CYAN * gaussian(r - NOVA_CORE_RING_RADIUS * 1.06, 0.03 * ringScale)
                    * tickMarks * 0.2 * min(ChargePower,3.0);
        }
    }
    float limit = OwnerMarker != 0 ? 100000.0 : sceneT;
    // 每 0.28 秒一对独立新星流；对内共享出生、寿命与进度，关于中心镜像并同时抵达。
    // 随机按对生成，不循环重播固定群组；最近十二对覆盖最长 2.75 秒寿命。
    float newest = floor(max(EffectAge, 0.0) / 0.28);
    for (int i = 0; i < 12; i++) {
        if (ChargeRemaining <= 0.0) break;
        float id = newest - float(i);
        if (id < 0.0) break;
        float particleSeed = EffectSeed + id * 13.73;
        float birth = id * 0.28 + hash11(particleSeed + 1.0) * 0.20;
        float travel = 1.15 + hash11(particleSeed + 2.0) * 1.6;
        float elapsed = EffectAge - birth;
        if (elapsed < 0.0 || elapsed >= travel) continue;
        float u = elapsed / travel;
        u *= u; // 接近星核时加速。
        vec3 a, b, c, d;
        randomParticlePath(particleSeed, a, b, c, d);
        vec3 tint = streamColor(floor(hash11(particleSeed + 9.0) * 7.0));
        for (int member = 0; member < 2; member++) {
            float side = member == 0 ? 1.0 : -1.0;
            vec3 head = EffectCenter + bezier(a, b, c, d, u) * (scale * side);
            vec3 tail = EffectCenter + bezier(a, b, c, d, max(0.0, u - 0.192)) * (scale * side);
            // 短贝塞尔尾段先做包围球裁剪，余量覆盖曲率与辉光，不在无关像素逐段计算。
            vec3 middle = (head + tail) * 0.5;
            vec2 trailHit = raySphere(-middle, ray, length(head - tail) * 0.5 + scale * 0.35);
            if (trailHit.y <= 0.0 || max(0.0, trailHit.x) >= limit) continue;
            for (int k = 0; k < 6; k++) {
                float u0 = max(0.0, u - float(k + 1) * 0.032);
                float u1 = max(0.0, u - float(k) * 0.032);
                vec3 start = EffectCenter + bezier(a, b, c, d, u0) * (scale * side);
                vec3 end = EffectCenter + bezier(a, b, c, d, u1) * (scale * side);
                light += segmentLight(ray, limit, start, end - start, scale * 0.019,
                            (1.0 - float(k) / 6.0) * 0.9, tint);
            }
        }
    }
    return light * LifeOpacity;
}

vec3 slashScar(vec3 ray, float sceneT) {
    vec3 normal = cross(SlashRight, SlashUp);
    float denominator = dot(ray, normal);
    if (abs(denominator) < 0.00001) return vec3(0);
    float t = dot(EffectCenter, normal) / denominator;
    if (t <= 0.001 || (OwnerMarker == 0 && t > sceneT + 0.025)) return vec3(0);
    vec3 local = ray * t - EffectCenter;
    vec2 p = vec2(dot(local, SlashRight), dot(local, SlashUp));
    float lengthLimit = EffectRadius * smoothstep(0.0, 0.08, EffectAge);
    float width = 0.23 * (1.0 - smoothstep(1.0, 3.0, EffectAge));
    if (width < 0.001 || abs(p.x) > lengthLimit) return vec3(0);
    float shape = abs(p.x) / max(lengthLimit, 0.001) + abs(p.y) / width;
    float inside = 1.0 - smoothstep(0.82, 1.0, shape);
    float rim = gaussian(shape - 0.9, 0.07);
    float n = noise(vec3(p * vec2(0.7, 4), EffectSeed * 0.01));
    float stars = pow(noise(vec3(p * 26.0, EffectSeed)), 28.0);
    vec3 field = mix(vec3(0.04, 0.008, 0.17), cyan * 0.65, n * n) + IVORY * stars * 7.0;
    return (field * inside + mix(violet, cyan, n) * rim * 2.0)
             * (1.0 - smoothstep(2.0, 3.0, EffectAge)) * LifeOpacity;
}

vec3 rayAt(vec2 uv) {
    vec4 farPoint = InvViewProj * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    return normalize(farPoint.xyz / farPoint.w);
}

float sceneDistance(vec2 uv, vec3 ray) {
    float depth = texture(DepthSampler, uv).r;
    vec4 scene = InvViewProj * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return depth >= 0.999999 || abs(scene.w) < 0.000001 ? 100000.0
           : max(0.0, dot(scene.xyz / scene.w, ray));
}

vec3 resolveCloud(vec2 uv, vec3 ray, float sceneT) {
    vec2 size = vec2(textureSize(AuraSampler, 0));
    vec2 location = uv * size - 0.5;
    vec2 base = floor(location), f = fract(location);
    vec3 result = vec3(0);
    float weightSum = 0.0;
    bool edge = false;
    for (int i = 0; i < 4; i++) {
        vec2 cell = vec2(float(i % 2), float(i / 2));
        vec2 sampleUv = clamp((base + cell + 0.5) / size, 0.5 / size, 1.0 - 0.5 / size);
        float neighbor = sceneDistance(sampleUv, rayAt(sampleUv));
        float weight = (cell.x < 0.5 ? 1.0 - f.x : f.x) * (cell.y < 0.5 ? 1.0 - f.y : f.y);
        bool compatible = abs(neighbor - sceneT) <= max(0.15, sceneT * 0.005);
        edge = edge || !compatible;
        if (compatible) {
            vec4 cloud = texture(AuraSampler, sampleUv);
            result += cloud.rgb * weight;
            cloudAlpha += cloud.a * weight;
            weightSum += weight;
        }
    }
    // 深度轮廓处直接重算当前像素，避免云团漏到墙或实体前方。
    if (edge || weightSum < 0.001)
        return supernova(ray, sceneT, true);
    cloudAlpha /= weightSum;
    return result / weightSum;
}

void main() {
    vec2 uv = gl_FragCoord.xy / max(ResolvePass == 0 ? RenderSize : ScreenSize, vec2(1));
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 farPoint = InvViewProj * vec4(ndc, 1.0, 1.0);
    if (abs(farPoint.w) < 0.000001) discard;
    vec3 ray = normalize(farPoint.xyz / farPoint.w);
    float sceneT = sceneDistance(uv, ray);
    vec3 emission;
    if (EffectMode == 0) emission = star(ray, sceneT);
    else if (EffectMode == 2) emission = segmentLight(ray, OwnerMarker != 0 ? 100000.0 : sceneT,
            EffectCenter, TailOffset, EffectRadius, LifeOpacity, mix(violet, cyan, 0.5));
    else if (EffectMode == 3) emission = slashScar(ray, sceneT);
    else if (EffectMode == 4) emission = chargingNova(ray, sceneT);
    else if (ResolvePass == 0) emission = supernova(ray, sceneT, true);
    else {
        vec3 cloud = ResolvePass == 1 ? resolveCloud(uv, ray, sceneT) : supernova(ray, sceneT, true);
        // 云团按覆盖率恢复颜色再映射，保持参考作品的暗紫体积与亮卷边。
        emission = cloudAlpha > 0.00001 ? (1.0 - exp(-max(cloud / cloudAlpha, vec3(0)))) * cloudAlpha : vec3(0);
        emission += 1.0 - exp(-max(supernova(ray, sceneT, false), vec3(0)));
    }
    // 中间附件保存线性预乘亮度及覆盖率；最终场景 alpha 由混合状态保持。
    if (ResolvePass != 0 && EffectMode != 1) emission = 1.0 - exp(-max(emission, vec3(0)));
    if (max(emission.r, max(emission.g, emission.b)) < 0.0001 && cloudAlpha < 0.0001) discard;
    fragColor = vec4(emission, cloudAlpha);
}
