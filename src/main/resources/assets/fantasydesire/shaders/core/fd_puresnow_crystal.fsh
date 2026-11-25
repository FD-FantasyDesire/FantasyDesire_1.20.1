#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

uniform sampler2D BeamSampler;
uniform vec3 CameraPosition;
uniform float Time;
uniform float Focus;
uniform float InternalCharge;

in vec2 vUV;
in vec4 vColor;
in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec3 vLocalPos;
flat in int vSlot;
flat in float vSlitFlash;

out vec4 fragColor;

void main() {
    vec3 N = normalize(vWorldNormal);
    if (!gl_FrontFacing) N = -N;
    vec3 V = normalize(CameraPosition - vWorldPos + vec3(1e-5));
    vec3 L_key = normalize(vec3(-0.32, 0.86, 0.40));
    vec3 H = normalize(L_key + V);

    float NdotV = max(dot(N, V), 0.0);
    float diffKey = max(dot(N, L_key), 0.0);
    float specRaw = max(dot(N, H), 0.0);

    vec3 slotColor = puresnowWavelength(vSlot);
    float charge = clamp(InternalCharge, 0.0, 1.6);

    // 1. 卡通平涂高光星轨细环与卡环 (Color.a < 0.80)
    if (vColor.a < 0.80) {
        bool isGimbal = vColor.a < 0.35;
        float celBandLight = smoothstep(0.35, 0.42, diffKey);
        float dash = isGimbal ? smoothstep(0.45, 0.55, 0.5 + 0.5 * cos(vUV.x * PS_TAU - Time * 3.5)) : 0.0;
        vec3 baseGold = mix(LENS_CHAMPAGNE_GOLD * 0.62, LENS_CHAMPAGNE_GOLD, celBandLight);
        vec3 col = mix(baseGold, COHERENT_CORE_WHITE, dash * 0.70 + smoothstep(0.92, 0.96, specRaw) * 0.85 + vSlitFlash * 0.65);
        fragColor = vec4(puresnowRollOff(col), 1.0);
        return;
    }

    // 2. 赛璐璐二阶卡通宝石三棱镜：
    //    - 清晰的二分受光/背光硬边色块（无写实灰雾渐变）
    //    - 二次元斜切硬边白高光条 + 边缘深靛紫赛璐璐描边勾线！
    float celLit = smoothstep(0.28, 0.34, diffKey);
    vec3 shadowTone = mix(CEL_SHADOW_INDIGO, slotColor * 0.52, 0.78);
    vec3 brightTone = mix(slotColor, PURESNOW_WHITE, 0.28);
    vec3 celBody = mix(shadowTone, brightTone, celLit);

    // 赛璐璐外轮廓墨色勾边（掠射角外缘压暗勾线，立刻立起二次元卡通剪影！）
    float rimFactor = 1.0 - NdotV;
    float inkOutline = smoothstep(0.68, 0.76, rimFactor);
    celBody = mix(celBody, CEL_INK_DARK, inkOutline * 0.82);

    // 轴心纯白能量芯 + 卡通硬边斜切高光条 + 棱线亮白描边
    float radialSq = dot(vLocalPos.xz, vLocalPos.xz);
    float innerCore = 1.0 - smoothstep(0.008, 0.016, radialSq);
    float waveFlow = texture(BeamSampler, vec2(vLocalPos.y * 1.2 - Time * 1.1 + float(vSlot) * 0.14, 0.80)).r;

    float edgeDist = min(vUV.x, 1.0 - vUV.x);
    float edgeAA = clamp(fwidth(vUV.x), 0.005, 0.055);
    float celEdgeLine = (1.0 - smoothstep(0.010, 0.032 + edgeAA, edgeDist)) + (vColor.b < 0.60 ? 0.65 : 0.0);

    // 动画感斜向高光切条
    float slashBand = 1.0 - smoothstep(0.06, 0.09, abs((vLocalPos.y * 1.6 + vLocalPos.x * 2.2) - 0.18));
    float celSpec = max(smoothstep(0.94, 0.965, specRaw), slashBand * celLit * 0.75);

    vec3 emission = mix(slotColor, PURESNOW_WHITE, 0.45) * (celEdgeLine * 0.58 * (1.0 - inkOutline) + waveFlow * 0.24 * charge);
    emission += COHERENT_CORE_WHITE * (innerCore * (0.95 + 0.35 * Focus) + celSpec * 1.15 + vSlitFlash * 1.15);

    fragColor = vec4(puresnowRollOff(celBody + emission), 1.0);
}
