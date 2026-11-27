#version 150
in vec3 viewPosition;
in vec3 viewNormal;
in vec3 fieldPosition;
in vec2 texCoord;
in float param1;
in float param2;
in float emergence;
in float stage;
in float twistFactor;
flat in int material;
flat in int nodeId;

uniform sampler2D CalyxInkSampler;
uniform sampler2D VoidBloodFlow;
uniform float TimeSeconds;
uniform float Radius;
uniform float GrowthStep;
uniform float CaptureScale;
uniform float CenterRangeScale;
uniform float NodeCount;
uniform float NodeX[25];
uniform float NodeY[25];
uniform float NodeZ[25];
uniform float NodeParents[25];
uniform float NodeStages[25];
uniform float NodeAges[25];
uniform float NodeSeeds[25];
uniform float Reveal;
uniform float Opacity;
uniform float Charge;
uniform float FinaleAge;
uniform float Cancelled;
uniform float GrowthAge;
uniform float PulseSeconds;

out vec4 fragColor;

#moj_import <fantasydesire:fd_crimson_field.glsl>

void main() {
    float vis = Opacity * emergence;
    if (vis <= 0.01) discard;

    vec3 n = normalize(viewNormal);
    if (!gl_FrontFacing) n = -n;
    vec3 v = normalize(-viewPosition);
    float ndv = clamp(abs(dot(n, v)), 0.0, 1.0);
    float fresnel = pow(1.0 - ndv, 2.2);
    float sharpRim = pow(1.0 - ndv, 3.6);

    // 舒缓有机呼吸（彻底移除 5Hz 10次方频闪！花茎与根须丝滑平顺呼吸流动）
    float breath = 0.5 + 0.5 * sin(TimeSeconds * 3.1 - length(fieldPosition.xz) * 0.18 + float(nodeId) * 0.7);
    float smoothBreath = mix(0.84, 1.12, smoothstep(0.0, 1.0, breath));
    float growFlash = exp(-max(0.0, GrowthAge) * 0.16);
    float witherDrain = (Cancelled > 0.5 || (FinaleAge >= 0.0 && nodeId > 0)) ? smoothstep(0.0, 7.5, max(0.0, FinaleAge)) : 0.0;

    vec4 inkTex = texture(CalyxInkSampler, vec2(texCoord.x, clamp(texCoord.y, 0.002, 0.998)));
    vec4 flowTex = texture(VoidBloodFlow, texCoord * vec2(1.2, 1.5) + vec2(0.0, -TimeSeconds * 0.16));

    // 桶 A 严格执行硬边泼墨撕裂裁剪：透明处 discard 不写深度，留存像素为高不透明实体，杜绝深度穿帮！
    vec3 baseDark = FD_VOID_BLACK;
    vec3 emission = vec3(0.0);

    if (material == 9) {
        // 备用纯黑虚无瞳核
        float dissolveCut = 1.0 - vis;
        if (dissolveCut > 0.04 && inkTex.b < dissolveCut) discard;
        vec2 crackUv = texCoord * vec2(2.6, 2.0) + vec2(TimeSeconds * 0.10, -TimeSeconds * 0.14);
        vec4 crackFlow = texture(VoidBloodFlow, crackUv);
        float rimGlow = pow(1.0 - ndv, 3.2) * (1.05 + 0.80 * Charge + 0.45 * growFlash) * smoothBreath;
        float subCrack = smoothstep(0.72, 0.94, crackFlow.r) * (0.20 + 0.40 * Charge);
        baseDark = FD_VOID_BLACK;
        emission = FD_CRIMSON_MAIN * (rimGlow + subCrack) * (1.0 - witherDrain * 0.85);
        emission += FD_CRIMSON_HOT * pow(1.0 - ndv, 9.0) * (0.30 + 0.45 * Charge) * (1.0 - witherDrain);
    } else if (material == 18) {
        // 终幕纯黑反物质湮灭奇点球(p2<0.5) / 第20t 内层纯黑吞光爆核(p2>=0.5)
        vec2 sUv1 = (fieldPosition.xz + fieldPosition.y * vec2(0.73, -0.51)) * (param2 < 0.5 ? 0.55 : 0.14)
                  + vec2(TimeSeconds * 0.24, -TimeSeconds * 0.17);
        vec2 sUv2 = (fieldPosition.xy - fieldPosition.z * vec2(0.61, 0.43)) * (param2 < 0.5 ? 0.85 : 0.22)
                  - vec2(TimeSeconds * 0.31, TimeSeconds * 0.19);
        float c1 = texture(VoidBloodFlow, sUv1).r;
        float c2 = texture(VoidBloodFlow, sUv2).r;
        float lightning = smoothstep(0.56, 0.86, max(c1, c2 * 0.92));
        if (param2 < 0.5) {
            float chargeRamp = smoothstep(0.0, 19.0, max(0.0, FinaleAge));
            float hotCrack = smoothstep(0.78, 0.96, c1) * (0.35 + 0.95 * chargeRamp);
            baseDark = FD_VOID_BLACK;
            emission = FD_CRIMSON_MAIN * (lightning * (0.85 + 1.45 * chargeRamp) + sharpRim * (1.25 + 1.35 * chargeRamp));
            emission += FD_CRIMSON_HOT * (hotCrack * 0.75 + pow(1.0 - ndv, 8.0) * 0.65 * chargeRamp);
        } else {
            float shred = smoothstep(0.32, 0.98, twistFactor);
            float cutVal = texture(VoidBloodFlow, sUv1 * 0.9 + vec2(0.15, -0.1)).b;
            if (cutVal < shred * 0.95) discard;
            float tearEdge = smoothstep(shred * 0.95, shred * 0.95 + 0.08, cutVal);
            float edgeBurn = (1.0 - tearEdge) * step(0.02, shred);
            baseDark = FD_VOID_BLACK;
            emission = FD_CRIMSON_MAIN * (lightning * 1.15 + sharpRim * 1.45 + edgeBurn * 2.1);
            emission += FD_CRIMSON_HOT * edgeBurn * 0.55;
        }
    } else if (material == 15) {
        if (vis < 0.96 && inkTex.b < (1.0 - vis) * 0.95) discard;
        baseDark = FD_VOID_BLACK;
        float rimGlow = sharpRim * 0.85 + smoothstep(0.65, 0.98, param1) * 0.30;
        emission = FD_CRIMSON_MAIN * rimGlow * (0.65 + 0.30 * Charge) * smoothBreath * (1.0 - witherDrain * 0.92);
    } else if (material == 3) {
        // 三段彼岸花瓣统一语言（param2 区分层级：0.92 中心主峰、0.55 中环上弯、0.15 底层下垂）
        // 基部暗血凝影平滑过渡至瓣身与锋尖的高饱和猩红，立起通透立体雕塑感！
        float cutThresh = mix(0.18, 0.98, 1.0 - vis);
        if (inkTex.a < 0.16 || (vis < 0.96 && inkTex.b < cutThresh)) discard;
        float baseGrad = smoothstep(0.04, 0.42, param1);
        float tipFlare = smoothstep(0.55, 0.98, param1);
        float vein = smoothstep(0.48, 0.88, inkTex.r);
        // 中心主峰更炽亮、底层下弯瓣略深沉以稳住视觉重心
        float tierGain = mix(0.76, 1.08, param2);
        float foldShade = gl_FrontFacing ? (0.56 + 0.44 * ndv) : (0.28 + 0.38 * ndv);
        baseDark = mix(FD_VOID_BLACK, FD_CLOT_CALYX, 0.25 + 0.75 * baseGrad * (1.0 - witherDrain * 0.88));
        float energy = (0.22 + 0.62 * baseGrad * foldShade + 0.34 * tipFlare + 0.22 * vein + 0.28 * fresnel)
                     * tierGain * smoothBreath * (0.88 + 0.04 * stage + 0.22 * Charge + 0.28 * growFlash);
        if (FinaleAge >= 0.0 && Cancelled < 0.5 && nodeId == 0) {
            energy *= 1.0 + pow(twistFactor, 2.2) * 2.0;
        }
        vec3 petalCol = mix(FD_DEEP_BLOOD, FD_CRIMSON_MAIN, clamp(0.28 + 0.72 * baseGrad + 0.25 * vein, 0.0, 1.0));
        emission = petalCol * energy * (1.0 - witherDrain * 0.94);
    } else if (material == 7) {
        // 单层魔树克利弗荆棘根须（彻底移除双层 Z-fighting 与 5Hz 频闪，改丝滑缓慢血脉流光）
        if (vis < 0.96 && inkTex.b < (1.0 - vis) * 0.95) discard;
        float dirSign = (FinaleAge >= 0.0 && Cancelled < 0.5) ? -1.0 : 1.0;
        float flowSpeed = (FinaleAge >= 0.0 && Cancelled < 0.5) ? (TimeSeconds * 3.8) : (TimeSeconds * 0.65);
        float plasmaWave = pow(0.5 + 0.5 * cos(param1 * 5.2 - dirSign * flowSpeed * 6.283185), 2.4);
        float crackVein = smoothstep(0.38, 0.80, max(flowTex.r, inkTex.r * 0.80));
        float thornTip = step(0.82, param2) * smoothstep(0.45, 0.95, param1);
        baseDark = mix(FD_VOID_BLACK, FD_CLOT_CALYX * 0.75, 0.25 + 0.60 * inkTex.g * (1.0 - witherDrain * 0.85));
        float pulseGain = (0.48 + 0.82 * plasmaWave + 0.35 * Charge + 0.50 * growFlash) * smoothBreath;
        emission = mix(FD_DEEP_BLOOD, FD_CRIMSON_MAIN, 0.45 + 0.55 * plasmaWave)
                 * (crackVein * pulseGain + thornTip * 0.55 + sharpRim * 0.35) * (1.0 - witherDrain * 0.88);
    } else {
        // 2 = 暗血主茎与根爪（静谧暗血质感 + 平滑呼吸，彻底告别闪烁！）
        if (vis < 0.96 && inkTex.b < (1.0 - vis) * 0.95) discard;
        float vein = smoothstep(0.50, 0.88, inkTex.r);
        baseDark = mix(FD_VOID_BLACK, FD_CLOT_CALYX * 0.68, 0.28 + 0.52 * inkTex.g * (1.0 - witherDrain * 0.85));
        emission = mix(FD_DEEP_BLOOD, FD_CRIMSON_MAIN, 0.42 + 0.35 * param1)
                 * (vein * (0.34 + 0.24 * Charge + 0.25 * growFlash) + fresnel * 0.26)
                 * smoothBreath * (1.0 - witherDrain * 0.92);
    }

    emission *= 1.0 + 0.0001 * PulseSeconds;
    vec3 finalRgb = crimsonRollOff(baseDark + emission);
    float solidAlpha = clamp(0.96 + 0.04 * vis, 0.0, 1.0);
    fragColor = vec4(finalRgb * solidAlpha, solidAlpha);
}
