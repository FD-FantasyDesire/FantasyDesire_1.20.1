#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

uniform sampler2D FlareSampler;
uniform float Time;

in vec2 vUV;
in vec3 vTint;
flat in int vKind;
flat in float vGain;
flat in float vRainbow;

out vec4 fragColor;

// -----------------------------------------------------------------------------
// 原版 Shadertoy msVBzw 中心灵动多瓣星核光点（移除外层玻璃球壳，替换为全光谱彩虹色分布）
// -----------------------------------------------------------------------------
float siriRand(vec2 n) {
    return fract(sin(dot(n, vec2(12.9898, 4.1414))) * 43758.5453);
}

float siriNoise(vec2 p) {
    vec2 ip = floor(p);
    vec2 u = fract(p);
    u = u * u * (3.0 - 2.0 * u);
    float res = mix(
        mix(siriRand(ip), siriRand(ip + vec2(1.0, 0.0)), u.x),
        mix(siriRand(ip + vec2(0.0, 1.0)), siriRand(ip + vec2(1.0, 1.0)), u.x),
        u.y);
    return res * res;
}

float siriFbm2(vec2 p) {
    float s = 0.5 * siriNoise(p);
    p *= 2.0;
    s += 0.25 * siriNoise(p);
    return s / 0.75;
}

float siriFbm3(vec2 p) {
    float s = 0.5 * siriNoise(p); p *= 2.0;
    s += 0.25 * siriNoise(p); p *= 2.0;
    s += 0.125 * siriNoise(p);
    return s / 0.875;
}

float siriFbm4(vec2 p) {
    float s = 0.5 * siriNoise(p); p *= 2.0;
    s += 0.25 * siriNoise(p); p *= 2.0;
    s += 0.125 * siriNoise(p); p *= 2.0;
    s += 0.0625 * siriNoise(p);
    return s / 0.9375;
}

void main() {
    if (vGain <= 0.003) discard;

    // Kind 3 : 棱镜环正中心无球壳版彩虹 Siri 灵动多瓣光点 (1:1 复刻 msVBzw 内核公式)
    if (vKind == 3) {
        // 最长尖瓣在 siriFbm2 == 0 时延伸至 r0 ≈ 0.998，取 1.15 包络确保任何角度尖瓣绝不触边截断
        vec2 uv = (vUV * 2.0 - 1.0) * 1.15;
        float r0 = length(uv);
        if (r0 >= 1.14) discard;
        vec2 dir = r0 > 1e-5 ? (uv / r0) : vec2(1.0, 0.0);
        float t = Time;

        // 1) 原版双域扭曲颜色场 + 全光谱彩虹色分布 (相位 0, 1/3, 2/3)
        float nx = siriFbm4(uv * 2.0 + t * 0.4 + 25.69);
        float ny = siriFbm4(uv * 2.0 + t * 0.4 + 86.31);
        float n  = siriFbm3(uv * 3.0 + 2.0 * vec2(nx, ny));
        float a  = atan(uv.y, uv.x + 1e-6) / PS_TAU + t * 0.12 + (nx - ny) * 0.10;
        vec3 palCol = vec3(0.5) + vec3(0.5) * cos(PS_TAU * (a + vec3(0.0, 0.333333, 0.666667)));
        vec3 baseCol = vec3(n * 0.5 + 0.25) * palCol * 2.0;
        vec3 cd = max(abs(baseCol), vec3(1e-4));

        // 2) 1:1 原版角度噪声径向缩放与坍缩亮核公式（生成纯白炽芯 + 四周锐利舞动的彩色尖瓣）
        float f = siriFbm2(dir * 2.0 + t) + 0.1;
        vec2 wuv = uv * (f + 0.1) * 0.5;
        float wl = dot(wuv, wuv);
        vec3 ins = normalize(cd) + 0.1;
        // 用双层 sqrt 精确等价替代 pow(x, 0.25)，在 wl == 0 中心点严格无 NaN
        float rad48 = max(smoothstep(0.0, 1.5, sqrt(max(wl, 0.0))) * 48.0, 0.0);
        float indBase = 0.2 + sqrt(sqrt(rad48));
        float ind2 = indBase * indBase;
        float ind = 1.0 / (ind2 * ind2);
        ins *= ind;

        float edgeMask = smoothstep(0.7, 1.0, ind) * (1.0 - smoothstep(1.00, 1.13, r0));
        vec3 rawStar = ins * ins * edgeMask;

        // 3) 逐通道软饱和：中心高 ind 区域由于 +0.1 逐通道自然饱和成纯白炽芯，外瓣保持鲜亮高纯度彩虹色！
        vec3 starCol = clamp(vec3(1.0) - exp(-rawStar * 1.25), 0.0, 1.0);
        float win = 1.0 - smoothstep(0.88, 1.13, r0);
        vec3 softGlow = palCol * (exp(-r0 * 5.0) * smoothstep(0.32, 0.95, ind) * 0.20 * win);

        vec3 finalRgb = (starCol + softGlow) * vGain;
        float alpha = clamp(max(starCol.r, max(starCol.g, starCol.b)) * 0.88 * vGain, 0.0, 0.92);
        if (max(finalRgb.r, max(finalRgb.g, finalRgb.b)) < 0.002) discard;

        fragColor = vec4(finalRgb, alpha);
        return;
    }

    vec4 fl = texture(FlareSampler, clamp(vUV, vec2(0.004), vec2(0.996)));

    // Kind 0 : 卡通赛璐璐缺口冲击小环 + 速度短线 (FlareSampler.g)
    if (vKind == 0) {
        float aa = clamp(fwidth(fl.g) * 0.85, 0.03, 0.14);
        float celRing = smoothstep(0.38 - aa, 0.38 + aa, fl.g) * fl.a;
        if (celRing * vGain < 0.004) discard;
        float coreLine = smoothstep(0.76 - aa, 0.76 + aa, fl.g);
        vec3 col = mix(vTint, COHERENT_CORE_WHITE, coreLine * 0.80) * celRing * vGain * 1.25;
        fragColor = vec4(puresnowRollOff(col), 0.0);
        return;
    }

    // Kind 1 : 二次元内凹弧边四角大星闪 (FlareSampler.r，外圈深色勾边衬底 + 饱和色环 + 纯白星芯！)
    if (vKind == 1) {
        float val = fl.r * fl.a;
        float aa = clamp(fwidth(val) * 0.85, 0.03, 0.14);
        float outerCut = smoothstep(0.22 - aa, 0.22 + aa, val);
        float colorCut = smoothstep(0.42 - aa, 0.42 + aa, val);
        float whiteCut = smoothstep(0.75 - aa, 0.75 + aa, val);
        if (outerCut * vGain < 0.004) discard;

        float darkRim = clamp(outerCut - colorCut * 0.9, 0.0, 1.0) * 0.48 * vGain;
        vec3 baseInk = CEL_INK_DARK * darkRim;
        vec3 starCol = mix(vTint, COHERENT_CORE_WHITE, whiteCut * 0.92 + (vRainbow > 0.5 ? 0.15 : 0.0)) * colorCut * vGain * 1.35;
        fragColor = vec4(puresnowRollOff(baseInk + starCol), darkRim);
        return;
    }

    // Kind 2 : 四角卡通菱星花火微粒 (FlareSampler.b)
    float spk = fl.b * fl.a;
    float aa = clamp(fwidth(spk) * 0.85, 0.04, 0.16);
    float spkCut = smoothstep(0.40 - aa, 0.40 + aa, spk);
    if (spkCut * vGain < 0.004) discard;
    vec3 col = mix(vTint, COHERENT_CORE_WHITE, smoothstep(0.68, 0.85, spk)) * spkCut * vGain * 1.40;
    fragColor = vec4(puresnowRollOff(col), 0.0);
}
