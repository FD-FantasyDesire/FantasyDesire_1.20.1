#version 150

// 无星之夜全套星阵/超新星核心视觉着色器（单 pass 原分辨率，零体积棉花云、零彩虹杂色）：
//   - EffectMode == 0：坠落小星辰（流光坠尾、待斩悬星、1.5 格球形锁定环、0~0.28s 断命斜切闪线、常驻星阵节点）
//   - EffectMode == 1：星辰爆发（<20 格清脆单星小爆 0.8s 净散 / >=20 格终焉超新星大爆：吞光奇点→撕裂星冕球壳+赤道激波+22 黄金角星芒）
//   - EffectMode == 2：星座连线与射向超新星的高速定向充能泵流
//   - EffectMode == 3：兼容保留空间斩痕（同步紫/洋红/冷白配色）
//   - EffectMode == 4：高空超新星汇聚期（纯黑奇点+光子环+向心漩涡+清晰 HUD 读数环+12 对贝塞尔星流）与 20 tick t² 俯冲坠落期（初段坍缩闪芒+弓形激波+三层撕裂虚空烈焰长彗尾）

uniform sampler2D DepthSampler;
uniform sampler2D NebulaSampler;
uniform mat4 InvViewProj;
uniform mat3 IViewRotMat;
uniform vec2 ScreenSize;
uniform vec3 EffectCenter;
uniform vec3 TailOffset;
uniform float EffectAge;        // 自星辰出生、汇聚或引爆后的游戏秒数。
uniform float EffectRadius;     // 星核视觉范围或爆炸伤害半径，单位格。
uniform float EffectSeed;
uniform float LifeOpacity;
uniform int Selected;
uniform int OwnerMarker;
uniform vec3 SlashRight;
uniform vec3 SlashUp;
uniform float ChargePower;
uniform float ActivationAge;    // 激活后的游戏秒数；已有星阵不重播激活闪光。
uniform float SelectionRadius;  // 普通星辰外圈及共享斩击判定半径，格。
uniform float FocusFade;        // 准星附近已激活节点的亮度系数。
uniform float RingMultiplier;   // 服务端同步的综合伤害倍率。
uniform float RingRadius;       // 服务端当前最终爆炸半径，格，最多 64。
uniform float RingDamage;       // 存入的攻击伤害总和，尚未乘最终倍率。
uniform float ChargeRemaining;  // 服务端截止 tick 减当前 tick，换算为游戏秒；<=0 进入 20 tick 坠落期。
uniform float ChargeDuration;   // 初始五秒加累计斩星延时，游戏秒。
uniform float FallProgress;     // 20 tick 俯冲坠落归一化进度 [0..1]。
uniform int EffectMode;         // 0=星辰，1=爆炸，2=连线/光束，3=斩痕，4=超新星汇聚/坠落；不得用 shader 决定伤害。

out vec4 fragColor;

const float PI = 3.14159265359;
const float TAU = 6.28318530718;
const int PAIR_COUNT = 7;

// 严格全局配色纪律：深渊纯黑 + 虚空紫 (#7A00FF) + 洋红 (#FF38E8~#FF80FF) + 锋利冷白星芯 (#F6F2FF)
const vec3 SN_ABYSS      = vec3(0.014, 0.002, 0.038);
const vec3 SN_DEEP_PURP  = vec3(0.220, 0.005, 0.540);
const vec3 SN_VOID_PURP  = vec3(0.478, 0.000, 1.000); // #7A00FF
const vec3 SN_MAGENTA    = vec3(1.000, 0.220, 0.910); // #FF38E8
const vec3 SN_MAGENTA_HI = vec3(1.000, 0.502, 1.000); // #FF80FF
const vec3 SN_COLD_WHITE = vec3(0.965, 0.949, 1.000); // #F6F2FF

// 汇聚读数只围绕中心十字；EffectRadius 是超新星的整体视觉/伤害范围，不能用作环半径。
const float NOVA_CORE_RING_RADIUS = 0.86;
const float NOVA_READOUT_LAYOUT_RADIUS = 2.5;

#moj_import <fantasydesire:fd_starless_convergence.glsl>

// 预乘 alpha 吸收覆盖率（用于纯黑奇点吞光核、星体深渊底衬、HUD 字底微衬与暗紫烈焰反差，绝不污染主缓冲 alpha）
float cloudAlpha = 0.0;

float hash(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float noise(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1,0,0)), f.x),
                   mix(hash(i + vec3(0,1,0)), hash(i + vec3(1,1,0)), f.x), f.y),
               mix(mix(hash(i + vec3(0,0,1)), hash(i + vec3(1,0,1)), f.x),
                   mix(hash(i + vec3(0,1,1)), hash(i + vec3(1,1,1)), f.x), f.y), f.z);
}

float gaussian(float x, float width) {
    float w = max(width, 0.0001);
    return exp(-x * x / (w * w));
}

vec2 raySphere(vec3 ro, vec3 rd, float r) {
    float b = dot(ro, rd), h = b * b - dot(ro, ro) + r * r;
    if (h < 0.0) return vec2(-1.0);
    h = sqrt(h);
    return vec2(-b - h, -b + h);
}

// 到相机正交平面的投影；与第三人称相机、行走晃动及预览相机一致。
bool billboard(vec3 ray, out float t, out vec2 p) {
    vec3 normal = normalize(IViewRotMat[2]);
    float denominator = dot(ray, normal);
    if (abs(denominator) < 0.00001) return false;
    t = dot(EffectCenter, normal) / denominator;
    if (t <= 0.001) return false;
    vec3 delta = ray * t - EffectCenter;
    p = vec2(dot(delta, IViewRotMat[0]), dot(delta, IViewRotMat[1]));
    return true;
}

// ============================================================================
// Mode 0：坠落小星辰（降落流光坠尾、待斩悬星与 1.5 格球形锁定环、0~0.28s 断命斜切闪线、常驻星阵节点）
// ============================================================================
vec3 star(vec3 ray, float sceneT) {
    float t;
    vec2 pWorld;
    vec3 light = vec3(0.0);
    float backAlpha = 0.0;
    bool plane = billboard(ray, t, pWorld);
    if (plane) {
        float rWorld = length(pWorld);
        float visible = t <= sceneT + 0.025 ? 1.0 : 0.0;
        float pulse = 0.88 + 0.12 * sin(EffectAge * 4.2 + EffectSeed);
        bool activated = ChargePower > 0.5;
        float focus = activated ? FocusFade : 1.0;
        // 远距光学保底线宽：近距锋利纤细、64 格高速甩准星时仍保持清晰光学中心锚点
        float distPx = clamp(t * 0.0020, 0.009, 0.048);

        if (!activated) {
            float selBoost = Selected != 0 ? 1.0 : 0.0;
            float scale = mix(1.0, 1.18, selBoost);
            float baseAngle = (fract(EffectSeed * 0.071) - 0.5) * 0.14
                            + sin(EffectAge * 0.55 + EffectSeed * 0.13) * 0.06;
            float ca = cos(baseAngle), sa = sin(baseAngle);
            vec2 q = vec2(pWorld.x * ca - pWorld.y * sa, pWorld.x * sa + pWorld.y * ca) / scale;
            vec2 q45 = vec2(q.x + q.y, q.y - q.x) * 0.70710678;

            float coreBack = exp(-rWorld * rWorld / max(0.056 * scale * scale, 0.001))
                           * mix(0.56, 0.68, selBoost) * mix(0.55, 1.0, visible);
            backAlpha = max(backAlpha, coreBack);
            light += SN_ABYSS * coreBack;

            float pinpoint = gaussian(rWorld, max(0.042 * scale, distPx * 1.35));
            float innerGlow = gaussian(rWorld, max(0.105 * scale, distPx * 2.8));

            float wMainCore = max(0.0095 + 0.014 * exp(-abs(q.y) * 4.8), distPx * 0.65);
            float wMainSheath = max(0.024 + 0.022 * exp(-abs(q.y) * 4.2), distPx * 1.50);
            float lenMain = exp(-abs(q.y) * 2.40) * (1.0 - smoothstep(0.95, 1.38, abs(q.y)));
            float mainCore = gaussian(q.x, wMainCore) * lenMain;
            float mainSheath = gaussian(q.x, wMainSheath) * lenMain;

            float wSubCore = max(0.0075 + 0.011 * exp(-abs(q.x) * 6.0), distPx * 0.58);
            float wSubSheath = max(0.019 + 0.018 * exp(-abs(q.x) * 5.2), distPx * 1.28);
            float lenSub = exp(-abs(q.x) * 3.65) * (1.0 - smoothstep(0.65, 1.00, abs(q.x)));
            float subCore = gaussian(q.y, wSubCore) * lenSub;
            float subSheath = gaussian(q.y, wSubSheath) * lenSub;

            float wDiag = max(0.010 + 0.010 * exp(-abs(q45.y) * 7.5), distPx * 0.72);
            float diagRays = gaussian(q45.x, wDiag) * exp(-abs(q45.y) * 5.6) * (1.0 - smoothstep(0.36, 0.58, abs(q45.y)))
                           + gaussian(q45.y, wDiag) * exp(-abs(q45.x) * 5.6) * (1.0 - smoothstep(0.36, 0.58, abs(q45.x)));

            float outerHalo = visible * exp(-rWorld * 4.4) * (1.0 - smoothstep(0.68, 1.28, rWorld));

            float aimGain = mix(1.0, 1.38, selBoost);
            vec3 rayCol = mix(SN_VOID_PURP, SN_MAGENTA, 0.44 + 0.30 * selBoost);
            light += pulse * aimGain * (
                SN_COLD_WHITE * (pinpoint * 2.85 + (mainCore + subCore * 0.88) * 1.95)
              + mix(SN_MAGENTA, SN_MAGENTA_HI, 0.45) * (innerGlow * 0.92 + diagRays * 1.25)
              + rayCol * (mainSheath * 1.18 + subSheath * 0.95)
              + mix(SN_VOID_PURP, SN_MAGENTA, 0.25) * outerHalo * 0.44
            );

            // 1.5 格精确球形判定外圈（严格使用 length(cross(ray, EffectCenter))）
            if (OwnerMarker != 0) {
                float radius = max(SelectionRadius, 0.01);
                float distanceToRay = length(cross(ray, EffectCenter));
                if (dot(ray, EffectCenter) > 0.0) {
                    float bearing = atan(pWorld.y, pWorld.x);
                    float ringW = clamp(t * 0.0024, 0.013, 0.058);
                    if (Selected == 0) {
                        float segs = smoothstep(-0.18, 0.24, cos(bearing * 8.0 - EffectAge * 0.45));
                        float ring = gaussian(distanceToRay - radius, ringW * 1.05) * segs;
                        float cardTick = gaussian(distanceToRay - radius, ringW * 2.2)
                                       * pow(max(0.0, cos(bearing * 4.0)), 64.0) * 0.65;
                        float ringMask = clamp(ring + cardTick, 0.0, 1.0);
                        backAlpha = max(backAlpha, ringMask * 0.34);
                        light += SN_ABYSS * ringMask * 0.28
                               + mix(SN_VOID_PURP, SN_MAGENTA, 0.45) * ring * 0.58
                               + SN_MAGENTA * cardTick * 0.58;
                    } else {
                        float lockPulse = 0.90 + 0.10 * sin(EffectAge * 10.0);
                        float mainArc = 1.0 - 0.60 * pow(max(0.0, cos(bearing * 4.0)), 96.0);
                        float lockCore = gaussian(distanceToRay - radius, ringW * 0.80) * mainArc;
                        float lockGlow = gaussian(distanceToRay - radius, ringW * 2.35) * mainArc;

                        float inwardPulse = 0.035 * sin(EffectAge * 9.0);
                        float notchSpan = smoothstep(radius - 0.21 - inwardPulse, radius - 0.16 - inwardPulse, distanceToRay)
                                        * (1.0 - smoothstep(radius + 0.05, radius + 0.09, distanceToRay));
                        float notchSharp = pow(max(0.0, cos(bearing * 4.0)), 240.0) * notchSpan;

                        float innerR = radius - 0.088 - inwardPulse;
                        float bracketArc = smoothstep(0.62, 0.86, cos(bearing * 4.0))
                                         * (1.0 - smoothstep(0.965, 0.994, cos(bearing * 4.0)));
                        float innerBracket = gaussian(distanceToRay - innerR, ringW * 0.72) * bracketArc;

                        float totalBack = clamp(lockGlow * 0.46 + notchSharp * 0.52 + innerBracket * 0.38, 0.0, 0.56);
                        backAlpha = max(backAlpha, totalBack);
                        light += SN_ABYSS * totalBack * 0.40
                               + lockPulse * (
                                   SN_COLD_WHITE * (lockCore * 1.90 + notchSharp * 2.55 + innerBracket * 1.20)
                                 + SN_MAGENTA * (lockGlow * 1.08 + notchSharp * 1.15 + innerBracket * 0.88)
                                 + SN_VOID_PURP * lockGlow * 0.45
                               );
                    }
                }
            }
        } else {
            float actT = max(ActivationAge, 0.0);
            if (actT < 0.29) {
                float u = clamp(actT / 0.28, 0.0, 1.0);
                float ease = 1.0 - pow(1.0 - u, 3.0);
                float flashEnv = smoothstep(0.0, 0.020, actT) * pow(1.0 - smoothstep(0.055, 0.28, actT), 1.35);

                float sHash = fract(EffectSeed * 0.137);
                float slashAng = (sHash - 0.5) * 0.95 + (mod(floor(EffectSeed), 2.0) < 0.5 ? 0.46 : -0.46);
                float cs = cos(slashAng), ss = sin(slashAng);
                vec2 sp = vec2(pWorld.x * cs + pWorld.y * ss, -pWorld.x * ss + pWorld.y * cs);

                float slashLen = mix(1.35, 4.35, ease);
                float ax = clamp(abs(sp.x) / max(slashLen, 0.01), 0.0, 1.0);
                float taper = pow(1.0 - ax, 1.45);
                float wCore = max(0.028 * taper * (1.10 - 0.65 * u), distPx * 0.62);
                float wSheath = max(0.095 * taper * (1.05 - 0.50 * u), distPx * 1.75);

                float lineCore = gaussian(sp.y, wCore) * taper;
                float lineSheath = gaussian(sp.y, wSheath) * taper;
                float cutSpark = gaussian(rWorld, max(mix(0.11, 0.035, u), distPx * 1.4)) * (1.0 - u);
                float crossSpark = gaussian(sp.x, max(0.016 * (1.0 - 0.6 * u), distPx * 0.6))
                                 * exp(-abs(sp.y) * 5.2) * (1.0 - smoothstep(0.45, 0.85, abs(sp.y))) * (1.0 - u);

                float ringR = mix(0.24, 2.40, ease);
                float ringW = max(mix(0.030, 0.013, u), distPx * 0.82);
                float ringEnv = smoothstep(0.0, 0.018, actT) * (1.0 - smoothstep(0.06, 0.26, actT));
                float shockRing = gaussian(rWorld - ringR, ringW) * ringEnv;

                float slashBack = clamp((lineSheath * 0.42 + cutSpark * 0.30) * flashEnv, 0.0, 0.46);
                backAlpha = max(backAlpha, slashBack);
                light += SN_ABYSS * slashBack * 0.35
                       + flashEnv * (
                           SN_COLD_WHITE * (lineCore * 4.40 + cutSpark * 2.60 + crossSpark * 1.80)
                         + mix(SN_MAGENTA, SN_VOID_PURP, ax * 0.65) * (lineSheath * 1.95 + crossSpark * 0.90)
                       )
                       + mix(SN_MAGENTA, SN_COLD_WHITE, 0.48 * (1.0 - u)) * shockRing * 1.35;
            }

            float settled = smoothstep(0.06, 0.28, actT);
            float nodeScale = mix(0.95, 0.68, settled);
            float nAng = (fract(EffectSeed * 0.071) - 0.5) * 0.14;
            float cn = cos(nAng), sn = sin(nAng);
            vec2 nq = vec2(pWorld.x * cn - pWorld.y * sn, pWorld.x * sn + pWorld.y * cn) / nodeScale;
            vec2 nq45 = vec2(nq.x + nq.y, nq.y - nq.x) * 0.70710678;

            float nCore = gaussian(rWorld, max(0.044 * nodeScale, distPx * 1.15));
            float nMain = gaussian(nq.x, max(0.011 + 0.010 * exp(-abs(nq.y) * 6.0), distPx * 0.65))
                        * exp(-abs(nq.y) * 3.8) * (1.0 - smoothstep(0.65, 0.95, abs(nq.y)))
                        + gaussian(nq.y, max(0.010 + 0.008 * exp(-abs(nq.x) * 7.0), distPx * 0.60))
                        * exp(-abs(nq.x) * 4.8) * (1.0 - smoothstep(0.50, 0.80, abs(nq.x)));
            float nDiag = (gaussian(nq45.x, max(0.009, distPx * 0.60)) * exp(-abs(nq45.y) * 7.2)
                         + gaussian(nq45.y, max(0.009, distPx * 0.60)) * exp(-abs(nq45.x) * 7.2))
                         * (1.0 - smoothstep(0.28, 0.46, length(nq)));
            float nHalo = visible * exp(-rWorld * 6.5) * (1.0 - smoothstep(0.45, 0.85, rWorld));

            float nBack = exp(-rWorld * rWorld / max(0.025 * nodeScale * nodeScale, 0.0005))
                        * 0.42 * focus * mix(0.50, 1.0, visible);
            backAlpha = max(backAlpha, nBack);
            light += pulse * focus * (
                SN_ABYSS * nBack
              + SN_COLD_WHITE * (nCore * 2.15 + nMain * 0.95)
              + mix(SN_VOID_PURP, SN_MAGENTA, 0.52) * (nMain * 0.92 + nDiag * 0.75)
              + SN_VOID_PURP * nHalo * 0.22
            );
        }
    }

    vec3 a = EffectCenter, segment = TailOffset;
    float lengthSq = dot(segment, segment);
    if (lengthSq > 0.001) {
        float segLen = sqrt(lengthSq);
        float parallel = dot(ray, segment);
        float denominator = max(0.00001, lengthSq - parallel * parallel);
        float s = clamp((parallel * dot(ray, a) - dot(segment, a)) / denominator, 0.0, 1.0);
        vec3 point = a + segment * s;
        float along = dot(point, ray);
        float dist = length(point - ray * along);
        if (along > 0.001 && along <= sceneT + 0.025) {
            float trailPx = clamp(along * 0.0016, 0.006, 0.032);
            float tipTaper = pow(1.0 - s, 1.35) * (1.0 - smoothstep(0.82, 1.0, s));
            float coreW = max(mix(0.034, 0.005, pow(s, 0.62)), trailPx * 0.75);
            float sheathW = max(mix(0.095, 0.012, pow(s, 0.78)), trailPx * 1.65);

            float dustFlow = noise(vec3(s * segLen * 2.4 - EffectAge * 11.0, dist * 9.0, EffectSeed * 0.13));
            float shimmer = 0.76 + 0.34 * dustFlow;
            float stardust = pow(noise(vec3(s * segLen * 5.2 - EffectAge * 7.5,
                                            point.x * 3.1 + point.z * 2.7, EffectSeed * 0.29)), 5.0)
                           * gaussian(dist, sheathW * 1.45) * smoothstep(0.05, 0.30, s) * (1.0 - s);

            float trailCore = gaussian(dist, coreW) * pow(1.0 - s, 2.0) * (1.0 - smoothstep(0.68, 0.92, s));
            float trailSheath = gaussian(dist, sheathW) * tipTaper * shimmer;
            float trailHalo = gaussian(dist, sheathW * 2.2) * tipTaper * 0.28;

            vec3 streamCol = mix(SN_MAGENTA_HI, SN_MAGENTA, smoothstep(0.05, 0.38, s));
            streamCol = mix(streamCol, SN_VOID_PURP, smoothstep(0.32, 0.85, s));

            float tBack = gaussian(dist, sheathW * 1.35) * tipTaper * 0.34;
            backAlpha = max(backAlpha, tBack);
            light += SN_ABYSS * tBack * 0.35
                   + SN_COLD_WHITE * (trailCore * 2.45 + stardust * 2.60)
                   + streamCol * trailSheath * 1.35
                   + SN_VOID_PURP * trailHalo * 0.75;
        }
    }

    cloudAlpha = clamp(backAlpha * LifeOpacity, 0.0, 0.76);
    return light * LifeOpacity;
}

// ============================================================================
// Mode 2：星座连线与射向超新星的高速定向充能泵流
// ============================================================================
vec3 starlessBeam(vec3 ray, float sceneT, vec3 a, vec3 segment, float width, float strength) {
    float lengthSq = dot(segment, segment);
    if (lengthSq < 0.000001 || strength <= 0.0001) return vec3(0.0);
    float segLen = sqrt(lengthSq);
    float parallel = dot(ray, segment);
    float denominator = max(0.000001, lengthSq - parallel * parallel);
    float fraction = clamp((parallel * dot(ray, a) - dot(segment, a)) / denominator, 0.0, 1.0);
    vec3 point = a + segment * fraction;
    float along = dot(point, ray);
    if (along <= 0.001 || along > sceneT + 0.025) return vec3(0.0);

    float d = length(ray * along - point);
    float mask = 1.0 - smoothstep(width * 4.8, width * 7.4, d);
    if (mask <= 0.0001) return vec3(0.0);

    float beamPower = smoothstep(0.055, 0.115, width);
    float worldDist = fraction * segLen;
    float pxW = clamp(along * 0.0013, 0.005, 0.032);

    float freqA = mix(0.42, 0.28, beamPower);
    float speedA = mix(2.2, 3.6, beamPower);
    float phaseA = fract(worldDist * freqA - EffectAge * speedA + EffectSeed * 0.017);
    float packetA = pow(smoothstep(0.12, 0.86, phaseA), 2.3) * (1.0 - smoothstep(0.86, 0.97, phaseA));

    float freqB = mix(0.85, 0.62, beamPower);
    float speedB = mix(3.4, 5.4, beamPower);
    float phaseB = fract(worldDist * freqB - EffectAge * speedB + 0.43 + EffectSeed * 0.031);
    float packetB = pow(smoothstep(0.22, 0.88, phaseB), 2.8) * (1.0 - smoothstep(0.88, 0.98, phaseB));

    float endFeather = smoothstep(0.0, 0.08, fraction) * smoothstep(1.0, 0.93, fraction);
    float endSoft = 0.25 + 0.75 * endFeather;

    float coreW = max(width * mix(0.30, 0.24, beamPower), pxW * 0.72);
    float coreString = gaussian(d, coreW) * (0.78 + 0.45 * packetA + 0.25 * packetB);

    float pulseW = max(width * (0.62 + 0.58 * packetA + 0.24 * packetB), pxW * 1.65);
    float pulseEnvelope = gaussian(d, pulseW) * (packetA * 1.15 + packetB * 0.58) * endFeather;
    float sheath = gaussian(d, max(width * 1.35, pxW * 2.2)) * (0.24 + 0.30 * beamPower + 0.38 * packetA) * endSoft;

    float beamBack = clamp(gaussian(d, max(width * 1.25, pxW * 2.0)) * 0.30 * min(strength, 1.0) * mask * endSoft, 0.0, 0.42);
    cloudAlpha = max(cloudAlpha, beamBack);

    vec3 packetCol = mix(SN_VOID_PURP, SN_MAGENTA, 0.55 + 0.45 * packetA);
    vec3 coreCol = mix(SN_MAGENTA_HI, SN_COLD_WHITE, 0.74 + 0.22 * packetA);
    return SN_ABYSS * beamBack * 0.35
         + (coreCol * coreString * (1.35 + 0.55 * beamPower)
          + mix(packetCol, SN_COLD_WHITE, packetA * 0.42) * pulseEnvelope * (1.15 + 0.55 * beamPower)
          + mix(SN_VOID_PURP, SN_MAGENTA, 0.32 + 0.25 * packetB) * sheath * 0.72) * strength * mask;
}

// 有限世界线段的锐利星流/爆射星芒（严格冷白→洋红→虚空紫，淘汰旧青蓝/暖黄）
vec3 voidStreakSegment(vec3 ray, float sceneT, vec3 a, vec3 segment, float width, float strength, vec3 tint, float headBoost) {
    float lengthSq = dot(segment, segment);
    if (lengthSq < 0.000001 || strength <= 0.0001) return vec3(0.0);
    float parallel = dot(ray, segment);
    float denominator = max(0.000001, lengthSq - parallel * parallel);
    float fraction = clamp((parallel * dot(ray, a) - dot(segment, a)) / denominator, 0.0, 1.0);
    vec3 point = a + segment * fraction;
    float along = dot(point, ray);
    if (along <= 0.12 || along > sceneT + 0.025) return vec3(0.0);
    float nearFade = smoothstep(0.12, 1.35, along);
    float d = length(ray * along - point);
    float mask = (1.0 - smoothstep(width * 5.0, width * 7.5, d)) * nearFade;
    if (mask <= 0.0001) return vec3(0.0);
    // 前锋（fraction=1）凝练冷白亮头，后尾（fraction=0）渐变为洋红→虚空紫
    float w = width * mix(0.55, 1.15, fraction);
    float core = gaussian(d, w * 0.72);
    float halo = gaussian(d, w * 2.8) * 0.24;
    vec3 coreCol = mix(tint, SN_COLD_WHITE, clamp(0.45 + 0.52 * fraction * headBoost, 0.0, 0.96));
    return (coreCol * core + tint * halo) * strength * mask * (0.45 + 0.55 * fraction);
}

// ============================================================================
// Mode 1：落地爆发（单星清脆小爆 <20 格 / 终焉超新星大爆 >=20 格，零灰蓝棉花云）
// ============================================================================
vec3 supernova(vec3 ray, float sceneT) {
    float age = max(0.0, EffectAge);
    float isFinale = smoothstep(14.0, 24.0, EffectRadius);

    // 单星小爆在 0.82s 内清脆收尽，绝不拖泥带水挡住后续选星视野
    if (isFinale < 0.01 && age >= 0.85) return vec3(0.0);
    if (age >= 3.20) return vec3(0.0);

    vec3 light = vec3(0.0);
    float backAlpha = 0.0;
    float scale = max(EffectRadius / 3.6, 0.01);
    vec3 ro = -EffectCenter;

    if (isFinale < 0.5) {
        // ------------------------------------------------------------------
        // A. 单星清脆小爆（EffectRadius ≈ 6 格，0~0.80s 利落收束）
        // ------------------------------------------------------------------
        float u = clamp(age / 0.80, 0.0, 1.0);
        float ease = 1.0 - pow(1.0 - u, 3.2);
        float env = smoothstep(0.0, 0.025, age) * pow(1.0 - smoothstep(0.16, 0.80, age), 1.45);

        float tBill;
        vec2 pBill;
        if (billboard(ray, tBill, pBill)) {
            float nearBillFade = smoothstep(0.35, 1.85, tBill);
            float r = length(pBill);
            float vis = tBill <= sceneT + 0.025 ? 1.0 : 0.0;
            float pxW = clamp(tBill * 0.0022, 0.018, 0.14);

            // 中心冷白×洋红瞬爆十字星芒（穿墙可见，0.28s 迅速收束）
            float crossEnv = smoothstep(0.0, 0.018, age) * pow(1.0 - smoothstep(0.06, 0.34, age), 1.5) * nearBillFade;
            if (crossEnv > 0.002) {
                float ang = fract(EffectSeed * 0.173) * PI;
                vec2 q = rotate2(ang) * pBill;
                float cLen = EffectRadius * mix(0.25, 0.85, ease);
                float spX = gaussian(q.y, max(0.055 * (1.0 - 0.6 * u), pxW)) * exp(-abs(q.x) / max(cLen * 0.35, 0.1));
                float spY = gaussian(q.x, max(0.042 * (1.0 - 0.6 * u), pxW)) * exp(-abs(q.y) / max(cLen * 0.26, 0.1));
                float coreHit = gaussian(r, max(EffectRadius * 0.09 * (1.0 - 0.55 * u), pxW * 1.5));
                backAlpha = max(backAlpha, clamp((coreHit * 0.52 + (spX + spY) * 0.25) * crossEnv, 0.0, 0.56));
                light += SN_ABYSS * backAlpha * 0.3
                       + crossEnv * (SN_COLD_WHITE * (coreHit * 3.0 + (spX + spY) * 2.1)
                                   + SN_MAGENTA * (spX + spY) * 1.15);
            }

            // 清脆锐利的紫×洋红旋度星冕冲击环（受场景深度遮挡，绝无厚重灰雾）
            float ringEnv = env * nearBillFade;
            if (vis > 0.5 && ringEnv > 0.002) {
                float ringR = EffectRadius * (0.14 + 0.78 * ease);
                float ringW = max(EffectRadius * mix(0.075, 0.022, u), pxW * 1.4);
                float ang = atan(pBill.y, pBill.x);
                float nebMod = texture(NebulaSampler, vec2(ang / TAU * 3.0 + EffectSeed * 0.07, u * 0.9 - age * 0.8)).g;
                float outerRing = gaussian(r - ringR, ringW) * (0.72 + 0.56 * nebMod);
                float innerLip = gaussian(r - ringR * 0.88, ringW * 0.65) * 0.62;
                float innerDark = smoothstep(ringR * 0.25, ringR * 0.88, r) * (1.0 - smoothstep(ringR * 0.88, ringR * 1.02, r))
                                * 0.32 * (1.0 - u);
                backAlpha = max(backAlpha, clamp((outerRing * 0.38 + innerDark) * ringEnv, 0.0, 0.48));
                light += SN_ABYSS * innerDark * ringEnv * 0.4
                       + ringEnv * (
                           mix(SN_VOID_PURP, SN_MAGENTA, 0.58 + 0.32 * nebMod) * outerRing * 1.55
                         + SN_COLD_WHITE * gaussian(r - ringR, ringW * 0.34) * (1.0 - 0.55 * u) * 1.45
                         + SN_VOID_PURP * innerLip * 0.75
                       );
            }
        }

        // 10 道高速迸射锐利流光针芒
        if (age > 0.015 && age < 0.72) {
            float rayLife = smoothstep(0.015, 0.055, age) * (1.0 - smoothstep(0.24, 0.72, age));
            for (int i = 0; i < 10; i++) {
                float h = hash11(float(i) * 19.3 + EffectSeed);
                float z = 1.0 - 2.0 * (float(i) + 0.5) / 10.0;
                float phi = float(i) * 2.39996 + h * 0.55;
                vec3 dir = seedRotation(vec3(cos(phi) * sqrt(max(0.0, 1.0 - z * z)), z,
                                             sin(phi) * sqrt(max(0.0, 1.0 - z * z))), EffectSeed);
                float rDist = EffectRadius * (0.10 + (0.72 + h * 0.28) * ease);
                float segLen = EffectRadius * (0.14 + h * 0.18) * rayLife;
                vec3 a = EffectCenter + dir * max(0.0, rDist - segLen);
                vec3 b = EffectCenter + dir * rDist;
                vec3 tint = mix(SN_VOID_PURP, SN_MAGENTA, h);
                light += voidStreakSegment(ray, sceneT, a, b - a, max(EffectRadius * 0.0085, 0.022), rayLife * 1.25, tint, 0.85);
            }
        }

        cloudAlpha = clamp(backAlpha * LifeOpacity, 0.0, 0.72);
        return light * LifeOpacity;
    }

    // ----------------------------------------------------------------------
    // B. 终焉超新星大爆（EffectRadius 32~64 格，0~3.05s 完整史诗演化，零灰蓝棉花云）
    // ----------------------------------------------------------------------
    mat3 sMat = mat3(seedRotation(vec3(1,0,0), EffectSeed),
                     seedRotation(vec3(0,1,0), EffectSeed),
                     seedRotation(vec3(0,0,1), EffectSeed));

    float camDist = length(EffectCenter);

    // Phase 1（0 ~ 0.16s）：纯黑奇点瞬缩吞光核（仅在相机前方且与镜头保持安全距离时渲染，防止站在爆心内反向幻影跳闪）
    float alongCenter = dot(EffectCenter, ray);
    if (age < 0.22 && alongCenter > 0.05) {
        float impU = clamp(age / 0.14, 0.0, 1.0);
        float singR = scale * mix(0.88, 0.30, impU * impU);
        float coreCamSafe = smoothstep(singR * 0.95, singR * 2.10, camDist);
        float impEnv = (1.0 - smoothstep(0.11, 0.21, age)) * coreCamSafe;
        vec2 sHit = raySphere(ro, ray, singR * 1.45);
        if (impEnv > 0.002 && sHit.x > 0.05 && sHit.x < sceneT) {
            float perp = length(EffectCenter - ray * alongCenter);
            float blackCore = (1.0 - smoothstep(singR * 0.88, singR * 1.04, perp)) * impEnv;
            float photonRim = gaussian(perp - singR, singR * 0.09) * impEnv;
            backAlpha = max(backAlpha, blackCore * 0.96);
            light += SN_ABYSS * blackCore * 0.35
                   + mix(SN_MAGENTA, SN_COLD_WHITE, 0.72) * photonRim * (2.6 + 1.8 * impU);
        }
    }

    // 中心穿墙锋利十字爆闪（处于爆炸半径内部近距时自动收敛尺寸与亮度，杜绝贴脸 20 格巨型白十字糊屏闪眼）
    float tBill;
    vec2 pBill;
    if (billboard(ray, tBill, pBill) && age > 0.04 && age < 0.46) {
        float bAge = max(age - 0.07, 0.0);
        float distFactor = smoothstep(scale * 0.45, scale * 2.40, camDist);
        float billCamSafe = smoothstep(1.5, max(scale * 0.85, 6.0), tBill) * mix(0.18, 1.0, distFactor);
        float bEnv = smoothstep(0.04, 0.085, age) * exp(-bAge * 7.8) * (1.0 - smoothstep(0.28, 0.46, age)) * billCamSafe;
        if (bEnv > 0.002) {
            float effSpan = scale * mix(1.35, 3.8, distFactor);
            float starSize = 0.10 + 0.48 * (1.0 - exp(-bAge * 18.0));
            float starAng = 0.18 + (hash11(EffectSeed + 41.0) - 0.5) * 0.6;
            float cov = star(pBill / max(effSpan, 0.5), starSize, starAng) * bEnv;
            float corePin = gaussian(length(pBill), effSpan * mix(0.075, 0.024, clamp(bAge / 0.35, 0.0, 1.0))) * bEnv;
            backAlpha = max(backAlpha, clamp(corePin * 0.45, 0.0, 0.50));
            light += SN_COLD_WHITE * (cov * 2.8 + corePin * 2.2)
                   + SN_MAGENTA * cov * 1.55;
        }
    }

    // Phase 2（0.08 ~ 3.05s）：深渊黑内腔衬托的高反差紫×洋红旋度撕裂星冕冲击波球壳
    // 关键保护：当玩家身处爆炸球体内部（hit.x <= 0）时，绝不能 clamp 到 t=0（否则 surfPos 退化为常量 ro 导致全屏频闪！），
    // 而是平滑切换为采样前方真实的球壳内壁出点 hit.y（且校验 hit.y < sceneT 与去除内腔压黑），内外跨越 100% 连续无闪烁！
    float expAge = max(age - 0.08, 0.0);
    if (age > 0.08 && age < 3.08) {
        float expand = 1.0 - exp(-expAge * 3.8);
        float shellR = scale * (0.28 + 2.95 * expand + expAge * 0.12);
        float life = smoothstep(0.08, 0.16, age) * (1.0 - smoothstep(2.15, 3.05, age));
        float breakup = smoothstep(1.15, 2.85, age);
        float camMargin = max(scale * 0.45, 3.2);

        vec2 hit = raySphere(ro, ray, shellR);
        bool useOuter = hit.x > 0.02;
        float tSurf = useOuter ? hit.x : hit.y;
        float camWallFade = useOuter
                ? smoothstep(0.02, camMargin, hit.x)
                : (smoothstep(-0.02, camMargin, -hit.x) * smoothstep(0.60, 4.0, hit.y));

        if (hit.y > 0.05 && tSurf > 0.02 && tSurf < sceneT && life * camWallFade > 0.002) {
            vec3 surfPos = ro + ray * tSurf;
            vec3 n3 = surfPos / max(length(surfPos), 0.001);
            vec3 rotN = sMat * n3;
            float limb = useOuter
                    ? pow(1.0 - abs(dot(n3, ray)), 1.55)
                    : (0.35 + 0.65 * pow(1.0 - abs(dot(n3, ray)), 1.25));

            // 双正交极轴互补权重球面采样 NebulaSampler（消除极点收敛星状捏合瑕疵，内外观看皆丝滑连续）
            vec2 spUv1 = vec2(atan(rotN.z, rotN.x) / TAU + 0.5, rotN.y * 0.5 + 0.5);
            vec2 spUv2 = vec2(atan(rotN.x, rotN.y) / TAU + 0.5, rotN.z * 0.5 + 0.5);
            float poleW1 = clamp(1.0 - rotN.y * rotN.y, 0.08, 1.0);
            float poleW2 = clamp(1.0 - rotN.z * rotN.z, 0.08, 1.0);
            float wSum = poleW1 + poleW2;
            vec4 neb1 = texture(NebulaSampler, spUv1 * vec2(3.0, 2.0) + vec2(expAge * 0.09, -expAge * 0.14));
            vec4 neb2 = texture(NebulaSampler, spUv2 * vec2(3.0, 2.0) + (neb1.ba - 0.5) * 0.18 * (poleW1 / wSum) - vec2(expAge * 0.13, expAge * 0.08));

            float swirl = clamp((neb1.r * poleW1 + neb2.r * poleW2) / wSum, 0.0, 1.0);
            float ridge = clamp((neb1.g * poleW1 + neb2.g * poleW2) / wSum, 0.0, 1.0);
            float arcNoise = clamp((neb1.a * poleW1 + neb2.a * poleW2) / wSum, 0.0, 1.0);

            // 收尾期碎裂为暗紫星烬（彻底杜绝单调雾球）
            float shellMask = smoothstep(breakup * 0.62, breakup * 0.62 + 0.34, swirl * 0.72 + limb * 0.55);
            float embers = pow(smoothstep(0.55, 0.94, ridge * 0.6 + arcNoise * 0.55), 2.8) * smoothstep(0.65, 1.8, age) * (1.0 - smoothstep(2.4, 3.05, age));

            // 外部观看保留深渊黑内腔高反差；身处球壳内部时不压黑屏幕，仅在远处穹壁展现通透向外扩张的星冕裂纹！
            float effLife = life * camWallFade * (useOuter ? 1.0 : 0.48);
            float cavityDark = useOuter
                    ? ((0.38 + 0.44 * (1.0 - limb * 0.4)) * shellMask * effLife * (1.0 - 0.75 * breakup))
                    : 0.0;
            float coronaRim = pow(limb, 1.15) * (0.45 + 0.95 * ridge) * shellMask;
            float tearFilaments = pow(smoothstep(0.46, 0.92, ridge * 0.62 + arcNoise * 0.48), 2.0) * (0.28 + 0.85 * limb) * shellMask;
            float hotFlash = exp(-expAge * 5.5);

            vec3 shellCol = mix(SN_ABYSS * 1.4, SN_DEEP_PURP, smoothstep(0.18, 0.76, swirl) * (0.5 + 0.5 * limb));
            vec3 coronaCol = mix(SN_VOID_PURP, SN_MAGENTA, smoothstep(0.28, 0.84, ridge + hotFlash * 0.35));
            vec3 arcCol = mix(SN_MAGENTA, SN_COLD_WHITE, clamp(0.32 + 0.55 * hotFlash + 0.35 * limb, 0.0, 0.94));

            float alphaHere = clamp(cavityDark + (coronaRim * 0.30 + tearFilaments * 0.22) * effLife, 0.0, 0.78);
            backAlpha = max(backAlpha, alphaHere);
            light += shellCol * cavityDark * 0.55
                   + (coronaCol * coronaRim * (1.15 + 1.15 * hotFlash)
                    + arcCol * tearFilaments * (0.95 + 1.35 * hotFlash)
                    + mix(SN_VOID_PURP, SN_MAGENTA_HI, arcNoise) * embers * 1.45) * effLife;
        }

        // 赤道横扫的锋利洋红×冷白激波环（增加眼高贴平面与近镜头消隐，杜绝站在爆心水平面上颠簸时地平线横闪）
        vec3 eqNormal = normalize(vec3(sin(EffectSeed * 1.7) * 0.10, 1.0, cos(EffectSeed * 2.3) * 0.10));
        float denom = dot(ray, eqNormal);
        if (abs(denom) > 0.015) {
            float tEq = dot(EffectCenter, eqNormal) / denom;
            if (tEq > 0.65 && tEq <= sceneT + 0.05) {
                vec3 hitEq = ray * tEq - EffectCenter;
                float rEq = length(hitEq);
                float eqRadius = scale * (0.45 + 3.55 * (1.0 - exp(-expAge * 4.6)) + expAge * 0.24);
                float eqBand = eqRadius - rEq;
                if (eqBand > -scale * 0.28 && eqBand < scale * 1.35) {
                    float eqLife = smoothstep(0.08, 0.15, age) * (1.0 - smoothstep(1.35, 2.65, age));
                    float eqCamSafe = smoothstep(0.65, 3.6, tEq) * smoothstep(0.015, 0.14, abs(denom));
                    vec3 eqU = normalize(cross(eqNormal, abs(eqNormal.x) < 0.8 ? vec3(1,0,0) : vec3(0,0,1)));
                    vec3 eqV = cross(eqNormal, eqU);
                    float eqAng = atan(dot(hitEq, eqV), dot(hitEq, eqU));
                    float eqTex = texture(NebulaSampler, vec2(eqAng / TAU * 4.0 + expAge * 0.15, eqBand / max(scale, 0.1) * 0.65 - expAge * 0.45)).g;
                    float eqFront = gaussian(eqBand, scale * mix(0.11, 0.055, clamp(expAge / 1.8, 0.0, 1.0)));
                    float eqWake = smoothstep(0.0, scale * 0.08, eqBand) * exp(-max(eqBand, 0.0) / max(scale * 0.42, 0.1)) * (0.45 + 0.75 * eqTex);
                    float eqEdgeFade = 1.0 - smoothstep(0.75, 1.0, abs(denom)); // 极俯视保持柔和不过曝
                    float eqGain = eqLife * eqCamSafe * (0.68 + 0.32 * eqEdgeFade);
                    backAlpha = max(backAlpha, clamp((eqFront * 0.36 + eqWake * 0.28) * eqGain, 0.0, 0.48));
                    light += eqGain * (
                        SN_COLD_WHITE * eqFront * (1.85 + 1.15 * exp(-expAge * 4.0))
                      + mix(SN_MAGENTA, SN_VOID_PURP, clamp(eqBand / max(scale * 0.55, 0.1), 0.0, 1.0)) * (eqFront * 1.25 + eqWake * 1.15)
                    );
                }
            }
        }
    }

    // 22 道黄金角高速迸射的冷白×洋红锐利流光星芒
    if (age > 0.075 && age < 1.85) {
        float rayAge = age - 0.075;
        float rayLife = smoothstep(0.0, 0.045, rayAge) * (1.0 - smoothstep(0.55, 1.78, rayAge));
        for (int i = 0; i < 22; i++) {
            float h = hash11(float(i) * 17.2 + EffectSeed);
            float z = 1.0 - 2.0 * (float(i) + 0.5) / 22.0;
            float phi = float(i) * 2.39996 + h * 0.4;
            vec3 dir = seedRotation(vec3(cos(phi) * sqrt(max(0.0, 1.0 - z * z)), z,
                                         sin(phi) * sqrt(max(0.0, 1.0 - z * z))), EffectSeed);
            float rDist = 0.22 + (3.1 + h * 1.05) * (1.0 - exp(-rayAge * 5.6)) + rayAge * 0.20;
            float tailL = (0.20 + h * 0.38) * rayLife;
            vec3 a = EffectCenter + dir * max(0.0, rDist - tailL) * scale;
            vec3 b = EffectCenter + dir * rDist * scale;
            vec3 tint = mix(SN_VOID_PURP, SN_MAGENTA, 0.35 + 0.65 * h);
            light += voidStreakSegment(ray, sceneT, a, b - a, 0.014 * scale, rayLife * 1.35, tint, 0.95);
        }
    }

    cloudAlpha = clamp(backAlpha * LifeOpacity, 0.0, 0.88);
    return light * LifeOpacity;
}

// ============================================================================
// 世界空间 HUD 读数（100% 保留原有数字布局、字形与正向屏幕基底，新增软底衬提升亮背景可读性）
// ============================================================================
float digitSegmentWidth(vec2 p, vec2 a, vec2 b, float innerW, float outerW) {
    vec2 edge = b - a;
    float u = clamp(dot(p - a, edge) / max(dot(edge, edge), 0.00001), 0.0, 1.0);
    return 1.0 - smoothstep(innerW, outerW, length(p - a - u * edge));
}
float digitSegment(vec2 p, vec2 a, vec2 b) {
    return digitSegmentWidth(p, a, b, 0.072, 0.112);
}
float ringDigitStyled(vec2 p, int digit, float innerW, float outerW) {
    int mask = 0;
    if (digit == 0) mask = 63;
    else if (digit == 1) mask = 6;
    else if (digit == 2) mask = 91;
    else if (digit == 3) mask = 79;
    else if (digit == 4) mask = 102;
    else if (digit == 5) mask = 109;
    else if (digit == 6) mask = 125;
    else if (digit == 7) mask = 7;
    else if (digit == 8) mask = 127;
    else if (digit == 9) mask = 111;
    float light = 0.0;
    if ((mask & 1) != 0) light = max(light, digitSegmentWidth(p, vec2(-0.32,0.6), vec2(0.32,0.6), innerW, outerW));
    if ((mask & 2) != 0) light = max(light, digitSegmentWidth(p, vec2(0.36,0.56), vec2(0.36,0.04), innerW, outerW));
    if ((mask & 4) != 0) light = max(light, digitSegmentWidth(p, vec2(0.36,-0.04), vec2(0.36,-0.56), innerW, outerW));
    if ((mask & 8) != 0) light = max(light, digitSegmentWidth(p, vec2(-0.32,-0.6), vec2(0.32,-0.6), innerW, outerW));
    if ((mask & 16) != 0) light = max(light, digitSegmentWidth(p, vec2(-0.36,-0.56), vec2(-0.36,-0.04), innerW, outerW));
    if ((mask & 32) != 0) light = max(light, digitSegmentWidth(p, vec2(-0.36,0.04), vec2(-0.36,0.56), innerW, outerW));
    if ((mask & 64) != 0) light = max(light, digitSegmentWidth(p, vec2(-0.32,0), vec2(0.32,0), innerW, outerW));
    return light;
}
float ringIntegerStyled(vec2 p, float amount, float innerW, float outerW) {
    int value = int(floor(clamp(amount, 0.0, 2000000.0) + 0.5));
    int digits = value >= 1000000 ? 7 : value >= 100000 ? 6 : value >= 10000 ? 5
               : value >= 1000 ? 4 : value >= 100 ? 3 : value >= 10 ? 2 : 1;
    float text = 0.0;
    int divisor = 1;
    for (int i = 0; i < 7; i++) {
        if (i >= digits) break;
        float offset = (float(digits - 1) * 0.5 - float(i)) * 1.1;
        text = max(text, ringDigitStyled(p - vec2(offset, 0), (value / divisor) % 10, innerW, outerW));
        divisor *= 10;
    }
    return min(1.0, text);
}
float ringReadoutStyled(vec2 p, float innerW, float outerW) {
    float remaining = clamp(ChargeRemaining, 0.0, 9999.9);
    int tenths = int(floor(remaining * 10.0 + 0.001));
    vec2 top = (p - vec2(0, 2.5)) / 0.25;
    int seconds = tenths / 10;
    int secondDigits = seconds >= 1000 ? 4 : seconds >= 100 ? 3 : seconds >= 10 ? 2 : 1;
    top *= secondDigits >= 3 ? 1.35 : 1.0;
    float text = ringIntegerStyled(top + vec2(0.8, 0), float(seconds), innerW, outerW);
    float decimal = float(secondDigits - 1) * 0.55;
    text = max(text, gaussian(length(top - vec2(decimal, -0.55)), outerW * 1.15));
    text = max(text, ringDigitStyled(top - vec2(decimal + 0.7, 0), tenths % 10, innerW, outerW));

    int tenthsMultiplier = int(floor(clamp(RingMultiplier, 1.0, 9999.9) * 10.0 + 0.5));
    int value = tenthsMultiplier / 10;
    int digits = value >= 1000 ? 4 : value >= 100 ? 3 : value >= 10 ? 2 : 1;
    vec2 bottom = (p - vec2(0, -2.5)) / 0.25;
    float left = -float(digits + 1) * 0.55;
    vec2 x = bottom - vec2(left - 0.6, 0);
    text = max(text, digitSegmentWidth(x, vec2(-0.25,-0.3), vec2(0.25,0.3), innerW, outerW));
    text = max(text, digitSegmentWidth(x, vec2(-0.25,0.3), vec2(0.25,-0.3), innerW, outerW));
    int divisor = 1;
    for (int i = 0; i < 4; i++) {
        if (i >= digits) break;
        float offset = float(digits - i - 1) * 1.1 + left + 0.5;
        text = max(text, ringDigitStyled(bottom - vec2(offset, 0), (value / divisor) % 10, innerW, outerW));
        divisor *= 10;
    }
    float decimalX = left + float(digits) * 1.1;
    text = max(text, gaussian(length(bottom - vec2(decimalX, -0.55)), outerW * 1.15));
    text = max(text, ringDigitStyled(bottom - vec2(decimalX + 0.7, 0), tenthsMultiplier % 10, innerW, outerW));

    // 左侧 R 表示半径（格），右侧 D 表示存入伤害；保持正向屏幕基底，不翻转文字。
    vec2 leftReadout = (p - vec2(-2.5, 0)) / 0.22;
    vec2 rightReadout = (p - vec2(2.5, 0)) / 0.18;
    text = max(text, ringIntegerStyled(leftReadout, RingRadius, innerW, outerW));
    text = max(text, ringIntegerStyled(rightReadout, RingDamage, innerW, outerW));

    vec2 radiusLabel = (p - vec2(-2.5, 0.38)) / 0.16;
    text = max(text, digitSegmentWidth(radiusLabel, vec2(-0.35,-0.6), vec2(-0.35,0.6), innerW, outerW));
    text = max(text, digitSegmentWidth(radiusLabel, vec2(-0.35,0.6), vec2(0.35,0.6), innerW, outerW));
    text = max(text, digitSegmentWidth(radiusLabel, vec2(0.35,0.6), vec2(0.35,0), innerW, outerW));
    text = max(text, digitSegmentWidth(radiusLabel, vec2(-0.35,0), vec2(0.35,0), innerW, outerW));
    text = max(text, digitSegmentWidth(radiusLabel, vec2(0,0), vec2(0.35,-0.6), innerW, outerW));

    vec2 damageLabel = (p - vec2(2.5, 0.35)) / 0.16;
    text = max(text, digitSegmentWidth(damageLabel, vec2(-0.35,-0.6), vec2(-0.35,0.6), innerW, outerW));
    text = max(text, digitSegmentWidth(damageLabel, vec2(-0.35,0.6), vec2(0.2,0.6), innerW, outerW));
    text = max(text, digitSegmentWidth(damageLabel, vec2(0.2,0.6), vec2(0.4,0.35), innerW, outerW));
    text = max(text, digitSegmentWidth(damageLabel, vec2(0.4,0.35), vec2(0.4,-0.35), innerW, outerW));
    text = max(text, digitSegmentWidth(damageLabel, vec2(0.4,-0.35), vec2(0.2,-0.6), innerW, outerW));
    text = max(text, digitSegmentWidth(damageLabel, vec2(0.2,-0.6), vec2(-0.35,-0.6), innerW, outerW));
    return min(1.0, text);
}

// ============================================================================
// Mode 4B：20 tick t² 俯冲坠落期（初段坍缩闪芒 + 坠落奇点与弓形激波 + 三层撕裂虚空烈焰长彗尾）
// ============================================================================
vec3 fallingNova(vec3 ray, float sceneT) {
    vec3 light = vec3(0.0);
    float backAlpha = 0.0;

    float fp = clamp(FallProgress, 0.0, 1.0);
    float tailLen = length(TailOffset);
    // 坠落方向与尾迹方向严格共线（TailOffset 指向高空起点 nova.start()）
    vec3 tailDir = tailLen > 0.01 ? (TailOffset / tailLen) : vec3(0.0, 1.0, 0.0);
    vec3 diveDir = -tailDir;
    vec3 refAxis = abs(tailDir.y) < 0.90 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 sideU = normalize(cross(refAxis, tailDir));
    vec3 sideV = cross(tailDir, sideU);

    float powerBoost = clamp((ChargePower - 1.0) * 0.35 + (RingMultiplier - 1.0) * 0.05, 0.0, 1.0);
    float coreScale = mix(1.0, 1.24, powerBoost);

    // ------------------------------------------------------------------
    // 1. 初段坍缩蓄势（fp 0.00 ~ 0.18，对应 t² 起步微移的前 3 tick）：向纯黑奇点急速内缩 + 十字坍缩闪芒
    // ------------------------------------------------------------------
    float tBill;
    vec2 pBill;
    bool hasBill = billboard(ray, tBill, pBill);
    if (hasBill && fp < 0.24) {
        float colU = clamp(fp / 0.18, 0.0, 1.0);
        float flashEnv = smoothstep(0.0, 0.035, fp) * pow(1.0 - smoothstep(0.08, 0.23, fp), 1.4);
        float rWorld = length(pBill);
        float pxW = clamp(tBill * 0.0022, 0.04, 0.35);

        // 急速内缩的洋红/虚空紫坍缩吸积细环
        float impR = mix(10.5, 2.0, colU * colU) * coreScale;
        float impRing = gaussian(rWorld - impR, max(0.32 * (1.0 - 0.55 * colU), pxW * 1.4)) * (1.0 - smoothstep(0.14, 0.23, fp));

        // 锐利的冷白×洋红十字坍缩闪芒（长锐水平主刺 + 纤细竖向副刺）
        float sLenX = mix(4.5, 16.5, sin(colU * PI * 0.85)) * coreScale;
        float sLenY = sLenX * 0.65;
        float spikeX = gaussian(pBill.y, max(0.14 * (1.0 - 0.55 * colU), pxW)) * exp(-abs(pBill.x) / max(sLenX * 0.36, 0.1));
        float spikeY = gaussian(pBill.x, max(0.10 * (1.0 - 0.55 * colU), pxW)) * exp(-abs(pBill.y) / max(sLenY * 0.36, 0.1));
        float diag45 = (gaussian((pBill.x + pBill.y) * 0.7071, max(0.08, pxW)) * exp(-abs(pBill.x - pBill.y) / max(sLenY * 0.22, 0.1))
                      + gaussian((pBill.x - pBill.y) * 0.7071, max(0.08, pxW)) * exp(-abs(pBill.x + pBill.y) / max(sLenY * 0.22, 0.1)));

        backAlpha = max(backAlpha, clamp((spikeX + spikeY) * 0.32 * flashEnv, 0.0, 0.45));
        light += flashEnv * (
            SN_COLD_WHITE * ((spikeX + spikeY * 0.85) * 3.1)
          + SN_MAGENTA * ((spikeX + spikeY) * 1.45 + diag45 * 1.35)
        ) + mix(SN_VOID_PURP, SN_MAGENTA_HI, colU) * impRing * 1.65;
    }

    // ------------------------------------------------------------------
    // 2. 修长撕裂的紫×洋红虚空烈焰长彗尾（先于黑核结算，确保奇点黑核始终吞光深邃不被尾迹洗白！）
    //    三层动态流体彗尾：内层冷白→洋红等离子主脊 + 中层旋度翻卷撕裂的饱满紫×洋红虚空烈焰羽尾 + 外层双股反向螺旋滑流细丝
    // ------------------------------------------------------------------
    float singR = 1.45 * coreScale;
    float alongC = dot(EffectCenter, ray);
    float corePerp = alongC > 0.0 ? length(EffectCenter - ray * alongC) : 999.0;
    // 纯黑奇点剪影遮罩（仰视与侧视均保证纯黑吞光核锐利深邃，不被弓形激波或尾迹洗成白团）
    float outsideCore = smoothstep(singR * 0.78, singR * 1.05, corePerp);

    float tailVis = smoothstep(0.04, 0.20, fp) * smoothstep(0.20, 2.2, tailLen);
    if (tailVis > 0.002 && tailLen > 0.05) {
        float parallel = dot(ray, TailOffset);
        float lengthSq = tailLen * tailLen;
        float denom = max(0.0001, lengthSq - parallel * parallel);
        float s = clamp((parallel * dot(ray, EffectCenter) - dot(TailOffset, EffectCenter)) / denom, 0.0, 1.0);
        vec3 axisPt = EffectCenter + TailOffset * s;
        float along = dot(axisPt, ray);
        if (along > 0.01 && along <= sceneT + 0.15) {
            vec3 latVec = ray * along - axisPt;
            float dist = length(latVec);
            float worldS = s * tailLen;
            vec3 perpScreen = cross(ray, tailDir);
            float perpLen = length(perpScreen);
            float latSigned = perpLen > 0.001 ? dot(latVec, perpScreen / perpLen) : dot(latVec, sideU);

            // 尾端在高空起点前自然拉扯羽化归零，绝不留下生硬平切截断面！
            float headJoin = smoothstep(0.0, 0.04, s);
            float endDissolve = (1.0 - smoothstep(0.50, 0.98, s)) * pow(max(0.0, 1.0 - s), 0.55);
            float tailEnv = endDissolve * tailVis;

            // 层 B（中层）：饱满炽烈且剧烈翻卷撕裂的虚空紫×洋红烈焰羽尾（中前段饱满炽烈，中后段撕扯出参差跳跃火舌）
            float plumeBaseR = mix(2.75, 0.62, pow(s, 0.68)) * coreScale;
            if (dist < plumeBaseR * 2.2 && tailEnv > 0.002) {
                vec2 fUv1 = vec2(latSigned / max(plumeBaseR * 1.35, 0.2) * 0.52 + 0.5,
                                 worldS * 0.090 - EffectAge * 3.8 + EffectSeed * 0.07);
                vec4 n1 = texture(NebulaSampler, fUv1);
                vec2 flowWarp = (n1.ba - 0.5) * vec2(0.36, 0.26) * (0.45 + 0.55 * s);
                vec2 fUv2 = vec2(latSigned / max(plumeBaseR * 0.95, 0.2) * 0.78 + 0.25,
                                 worldS * 0.180 - EffectAge * 6.4) + flowWarp;
                vec4 n2 = texture(NebulaSampler, fUv2);

                // 有机剧烈摆动边缘，彻底打破圆柱直管轮廓
                float edgeWarp = (n1.r - 0.42) * 0.72 + (n2.g - 0.45) * 0.52;
                float radialN = dist / max(plumeBaseR * (0.85 + 0.55 * edgeWarp), 0.18);

                // 高响应火焰裁剪场：中前段浓烈饱满，后段被旋度撕扯为参差跳跃火舌与飘散虚空焰丝
                float erodeCut = mix(0.10, 0.48, pow(s, 0.82)) + radialN * 0.48;
                float fireField = n1.r * 0.64 + n2.g * 0.58 + n2.a * 0.24 + (1.0 - clamp(radialN, 0.0, 1.0)) * 0.26 * (1.0 - 0.65 * s);
                float flameBody = smoothstep(erodeCut, erodeCut + 0.28, fireField) * (1.0 - smoothstep(0.88, 1.48, radialN));
                float flameCore = smoothstep(erodeCut + 0.10, erodeCut + 0.36, n2.g * 0.68 + n1.r * 0.48 + (1.0 - clamp(radialN, 0.0, 1.0)) * 0.22)
                                * (1.0 - smoothstep(0.42, 1.05, radialN)) * (1.0 - 0.48 * s);

                // 深渊纯黑烟焰衬底，让紫×洋红烈焰在亮天背景下同样极具压迫感与明暗立体度
                float flameBack = clamp(flameBody * (0.66 - 0.30 * s) * tailEnv, 0.0, 0.68);
                backAlpha = max(backAlpha, flameBack);

                vec3 flameCol = mix(SN_DEEP_PURP, SN_VOID_PURP, smoothstep(0.05, 0.52, flameBody + (1.0 - s) * 0.32));
                flameCol = mix(flameCol, SN_MAGENTA, smoothstep(0.22, 0.78, flameCore + (1.0 - s) * 0.24));
                flameCol = mix(flameCol, SN_MAGENTA_HI, smoothstep(0.65, 0.95, flameCore) * (1.0 - 0.45 * s));
                light += (SN_ABYSS * flameBack * 0.32
                        + (flameCol * flameBody * 1.65 + SN_COLD_WHITE * pow(flameCore, 2.2) * (1.0 - s) * 0.85) * tailEnv) * outsideCore;

                // 层 A（内层）：紧绷刺目的冷白→洋红高能等离子主脊
                float spineOffset = (n1.b - 0.5) * 0.24 * coreScale * smoothstep(0.0, 0.30, s);
                float spineDist = abs(latSigned - spineOffset);
                float spineW = mix(0.46, 0.075, pow(s, 0.68)) * coreScale;
                float spineCore = gaussian(spineDist, spineW * 0.38) * gaussian(dist, spineW * 0.95) * (1.0 - smoothstep(0.42, 0.88, s));
                float spineGlow = gaussian(dist, spineW * 1.15) * pow(max(0.0, 1.0 - s), 1.05);
                vec3 spineCol = mix(SN_COLD_WHITE, SN_MAGENTA, smoothstep(0.10, 0.52, s));
                spineCol = mix(spineCol, SN_VOID_PURP, smoothstep(0.50, 0.92, s));
                light += (SN_COLD_WHITE * spineCore * 2.15 + spineCol * spineGlow * 1.10) * tailVis * (0.35 + 0.65 * headJoin) * outsideCore;
            }

            // 层 C（外层）：两股高速反向螺旋交织的紫白滑流细丝（克制亮度，与饱满虚空烈焰羽尾相得益彰）
            if (tailEnv > 0.005) {
                float helixR = plumeBaseR * (0.82 + 0.18 * sin(s * 8.0 - EffectAge * 4.0));
                float hFade = smoothstep(0.03, 0.14, s) * endDissolve * tailVis;
                for (int hi = 0; hi < 2; hi++) {
                    float dirSign = hi == 0 ? 1.0 : -1.0;
                    float hAng = dirSign * (worldS * 0.58 - EffectAge * 11.5) + float(hi) * PI + EffectSeed * 0.37;
                    vec3 hPt = axisPt + (sideU * cos(hAng) + sideV * sin(hAng)) * helixR;
                    float hAlong = dot(hPt, ray);
                    if (hAlong > 0.01 && hAlong <= sceneT + 0.15) {
                        float hd = length(hPt - ray * hAlong);
                        float hCore = gaussian(hd, max(0.055 * coreScale, hAlong * 0.0018));
                        float hGlow = gaussian(hd, max(0.18 * coreScale, hAlong * 0.0045));
                        vec3 hTint = hi == 0 ? SN_MAGENTA : SN_VOID_PURP;
                        light += (SN_COLD_WHITE * hCore * 1.45 + mix(hTint, SN_MAGENTA_HI, 0.45) * hGlow * 0.85) * hFade * outsideCore;
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 3. 坠落正前方冷白×洋红「弓形破空激波锋面（Bow Shock）」（修长尖锐超音速激波伞，仰视与侧视均不糊死黑核）
    // ------------------------------------------------------------------
    float diveEnergy = smoothstep(0.05, 0.26, fp) * (tailLen > 0.08 ? 1.0 : smoothstep(0.08, 0.25, fp));
    if (diveEnergy > 0.005) {
        vec3 roLoc = vec3(dot(-EffectCenter, sideU), dot(-EffectCenter, sideV), dot(-EffectCenter, diveDir));
        vec3 rdLoc = vec3(dot(ray, sideU), dot(ray, sideV), dot(ray, diveDir));
        float z0 = 2.08 * coreScale;
        float kCurv = 0.23 / max(coreScale, 0.5);
        float A = kCurv * (rdLoc.x * rdLoc.x + rdLoc.y * rdLoc.y);
        float B = 2.0 * kCurv * (roLoc.x * rdLoc.x + roLoc.y * rdLoc.y) + rdLoc.z;
        float C = kCurv * (roLoc.x * roLoc.x + roLoc.y * roLoc.y) + roLoc.z - z0;
        float disc = B * B - 4.0 * A * C;
        if (disc >= 0.0) {
            float sqrtD = sqrt(disc);
            float tHits[2];
            if (abs(A) > 1.0e-6) {
                tHits[0] = (-B - sqrtD) / (2.0 * A);
                tHits[1] = (-B + sqrtD) / (2.0 * A);
            } else {
                tHits[0] = abs(B) > 1.0e-6 ? (-C / B) : -1.0;
                tHits[1] = -1.0;
            }
            for (int hIdx = 0; hIdx < 2; hIdx++) {
                float th = tHits[hIdx];
                if (th <= 0.01 || th > sceneT + 0.05) continue;
                vec3 hp = roLoc + rdLoc * th;
                float zSpan = z0 + 3.4 * coreScale;
                float sBow = (z0 - hp.z) / max(zSpan, 0.1);
                if (sBow < 0.0 || sBow > 1.0) continue;
                vec3 pNorm = normalize(vec3(2.0 * kCurv * hp.x, 2.0 * kCurv * hp.y, 1.0));
                // 以掠射 Fresnel 主导：侧视呈凌厉压弯激波锋面，地面仰视呈炽烈外激波环并通透露出中央纯黑奇点！
                float fresnel = pow(1.0 - abs(dot(pNorm, rdLoc)), 1.65);
                float phi = atan(hp.y, hp.x);
                vec4 bNeb = texture(NebulaSampler, vec2(phi / TAU * 3.0 + EffectSeed * 0.07, sBow * 1.45 - EffectAge * 3.8));
                float nose = 1.0 - smoothstep(0.0, 0.32, sBow);
                float skirtTear = smoothstep(0.20 + sBow * 0.50, 0.46 + sBow * 0.42, bNeb.g * 0.65 + bNeb.r * 0.45 + nose * 0.55);
                float shockFade = (1.0 - smoothstep(0.55, 1.0, sBow)) * diveEnergy;
                float shockWeight = (0.14 + 1.25 * fresnel + 0.28 * nose * fresnel) * skirtTear * shockFade * (0.28 + 0.72 * outsideCore);
                vec3 bowCol = mix(SN_VOID_PURP, SN_MAGENTA, clamp(0.45 + 0.55 * (1.0 - sBow) + 0.3 * bNeb.g, 0.0, 1.0));
                bowCol = mix(bowCol, SN_COLD_WHITE, clamp(nose * 0.75 + fresnel * 0.58 * (1.0 - sBow * 0.65), 0.0, 0.96));
                backAlpha = max(backAlpha, clamp(shockWeight * 0.30, 0.0, 0.42));
                light += bowCol * shockWeight * 1.55;
            }
        }
    }

    // ------------------------------------------------------------------
    // 4. 坠落星核本体（高密度纯黑吞光奇点内芯 + 炽烈洋红冷白火环 + 穿墙清晰十字星芒）
    // ------------------------------------------------------------------
    float fireR = 2.45 * coreScale;
    vec2 coreHit = raySphere(-EffectCenter, ray, fireR * 1.35);
    if (coreHit.y > 0.0 && max(0.0, coreHit.x) <= sceneT + 0.05) {
        float tNear = max(0.0, coreHit.x);
        float blackCore = 1.0 - smoothstep(singR * 0.84, singR * 1.02, corePerp);
        vec3 hitN = normalize(ray * tNear - EffectCenter);
        vec2 cUv = vec2(atan(dot(hitN, sideV), dot(hitN, sideU)) / TAU + 0.5,
                        dot(hitN, tailDir) * 0.65 - EffectAge * 1.8);
        vec4 cNeb = texture(NebulaSampler, cUv * 2.0);
        float rimFire = gaussian(corePerp - singR * 1.04, singR * 0.24) * (0.78 + 0.48 * cNeb.g);
        float outerCorona = gaussian(corePerp - singR * 1.30, singR * 0.52) * (0.55 + 0.65 * cNeb.r);

        // 纯黑奇点强压亮光，确保正下方仰视与侧视皆见吞光黑眼
        light *= mix(1.0, 0.14, blackCore);
        backAlpha = max(backAlpha, clamp(blackCore * 0.96 + outerCorona * 0.38, 0.0, 0.96));
        light += SN_ABYSS * blackCore * 0.25
               + SN_COLD_WHITE * gaussian(corePerp - singR * 1.01, singR * 0.085) * 2.95
               + mix(SN_MAGENTA, SN_COLD_WHITE, 0.42 * cNeb.g) * rimFire * 2.35
               + mix(SN_VOID_PURP, SN_MAGENTA, 0.52) * outerCorona * 1.35;
    }

    // 坠落核附加穿墙微芒（便于地面玩家穿透屋顶/树冠辨识坠落方向，避让纯黑奇点心）
    if (hasBill) {
        float pxW = clamp(tBill * 0.0022, 0.035, 0.32);
        float vis = tBill <= sceneT + 0.05 ? 1.0 : 0.45;
        float flareScale = coreScale * (0.78 + 0.32 * fp);
        float sX = gaussian(pBill.y, max(0.08 * flareScale, pxW)) * exp(-abs(pBill.x) / (4.2 * flareScale));
        float sY = gaussian(pBill.x, max(0.06 * flareScale, pxW)) * exp(-abs(pBill.y) / (2.8 * flareScale));
        light += vis * outsideCore * (SN_COLD_WHITE * (sX + sY * 0.8) * 1.45 + SN_MAGENTA * (sX + sY) * 0.85);
    }

    cloudAlpha = clamp(backAlpha * LifeOpacity, 0.0, 0.96);
    return light * LifeOpacity;
}

// ============================================================================
// Mode 4A：高空超新星汇聚期（纯黑奇点核 + 光子环 + 向心旋涡暗流 + 100% 保留世界空间 HUD 读数环 + 12 对紫洋红贝塞尔星流）
// ============================================================================
vec3 chargingNova(vec3 ray, float sceneT) {
    // ChargeRemaining <= 0 时自动切换为 20 tick t² 俯冲坠落期（完整隐藏 HUD 环、刻度与读数）
    if (ChargeRemaining <= 0.0) {
        return fallingNova(ray, sceneT);
    }

    vec2 bound = raySphere(-EffectCenter, ray, EffectRadius * 1.25);
    if (bound.y <= 0.0) return vec3(0.0);

    float t;
    vec2 p;
    float scale = max(EffectRadius / 3.6, 0.01);
    vec3 light = vec3(0.0);
    float backAlpha = 0.0;

    if (billboard(ray, t, p)) {
        p /= max(EffectRadius / 4.0, 0.01);
        float r = length(p);
        float selBoost = Selected != 0 ? 1.0 : 0.0;
        float chargeNorm = clamp((ChargePower - 1.0) * 0.45 + (RingMultiplier - 1.0) * 0.055, 0.0, 1.0);
        float coreR = mix(0.19, 0.25, chargeNorm);
        float ang = atan(p.y, p.x);

        // --------------------------------------------------------------
        // 1. 外围向心旋转吸入的紫/洋红流体星云暗流（柔和克制，在 HUD 环 r=0.86 前干净隐去不糊数字！）
        // --------------------------------------------------------------
        if (r > coreR * 0.82 && r < NOVA_CORE_RING_RADIUS * 0.88) {
            float logR = log(max(r, 0.05));
            // +EffectAge 使纹理坐标沿 logR 向外滚动 -> 视觉上星云流持续向中心奇点高速吸入！
            vec2 sp1 = vec2(ang / TAU * 2.0 + logR * 0.52 - EffectAge * 0.14, logR * 0.62 + EffectAge * 0.34);
            vec2 sp2 = vec2(ang / TAU * 3.0 - logR * 0.38 - EffectAge * 0.22, logR * 0.92 + EffectAge * 0.48);
            vec4 neb1 = texture(NebulaSampler, sp1);
            vec4 neb2 = texture(NebulaSampler, sp2 + (neb1.ba - 0.5) * 0.22);
            float vortMask = smoothstep(coreR * 0.86, coreR * 1.15, r)
                           * (1.0 - smoothstep(0.48, NOVA_CORE_RING_RADIUS * 0.84, r));
            float streamFil = pow(clamp(neb1.g * 0.58 + neb2.g * 0.55, 0.0, 1.0), 1.45);
            float streamMass = clamp(neb1.r * 0.62 + neb2.r * 0.45, 0.0, 1.0);
            float vortDark = vortMask * streamMass * 0.34;
            backAlpha = max(backAlpha, vortDark);
            vec3 vortCol = mix(SN_DEEP_PURP, SN_VOID_PURP, smoothstep(0.2, 0.8, streamMass));
            vortCol = mix(vortCol, SN_MAGENTA, smoothstep(0.35, 0.85, streamFil) * (0.58 + 0.28 * chargeNorm));
            light += SN_ABYSS * vortDark * 0.35
                   + vortCol * (streamMass * 0.36 + streamFil * 0.88) * vortMask * (0.85 + 0.55 * chargeNorm);
        }

        // --------------------------------------------------------------
        // 2. 纯黑事件视界奇点核 + 炽亮冷白×洋红光子环（Photon Ring）+ 不对称修长引力星芒
        // --------------------------------------------------------------
        float blackEvent = 1.0 - smoothstep(coreR * 0.86, coreR * 1.03, r);
        float innerSwirl = texture(NebulaSampler, vec2(ang / TAU * 2.0 - EffectAge * 0.25, r * 3.5 + EffectAge * 0.4)).r;
        backAlpha = max(backAlpha, blackEvent * 0.96);
        light += (SN_ABYSS * 0.35 + SN_DEEP_PURP * 0.06 * innerSwirl) * blackEvent;

        // 紧贴黑核边缘的锋利光子环（随蓄力与选中状态愈发璀璨锐利）
        float dr = r - coreR;
        float pFlicker = 0.84 + 0.32 * texture(NebulaSampler, vec2(ang / TAU * 3.0 + EffectAge * 0.35, EffectAge * 0.22)).g;
        float arrivePulse = 1.0 + 0.14 * sin(EffectAge * (TAU / 0.28));
        float photonCore = gaussian(dr, mix(0.015, 0.020, selBoost)) * pFlicker;
        float photonHalo = gaussian(dr - 0.022, 0.056) * (0.72 + 0.40 * pFlicker);
        float gain = (1.0 + 0.55 * chargeNorm) * (1.0 + 0.34 * selBoost) * arrivePulse;

        light += gain * (
            SN_COLD_WHITE * photonCore * 2.75
          + mix(SN_MAGENTA, SN_MAGENTA_HI, 0.45) * (photonCore * 1.10 + photonHalo * 1.35)
          + SN_VOID_PURP * gaussian(dr - 0.045, 0.115) * 0.72
        );

        // 不对称修长引力星芒（收束在 HUD 内圈 r < 0.76 内且严格避让纯黑事件视界，绝不干扰外圈数字读数）
        float fAng = sin(EffectAge * 0.25 + EffectSeed) * 0.08;
        vec2 fq = rotate2(fAng) * p;
        vec2 fq45 = vec2(fq.x + fq.y, fq.y - fq.x) * 0.70710678;
        float outOfHole = smoothstep(coreR * 0.96, coreR * 1.14, r);
        float hSpike = gaussian(fq.y, 0.011 + 0.014 * exp(-abs(fq.x) * 4.5))
                     * exp(-abs(fq.x) * 3.1) * (1.0 - smoothstep(0.56, 0.78, abs(fq.x)));
        float vSpike = gaussian(fq.x, 0.009 + 0.011 * exp(-abs(fq.y) * 5.8))
                     * exp(-abs(fq.y) * 4.2) * (1.0 - smoothstep(0.42, 0.62, abs(fq.y)));
        float dSpike = (gaussian(fq45.x, 0.008) * exp(-abs(fq45.y) * 6.5)
                      + gaussian(fq45.y, 0.008) * exp(-abs(fq45.x) * 6.5))
                      * (1.0 - smoothstep(0.28, 0.46, r));
        light += outOfHole * gain * (
            SN_COLD_WHITE * (hSpike * 2.05 + vSpike * 1.55)
          + mix(SN_MAGENTA, SN_VOID_PURP, 0.32) * (hSpike * 1.15 + vSpike * 0.95 + dSpike * 1.05)
        );

        // --------------------------------------------------------------
        // 3. 100% 保留世界空间 HUD 读数环布局（洋红/虚空紫进度环 + 精致冷白高对比读数配克制暗紫字底微衬）
        // --------------------------------------------------------------
        if (t <= sceneT + 0.025 || OwnerMarker != 0) {
            float ringScale = NOVA_CORE_RING_RADIUS / NOVA_READOUT_LAYOUT_RADIUS;
            float ringCore = gaussian(r - NOVA_CORE_RING_RADIUS, (Selected != 0 ? 0.024 : 0.019) * ringScale);
            float ringGlow = gaussian(r - NOVA_CORE_RING_RADIUS, 0.052 * ringScale);
            float ringAngle = mod(atan(p.x, p.y) + TAU, TAU) / TAU;
            float progress = clamp(1.0 - ChargeRemaining / max(ChargeDuration, 0.001), 0.0, 1.0);
            float remaining = step(progress, ringAngle);
            float gap = max((1.0 - smoothstep(0.55 * ringScale, 0.75 * ringScale, abs(p.x)))
                                    * smoothstep(2.25 * ringScale, 2.38 * ringScale, abs(p.y)),
                            (1.0 - smoothstep(0.25 * ringScale, 0.50 * ringScale, abs(p.y)))
                                    * smoothstep(2.15 * ringScale, 2.30 * ringScale, abs(p.x)));
            ringCore *= 1.0 - gap;
            ringGlow *= 1.0 - gap;

            float selMul = Selected != 0 ? 1.42 : 1.0;
            float tickMarks = pow(max(0.0, cos(ringAngle * TAU * 20.0)), 22.0) * (1.0 - gap);
            float ticks = gaussian(r - NOVA_CORE_RING_RADIUS * 1.055, 0.028 * ringScale) * tickMarks;

            // 进度环暗底微衬，使亮天背景下环与刻度依然分明
            float hudRingBack = clamp((ringGlow * 0.34 + ticks * 0.28) * (0.65 + 0.35 * remaining), 0.0, 0.44);
            backAlpha = max(backAlpha, hudRingBack);

            vec3 elapsedCol = SN_DEEP_PURP * 0.75;
            vec3 remainCol = mix(SN_VOID_PURP, SN_MAGENTA, 0.65 + 0.25 * selBoost);
            light += SN_ABYSS * hudRingBack * 0.35
                   + mix(elapsedCol, remainCol, remaining) * (ringCore * 1.25 + ringGlow * 0.55) * selMul
                   + SN_COLD_WHITE * ringCore * remaining * (0.65 + 0.55 * selBoost)
                   + mix(SN_VOID_PURP, SN_MAGENTA_HI, remaining) * ticks * (0.48 + 0.32 * selBoost);

            // 世界空间数字读数（冷白主字形 + 极克制深渊暗紫字底微衬，亮背景绝不发糊）
            vec2 readoutP = p / ringScale;
            float digits = ringReadoutStyled(readoutP, 0.072, 0.112);
            float digitHalo = ringReadoutStyled(readoutP, 0.155, 0.255);
            if (digitHalo > 0.002) {
                float txtBack = clamp(digitHalo * 0.64, 0.0, 0.68);
                backAlpha = max(backAlpha, txtBack);
                light += SN_ABYSS * txtBack * 0.35
                       + SN_VOID_PURP * digitHalo * 0.22
                       + SN_COLD_WHITE * digits * (2.25 + 0.35 * selBoost);
            }
        }
    }

    // ------------------------------------------------------------------
    // 4. 保留每 0.28s 一对的 12 对三维贝塞尔向心涌入星流（冷白锋头 → 洋红 → 虚空紫）
    // ------------------------------------------------------------------
    float limit = OwnerMarker != 0 ? 100000.0 : sceneT;
    float newest = floor(max(EffectAge, 0.0) / 0.28);
    for (int i = 0; i < 12; i++) {
        float id = newest - float(i);
        if (id < 0.0) break;
        float particleSeed = EffectSeed + id * 13.73;
        float birth = id * 0.28 + hash11(particleSeed + 1.0) * 0.20;
        float travel = 1.15 + hash11(particleSeed + 2.0) * 1.6;
        float elapsed = EffectAge - birth;
        if (elapsed < 0.0 || elapsed >= travel) continue;
        float u = elapsed / travel;
        u *= u; // 接近奇点时加速吸入
        vec3 a, b, c, d;
        randomParticlePath(particleSeed, a, b, c, d);
        vec3 tint = streamColor(floor(hash11(particleSeed + 9.0) * 7.0));
        for (int member = 0; member < 2; member++) {
            float side = member == 0 ? 1.0 : -1.0;
            vec3 head = EffectCenter + bezier(a, b, c, d, u) * (scale * side);
            vec3 tail = EffectCenter + bezier(a, b, c, d, max(0.0, u - 0.192)) * (scale * side);
            vec3 middle = (head + tail) * 0.5;
            vec2 trailHit = raySphere(-middle, ray, length(head - tail) * 0.5 + scale * 0.35);
            if (trailHit.y <= 0.0 || max(0.0, trailHit.x) >= limit) continue;
            for (int k = 0; k < 6; k++) {
                float u0 = max(0.0, u - float(k + 1) * 0.032);
                float u1 = max(0.0, u - float(k) * 0.032);
                vec3 start = EffectCenter + bezier(a, b, c, d, u0) * (scale * side);
                vec3 end = EffectCenter + bezier(a, b, c, d, u1) * (scale * side);
                float segK = 1.0 - float(k) / 6.0;
                float segW = scale * mix(0.008, 0.022, segK);
                vec3 segTint = mix(SN_VOID_PURP, tint, segK);
                light += voidStreakSegment(ray, limit, start, end - start, segW, segK * 1.15, segTint, k == 0 ? 1.0 : 0.35);
            }
        }
    }

    cloudAlpha = clamp(backAlpha * LifeOpacity, 0.0, 0.96);
    return light * LifeOpacity;
}

// ============================================================================
// Mode 3：兼容保留空间斩痕（同步紫/洋红/冷白配色）
// ============================================================================
vec3 slashScar(vec3 ray, float sceneT) {
    vec3 normal = cross(SlashRight, SlashUp);
    float denominator = dot(ray, normal);
    if (abs(denominator) < 0.00001) return vec3(0.0);
    float t = dot(EffectCenter, normal) / denominator;
    if (t <= 0.001 || (OwnerMarker == 0 && t > sceneT + 0.025)) return vec3(0.0);
    vec3 local = ray * t - EffectCenter;
    vec2 p = vec2(dot(local, SlashRight), dot(local, SlashUp));
    float lengthLimit = EffectRadius * smoothstep(0.0, 0.08, EffectAge);
    float width = 0.23 * (1.0 - smoothstep(1.0, 3.0, EffectAge));
    if (width < 0.001 || abs(p.x) > lengthLimit) return vec3(0.0);
    float shape = abs(p.x) / max(lengthLimit, 0.001) + abs(p.y) / width;
    float inside = 1.0 - smoothstep(0.82, 1.0, shape);
    float rim = gaussian(shape - 0.9, 0.07);
    float n = noise(vec3(p * vec2(0.7, 4.0), EffectSeed * 0.01));
    float stars = pow(noise(vec3(p * 26.0, EffectSeed)), 28.0);
    float fade = (1.0 - smoothstep(2.0, 3.0, EffectAge)) * LifeOpacity;
    cloudAlpha = clamp(inside * 0.85 * fade, 0.0, 0.90);
    vec3 field = mix(SN_ABYSS, SN_VOID_PURP * 0.55, n * n) + SN_COLD_WHITE * stars * 7.0;
    return (field * inside + mix(SN_VOID_PURP, SN_MAGENTA, n) * rim * 2.0) * fade;
}

float sceneDistance(vec2 uv, vec3 ray) {
    float depth = texture(DepthSampler, uv).r;
    vec4 scene = InvViewProj * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return depth >= 0.999999 || abs(scene.w) < 0.000001 ? 100000.0
           : max(0.0, dot(scene.xyz / scene.w, ray));
}

void main() {
    vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0));
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 farPoint = InvViewProj * vec4(ndc, 1.0, 1.0);
    if (abs(farPoint.w) < 0.000001) discard;
    vec3 ray = normalize(farPoint.xyz / farPoint.w);
    float sceneT = sceneDistance(uv, ray);

    vec3 emission = vec3(0.0);
    if (EffectMode == 0) emission = star(ray, sceneT);
    else if (EffectMode == 1) emission = supernova(ray, sceneT);
    else if (EffectMode == 2) emission = starlessBeam(ray, OwnerMarker != 0 ? 100000.0 : sceneT,
            EffectCenter, TailOffset, EffectRadius, LifeOpacity);
    else if (EffectMode == 3) emission = slashScar(ray, sceneT);
    else if (EffectMode == 4) emission = chargingNova(ray, sceneT);

    emission = 1.0 - exp(-max(emission, vec3(0.0)));
    if (max(emission.r, max(emission.g, emission.b)) < 0.0001 && cloudAlpha < 0.0001) discard;
    fragColor = vec4(emission, clamp(cloudAlpha, 0.0, 0.98));
}
