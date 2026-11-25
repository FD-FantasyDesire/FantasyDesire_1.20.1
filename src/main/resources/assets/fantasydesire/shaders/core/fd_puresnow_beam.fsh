#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

uniform sampler2D BeamSampler;
uniform float Time;

in vec2 vBeamUV;
in vec3 vTint;
in float vEndFade;
in float vExitZone;
flat in int vKind;
flat in float vRainbow;
flat in float vGain;
flat in float vPinch;
flat in float vSlotSeed;

out vec4 fragColor;

void main() {
    float effGain = vGain * clamp(vEndFade, 0.0, 1.0);
    if (effGain <= 0.003) discard;

    float across = vBeamUV.y;
    float rDist = abs(across);
    float aa = clamp(fwidth(rDist) * 1.15, 0.025, 0.12);

    // Kind 2 (星冕轨环/源光丝) & Kind 3 (全长螺旋激流彩带) -> 高速喷流刷痕硬边彩带
    if (vKind >= 2) {
        float rushSpd = vKind == 3 ? (6.8 + vSlotSeed * 3.5) : 2.2;
        vec4 bTex = texture(BeamSampler, vec2(vBeamUV.x - Time * rushSpd + vSlotSeed, 1.0 - clamp(rDist, 0.01, 0.99)));
        float edgeSplash = (bTex.g - 0.5) * (0.26 + 0.30 * vExitZone);
        float bodyCut = 1.0 - smoothstep(0.62 - aa, 0.62 + aa, rDist + edgeSplash);
        float coreCut = 1.0 - smoothstep(0.24 - aa, 0.24 + aa, rDist);
        if (bodyCut * effGain < 0.004) discard;

        vec3 col = mix(vTint, COHERENT_CORE_WHITE, coreCut * 0.88 + vPinch * 0.65) * bodyCut;
        fragColor = vec4(puresnowRollOff(col * effGain * 1.18), 0.0);
        return;
    }

    // -------------------------------------------------------------------------
    // Kind 0 & 1 : 赛璐璐「高压喷射激流」激光束 + 射穿目标后的分叉喷流尾羽！
    // -------------------------------------------------------------------------
    float jetSpeed = 6.8 + vSlotSeed * 4.2;
    // 后掠剪切采样：外缘滞后于轴心，形成强烈的前冲高压水炮/电浆喷射飞沫鳍片！
    float sweptU = vBeamUV.x - rDist * 0.42;
    vec4 texMain = texture(BeamSampler, vec2(sweptU - Time * jetSpeed + vSlotSeed * 3.1, 1.0 - clamp(rDist, 0.01, 0.99)));
    vec4 texSub  = texture(BeamSampler, vec2(sweptU * 1.75 - Time * (jetSpeed * 1.38) - vSlotSeed * 1.7, 1.0 - clamp(rDist * 0.86, 0.01, 0.99)));

    // 穿出目标后的尾流分叉撕裂 (vExitZone > 0)：将单一光柱撕开成 3 股高速摆动的尖锐喷射水舌/能量舌！
    float exitFork = 0.0;
    if (vExitZone > 0.01) {
        float tongues = sin(across * 9.5 + sin(vBeamUV.x * 3.5 - Time * 14.0) * 0.8);
        exitFork = smoothstep(0.05, 0.75, vExitZone) * (0.5 - 0.5 * tongues) * 0.62;
    }

    float sideSpray = across >= 0.0 ? texMain.g : texSub.g;
    float warpedR = rDist - (sideSpray - 0.44) * (vRainbow > 0.5 ? 0.34 : 0.40) + exitFork;

    // 内部马赫菱形激波节亮芯 + 撕裂喷流色带 + 深靛紫卡通勾边
    float machBoost = texMain.b * 0.10;
    float coreBand  = 1.0 - smoothstep(0.24 + machBoost - aa, 0.24 + machBoost + aa, warpedR);
    float colorBand = 1.0 - smoothstep(0.56 - aa, 0.56 + aa, warpedR);
    float inkBand   = (vKind == 0) ? (1.0 - smoothstep(0.74 - aa, 0.74 + aa, warpedR)) : colorBand;

    if (inkBand * effGain < 0.004) discard;

    float jetStreaks = smoothstep(0.38, 0.62, mix(texMain.r, texSub.r, 0.45));

    vec3 midColor;
    if (vRainbow > 0.5) {
        midColor = puresnowCelSpectrum(across * 0.55 + sweptU * 0.14 - Time * 0.55 + (texMain.b - 0.5) * 0.22);
    } else {
        midColor = mix(vTint, PURESNOW_WHITE, jetStreaks * 0.34);
    }

    float outlineRing = clamp(inkBand - colorBand * 0.88, 0.0, 1.0);
    float darkAlpha = (vKind == 0) ? clamp(outlineRing * (vRainbow > 0.5 ? 0.68 : 0.55) * effGain, 0.0, 0.70) : 0.0;
    vec3 darkOutline = CEL_INK_DARK * darkAlpha;

    vec3 celFill = mix(midColor * (0.95 + 0.35 * jetStreaks), COHERENT_CORE_WHITE * (1.50 + vPinch * 0.90), coreBand);
    vec3 emission = celFill * colorBand * effGain;

    fragColor = vec4(puresnowRollOff(darkOutline + emission), darkAlpha);
}
