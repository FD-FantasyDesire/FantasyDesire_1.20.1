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
uniform int EffectMode;        // 0=星辰，1=超新星；不得用 shader 结果决定伤害。
out vec4 fragColor;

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
        float angle = EffectAge * 0.5 + EffectSeed * 0.01;
        vec2 q = mat2(cos(angle), -sin(angle), sin(angle), cos(angle)) * p;
        float radial = length(p);
        float visible = t <= sceneT + 0.025 ? 1.0 : 0.0;
        float pulse = 0.85 + 0.15 * sin(EffectAge * 4.0 + EffectSeed);
        float core = gaussian(radial, 0.07);
        float rays = gaussian(q.x, 0.024 + 0.016 * exp(-abs(q.y) * 6.0)) * exp(-abs(q.y) * 3.4)
                   + gaussian(q.y, 0.024 + 0.016 * exp(-abs(q.x) * 6.0)) * exp(-abs(q.x) * 3.4);
        float halo = exp(-radial * 6.0) * (1.0 - smoothstep(0.9, 1.5, radial));
        light += visible * pulse * (vec3(2.3, 2.5, 3.0) * core + mix(violet, cyan, 0.3) * rays * 1.7
                                  + violet * halo * 0.35);
        // owner 的提示只在遮挡时显示淡星芒；无遮挡时使用同一个环，不叠加两份星核。
        if (OwnerMarker != 0) {
            float radius = Selected != 0 ? 0.68 : 0.95;
            float ring = gaussian(radial - radius, Selected != 0 ? 0.018 : 0.012);
            float bearing = atan(p.y, p.x);
            float segments = smoothstep(-0.3, 0.2, cos(bearing * 6.0 - EffectAge * 0.6));
            float aim = Selected != 0 ? 0.65 : 0.22;
            light += mix(violet, cyan, Selected != 0 ? 0.85 : 0.2) * ring * segments * aim;
            if (visible < 0.5) {
                float cross = gaussian(p.x, 0.018) * exp(-abs(p.y) * 4.5)
                            + gaussian(p.y, 0.018) * exp(-abs(p.x) * 4.5);
                light += violet * cross * 0.32 + vec3(0.4, 0.5, 0.7) * core * 0.4;
            }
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

vec3 supernova(vec3 ray, float sceneT, bool cloudPass) {
    float age = max(0.0, EffectAge);
    float fade = (1.0 - smoothstep(0.65, 1.8, age)) * LifeOpacity;
    if (fade <= 0.0) return vec3(0);
    float expansion = 1.0 - exp(-age * 6.0);
    float radius = EffectRadius * (0.06 + expansion * 1.04);
    vec3 oc = -EffectCenter;
    float b = dot(oc, ray);
    float bound = EffectRadius * 1.25;
    float d = b * b - dot(oc, oc) + bound * bound;
    if (d <= 0.0 || -b + sqrt(d) <= 0.0 || max(0.0, -b - sqrt(d)) >= sceneT)
        return vec3(0);
    vec3 light = vec3(0);
    if (cloudPass && d > 0.0) {
        float t0 = max(0.0, -b - sqrt(d));
        float t1 = min(sceneT, -b + sqrt(d));
        if (t1 > t0) {
            // 固定 20 步，按真实包围域和场景深度截断；不对全屏无条件积分。
            float stepSize = (t1 - t0) / 20.0;
            vec3 offset = vec3(EffectSeed * 0.013, EffectSeed * 0.007, EffectSeed * 0.003);
            for (int i = 0; i < 20; i++) {
                vec3 local = ray * (t0 + (float(i) + 0.5) * stepSize) - EffectCenter;
                float r = length(local);
                float shellWidth = max(0.07, EffectRadius * 0.04);
                float n = noise(local * 1.7 + offset + vec3(0, age * 0.4, 0));
                float shell = gaussian(r - radius, shellWidth) * smoothstep(0.25, 0.75, n)
                            * (1.0 - smoothstep(0.18, 0.65, age));
                float cloud = gaussian(r - radius * 0.65, radius * 0.25 + 0.001)
                            * smoothstep(0.35, 0.85, n) * (1.0 - smoothstep(bound * 0.85, bound, r));
                vec3 tint = mix(violet, cyan, 0.15 + 0.3 * smoothstep(0.55, 0.9, n));
                light += (tint * cloud * 0.45 + mix(violet, cyan, n) * shell * 1.4)
                         * stepSize / max(1.0, EffectRadius * 0.5);
            }
        }
    }
    float t;
    vec2 p;
    if (!cloudPass && billboard(ray, t, p) && t <= sceneT + 0.025) {
        float flash = exp(-age * 17.0);
        float cross = gaussian(p.x, 0.035 + age * 0.04) * exp(-abs(p.y) / max(0.1, EffectRadius * 0.8))
                    + gaussian(p.y, 0.035 + age * 0.04) * exp(-abs(p.x) / max(0.1, EffectRadius * 0.8));
        float edge = 1.0 - smoothstep(bound * 0.65, bound, length(p));
        light += (vec3(1.8, 2.1, 2.6) * cross + cyan * gaussian(length(p), 0.28)) * flash * edge;
    }
    if (!cloudPass && age < 1.4) {
        vec3 normal = normalize(IViewRotMat[2]);
        float denominator = dot(ray, normal);
        if (abs(denominator) > 0.00001) {
            // 有限的三维外射星屑，保留原分辨率，且逐颗检查场景遮挡。
            for (int i = 0; i < 8; i++) {
                float seed = EffectSeed * 0.13 + float(i) * 7.13;
                vec3 direction = normalize(vec3(sin(seed * 2.7), sin(seed * 1.3 + 2.0), cos(seed * 3.1)));
                vec3 center = EffectCenter + direction * EffectRadius * expansion * (0.75 + 0.2 * sin(seed));
                float hit = dot(center, normal) / denominator;
                if (hit <= 0.0 || hit > sceneT + 0.025) continue;
                vec3 local = ray * hit - center;
                vec2 q = vec2(dot(local, IViewRotMat[0]), dot(local, IViewRotMat[1]));
                float head = gaussian(length(q), 0.045 + 0.04 * (1.0 - expansion));
                float glint = gaussian(q.x, 0.012) * exp(-abs(q.y) * 20.0)
                            + gaussian(q.y, 0.012) * exp(-abs(q.x) * 20.0);
                light += mix(violet, cyan, 0.5 + 0.5 * sin(seed)) * (head * 2.0 + glint * 0.7)
                         * smoothstep(0.0, 0.08, age) * (1.0 - smoothstep(0.6, 1.4, age));
            }
        }
    }
    return light * fade;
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
            result += texture(AuraSampler, sampleUv).rgb * weight;
            weightSum += weight;
        }
    }
    // 深度轮廓处直接重算当前像素，避免云团漏到墙或实体前方。
    if (edge || weightSum < 0.001)
        return supernova(ray, sceneT, true);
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
    else if (ResolvePass == 0) emission = supernova(ray, sceneT, true);
    else emission = (ResolvePass == 1 ? resolveCloud(uv, ray, sceneT) : supernova(ray, sceneT, true))
                  + supernova(ray, sceneT, false);
    // 只映射效果自发光；加法混合不采样正在写入的场景颜色。
    // 中间附件保留线性亮度，最终输出只执行一次调色。
    if (ResolvePass != 0) emission = 1.0 - exp(-max(emission, vec3(0)));
    if (max(emission.r, max(emission.g, emission.b)) < 0.0001) discard;
    fragColor = vec4(emission, 0.0);
}
