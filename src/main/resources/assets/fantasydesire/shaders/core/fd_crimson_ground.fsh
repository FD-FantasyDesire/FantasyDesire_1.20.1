#version 150
uniform sampler2D DepthSampler;
uniform sampler2D BlockDepthSampler;
uniform sampler2D VoidBloodFlow;
uniform sampler2D ScytheCrest;
uniform mat4 InvViewProj;
uniform vec3 FieldCenter; // 中心相对摄像机的位置，格。
uniform vec2 DepthUvScale;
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
uniform float PulseSeconds;
uniform float Reveal;
uniform float Opacity;
uniform float Charge;
uniform float FinaleAge; // 游戏 tick，-1 为捕猎。
uniform float Cancelled;
uniform float GrowthAge;

in vec2 texCoord0;
out vec4 fragColor;

#moj_import <fantasydesire:fd_crimson_field.glsl>

vec3 reconstruct(vec2 uv, float depth) {
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return p.xyz / (abs(p.w) < 0.000001 ? 0.000001 : p.w);
}

// 计算点 q 到二维线段 ab 的最短距离（用于沿真实父子根须路径绘制血墨浸痕与地下发光根脉）。
float segDist2(vec2 q, vec2 a, vec2 b) {
    vec2 pa = q - a, ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.0001), 0.0, 1.0);
    return length(pa - ba * h);
}

// 与服务端 CrimsonGardenState.rootPoint 完全一致的二维水平二次弧采样点（t ∈ [0,1]）。
vec2 rootArcXZ(vec2 a, vec2 b, int child, float t) {
    vec2 d = b - a;
    float len = length(d);
    float arc = 4.0 * t * (1.0 - t);
    float bend = min(3.0, len * 0.18) * ((child % 2 == 0) ? -1.0 : 1.0) * arc;
    return mix(a, b, t) + vec2(-d.y, d.x) / max(len, 0.0001) * bend;
}

void main() {
    if (Opacity <= 0.001 || FinaleAge >= 40.0) discard;
    vec2 uv = texCoord0 * DepthUvScale;
    float depth = texture(DepthSampler, uv).r;
    float blockDepth = texture(BlockDepthSampler, uv).r;
    if (blockDepth >= 0.99999) discard;

    vec3 block = reconstruct(texCoord0, blockDepth);
    vec3 scene = reconstruct(texCoord0, depth);
    // 场景深度保护实体前景，不把地面染色糊到生物或玩家身上
    if (length(block) > length(scene) + 0.028) discard;

    vec3 p = block - FieldCenter;
    float rawMask = fieldCoverage(p);
    if (rawMask <= 0.0001) discard;

    // 高度参与连续世界纹理坐标，台阶、坡面与墙体自然延续
    vec2 wUv = p.xz + p.y * vec2(0.58, 0.36);
    float t = TimeSeconds;
    vec3 viewDir = normalize(block);

    // 缓慢有机的次表层流场微动（彻底移除 5Hz 频闪与高频像素抖动！）
    vec2 flowWarp = (texture(VoidBloodFlow, wUv * 0.036 + vec2(t * 0.012, -t * 0.009)).rg - 0.5) * 0.20;
    vec4 surfaceTex = texture(VoidBloodFlow, wUv * 0.095 + flowWarp * 0.65);

    // 双深度地下发光根系视差采样（沿视线向地下偏移，行走/转视角时可见发光根系在暗色地表下方延展！）
    vec2 subUv1 = wUv + viewDir.xz * 0.24;
    vec2 subUv2 = wUv + viewDir.xz * 0.54;
    vec4 subRoot1 = texture(VoidBloodFlow, subUv1 * 0.088 + flowWarp * 0.50 + vec2(t * 0.005, -t * 0.004));
    vec4 subRoot2 = texture(VoidBloodFlow, subUv2 * 0.056 - flowWarp * 0.35 + vec2(0.37, 0.21));

    // 1. 锯齿泼墨虚无侵蚀边界（Void Blot）
    float blotNoise = surfaceTex.b * 0.65 + subRoot1.b * 0.35;
    float jaggedCov = smoothstep(0.14, 0.68, rawMask * 1.16 + (blotNoise - 0.44) * 0.56 + surfaceTex.r * 0.16);

    float witherDrain = 0.0;
    float shockBoost = 0.0;
    float shockDark = 0.0;
    if (FinaleAge >= 0.0) {
        if (Cancelled > 0.5) {
            float cT = smoothstep(0.0, 10.0, FinaleAge);
            witherDrain = smoothstep(0.0, 5.0, FinaleAge);
            jaggedCov *= smoothstep(cT * 0.96, cT * 0.96 + 0.14, blotNoise * 0.75 + rawMask * 0.35);
        } else if (FinaleAge >= 20.0) {
            float bAge = FinaleAge - 20.0;
            float centerR = nodeRadius(0);
            float dist0 = length(p - nodePos(0));
            float front = mix(0.6, centerR * 1.04, smoothstep(0.0, 11.5, bAge + 0.35));
            float band = exp(-pow((dist0 - front) / max(1.1, centerR * 0.11), 2.0));
            float waveLife = 1.0 - smoothstep(8.0, 15.5, bAge);
            shockBoost = band * waveLife * (1.45 + 0.70 * surfaceTex.r);
            shockDark = exp(-pow((dist0 - (front - 1.4)) / max(1.5, centerR * 0.16), 2.0)) * waveLife * 0.55;
            float fadeOut = smoothstep(6.0, 19.5, bAge);
            jaggedCov *= smoothstep(fadeOut * 0.98, fadeOut * 0.98 + 0.16, blotNoise * 0.8 + surfaceTex.r * 0.28);
        }
    }

    float cov = jaggedCov * Opacity;
    if (cov <= 0.002 && shockBoost <= 0.005) discard;

    // 2. 沿真实父子根须路径投影绘制「血墨浸痕」与「地下发光根脊」+ 花根血墨底座
    float rootInkStain = 0.0;
    float rootGlowSpine = 0.0;
    float minFlowerDist = 999.0;
    for (int i = 0; i < 25; i++) {
        if (float(i) >= NodeCount) break;
        vec3 np = nodePos(i);
        float df = length(p.xz - np.xz);
        minFlowerDist = min(minFlowerDist, df);
        float revealI = (i == 0) ? Reveal : smoothstep(0.0, 12.0, NodeAges[i]);
        // 每朵花根部周围的深沉血墨浸透圈（带泼墨不规则边缘）
        float baseInk = exp(-pow(df / (i == 0 ? 3.2 : 1.7), 2.0)) * revealI;
        rootInkStain = max(rootInkStain, baseInk * (0.75 + 0.45 * blotNoise));

        if (i > 0) {
            int par = clamp(int(NodeParents[i] + 0.5), 0, 24);
            vec2 a = np.xz;
            vec2 b = nodePos(par).xz;
            // 四段平滑贴合三维弧形根须水平投影，彻底消除折角，呈有机弯曲血墨浸痕
            vec2 p1 = rootArcXZ(a, b, i, 0.25);
            vec2 p2 = rootArcXZ(a, b, i, 0.50);
            vec2 p3 = rootArcXZ(a, b, i, 0.75);
            float dSeg = min(min(segDist2(p.xz, a, p1), segDist2(p.xz, p1, p2)),
                             min(segDist2(p.xz, p2, p3), segDist2(p.xz, p3, b)));
            float inkWarp = (blotNoise - 0.5) * 0.85;
            // 根系路径上的不规则浓暗血墨浸痕（宽 ~1.5 格）
            float trackInk = (1.0 - smoothstep(0.28, 1.55, dSeg + inkWarp)) * revealI;
            // 血墨路径正下方的地下发光根脊（柔和渗透，不刺眼）
            float trackGlow = (1.0 - smoothstep(0.05, 0.48, dSeg + inkWarp * 0.35)) * revealI;
            rootInkStain = max(rootInkStain, trackInk);
            rootGlowSpine = max(rootGlowSpine, trackGlow);
        }
    }

    // 3. 舒缓有机的呼吸律动（彻底与 5Hz 伤害时钟解耦！~0.55Hz 缓慢呼吸 + 宽波段地下根脉涌动）
    float distCenter = length(p - nodePos(0));
    float dirSign = (FinaleAge >= 0.0 && Cancelled < 0.5 && FinaleAge < 20.0) ? -1.0 : 1.0;
    float breathSpeed = (FinaleAge >= 0.0 && Cancelled < 0.5 && FinaleAge < 20.0) ? 4.8 : 2.6;
    float smoothBreath = 0.5 + 0.5 * sin(t * 3.1 - distCenter * 0.16);
    float breathCurve = mix(0.62, 1.12, smoothstep(0.0, 1.0, smoothBreath));
    float travelWave = pow(0.5 + 0.5 * cos(distCenter * 0.42 - dirSign * t * breathSpeed), 2.4);
    float growRipple = exp(-max(0.0, GrowthAge) * 0.14);

    // 4. 地下延展发光根系合成（浅层地下根脉 + 深层幽暗血脉，透出暗色地表）
    float subVeinShallow = smoothstep(0.28, 0.76, subRoot1.r);
    float subVeinDeep    = smoothstep(0.24, 0.74, subRoot2.r);
    float subHalo        = clamp(subRoot1.g * 0.65 + subRoot2.g * 0.55, 0.0, 1.0);
    // 越靠近花根与真实根须路径，地下发光根系越丰沛清晰，向外缘自然淡入暗色地表
    float rootAffinity = clamp(0.45 + 0.55 * rootInkStain + 0.40 * exp(-minFlowerDist * 0.18), 0.0, 1.35);

    // 5. 低调深红恶魔棘刃中心暗刻母印（ScytheCrest）
    vec3 rel0 = p - nodePos(0);
    float crestRadius = max(3.2, nodeRadius(0) * 0.68);
    vec2 crestUv = rel0.xz / (crestRadius * 2.0) + 0.5;
    float crestBlade = 0.0;
    float crestArc = 0.0;
    float crestAbyss = 0.0;
    float crestOpenFlash = 0.0;
    if (crestUv.x > 0.005 && crestUv.x < 0.995 && crestUv.y > 0.005 && crestUv.y < 0.995 && abs(rel0.y) < 3.5) {
        vec4 crest = texture(ScytheCrest, crestUv);
        float revealFront = smoothstep(0.0, 1.0, Reveal) * 1.08;
        float crestReveal = smoothstep(crest.a - 0.06, crest.a + 0.08, revealFront);
        crestOpenFlash = exp(-pow((crest.a - revealFront) / 0.09, 2.0)) * step(Reveal, 0.98) * (1.0 - step(Reveal, 0.01));
        float verticalFade = 1.0 - smoothstep(1.2, 3.4, abs(rel0.y));
        float crestMask = crestReveal * verticalFade * (1.0 - smoothstep(20.0, 34.0, max(0.0, FinaleAge)));
        crestBlade = crest.r * crestMask;
        crestArc   = crest.g * crestMask;
        crestAbyss = crest.b * crestMask;
    }

    float gatherCharge = (FinaleAge >= 0.0 && FinaleAge < 20.0 && Cancelled < 0.5)
                       ? smoothstep(0.0, 19.0, FinaleAge)
                       : 0.0;

    // 6. 偏暗沉稳的地表染色 + 根系路径浓暗血墨浸痕（保留方块纹理，绝不刺眼）
    float poolAlpha = cov * clamp(0.38 + 0.24 * blotNoise + 0.24 * rootInkStain + 0.14 * crestAbyss, 0.0, 0.74);
    poolAlpha = clamp(poolAlpha + shockDark, 0.0, 0.82);

    vec3 darkBase = mix(FD_VOID_BLACK, FD_CLOT_CALYX * 0.28, blotNoise * 0.40);
    // 根系路径与中心母印处更深沉，呈现血墨浸透石面的暗黑湿润质感
    darkBase = mix(darkBase, FD_VOID_BLACK, clamp(rootInkStain * 0.72 + crestAbyss * 0.75, 0.0, 0.88));

    // 7. 地下自发光根系 + 血墨路径自发光根脊 + 中心暗刻母印（零高频闪烁，温和呼吸 + 清晰自发光）
    float liveFactor = 1.0 - witherDrain * 0.94;
    float pulseAmp = breathCurve * (0.82 + 0.46 * travelWave + 0.40 * growRipple + 0.25 * Charge);
    vec3 emission = vec3(0.0);

    // 深层地下根系自发光底晕（暗色石面下柔和渗透的暖深红幽光）
    emission += FD_DEEP_BLOOD * (subVeinDeep * 0.52 + subHalo * 0.24) * rootAffinity * pulseAmp * cov * liveFactor;
    // 浅层地下清晰自发光主根脉（高饱和荧光猩红主芯 + 微量炽亮赤芯，明显自发光但不刺眼）
    float veinCoreHot = pow(subVeinShallow, 2.2) * (0.35 + 0.65 * travelWave);
    emission += mix(FD_DEEP_BLOOD, FD_CRIMSON_MAIN, 0.62 + 0.38 * travelWave)
              * subVeinShallow * (0.56 + 0.42 * travelWave + 0.35 * growRipple) * rootAffinity * breathCurve * cov * liveFactor;
    emission += FD_CRIMSON_HOT * veinCoreHot * 0.16 * rootAffinity * breathCurve * cov * liveFactor;

    // 沿真实根须血墨路径下方延展的有机弯曲自发光根脊（叠合纹理脉动，告别死板直线）
    float spineVein = rootGlowSpine * (0.45 + 0.55 * max(subVeinShallow, surfaceTex.r));
    emission += mix(FD_DEEP_BLOOD, FD_CRIMSON_MAIN, 0.65 + 0.35 * travelWave)
              * spineVein * (0.52 + 0.38 * travelWave) * pulseAmp * Opacity * liveFactor;
    emission += FD_CRIMSON_HOT * pow(spineVein, 2.2) * 0.14 * pulseAmp * Opacity * liveFactor;

    // 中心深红恶魔棘刃母印（清晰自发光猩红刻纹，随呼吸与蓄极渐亮）
    float crestEnergy = (0.42 + 0.20 * Charge + 0.24 * growRipple + 0.55 * gatherCharge) * breathCurve;
    emission += mix(FD_DEEP_BLOOD, FD_CRIMSON_MAIN, 0.62 + 0.38 * gatherCharge)
              * (crestBlade * crestEnergy + crestArc * 0.45 * crestEnergy) * Opacity * liveFactor;
    emission += FD_CRIMSON_HOT * (crestBlade * (0.08 + 0.12 * gatherCharge + 0.20 * crestOpenFlash)) * Opacity * liveFactor;
    // 终幕第 20t 贴地血浪激波高光
    emission += (FD_CRIMSON_MAIN * 1.25 + FD_CRIMSON_HOT * 0.25) * shockBoost * Opacity;

    // 保留 PulseSeconds 活动引用避免 JSON uniform 告警
    emission *= 1.0 + 0.0001 * PulseSeconds;

    vec3 outRgb = crimsonRollOff(darkBase * poolAlpha + emission);
    fragColor = vec4(outRgb, poolAlpha);
}
