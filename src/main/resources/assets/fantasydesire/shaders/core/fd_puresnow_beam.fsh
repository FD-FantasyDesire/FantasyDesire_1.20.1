#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

uniform sampler2D BeamSampler;
uniform float Time;

in vec2 vBeamUV;
in vec3 vTint;
in float vEndFade;
in float vExitZone;
in float vAlongU;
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
    if (rDist >= 1.0) discard;

    // -------------------------------------------------------------------------
    // Kind 2 : 倾角七曜浑仪星冕轨环 & 辐条源光丝（原样恢复纤细利落的轨环白丝，零额外外晕）
    // -------------------------------------------------------------------------
    if (vKind == 2) {
        float aa = clamp(fwidth(rDist) * 1.15, 0.025, 0.12);
        vec4 bTex = texture(BeamSampler, vec2(vBeamUV.x - Time * 2.2 + vSlotSeed, 1.0 - clamp(rDist, 0.01, 0.99)));
        float edgeSplash = (bTex.g - 0.5) * 0.26;
        float bodyCut = 1.0 - smoothstep(0.62 - aa, 0.62 + aa, rDist + edgeSplash);
        float coreCut = 1.0 - smoothstep(0.24 - aa, 0.24 + aa, rDist);
        if (bodyCut * effGain < 0.004) discard;

        vec3 col = mix(vTint, COHERENT_CORE_WHITE, coreCut * 0.88 + vPinch * 0.65) * bodyCut;
        fragColor = vec4(puresnowRollOff(col * effGain * 1.18), 0.0);
        return;
    }

    // -------------------------------------------------------------------------
    // Kind 3 : 全长不断裂 6 股螺旋激流彩带（锐利高速刷痕彩带 + 克制紧致的虹彩微辉光）
    // -------------------------------------------------------------------------
    if (vKind == 3) {
        float rushSpd = 6.8 + vSlotSeed * 3.5;
        float ribbonR = rDist * 1.82;
        float aa = clamp(fwidth(ribbonR) * 1.15, 0.025, 0.14);
        vec4 bTex = texture(BeamSampler, vec2(vBeamUV.x - Time * rushSpd + vSlotSeed, 1.0 - clamp(ribbonR, 0.01, 0.99)));
        float edgeSplash = (bTex.g - 0.5) * (0.26 + 0.30 * vExitZone);
        float bodyCut = 1.0 - smoothstep(0.62 - aa, 0.62 + aa, ribbonR + edgeSplash);
        float coreCut = 1.0 - smoothstep(0.24 - aa, 0.24 + aa, ribbonR);

        float haloWin = 1.0 - smoothstep(0.48, 1.0, rDist);
        haloWin *= haloWin;
        float spiralHalo = (exp(-max(rDist - 0.18, 0.0) * 5.2) * 0.42 + exp(-rDist * 2.6) * 0.16) * haloWin;

        if ((bodyCut + spiralHalo) * effGain < 0.004) discard;

        vec3 ribbonCol = mix(vTint, COHERENT_CORE_WHITE, coreCut * 0.88 + vPinch * 0.65) * bodyCut;
        vec3 haloHue = vRainbow > 0.5
            ? mix(vTint, puresnowSpectrum(vBeamUV.x * 0.12 - Time * 0.45 + vSlotSeed), 0.30)
            : vTint;
        vec3 col = ribbonCol + haloHue * spiralHalo;
        fragColor = vec4(puresnowRollOff(col * effGain * 1.18), 0.0);
        return;
    }

    // -------------------------------------------------------------------------
    // Kind 0 & 1 : 赛璐璐「高压喷射激流」激光束 + 深靛墨描边外侧紧致克制的自体发光柔晕！
    // -------------------------------------------------------------------------
    float envScale = (vKind == 0) ? 1.513 : 1.0;
    float beamR = rDist * envScale;
    float aa = clamp(fwidth(beamR) * 1.15, 0.025, 0.12);

    float jetSpeed = 6.8 + vSlotSeed * 4.2;
    float sampleR = clamp(beamR, 0.01, 0.99);
    float sweptU = vBeamUV.x - beamR * 0.42;
    vec4 texMain = texture(BeamSampler, vec2(sweptU - Time * jetSpeed + vSlotSeed * 3.1, 1.0 - sampleR));
    vec4 texSub  = texture(BeamSampler, vec2(sweptU * 1.75 - Time * (jetSpeed * 1.38) - vSlotSeed * 1.7, 1.0 - clamp(beamR * 0.86, 0.01, 0.99)));

    float exitFork = 0.0;
    if (vExitZone > 0.01) {
        float signedBeam = (across >= 0.0 ? 1.0 : -1.0) * min(beamR, 1.15);
        float tongues = sin(signedBeam * 9.5 + sin(vBeamUV.x * 3.5 - Time * 14.0) * 0.8);
        exitFork = smoothstep(0.05, 0.75, vExitZone) * (0.5 - 0.5 * tongues) * 0.62;
    }

    float sideSpray = across >= 0.0 ? texMain.g : texSub.g;
    float warpedR = beamR - (sideSpray - 0.44) * (vRainbow > 0.5 ? 0.34 : 0.40) + exitFork;

    float machBoost = texMain.b * (vRainbow > 0.5 ? 0.07 : 0.10);
    float coreHalf  = (vKind == 0)
        ? ((vRainbow > 0.5 ? 0.165 : 0.225) + machBoost)
        : ((vRainbow > 0.5 ? 0.105 : 0.145) + machBoost * 0.50);
    float coreBand  = 1.0 - smoothstep(coreHalf - aa, coreHalf + aa, warpedR);
    float colorBand = 1.0 - smoothstep(0.56 - aa, 0.56 + aa, warpedR);
    float inkBand   = (vKind == 0) ? (1.0 - smoothstep(0.74 - aa, 0.74 + aa, warpedR)) : colorBand;

    float jetStreaks = smoothstep(0.38, 0.62, mix(texMain.r, texSub.r, 0.45));
    float nozzleBoost = exp(-vAlongU * 12.0) * (vRainbow > 0.5 ? 0.35 : 0.75);
    float machGlow = smoothstep(0.45, 0.88, texMain.b);

    vec3 midColor;
    vec3 haloColor;
    if (vRainbow > 0.5) {
        float rbPhase = clamp(across * envScale, -1.0, 1.0) * 0.56 + sweptU * 0.14 - Time * 0.55 + (texMain.b - 0.5) * 0.22;
        midColor = puresnowCelSpectrum(rbPhase);
        haloColor = puresnowSpectrum(across * 0.48 + sweptU * 0.12 - Time * 0.50);
    } else {
        midColor = mix(vTint, PURESNOW_WHITE, jetStreaks * 0.24);
        haloColor = mix(vTint, PURESNOW_WHITE, 0.08);
    }

    // 紧贴深靛墨描边外侧的克制激光柔晕（横向宽度与增益较前版收紧 ~28%，清爽通透绝不糊雾！）
    float outlineRing = (vKind == 0) ? clamp(inkBand - colorBand * 0.89, 0.0, 1.0) : 0.0;
    float outerGlowMask = 0.0;
    if (vKind == 0) {
        float haloWin = 1.0 - smoothstep(0.50, 1.0, rDist);
        haloWin *= haloWin;
        float distOut = max(warpedR - 0.70, 0.0);
        float nearAtmo = exp(-distOut * 4.4) * haloWin;
        float wideAtmo = exp(-distOut * 2.1) * haloWin;
        float inkShield = 1.0 - outlineRing * 0.96;
        float surge = 1.0 + 0.36 * nozzleBoost + 0.18 * machGlow;
        outerGlowMask = (nearAtmo * 0.40 + wideAtmo * 0.18) * (vRainbow > 0.5 ? 1.06 : 0.85) * surge * inkShield;
    }

    if ((inkBand + outerGlowMask) * effGain < 0.004) discard;

    float darkAlpha = (vKind == 0) ? clamp(outlineRing * (vRainbow > 0.5 ? 0.72 : 0.60) * effGain, 0.0, 0.74) : 0.0;
    vec3 darkOutline = CEL_INK_DARK * darkAlpha;

    float colorBoost = 0.95 + 0.32 * jetStreaks + 0.18 * nozzleBoost + 0.14 * machGlow;
    float whitePeak  = (vRainbow > 0.5 ? 1.26 : 1.44) + 0.20 * nozzleBoost + vPinch * 0.85;
    vec3 celFill = mix(midColor * colorBoost, COHERENT_CORE_WHITE * whitePeak, coreBand);
    vec3 emission = (celFill * colorBand + haloColor * outerGlowMask) * effGain;

    fragColor = vec4(puresnowRollOff(darkOutline + emission), darkAlpha);
}
