#version 150

uniform sampler2D DepthSampler;
uniform mat4 InvViewProj;
uniform vec2 ScreenSize;
uniform vec3 SanctumCenter;
uniform float SanctumRadius;
uniform float DomainTime;
uniform float Reveal;
uniform float Stillness;
uniform float FinaleFlash;
uniform float Dissolve;
uniform float Opacity;
uniform float Seed;

#moj_import <fantasydesire:fd_sealed_fate_common.glsl>

out vec4 fragColor;

// 评估世界锚定的地面中心展开流动线条与边界光环泛光
vec4 evalGroundSanctum(vec3 surfacePos, float camDist, float expandR, float timeTicks, out float surfaceWeight) {
    surfaceWeight = 0.0;
    vec3 local = surfacePos - SanctumCenter;
    // 包裹神域基准面附近的连续地面与台阶坡面，避免爬上高耸立柱侧壁
    float hFade = 1.0 - smoothstep(1.25, 3.2, abs(local.y));
    if (hFade <= 0.001) {
        return vec4(0.0);
    }

    // 柔和抑制陡峭垂直墙面上的拉伸投影，保留水平地面与斜坡台阶完整图案
    vec3 dpdx = dFdx(surfacePos);
    vec3 dpdy = dFdy(surfacePos);
    vec3 surfNormal = cross(dpdx, dpdy);
    float nLenSq = dot(surfNormal, surfNormal);
    float flatFactor = (nLenSq > 1.0e-8) ? smoothstep(0.18, 0.58, abs(surfNormal.y) * inversesqrt(nLenSq)) : 1.0;
    hFade *= flatFactor;
    if (hFade <= 0.001) {
        return vec4(0.0);
    }

    vec2 p = local.xz;
    float r = length(p);
    // 预留外缘 3.4 格柔和光环泛光过渡带
    if (r > expandR + 3.5) {
        return vec4(0.0);
    }
    surfaceWeight = hFade;

    // 按相机距离自适应抗锯齿宽度
    float aa = clamp(camDist / max(ScreenSize.y, 1.0) * 1.70, 0.011, 0.095);
    float angle = atan(p.y, p.x);
    float anglePos = mod(angle + SF_TAU, SF_TAU);
    float normR = r / max(expandR, 0.001);

    // 1. 中心锚点原点星环（固定于施放点，作为地面流线的展开核心）
    float rCore1 = min(0.82, expandR * 0.35);
    float rCore2 = min(1.75, expandR * 0.58);
    float centerRing1 = 1.0 - smoothstep(0.020, 0.052 + aa, abs(r - rCore1));
    float centerRing2 = (1.0 - smoothstep(0.022, 0.056 + aa, abs(r - rCore2))) * 0.80;
    float octArc = abs(fract(anglePos * 8.0 / SF_TAU + 0.5) - 0.5) * (SF_TAU / 8.0) * max(r, 0.05);
    float centerCompass = (1.0 - smoothstep(0.015, 0.046 + aa, octArc))
                        * smoothstep(0.26, 0.70, r) * (1.0 - smoothstep(rCore2, rCore2 + 0.55, r));
    float centerGlow = exp(-r / 1.65) * 0.28;
    float nexusMask = centerRing1 * 1.10 + centerRing2 + centerCompass * 0.85;

    // 2. 由中心向边界展开的 12 道主干折转流动线条（严格限制在扇区安全半宽内，实现 100% 连续无断口 45° 斜折）
    const float PRIMARY_COUNT = 12.0;
    float secSpan = SF_TAU / PRIMARY_COUNT;
    float halfTan = sin(secSpan * 0.5); // sin(15°) ≈ 0.2588
    float secIdx = floor(anglePos / secSpan);
    float secCenterAng = (secIdx + 0.5) * secSpan;
    vec2 radialDir = vec2(cos(secCenterAng), sin(secCenterAng));
    vec2 tangentDir = vec2(-radialDir.y, radialDir.x);

    float alongR = max(0.0, dot(p, radialDir));
    float perpT = dot(p, tangentDir);

    const float BAND_LEN = 3.0;
    float bandCoord = max(0.0, alongR - rCore2) / BAND_LEN;
    float bandIdx = floor(bandCoord);
    float bandFrac = fract(bandCoord);

    // 横向折幅随半径自适应且不超过扇区半宽的 50%，杜绝跨扇区截断；外缘平滑收束汇入光环
    float rimConverge = 1.0 - smoothstep(expandR - 3.2, expandR - 0.6, alongR);
    float amp0 = min(0.92, (rCore2 + bandIdx * BAND_LEN) * halfTan * 0.50) * rimConverge;
    float amp1 = min(0.92, (rCore2 + (bandIdx + 1.0) * BAND_LEN) * halfTan * 0.50)
               * (1.0 - smoothstep(expandR - 3.2, expandR - 0.6, alongR + BAND_LEN));

    float s0 = (bandIdx < 0.5)
        ? 0.0
        : (floor(sfHash21(vec2(secIdx * 7.13 + Seed, bandIdx)) * 3.0) - 1.0);
    float s1 = floor(sfHash21(vec2(secIdx * 7.13 + Seed, bandIdx + 1.0)) * 3.0) - 1.0;

    float lat0 = s0 * amp0;
    float lat1 = s1 * amp1;
    float deltaLat = lat1 - lat0;

    // 令折转过渡的径向长度恰好等于横向位移绝对值 |deltaLat|，使每一处弯折严格呈 45° 角且全程连续！
    float jogFracSpan = clamp(abs(deltaLat) / BAND_LEN, 0.001, 0.75);
    float jogStart = 1.0 - jogFracSpan;
    float jogRamp = (abs(deltaLat) > 1.0e-4) ? clamp((bandFrac - jogStart) / jogFracSpan, 0.0, 1.0) : 0.0;
    float latTarget = mix(lat0, lat1, jogRamp);
    float slope = (bandFrac >= jogStart && abs(deltaLat) > 1.0e-4) ? sign(deltaLat) : 0.0;
    float distPrimary = abs(perpT - latTarget) / sqrt(1.0 + slope * slope);

    float inDomainRadial = smoothstep(rCore1 * 0.85, rCore2 + 0.15, r) * (1.0 - smoothstep(expandR - 0.08, expandR + 0.06, r));
    float secHash = sfHash11(secIdx * 3.71 + Seed);

    // 沿主脉由中心向外缘持续流淌的流光脉冲（DomainTime 增大时向 +r 外扩流动，Stillness 定格）
    float wavePhase1 = fract(DomainTime * (0.88 + 0.26 * secHash) - r * 0.11 + secHash * 5.0);
    float wavePhase2 = fract(DomainTime * (0.62 + 0.20 * secHash) - r * 0.072 + secHash * 2.3 + 0.5);
    float flowPulse = exp(-wavePhase1 * 4.0) * smoothstep(0.0, 0.05, wavePhase1) * 1.28
                    + exp(-wavePhase2 * 4.8) * smoothstep(0.0, 0.05, wavePhase2) * 0.80;

    float baseConduit = (1.0 - smoothstep(0.015, 0.045 + aa, distPrimary)) * 0.34;
    float pulseConduit = (1.0 - smoothstep(0.018, 0.058 + aa, distPrimary)) * flowPulse;
    float pulseSheath = exp(-distPrimary / max(0.12, aa * 2.2)) * flowPulse * 0.28;

    // 45° 折转节点星斑
    float cornerRDist = min(abs(bandFrac - jogStart), 1.0 - bandFrac) * BAND_LEN;
    float jogSpark = (abs(deltaLat) > 0.08 ? 1.0 : 0.0)
                   * (1.0 - smoothstep(0.028, 0.080 + aa, cornerRDist + distPrimary))
                   * (0.40 + 0.80 * flowPulse);

    // 3. 24 道次级细流丝线与中心外扩涟漪（穿插于主干扇区交界处，丰满由内向外的能量流动感）
    const float SUB_COUNT = 24.0;
    float subAngle = anglePos + SF_TAU / (SUB_COUNT * 2.0);
    float subIdx = floor(subAngle / (SF_TAU / SUB_COUNT));
    float subArcDist = abs(fract(subAngle * SUB_COUNT / SF_TAU) - 0.5) * (SF_TAU / SUB_COUNT) * max(r, 0.1);
    float subHash = sfHash11(subIdx * 11.3 + Seed * 1.9);
    float subPhase = fract(DomainTime * (1.15 + 0.40 * subHash) - r * 0.15 + subHash * 7.0);
    float subBead = exp(-subPhase * 5.2) * smoothstep(0.0, 0.05, subPhase);
    float subMask = smoothstep(rCore2 + 0.6, rCore2 + 2.6, r) * (1.0 - smoothstep(expandR - 0.4, expandR, r));
    float subLine = (1.0 - smoothstep(0.010, 0.034 + aa, subArcDist)) * (0.12 + 0.62 * subBead) * subMask;

    float ripplePhase = fract(DomainTime * 0.30 - normR * 1.55);
    float rippleRing = exp(-abs(ripplePhase - 0.12) * 24.0)
                     * smoothstep(0.08, 0.24, normR) * (1.0 - smoothstep(0.88, 1.0, normR)) * 0.20;

    // 4. 边界双轨圣环与柔和多层光环泛光（Halo Glow）
    float dRim = r - expandR;
    float outerRimCore = 1.0 - smoothstep(0.028 - aa * 0.25, 0.070 + aa, abs(dRim));
    float innerTrackR = max(0.0, expandR - 0.95);
    float innerRimCore = (1.0 - smoothstep(0.016 - aa * 0.25, 0.046 + aa, abs(r - innerTrackR)))
                       * smoothstep(2.5, 5.0, expandR) * 0.58;

    float tickArc = abs(fract(anglePos * 36.0 / SF_TAU + 0.5) - 0.5) * (SF_TAU / 36.0) * max(r, 0.1);
    float inTickBand = smoothstep(innerTrackR, innerTrackR + 0.10, r) * (1.0 - smoothstep(expandR - 0.08, expandR + 0.04, r));
    float rimTicks = (1.0 - smoothstep(0.018, 0.050 + aa, tickArc)) * inTickBand * 0.68;

    // 三尺度丝滑光环泛光：锐利近环辉鞘 + 中层光晕环带 + 宽幅外溢/内映漫射柔光
    float tightHalo = exp(-abs(dRim) / 0.36) * 0.85;
    float midHalo   = exp(-abs(dRim) / 1.05) * 0.46;
    float wideHalo  = (dRim < 0.0 ? exp(dRim / 2.85) : exp(-dRim / 1.85)) * 0.26;
    float haloShimmer = 0.90 + 0.10 * sin(anglePos * 6.0 - timeTicks * 0.45);
    float revealFront = (1.0 - smoothstep(0.82, 1.0, Reveal)) * exp(-abs(dRim) / 0.65) * 1.15;
    float haloBloom = (tightHalo + midHalo + wideHalo + revealFront) * haloShimmer;

    vec3 primaryTint = mix(SF_GOLD, SF_CYAN, 0.5 + 0.5 * sin(secIdx * 1.5708 + 0.4));
    vec3 rimTint = mix(SF_GOLD, SF_CYAN, 0.5 + 0.5 * sin(anglePos * 2.0 - 0.6));

    vec3 flowRgb = primaryTint * ((baseConduit + pulseSheath) * inDomainRadial + centerGlow)
                 + mix(primaryTint, SF_WHITE, 0.60) * ((pulseConduit + jogSpark * 0.72) * inDomainRadial + nexusMask * 0.82)
                 + mix(SF_CYAN, SF_GOLD, subHash) * (subLine + rippleRing);

    vec3 haloRgb = rimTint * (haloBloom * 0.82 + innerRimCore + rimTicks)
                 + mix(rimTint, SF_WHITE, 0.68) * (outerRimCore * 1.18 + tightHalo * 0.30);

    float flashBoost = 1.0 + FinaleFlash * 0.90 + Stillness * 0.22;

    float interiorMask = 1.0 - smoothstep(expandR - 0.35, expandR + 0.45, r);
    float lineKeep = sfGridDissolve(p * 1.35, Dissolve, Seed + 91.0) * (1.0 - smoothstep(0.42, 0.98, Dissolve));
    float floorKeep = 1.0 - smoothstep(0.0, 0.55, Dissolve);

    float floorAlpha = (0.09 + 0.06 * Stillness) * interiorMask * hFade * floorKeep;
    vec3 totalGlow = (flowRgb + haloRgb) * flashBoost * hFade * lineKeep;

    return vec4(SF_OBSIDIAN * floorAlpha + totalGlow, floorAlpha);
}

// 世界固定水平基准面上的低矮边界光环柔光（补齐悬崖/坑洼处的连续光环并赋予边缘轻微立体浮光，绝非高墙）
vec3 evalPlanarRimHalo(vec3 ray, float sceneDist, float expandR, float timeTicks, float groundCovered) {
    if (expandR <= 0.05 || abs(ray.y) < 1.0e-4) {
        return vec3(0.0);
    }
    float planeY = SanctumCenter.y + 0.04;
    float tPlane = planeY / ray.y;
    if (tPlane <= 0.05 || tPlane > sceneDist + 0.10) {
        return vec3(0.0);
    }

    vec3 hitPos = ray * tPlane;
    vec2 relXZ = hitPos.xz - SanctumCenter.xz;
    float rPlane = length(relXZ);
    float dRim = rPlane - expandR;
    if (abs(dRim) > 3.2) {
        return vec3(0.0);
    }

    float aa = clamp(tPlane / max(ScreenSize.y, 1.0) * 1.8, 0.015, 0.12);
    float anglePos = mod(atan(relXZ.y, relXZ.x) + SF_TAU, SF_TAU);

    float rimCore = 1.0 - smoothstep(0.028 - aa * 0.25, 0.075 + aa, abs(dRim));
    float softHalo = exp(-abs(dRim) / 0.52) * 0.68 + exp(-abs(dRim) / 1.65) * 0.30;

    vec3 rimTint = mix(SF_GOLD, SF_CYAN, 0.5 + 0.5 * sin(anglePos * 2.0 - 0.6));
    float keep = sfGridDissolve(relXZ * 1.35, Dissolve, Seed + 53.0) * (1.0 - smoothstep(0.42, 0.98, Dissolve));

    float blendFactor = mix(1.0, 0.26, clamp(groundCovered, 0.0, 1.0));
    float flashBoost = 1.0 + FinaleFlash * 0.85 + Stillness * 0.20;

    return (rimTint * softHalo + mix(rimTint, SF_WHITE, 0.65) * rimCore * 0.90)
         * blendFactor * flashBoost * keep;
}

void main() {
    if (Opacity <= 0.001 || Reveal <= 0.001 || Dissolve >= 0.999) {
        discard;
    }

    vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0));
    vec4 farPoint = InvViewProj * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    if (abs(farPoint.w) < 1.0e-6) {
        discard;
    }
    vec3 farRel = farPoint.xyz * (farPoint.w < 0.0 ? -1.0 : 1.0) / max(abs(farPoint.w), 1.0e-6);
    float rayLen = length(farRel);
    if (rayLen < 1.0e-5) {
        discard;
    }
    vec3 ray = farRel / rayLen;

    float sceneDepth = texture(DepthSampler, uv).r;
    float sceneDist = 1.0e6;
    vec3 scenePos = vec3(0.0);
    bool hasSurface = sceneDepth < 0.999999;
    if (hasSurface) {
        vec4 sp = InvViewProj * vec4(uv * 2.0 - 1.0, sceneDepth * 2.0 - 1.0, 1.0);
        if (abs(sp.w) > 1.0e-6) {
            scenePos = sp.xyz / sp.w;
            sceneDist = max(0.0, dot(scenePos, ray));
        }
    }

    float expandR = SanctumRadius * smoothstep(0.0, 0.90, Reveal);
    float timeTicks = DomainTime * 3.4;

    float groundCovered = 0.0;
    vec4 accum = hasSurface
        ? evalGroundSanctum(scenePos, length(scenePos), expandR, timeTicks, groundCovered)
        : vec4(0.0);

    vec3 planarHalo = evalPlanarRimHalo(ray, sceneDist, expandR, timeTicks, groundCovered);
    accum.rgb += planarHalo;

    // Stillness 期间在视野四周叠加极轻柔的黑曜暗角，强化神域静止凝视感
    vec2 vigUV = uv * 2.0 - 1.0;
    float vig = smoothstep(0.58, 1.40, length(vigUV)) * Stillness * (1.0 - Dissolve) * 0.25;
    accum.rgb = accum.rgb * (1.0 - vig) + SF_OBSIDIAN * vig;
    accum.a   = accum.a   * (1.0 - vig) + vig;

    accum *= clamp(Opacity, 0.0, 1.0);
    if (max(accum.a, max(accum.r, max(accum.g, accum.b))) < 0.002) {
        discard;
    }
    fragColor = accum;
}
