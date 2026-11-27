#version 150
in vec3 viewPosition;
in vec3 viewNormal;
in vec3 fieldPosition;
in vec2 texCoord;
in float param1;
in float param2;
in float emergence;
in float stage;
in float animPhase;
flat in int material;
flat in int nodeId;

uniform sampler2D CalyxInkSampler;
uniform sampler2D VoidBloodFlow;
uniform sampler2D LilyStarSampler;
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
    if (vis <= 0.002) discard;

    vec3 n = normalize(viewNormal);
    if (!gl_FrontFacing) n = -n;
    vec3 v = normalize(-viewPosition);
    float ndv = clamp(abs(dot(n, v)), 0.0, 1.0);
    float rim = pow(1.0 - ndv, 2.0);
    // 舒缓有机呼吸（与 4t 伤害频闪解耦）
    float breath = 0.5 + 0.5 * sin(TimeSeconds * 3.1 - length(fieldPosition.xz) * 0.18 + float(nodeId) * 0.7);
    float smoothBreath = mix(0.86, 1.12, smoothstep(0.0, 1.0, breath));
    float growFlash = exp(-max(0.0, GrowthAge) * 0.16);
    float witherDrain = (Cancelled > 0.5 || (FinaleAge >= 0.0 && nodeId > 0)) ? smoothstep(0.0, 7.5, max(0.0, FinaleAge)) : 0.0;

    vec3 dark = FD_VOID_BLACK;
    vec3 emission = vec3(0.0);
    float alpha = 0.0;

    if (material == 4) {
        // 中心细腻发光花蕊（贴合主峰柔和呼吸，零高频频闪）
        vec4 ink = texture(CalyxInkSampler, vec2(texCoord.x, clamp(param1, 0.002, 0.998)));
        float tipBoost = 0.72 + 0.58 * smoothstep(0.45, 0.98, param1);
        float energy = tipBoost * smoothBreath * (0.95 + 0.35 * Charge + 0.10 * stage + 0.38 * growFlash + 0.35 * rim);
        if (FinaleAge >= 0.0 && Cancelled < 0.5 && nodeId == 0) {
            energy *= 1.0 + pow(animPhase, 2.0) * 2.4;
        }
        alpha = clamp((0.55 - 0.22 * param1) * vis, 0.0, 0.75);
        dark = mix(FD_CLOT_CALYX * 0.45, FD_VOID_BLACK, 0.55);
        emission = FD_CRIMSON_MAIN * energy * (0.85 + 0.20 * ink.r) * (1.0 - witherDrain * 0.92);
        float hotTip = smoothstep(0.86, 0.99, param1) * (0.14 + 0.40 * animPhase) * (1.0 - witherDrain);
        emission += FD_CRIMSON_HOT * hotTip;
    } else if (material == 1) {
        // 笔直紧绷的刺目猩红缚灵细绳
        float bead = pow(0.5 + 0.5 * sin(texCoord.y * 10.0 - TimeSeconds * 6.5), 4.0);
        alpha = 0.35 * vis;
        dark = FD_VOID_BLACK;
        emission = FD_CRIMSON_MAIN * (1.35 + 0.85 * bead + 0.45 * Charge) * smoothBreath * vis;
        emission += FD_CRIMSON_HOT * (0.20 + 0.32 * bead) * pow(ndv, 3.0) * vis;
    } else if (material == 16) {
        // 缠绕痉挛的纯黑反影触须（极高黑度吞光 + 极锐猩红背光钩边）
        vec4 ink = texture(CalyxInkSampler, vec2(texCoord.x, fract(texCoord.y * 0.5 - TimeSeconds * 0.6)));
        alpha = clamp(0.92 * vis * (0.82 + 0.18 * ink.a), 0.0, 0.96);
        dark = FD_VOID_BLACK;
        emission = FD_CRIMSON_MAIN * (pow(1.0 - ndv, 2.8) * 1.15 + smoothstep(0.75, 0.96, ink.r) * 0.45) * vis;
    } else if (material == 17) {
        // 猎物胸口黑芯猩红裂星死印（内层黑瞳百合星 p1<0.5，外层旋转棘刃锁环 p1>=0.5）
        vec2 centered = texCoord - 0.5;
        float angle = (param1 >= 0.5) ? (-TimeSeconds * 1.35 + param2 * 6.283185) : (TimeSeconds * 0.35);
        vec2 rUv = crimsonRot2(angle) * centered + 0.5;
        if (rUv.x < 0.0 || rUv.x > 1.0 || rUv.y < 0.0 || rUv.y > 1.0) discard;
        vec4 sig = texture(LilyStarSampler, rUv);
        if (param1 < 0.5) {
            float pupil = sig.g;
            float rays = sig.r;
            float hot = sig.a;
            float mask = max(pupil, rays);
            if (mask < 0.02) discard;
            alpha = clamp(max(pupil * 0.98, rays * 0.45) * vis, 0.0, 0.98);
            dark = FD_VOID_BLACK;
            emission = (FD_CRIMSON_MAIN * rays * (1.55 + 0.65 * animPhase + 0.45 * Charge)
                      + FD_CRIMSON_HOT * hot * 1.25) * (1.0 - pupil * 0.95) * vis;
        } else {
            float ring = sig.b;
            if (ring < 0.03) discard;
            alpha = clamp(ring * 0.48 * vis, 0.0, 0.72);
            dark = FD_VOID_BLACK;
            emission = FD_CRIMSON_MAIN * ring * (1.25 + 0.75 * animPhase) * vis;
        }
    } else if (material == 5) {
        // 百合星（噬魂归流 / 汇聚星流 / Act 5 飞散百合星屑）与 碎解黑墨/猩红余烬
        if (param1 >= 0.75) {
            // Act 5 碎解黑墨与猩红余烬碎片（一半纯黑泼墨片，一半猩红火星）
            vec4 ink = texture(CalyxInkSampler, texCoord);
            float shape = ink.a * smoothstep(0.08, 0.45, 1.0 - length(texCoord - 0.5) * 1.9);
            if (shape < 0.08) discard;
            float fade = 1.0 - smoothstep(0.55, 1.0, animPhase);
            if (param2 < 0.52) {
                alpha = clamp(shape * 0.92 * vis * fade, 0.0, 0.95);
                dark = FD_VOID_BLACK;
                emission = FD_CRIMSON_MAIN * (1.0 - shape) * 0.55 * vis * fade;
            } else {
                alpha = clamp(shape * 0.35 * vis * fade, 0.0, 0.55);
                dark = FD_CLOT_CALYX;
                emission = (FD_CRIMSON_MAIN * 1.65 + FD_CRIMSON_HOT * 0.35 * (1.0 - animPhase)) * shape * vis * fade;
            }
        } else {
            // 虚无化身标志性「黑芯猩红长芒百合星 (Lily Star)」
            vec2 centered = texCoord - 0.5;
            float spin = (param1 >= 0.25 ? animPhase * 3.2 : TimeSeconds * 1.2) + param2 * 6.283185;
            vec2 rUv = crimsonRot2(spin) * centered + 0.5;
            if (rUv.x < 0.0 || rUv.x > 1.0 || rUv.y < 0.0 || rUv.y > 1.0) discard;
            vec4 sig = texture(LilyStarSampler, rUv);
            float pupil = sig.g;
            float rays = sig.r;
            float hot = sig.a;
            if (max(pupil, rays) < 0.02) discard;
            alpha = clamp(max(pupil * 0.98, rays * 0.38) * vis, 0.0, 0.98);
            dark = FD_VOID_BLACK;
            emission = (FD_CRIMSON_MAIN * rays * (1.75 + 0.65 * Charge)
                      + FD_CRIMSON_HOT * hot * 1.35) * (1.0 - pupil * 0.96) * vis;
        }
    } else if (material == 10) {
        // 百合星黑红泼墨残影拖尾：黑墨芯 + 猩红锋边
        vec4 ink = texture(CalyxInkSampler, vec2(texCoord.x, clamp(param1, 0.002, 0.998)));
        float edge = 1.0 - abs(texCoord.x - 0.5) * 2.0;
        float body = smoothstep(0.05, 0.65, edge) * ink.a * smoothstep(0.0, 0.9, param1);
        if (body < 0.02) discard;
        float rimBand = smoothstep(0.10, 0.52, edge) * (1.0 - smoothstep(0.52, 0.88, edge));
        alpha = clamp(body * 0.84 * vis, 0.0, 0.90);
        dark = FD_VOID_BLACK;
        emission = FD_CRIMSON_MAIN * (rimBand * 1.35 + ink.r * 0.85 * param1) * body * vis;
    } else if (material == 14) {
        // 备用根须血浆流（丝滑缓慢流动，彻底告别 5Hz 频闪）
        float dirSign = (FinaleAge >= 0.0 && Cancelled < 0.5) ? -1.0 : 1.0;
        float speed = (FinaleAge >= 0.0 && Cancelled < 0.5) ? (TimeSeconds * 3.8) : (TimeSeconds * 0.65);
        float surge = pow(0.5 + 0.5 * cos(param1 * 6.0 - dirSign * speed * 6.283185 + param2 * 3.14), 2.4);
        alpha = clamp((0.18 + 0.22 * surge) * vis, 0.0, 0.50);
        dark = FD_VOID_BLACK;
        emission = (FD_CRIMSON_MAIN * (0.75 + 1.15 * surge + 0.45 * Charge + 0.55 * growFlash)
                  + FD_CRIMSON_HOT * pow(surge, 3.0) * 0.22) * smoothBreath * vis * (1.0 - witherDrain * 0.8);
        emission *= 1.0 + 0.0001 * PulseSeconds;
    } else if (material == 19) {
        // Act 4 终幕蓄极：奇点红电日冕环与向心引力血丝
        float isString = (param2 > 0.24 && param2 < 0.81) ? 0.0 : 1.0;
        vec2 fUv = vec2(texCoord.x * 2.0, texCoord.y * 3.0 - TimeSeconds * 3.8);
        vec4 flow = texture(VoidBloodFlow, fUv);
        float edge = 1.0 - abs(texCoord.x - 0.5) * 2.0;
        float core = smoothstep(0.08, 0.65, edge);
        float streak = smoothstep(0.28, 0.82, flow.r) * core;
        float ramp = 0.65 + 1.55 * animPhase;
        alpha = clamp(core * (0.28 + 0.22 * isString) * vis, 0.0, 0.55);
        dark = FD_VOID_BLACK;
        emission = (FD_CRIMSON_MAIN * (core * 0.85 + streak * 1.75) * ramp
                  + FD_CRIMSON_HOT * pow(streak, 2.5) * 0.55 * animPhase) * vis;
    } else if (material == 11) {
        // Act 5 第20t：外层狂暴泼墨猩红倒钩裂痕罩（无缝三维采样 VoidBloodFlow，彻底消除经线拼缝！）
        vec2 domeUv1 = (fieldPosition.xz + fieldPosition.y * vec2(0.68, -0.44)) * 0.095 + vec2(TimeSeconds * 0.10, -animPhase * 0.65);
        vec2 domeUv2 = (fieldPosition.xy - fieldPosition.z * vec2(0.52, 0.61)) * 0.145 - vec2(TimeSeconds * 0.14, animPhase * 0.45);
        vec4 flow = texture(VoidBloodFlow, domeUv1);
        vec4 flow2 = texture(VoidBloodFlow, domeUv2);
        float dissolve = smoothstep(0.32, 0.96, animPhase);
        float flash20 = exp(-animPhase * 5.5);
        if (param2 > 0.5) {
            // 外罩 20 根纤利猩红倒钩爪刺：使用各向异性泼墨刃贴图 CalyxInkSampler
            vec4 ink = texture(CalyxInkSampler, vec2(clamp(texCoord.x, 0.002, 0.998), clamp(texCoord.y, 0.002, 0.998)));
            float maskVal = mix(ink.b, flow.b, 0.45);
            float keep = smoothstep(dissolve * 0.92, dissolve * 0.92 + 0.14, maskVal);
            float barbAlpha = ink.a * keep;
            if (barbAlpha < 0.05) discard;
            float tearRim = smoothstep(dissolve * 0.92 + 0.18, dissolve * 0.92, maskVal) * step(0.05, dissolve);
            float bladeEdge = smoothstep(0.32, 0.88, ink.r) + rim * 0.95 + smoothstep(0.65, 1.0, param1) * 0.75;
            alpha = clamp(barbAlpha * 0.88 * vis, 0.0, 0.94);
            dark = FD_VOID_BLACK;
            emission = (FD_CRIMSON_MAIN * (0.55 + bladeEdge * (0.95 + 0.90 * flash20) + 0.85 * tearRim)
                      + FD_CRIMSON_HOT * (flash20 * 0.32 * smoothstep(0.78, 1.0, param1))) * barbAlpha * vis;
        } else {
            // 泼墨锯齿穹顶裂片：360° 全无缝黑墨泼洒衬底 + 狂暴猩红闪电裂隙（绝无经线亮条！）
            float blot = flow.b * 0.60 + flow2.b * 0.40;
            float keep = smoothstep(dissolve * 0.92, dissolve * 0.92 + 0.14, blot);
            if (keep < 0.02) discard;
            float tearRim = smoothstep(dissolve * 0.92 + 0.18, dissolve * 0.92, blot) * step(0.05, dissolve);
            float crack = smoothstep(0.44, 0.84, max(flow.r, flow2.r * 0.86));
            float skirtMask = 1.0 - smoothstep(0.76, 1.0, param1 + (blot - 0.5) * 0.28);
            float domeAlpha = keep * skirtMask * (0.64 + 0.30 * blot);
            if (domeAlpha < 0.02) discard;
            alpha = clamp(domeAlpha * vis, 0.0, 0.90);
            dark = mix(FD_VOID_BLACK, FD_CLOT_CALYX * 0.42, blot * 0.40);
            emission = (FD_CRIMSON_MAIN * (crack * (1.25 + 1.35 * flash20) + pow(rim, 1.4) * 1.05 + tearRim * 1.85)
                      + FD_CRIMSON_HOT * pow(crack, 3.5) * 0.55 * flash20) * keep * skirtMask * vis;
        }
    } else if (material == 20) {
        // Act 5 第20t：贴地席卷全结算半径的黑红血浪激波环（无缝平铺采样，杜绝经线拼缝）
        vec4 flow = texture(VoidBloodFlow, vec2(texCoord.x * 1.5, texCoord.y * 1.1 - animPhase * 1.4));
        vec4 flow2 = texture(VoidBloodFlow, fieldPosition.xz * 0.14 + vec2(-animPhase * 0.8, animPhase * 0.5));
        float waveEnv = sin(3.14159 * clamp(param1, 0.0, 1.0));
        float dissolve = smoothstep(0.45, 1.0, animPhase);
        float blot = flow.b * 0.55 + flow2.b * 0.45;
        float keep = smoothstep(dissolve * 0.85, dissolve * 0.85 + 0.16, blot);
        float mask = waveEnv * keep;
        if (mask < 0.02) discard;
        float crest = smoothstep(0.54, 0.86, param1) * (1.0 - smoothstep(0.86, 1.0, param1));
        float vein = smoothstep(0.48, 0.85, max(flow.r, flow2.r * 0.8));
        float flash20 = exp(-animPhase * 4.2);
        alpha = clamp(mask * 0.88 * vis, 0.0, 0.92);
        dark = mix(FD_VOID_BLACK, FD_CLOT_CALYX * 0.55, crest * 0.35);
        emission = (FD_CRIMSON_MAIN * (crest * (1.35 + 1.10 * flash20) + vein * 0.95)
                  + FD_CRIMSON_HOT * crest * flash20 * 0.30) * mask * vis;
    } else {
        alpha = 0.55 * vis;
        dark = FD_VOID_BLACK;
        emission = FD_CRIMSON_MAIN * 0.85 * vis;
    }

    vec3 outRgb = crimsonRollOff(dark * alpha + emission);
    // 统一预乘混合 ONE / ONE_MINUS_SRC_ALPHA，不破坏主目标 alpha（ZERO / ONE）。
    fragColor = vec4(outRgb, alpha);
}
