#version 150
#moj_import <fantasydesire:fd_twin_celestial_common.glsl>

uniform sampler2D BladeArcSampler;
uniform sampler2D StarSampler;
uniform float TimeSeconds;

in vec2 vStreamUV;
in vec3 vHaloPolar;
flat in int vKind;
flat in float vGain;
flat in float vPulseHead;

out vec4 fragColor;

void main() {
    if (vGain <= 0.002) discard;

    // Mode 3: 中心奇点夫琅禾费星针 (vPulseHead < 1.5) & 球壳外周双极日冕大气柔光晕 (vPulseHead >= 1.5)
    if (vKind == 3) {
        vec2 p = vStreamUV * 2.0 - 1.0;
        float rSq = dot(p, p);
        if (rSq >= 1.0) discard;

        // 球壳外周双极日冕大气气辉：Pinch 期优雅托举黑洞光子晕，爆发扩张期化作非对称双极日冕弧气辉，彻底告别闭合塑料泡泡圆圈
        if (vPulseHead >= 1.5) {
            float r = sqrt(rSq);
            float pinchFactor = clamp(vPulseHead - 2.0, 0.0, 1.0);
            float rShell = mix(1.0 / 1.46, 1.0 / 1.62, pinchFactor);
            float outerZero = pow(1.0 - rSq, 2.6);
            if (outerZero <= 0.002) discard;

            float dr = r - rShell;
            float innerSigma = mix(0.15, 0.095, pinchFactor);
            float innerProfile = exp(-pow(max(-dr, 0.0) / innerSigma, 2.0));
            float outerMain = exp(-max(dr, 0.0) * mix(5.8, 6.6, pinchFactor));
            float outerMist = exp(-max(dr, 0.0) * mix(3.2, 3.8, pinchFactor)) * 0.28;
            float outerProfile = outerMain + outerMist;

            vec3 dirN = twinSafeNormalize(vHaloPolar, vec3(0.0, 1.0, 0.0));
            float hemiMix = smoothstep(-0.42, 0.42, dirN.y * 0.62 + dirN.x * 0.56);
            vec3 primaryHue = mix(ORION_PULSE_MAGENTA, SIRIUS_CORONA_CYAN, hemiMix);
            vec3 deepHue    = mix(ORION_DEEP_CRIMSON,  SIRIUS_ION_BLUE,    hemiMix);

            // 爆发扩张期加入双极非对称弧形呼吸断口，打碎死板均匀 360° 泡泡圆圈！
            float arcAngle = atan(dirN.y, dirN.x);
            float bipolarArc = 0.22 + 0.78 * pow(0.5 + 0.5 * cos(arcAngle * 2.0 - 0.90 - TimeSeconds * 1.4), 1.45);
            float breakMod = mix(bipolarArc, 1.0, pinchFactor);

            float coronaRing = (dr >= 0.0 ? outerProfile : innerProfile) * outerZero * breakMod;
            float rimSheen = exp(-pow(dr / 0.085, 2.0)) * outerZero * pinchFactor;

            float outerShift = smoothstep(0.0, 0.24, max(dr, 0.0));
            vec3 haloHue = mix(primaryHue, deepHue, outerShift * 0.62);
            vec3 em = haloHue * (coronaRing * mix(0.38, 0.50, pinchFactor))
                    + mix(primaryHue, SIRIUS_SOLAR_WHITE, 0.24) * (rimSheen * 0.22);
            em *= vGain;
            if (max(em.r, max(em.g, em.b)) < 0.002) discard;
            fragColor = vec4(celestialRollOff(em), 0.0);
            return;
        }

        // 中心奇点夫琅禾费衍射星针（紧致亮芯 + 柔和双极色外晕，宽裕三次方径向羽化零裁剪边）
        float softPad = pow(1.0 - rSq, 2.6);
        if (softPad <= 0.002) discard;
        vec4 starTex = texture(StarSampler, clamp(vStreamUV, vec2(0.01), vec2(0.99)));
        bool altTint = (vPulseHead > 0.5);
        float sharpSpike = pow(starTex.r, 1.28);
        float coreHalo   = exp(-rSq * 6.8);
        float tightCore  = exp(-rSq * 38.0);
        vec3 armColor      = altTint ? ORION_PULSE_MAGENTA : SIRIUS_CORONA_CYAN;
        vec3 deepColor     = altTint ? ORION_DEEP_CRIMSON  : SIRIUS_ION_BLUE;
        vec3 crescentColor = altTint ? SIRIUS_CORONA_CYAN  : ORION_PULSE_MAGENTA;
        vec3 em = armColor * (sharpSpike * 1.28)
                + mix(deepColor, armColor, tightCore) * (coreHalo * 0.42)
                + crescentColor * (starTex.g * 0.44)
                + SIRIUS_SOLAR_WHITE * (pow(starTex.b, 2.6) * 0.72 + tightCore * 0.65 + pow(starTex.r, 2.2) * 0.55)
                + CELESTIAL_CLASH_GOLD * (exp(-rSq * 24.0) * 0.24);
        em *= vGain * softPad;
        if (max(em.r, max(em.g, em.b)) < 0.002) discard;
        fragColor = vec4(celestialRollOff(em), 0.0);
        return;
    }

    // 丝滑三维相向双星螺旋引力弦 / 弧形众星馈能丝 / CLASH 高速突进斩流
    bool isOrion = (vKind == 1);
    float u = clamp(vStreamUV.x, 0.0, 1.0);
    float v = clamp(vStreamUV.y, 0.0, 1.0);
    float centerDist = abs(v * 2.0 - 1.0);

    float flowU = 0.08 + 0.84 * abs(fract(u * 0.9 - TimeSeconds * 0.85) * 2.0 - 1.0);
    vec2 flowUV = vec2(flowU, clamp(1.0 - centerDist * 0.88, 0.04, 0.96));
    vec4 arc = textureLod(BladeArcSampler, flowUV, 0.0);

    float endEnvelope = smoothstep(0.0, 0.08, u) * (1.0 - smoothstep(0.88, 1.0, u));
    float coreLine    = exp(-pow(centerDist / 0.16, 2.0));
    float outerSheath = exp(-pow(centerDist / 0.58, 2.0)) * (1.0 - smoothstep(0.76, 1.0, centerDist));
    float energyPulse = 0.62 + 0.68 * pow(0.5 + 0.5 * sin(u * 14.0 - TimeSeconds * 9.5 + (isOrion ? 2.4 : 0.0)), 3.0);

    float packetBoost = (0.48 + 0.72 * arc.b) * energyPulse;
    if (vPulseHead < -0.5) {
        float headPos = -(vPulseHead + 1.0);
        float surge = exp(-pow((u - headPos) / 0.24, 2.0));
        packetBoost = (0.34 + 1.48 * surge) * (0.65 + 0.55 * arc.b);
    }

    float intensity = (coreLine * 1.12 + outerSheath * (0.32 + (isOrion ? arc.g : arc.r) * 0.72)) * endEnvelope * packetBoost * vGain;
    if (intensity < 0.003) discard;

    if (isOrion) {
        float darkSheathAlpha = outerSheath * (1.0 - coreLine * 0.72) * endEnvelope * min(vGain, 1.0) * 0.34;
        vec3 em = orionGravityRamp(0.38 + coreLine * 0.82 + arc.g * 0.42) * intensity;
        em += ORION_FLARE_ROSE * (pow(coreLine, 3.2) * 0.32 * endEnvelope * energyPulse * vGain);
        fragColor = vec4(ORION_VOID_DARK * darkSheathAlpha + celestialRollOff(em), darkSheathAlpha);
    } else {
        vec3 em = siriusCoronaRamp(0.42 + coreLine * 0.85 + arc.r * 0.42) * intensity;
        em += SIRIUS_SOLAR_WHITE * (pow(coreLine, 3.2) * 0.38 * endEnvelope * energyPulse * vGain);
        fragColor = vec4(celestialRollOff(em), 0.0);
    }
}
