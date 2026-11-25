#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

uniform sampler2D FlareSampler;

in vec2 vUV;
in vec3 vTint;
flat in int vKind;
flat in float vGain;
flat in float vRainbow;

out vec4 fragColor;

void main() {
    if (vGain <= 0.003) discard;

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
