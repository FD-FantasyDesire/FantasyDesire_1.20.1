#version 150
#moj_import <fantasydesire:fd_twin_celestial_common.glsl>

uniform sampler2D NebulaSampler;
uniform sampler2D BladeArcSampler;
uniform sampler2D StarSampler;
uniform vec3 ArenaDir;
uniform float TimeSeconds;
uniform float Charge;
uniform float Seed;

in vec3 vSkyRay;
in vec2 vElemUV;
flat in int vLayerKind;
flat in float vElemGain;
flat in float vElemAux;

out vec4 fragColor;

vec3 hashSky3(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yxz + 33.33);
    return fract((p3.xxy + p3.yzz) * p3.zyx);
}

vec3 evalSceneryStars(vec2 cubeUV, float gridScale, float faceId, float density, float time, bool withSpikes) {
    vec2 scaled = cubeUV * gridScale;
    vec2 cell = floor(scaled);
    vec3 h = hashSky3(cell + vec2(faceId * 17.3 + Seed * 3.1, faceId * 9.7 - Seed * 1.9));
    if (h.z > density) return vec3(0.0);

    vec2 center = vec2(0.22, 0.22) + h.xy * 0.56;
    vec2 d = fract(scaled) - center;
    float r = length(d);
    if (r > 0.24) return vec3(0.0);

    float mag = pow(fract(h.x * 5.7 + h.y * 11.3), 3.2);
    float coreRadius = mix(0.018, 0.046, mag);
    float aa = clamp(fwidth(scaled.x) * 0.75, 0.004, 0.045);
    float core = (1.0 - smoothstep(max(0.0, coreRadius - aa), coreRadius + aa, r))
               * clamp((coreRadius * coreRadius) / max(aa * aa, 1e-4), 0.25, 1.0);
    float halo = exp(-r * 22.0) * (0.20 + 0.55 * mag);

    float spikes = 0.0;
    if (withSpikes && mag > 0.35) {
        vec2 ad = abs(d);
        spikes = (exp(-ad.x * 46.0 - ad.y * 12.0) + exp(-ad.y * 46.0 - ad.x * 12.0)) * mag * 0.65;
    }

    float twinkle = 0.76 + 0.24 * sin(time * (1.8 + h.x * 4.2) + h.y * 29.0);
    vec3 starTint = mix(SIRIUS_CORONA_CYAN, SIRIUS_SOLAR_WHITE, smoothstep(0.0, 0.45, h.y));
    starTint = mix(starTint, ORION_FLARE_ROSE, smoothstep(0.55, 0.85, h.y));
    starTint = mix(starTint, CELESTIAL_CLASH_GOLD, smoothstep(0.86, 1.0, h.y));

    return (SIRIUS_SOLAR_WHITE * core * (1.15 + 1.35 * mag) + starTint * (halo + spikes)) * twinkle;
}

void main() {
    if (vElemGain <= 0.002) discard;

    vec3 ray = normalize(vSkyRay);
    float horizonFade = smoothstep(-0.03, 0.20, ray.y);
    if (horizonFade <= 0.002) discard;

    // =========================================================================
    // Layer 0: 深邃宇宙背景、双色星云银道带与三层闪烁景观繁星
    // =========================================================================
    if (vLayerKind == 0) {
        vec2 domeUV = ray.xz / (1.0 + max(ray.y, 0.0));
        vec2 nebUV1 = domeUV * 0.85 + vec2(TimeSeconds * 0.006, -TimeSeconds * 0.004) + Seed * 0.07;
        vec2 nebUV2 = domeUV.yx * 1.45 - vec2(TimeSeconds * 0.009, TimeSeconds * 0.005);
        vec4 nebA = texture(NebulaSampler, nebUV1);
        vec4 nebB = texture(NebulaSampler, nebUV2);

        vec3 arenaN = normalize(vec3(ArenaDir.x, max(ArenaDir.y, 0.28), ArenaDir.z));
        vec3 bandNormal = normalize(cross(arenaN, normalize(vec3(-0.62, 0.28, 0.73))));
        float galacticLat = abs(dot(ray, bandNormal) + (nebA.a - 0.5) * 0.28);
        float milkyWay = exp(-pow(galacticLat / 0.36, 2.0));

        vec3 cosmos = vec3(0.008, 0.011, 0.028);
        float siriusCloud = nebA.r * (0.45 + 0.55 * nebB.a) * (0.35 + 0.85 * milkyWay);
        float orionCloud  = nebA.g * (0.45 + 0.55 * nebB.g) * (0.35 + 0.85 * milkyWay);
        float brightKnots = nebA.b * nebB.b * milkyWay;

        cosmos += mix(SIRIUS_ABYSS_BLUE, SIRIUS_ION_BLUE * 0.72, nebB.r) * (siriusCloud * 0.48);
        cosmos += mix(ORION_VOID_DARK * 1.8, ORION_DEEP_CRIMSON * 0.62, nebA.g) * (orionCloud * 0.46);
        cosmos += mix(SIRIUS_CORONA_CYAN, ORION_FLARE_ROSE, 0.45) * (brightKnots * 0.42);

        float arenaCos = clamp(dot(ray, arenaN), -1.0, 1.0);
        float arenaAngle = acos(arenaCos);
        float arenaSoftGlow = exp(-pow(arenaAngle / 0.38, 2.0)) * (0.06 + 0.08 * Charge);
        cosmos += mix(SIRIUS_ION_BLUE, ORION_PULSE_MAGENTA, 0.5 + 0.5 * sin(ray.x * 5.0 + TimeSeconds)) * arenaSoftGlow;

        vec3 absR = abs(ray);
        vec2 cubeUV;
        float faceId;
        if (absR.x >= max(absR.y, absR.z))      { cubeUV = ray.yz / absR.x; faceId = ray.x > 0.0 ? 0.0 : 1.0; }
        else if (absR.y >= absR.z)              { cubeUV = ray.zx / absR.y; faceId = ray.y > 0.0 ? 2.0 : 3.0; }
        else                                    { cubeUV = ray.xy / absR.z; faceId = ray.z > 0.0 ? 4.0 : 5.0; }
        cubeUV = cubeUV * 0.5 + 0.5;

        vec3 stars = evalSceneryStars(cubeUV, 22.0, faceId, 0.42, TimeSeconds, true) * 0.95;
        stars += evalSceneryStars(cubeUV, 54.0, faceId + 6.0, 0.32 + 0.36 * milkyWay, TimeSeconds, false) * 0.72;
        stars += evalSceneryStars(cubeUV, 108.0, faceId + 12.0, 0.26 + 0.38 * milkyWay, TimeSeconds, false) * 0.42;
        cosmos += stars;

        float skyAlpha = clamp(0.86 * vElemGain * horizonFade, 0.0, 0.90);
        vec3 finalSky = celestialRollOff(cosmos) * skyAlpha + celestialRollOff(stars * 0.35) * (vElemGain * horizonFade);
        fragColor = vec4(finalSky, skyAlpha);
        return;
    }

    // =========================================================================
    // Layer 1 & 2: 天狼星 Sirius (1) 与猎户星 Orion (2) 的修长弧形流光彗尾 + 柔和日冕外晕
    // =========================================================================
    if (vLayerKind == 1 || vLayerKind == 2) {
        bool isOrion = (vLayerKind == 2);
        float u = clamp(vElemUV.x, 0.0, 1.0);
        float across = abs(vElemUV.y * 2.0 - 1.0);

        vec4 arc = texture(BladeArcSampler, vec2(fract(u * 2.2 - TimeSeconds * 1.65), clamp(1.0 - across * 0.86, 0.04, 0.96)));

        float edgeFade  = pow(clamp(1.0 - across * across, 0.0, 1.0), 2.2);
        float coreSpine = exp(-pow(across / 0.135, 2.0));
        float midCorona = exp(-pow(across / 0.34, 2.0)) * edgeFade;
        float outerHalo = exp(-across * 3.8) * edgeFade;
        float headHot   = exp(-u * 5.2);
        float tailFade  = pow(1.0 - u, 1.32) * smoothstep(0.0, 0.03, u);

        float streamDetail = 0.62 + 0.62 * (isOrion ? arc.g : arc.r) + 0.42 * arc.b;
        float coreWeight = coreSpine * 1.18 * tailFade * vElemGain * horizonFade;
        float midWeight  = midCorona * 0.56 * streamDetail * tailFade * vElemGain * horizonFade;
        float haloWeight = outerHalo * (0.34 + 0.24 * headHot) * pow(1.0 - u, 1.15) * smoothstep(0.0, 0.025, u) * vElemGain * horizonFade;
        if (coreWeight + midWeight + haloWeight < 0.0025) discard;

        vec3 tailCol;
        if (isOrion) {
            tailCol = orionGravityRamp(0.46 + coreSpine * 0.72 + headHot * 0.42) * (coreWeight + midWeight);
            tailCol += mix(ORION_DEEP_CRIMSON, ORION_PULSE_MAGENTA, 0.65 + 0.35 * headHot) * haloWeight;
            tailCol += SIRIUS_SOLAR_WHITE * (coreSpine * headHot * 0.68 * vElemGain * horizonFade);
        } else {
            tailCol = siriusCoronaRamp(0.50 + coreSpine * 0.75 + headHot * 0.42) * (coreWeight + midWeight);
            tailCol += mix(SIRIUS_ION_BLUE, SIRIUS_CORONA_CYAN, 0.65 + 0.35 * headHot) * haloWeight;
            tailCol += SIRIUS_SOLAR_WHITE * (coreSpine * headHot * 0.76 * vElemGain * horizonFade);
        }
        fragColor = vec4(celestialRollOff(tailCol), 0.0);
        return;
    }

    // 统一三次方径向软羽化包络：在 r -> 1.0 前平滑衰减至 0，100% 根除圆形裁剪硬边！
    vec2 p = vElemUV * 2.0 - 1.0;
    float rSq = dot(p, p);
    if (rSq >= 1.0) discard;
    float r = sqrt(rSq);
    float softBoundary = pow(1.0 - rSq, 3.0);

    // =========================================================================
    // Layer 3 & 4: 天狼星 Sirius (3) 与猎户星 Orion (4) 本体恒星核与无裁剪柔和辉光
    // =========================================================================
    if (vLayerKind == 3 || vLayerKind == 4) {
        bool isOrion = (vLayerKind == 4);
        bool isCoreSpikes = (vElemAux > 0.5);

        vec3 primaryHue = isOrion ? ORION_PULSE_MAGENTA : SIRIUS_CORONA_CYAN;
        vec3 deepHue    = isOrion ? ORION_DEEP_CRIMSON  : SIRIUS_ION_BLUE;

        if (!isCoreSpikes) {
            float wideCorona = exp(-r * 3.8) * softBoundary;
            float midGlow    = exp(-rSq * 10.5) * softBoundary;
            float innerBloom = exp(-rSq * 32.0);
            vec3 haloCol = mix(deepHue, primaryHue, clamp(midGlow * 0.80 + innerBloom * 0.45, 0.0, 1.0))
                         * (wideCorona * 0.30 + midGlow * 0.42)
                         + mix(primaryHue, SIRIUS_SOLAR_WHITE, 0.25) * (innerBloom * 0.34);
            haloCol *= vElemGain * horizonFade;
            if (max(haloCol.r, max(haloCol.g, haloCol.b)) < 0.002) discard;
            fragColor = vec4(celestialRollOff(haloCol), 0.0);
            return;
        }

        vec4 starTex = texture(StarSampler, clamp(vElemUV, vec2(0.01), vec2(0.99)));
        float stellarDisc = exp(-rSq * 74.0);
        float coreHalo    = exp(-rSq * 18.0) * softBoundary;
        float coronaRing  = starTex.g * 0.36 * softBoundary;
        float spikes      = pow(starTex.r, 1.24) * softBoundary;

        vec3 starCol = SIRIUS_SOLAR_WHITE * (stellarDisc * 1.35 + pow(spikes, 2.2) * 0.48)
                     + primaryHue * (spikes * 1.25 + coronaRing + coreHalo * 0.34 + starTex.b * 0.38 * softBoundary);
        starCol *= vElemGain * horizonFade;
        if (max(starCol.r, max(starCol.g, starCol.b)) < 0.002) discard;
        fragColor = vec4(celestialRollOff(starCol), 0.0);
        return;
    }

    // =========================================================================
    // Layer 5: 满众星爆炸触发的双星碰撞星闪与无裁剪倾斜星冕涟漪！
    // =========================================================================
    if (vElemAux < 1.5) {
        vec4 starTex = texture(StarSampler, clamp(vElemUV, vec2(0.01), vec2(0.99)));
        bool secondCross = (vElemAux > 0.5);
        vec3 tint    = secondCross ? ORION_PULSE_MAGENTA : SIRIUS_CORONA_CYAN;
        vec3 deepCol = secondCross ? ORION_DEEP_CRIMSON  : SIRIUS_ION_BLUE;
        float sharpSpike  = pow(starTex.r, 1.48) * softBoundary;
        float softCorona  = exp(-r * 3.8) * softBoundary;
        float innerGlow   = exp(-rSq * 26.0) * softBoundary;
        float pinpoint    = exp(-rSq * 190.0);

        vec3 em = SIRIUS_SOLAR_WHITE * (pow(sharpSpike, 1.7) * 0.72 + pinpoint * 0.56)
                + tint * (sharpSpike * 1.24 + innerGlow * 0.20 + starTex.g * 0.24 * softBoundary)
                + mix(deepCol, tint, clamp(innerGlow * 0.85, 0.0, 1.0)) * (softCorona * 0.28)
                + CELESTIAL_CLASH_GOLD * (exp(-rSq * 58.0) * 0.30);
        em *= vElemGain * horizonFade * 0.58;
        if (max(em.r, max(em.g, em.b)) < 0.002) discard;
        fragColor = vec4(celestialRollOff(em), 0.0);
        return;
    }

    // 倾斜透视双新月星冕激波弧：严格收敛在 ellipR ≈ 0.48（最大外径 r < 0.60），绝不触碰 r = 1.0 边界！
    bool isInnerArc = (vElemAux > 2.5);
    vec2 tiltedP = vec2(p.x * 1.12, p.y * 2.10);
    float ellipR = length(tiltedP);
    if (ellipR >= 0.95) discard;

    float arcWidth = isInnerArc ? 0.105 : 0.082;
    float crescentMod = pow(0.5 + 0.5 * (isInnerArc ? -p.x : p.x) / max(r, 1e-4), 0.85);
    float ringEnvelope = pow(clamp(1.0 - ellipR / 0.92, 0.0, 1.0), 2.2)
                       * (0.30 + 0.70 * crescentMod)
                       * softBoundary;
    float ringWave = exp(-pow((ellipR - 0.48) / arcWidth, 2.0)) * ringEnvelope;
    float ringHalo = exp(-pow((ellipR - 0.48) / (arcWidth * 2.25), 2.0)) * ringEnvelope;

    float angleMix = 0.5 + 0.5 * (p.x / max(r, 1e-4));
    vec3 ringCol = mix(SIRIUS_CORONA_CYAN, ORION_PULSE_MAGENTA, isInnerArc ? (1.0 - angleMix) : angleMix);
    vec3 em = (ringCol * (ringWave * 1.08 + ringHalo * 0.36) + SIRIUS_SOLAR_WHITE * (ringWave * 0.40))
            * (vElemGain * horizonFade * 0.90);
    if (max(em.r, max(em.g, em.b)) < 0.002) discard;
    fragColor = vec4(celestialRollOff(em), 0.0);
}
