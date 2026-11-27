#version 150

// 无星之夜屏幕折射与冲击闪韵（Step 4 精修）：
//   - 彻底移除旧版 step(0.28, l) 黑白反转硬阈值，根治暗夜地形全屏死黑/糊白问题；
//   - 保留带前景深度边界保护的 8 槽双环压力波空间折射，并在波前边缘叠加极克制的紫/洋红微色散棱光；
//   - FlashAge < 0.22s 呈现通透短促的冷白×洋红冲击闪韵，中心区域克制留白不遮盖超新星爆发本体。

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform mat4 InvViewProj;
uniform mat3 IViewRotMat;
uniform vec2 ScreenSize;
uniform float FlashAge; // 引爆后的游戏秒数；>= 0.22 或 99 表示仅执行压力波折射。
uniform vec4 Wave0;
uniform vec4 Wave1;
uniform vec4 Wave2;
uniform vec4 Wave3;
uniform vec4 Wave4;
uniform vec4 Wave5;
uniform vec4 Wave6;
uniform vec4 Wave7; // xyz 为相机相对爆心，w 为爆炸半径（格），0 表示空槽。
uniform float WaveAge0;
uniform float WaveAge1;
uniform float WaveAge2;
uniform float WaveAge3;
uniform float WaveAge4;
uniform float WaveAge5;
uniform float WaveAge6;
uniform float WaveAge7;

out vec4 fragColor;

const vec3 SN_IMP_PURPLE  = vec3(0.478, 0.000, 1.000); // #7A00FF
const vec3 SN_IMP_MAGENTA = vec3(1.000, 0.220, 0.910); // #FF38E8
const vec3 SN_IMP_WHITE   = vec3(0.965, 0.949, 1.000); // #F6F2FF

float luminance(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

vec3 rayAt(vec2 uv) {
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    return normalize(p.xyz / (abs(p.w) < 0.000001 ? 0.000001 : p.w));
}

float sceneDistance(vec2 uv, vec3 ray) {
    float depth = texture(DepthSampler, uv).r;
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return depth >= 0.999999 || abs(p.w) < 0.000001 ? 100000.0 : max(0.0, dot(p.xyz / p.w, ray));
}

vec2 pressure(vec4 wave, float age, vec3 ray, float sceneT) {
    if (wave.w <= 0.0 || age < 0.02 || age >= 1.17) return vec2(0.0);
    vec3 center = wave.xyz;
    float camDist = length(center);
    float along = dot(center, ray);
    float perpendicular = length(center - ray * along);
    float scale = wave.w / 3.6;
    vec2 offset = vec2(0.0);
    for (int j = 0; j < 2; j++) {
        float a = age - float(j) * 0.12;
        if (a <= 0.02 || a >= 1.05) continue;
        float radius = (0.2 + 2.82 * (1.0 - exp(-a * 4.8)) + a * 0.22) * scale;
        // 当压力波前逼近并越过相机（玩家处于爆炸范围内）时平滑衰减归零，
        // 彻底消除双环依次穿过相机时引发的两次全屏色散跳闪与背后反向折射！
        float outsideFade = smoothstep(radius + scale * 0.05, radius + max(scale * 0.55, 2.8), camDist);
        if (outsideFade <= 0.001 || along <= 0.0) continue;
        float h = radius * radius - perpendicular * perpendicular;
        if (h <= 0.0) continue;
        float front = along - sqrt(h);
        if (front <= 0.25 || front >= sceneT) continue;
        float band = (radius - perpendicular) / max(scale * 0.14, 0.001);
        if (band > 3.0) continue;
        float life = smoothstep(0.02, 0.09, a) * (1.0 - smoothstep(0.45, 1.05, a)) * outsideFade;
        float ripple = sin(band * 3.14159265) * exp(-band * 1.4) * life;
        vec3 outward = ray * along - center;
        vec2 direction = vec2(dot(outward, IViewRotMat[0]), dot(outward, IViewRotMat[1]));
        direction /= max(length(direction), 0.0001);
        offset += direction * ripple * (j == 0 ? 5.2 : 2.4);
    }
    return offset;
}

vec2 guardedShift(vec2 uv, vec2 offsetPx, vec2 pixel, float sceneT) {
    vec2 cand = clamp(uv + offsetPx * pixel, pixel * 0.5, 1.0 - pixel * 0.5);
    float candDepth = sceneDistance(cand, rayAt(cand));
    // 严格保护前景方块与实体深度轮廓，避免前景边缘被折射拖拽出重影
    if (abs(candDepth - sceneT) > max(0.35, sceneT * 0.025)) return uv;
    return cand;
}

void main() {
    vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0));
    vec2 pixel = 1.0 / max(ScreenSize, vec2(1.0));
    vec3 ray = rayAt(uv);
    float sceneT = sceneDistance(uv, ray);

    vec4 waves[8] = vec4[8](Wave0, Wave1, Wave2, Wave3, Wave4, Wave5, Wave6, Wave7);
    float ages[8] = float[8](WaveAge0, WaveAge1, WaveAge2, WaveAge3, WaveAge4, WaveAge5, WaveAge6, WaveAge7);
    vec2 displacement = vec2(0.0);
    for (int i = 0; i < 8; i++) displacement += pressure(waves[i], ages[i], ray, sceneT);

    // 多爆炸共用一次场景快照，位移总量上限 6 像素，防止极端叠波发散
    float dispMag = length(displacement);
    if (dispMag > 6.0) {
        displacement *= 6.0 / dispMag;
        dispMag = 6.0;
    }

    vec2 shifted = dispMag > 0.01 ? guardedShift(uv, displacement, pixel, sceneT) : uv;
    vec4 scene = texture(SceneSampler, shifted);
    vec3 col = scene.rgb;

    // 压力波波前极克制的紫/洋红微色散棱光（仅作用于有效波前带，无波区零损直通）
    float waveNorm = smoothstep(0.28, 4.4, dispMag);
    if (waveNorm > 0.002) {
        vec2 uvMag = guardedShift(uv, displacement * 1.45, pixel, sceneT);
        vec2 uvPurp = guardedShift(uv, displacement * 0.58, pixel, sceneT);
        float rSplit = texture(SceneSampler, uvMag).r;
        float bSplit = texture(SceneSampler, uvPurp).b;
        float prismAmt = waveNorm * 0.52;
        col.r = mix(col.r, rSplit, prismAmt);
        col.b = mix(col.b, bSplit, prismAmt);
        // 波前纤细紫洋红光学棱边微光
        vec3 rimTint = mix(SN_IMP_PURPLE, SN_IMP_MAGENTA, smoothstep(0.15, 0.85, waveNorm));
        col += rimTint * waveNorm * 0.26;
    }

    // 通透短促的冷白×洋红冲击闪韵（FlashAge < 0.22s；严禁将暗夜场景压黑，并让出屏幕中心不遮超新星本体）
    if (FlashAge >= 0.0 && FlashAge < 0.22) {
        float flashEnv = smoothstep(0.0, 0.014, FlashAge) * pow(1.0 - smoothstep(0.030, 0.22, FlashAge), 1.55);
        float aspect = ScreenSize.x / max(ScreenSize.y, 1.0);
        float screenR = length((uv - 0.5) * vec2(aspect, 1.0));
        // 屏幕中心（超新星爆心区域）压低覆盖率，四周形成通透的洋红→虚空紫冲击呼吸晕
        float edgeWeight = mix(0.24, 1.0, smoothstep(0.12, 0.66, screenR));
        float luma = luminance(col);
        vec3 flashTint = mix(SN_IMP_WHITE, SN_IMP_MAGENTA, smoothstep(0.03, 0.14, FlashAge) * 0.68 + smoothstep(0.22, 0.72, screenR) * 0.32);
        flashTint = mix(flashTint, SN_IMP_PURPLE, smoothstep(0.45, 0.85, screenR) * 0.40);
        // 轻度冷白/洋红高光共振 + 通透边缘冲光，绝不反转暗部或糊死画面
        vec3 resonated = col + flashTint * flashEnv * (0.28 * edgeWeight + 0.18 * smoothstep(0.35, 1.0, luma));
        // 柔和压限防止过曝发白
        float peak = max(resonated.r, max(resonated.g, resonated.b));
        if (peak > 1.0) {
            resonated *= (1.0 - exp(-peak * 1.85)) / peak;
        }
        col = mix(col, resonated, clamp(flashEnv * 1.15, 0.0, 1.0));
    }

    fragColor = vec4(clamp(col, 0.0, 1.0), scene.a);
}
