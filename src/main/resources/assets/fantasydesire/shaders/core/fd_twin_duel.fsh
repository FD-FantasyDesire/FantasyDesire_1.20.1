#version 150
#moj_import <fantasydesire:fd_twin_celestial_common.glsl>

uniform sampler2D BladeArcSampler;
uniform sampler2D StarSampler;
uniform float TimeSeconds;

in vec2 vStreamUV;
flat in int vKind;
flat in float vGain;
flat in float vPulseHead;

out vec4 fragColor;

void main() {
    if (vGain <= 0.002) discard;

    // 奇点夫琅禾费衍射星针（宽裕三次方径向软羽化，彻底杜绝圆形或方形边缘裁剪）
    if (vKind == 3) {
        vec2 p = vStreamUV * 2.0 - 1.0;
        float softPad = pow(clamp(1.0 - dot(p, p), 0.0, 1.0), 2.6);
        if (softPad <= 0.002) discard;
        vec4 starTex = texture(StarSampler, clamp(vStreamUV, vec2(0.01), vec2(0.99)));
        bool altTint = (vPulseHead > 0.5);
        float sharpSpike = pow(starTex.r, 1.3);
        vec3 armColor = altTint ? ORION_PULSE_MAGENTA : SIRIUS_CORONA_CYAN;
        vec3 crescentColor = altTint ? SIRIUS_CORONA_CYAN : ORION_PULSE_MAGENTA;
        vec3 em = armColor * (sharpSpike * 1.25)
                + crescentColor * (starTex.g * 0.45)
                + SIRIUS_SOLAR_WHITE * (pow(starTex.b, 2.8) * 0.75 + pow(starTex.r, 2.2) * 0.55);
        em *= vGain * softPad;
        if (max(em.r, max(em.g, em.b)) < 0.002) discard;
        fragColor = vec4(celestialRollOff(em), 0.0);
        return;
    }

    // 三维相向双星螺旋引力牵引流 / CLASH 高速突进斩流
    bool isOrion = (vKind == 1);
    float u = clamp(vStreamUV.x, 0.0, 1.0);
    float v = clamp(vStreamUV.y, 0.0, 1.0);
    float centerDist = abs(v * 2.0 - 1.0);

    // 恒定流速防止 Charge 变化时波包相位跳变
    vec2 flowUV = vec2(fract(u * 1.6 - TimeSeconds * 1.55), clamp(1.0 - centerDist * 0.88, 0.04, 0.96));
    vec4 arc = texture(BladeArcSampler, flowUV);

    float endEnvelope = smoothstep(0.0, 0.10, u) * (1.0 - smoothstep(0.88, 1.0, u));
    float coreLine = exp(-pow(centerDist / 0.22, 2.0));
    float outerSheath = exp(-pow(centerDist / 0.68, 2.0)) * (1.0 - smoothstep(0.78, 1.0, centerDist));

    float packetBoost = 0.55 + 0.85 * arc.b;
    if (vPulseHead < -0.5) {
        float headPos = -(vPulseHead + 1.0);
        float surge = exp(-pow((u - headPos) / 0.26, 2.0));
        packetBoost = (0.35 + 1.45 * surge) * (0.65 + 0.55 * arc.b);
    }

    float intensity = (coreLine * 1.15 + outerSheath * (isOrion ? arc.g : arc.r) * 0.85) * endEnvelope * packetBoost * vGain;
    if (intensity < 0.003) discard;

    if (isOrion) {
        float darkSheathAlpha = outerSheath * (1.0 - coreLine * 0.65) * endEnvelope * min(vGain, 1.0) * 0.36;
        vec3 em = orionGravityRamp(0.38 + coreLine * 0.85 + arc.g * 0.45) * intensity;
        em += ORION_FLARE_ROSE * (pow(coreLine, 3.0) * 0.35 * endEnvelope * vGain);
        fragColor = vec4(ORION_VOID_DARK * darkSheathAlpha + celestialRollOff(em), darkSheathAlpha);
    } else {
        vec3 em = siriusCoronaRamp(0.42 + coreLine * 0.88 + arc.r * 0.45) * intensity;
        em += SIRIUS_SOLAR_WHITE * (pow(coreLine, 3.0) * 0.42 * endEnvelope * vGain);
        fragColor = vec4(celestialRollOff(em), 0.0);
    }
}
