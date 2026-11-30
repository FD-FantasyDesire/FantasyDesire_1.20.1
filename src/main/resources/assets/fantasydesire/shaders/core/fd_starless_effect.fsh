#version 150

// 无星之夜全套星阵/超新星核心视觉着色器（最终定版：单 pass 原分辨率、多级通透光学辉光、零体积棉花云、零彩虹杂色）：
//   - EffectMode == 0：坠落小星辰（流光坠尾、待斩悬星与 1.5 格球形锁定环、0~0.28s 断命斜切闪线、常驻星阵节点，补足多级柔和辉光）
//   - EffectMode == 1：星辰爆发（<20 格清脆单星小爆 0.8s 净散 / >=20 格终焉超新星大爆：纯黑吞光奇点瞬缩 → 双正交无缝旋度撕裂星冕球壳+赤道激波+22 黄金角星芒，100% 保留球内/近距防闪烁保护）
//   - EffectMode == 2：被斩星辰腾空而起、沿三维螺旋上升弧线盘旋飞入超新星核心的动态能量流（完整保留 + 彗头/弧尾多级辉光）
//   - EffectMode == 3：兼容保留空间斩痕（同步紫/洋红/冷白配色）
//   - EffectMode == 4：高空超新星汇聚期（深邃纯黑奇点核 + 多级辉光光子环 + 向心旋涡星云暗流 + 清晰 HUD 读数环 + 精修 12 对平滑汇聚星流与 28 枚螺旋星尘微粒）
//                      与 20 tick t² 俯冲坠落期（初段坍缩闪芒 + 纯黑奇点与 3D 抛物面弓形激波 + 三层翻卷虚空烈焰长彗尾 + 多级辉光）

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
uniform float ActivationAge;    // 激活后的游戏秒数（Mode 0 与 Mode 2 共用）。
uniform float SelectionRadius;  // 普通星辰外圈及共享斩击判定半径，格。
uniform float FocusFade;        // 准星附近已激活节点的亮度系数。
uniform float RingMultiplier;   // 服务端同步的综合伤害倍率。
uniform float RingRadius;       // 服务端当前最终爆炸半径，格，最多 64。
uniform float RingDamage;       // 存入的攻击伤害总和，尚未乘最终倍率。
uniform float ChargeRemaining;  // 服务端截止 tick 减当前 tick，换算为游戏秒；<=0 进入 20 tick 坠落期。
uniform float ChargeDuration;   // 初始五秒加累计斩星延时，游戏秒。
uniform float FallProgress;     // 20 tick 俯冲坠落归一化进度 [0..1]。
uniform int EffectMode;         // 0=星辰，1=爆炸，2=螺旋弧线能量流，3=斩痕，4=超新星汇聚/坠落；不得用 shader 决定伤害。

out vec4 fragColor;

const float PI = 3.14159265359;
const float TAU = 6.28318530718;
const int PAIR_COUNT = 7;

// 严格全局配色纪律：深渊纯黑 + 虚空紫 (#7A00FF) + 洋红 (#FF38E8~#FF85FF) + 锋利冷白星芯 (#F6F2FF)
const vec3 SN_ABYSS      = vec3(0.014, 0.002, 0.038);
const vec3 SN_DEEP_PURP  = vec3(0.220, 0.005, 0.540);
const vec3 SN_VOID_PURP  = vec3(0.478, 0.000, 1.000); // #7A00FF
const vec3 SN_MAGENTA    = vec3(1.000, 0.220, 0.910); // #FF38E8
const vec3 SN_MAGENTA_HI = vec3(1.000, 0.520, 1.000); // #FF85FF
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
// Mode 0：坠落小星辰（流光坠尾、待斩悬星与 1.5 格球形锁定环、0~0.28s 断命斜切闪线、常驻节点 + 三层柔和光学辉光）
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
                           * mix(0.54, 0.66, selBoost) * mix(0.55, 1.0, visible);
            backAlpha = max(backAlpha, coreBack);
            light += SN_ABYSS * coreBack;

            // 三层光学衰减：紧致冷白星芯 + 中层洋红柔光 + 宽域虚空紫大气辉光（外晕严格遵守 sceneT 深度遮挡）
            float pinpoint = gaussian(rWorld, max(0.042 * scale, distPx * 1.35));
            float innerGlow = gaussian(rWorld, max(0.115 * scale, distPx * 2.9));
            float midBloom = visible * exp(-rWorld * 3.8) * (1.0 - smoothstep(0.65, 1.30, rWorld));
            float wideBloom = visible * exp(-rWorld * 1.85) * (1.0 - smoothstep(1.15, 2.05, rWorld));

            float wMainCore = max(0.0095 + 0.014 * exp(-abs(q.y) * 4.8), distPx * 0.65);
            float wMainSheath = max(0.025 + 0.024 * exp(-abs(q.y) * 4.2), distPx * 1.55);
            float lenMain = exp(-abs(q.y) * 2.40) * (1.0 - smoothstep(0.95, 1.38, abs(q.y)));
            float mainCore = gaussian(q.x, wMainCore) * lenMain;
            float mainSheath = gaussian(q.x, wMainSheath) * lenMain;

            float wSubCore = max(0.0075 + 0.011 * exp(-abs(q.x) * 6.0), distPx * 0.58);
            float wSubSheath = max(0.020 + 0.019 * exp(-abs(q.x) * 5.2), distPx * 1.30);
            float lenSub = exp(-abs(q.x) * 3.65) * (1.0 - smoothstep(0.65, 1.00, abs(q.x)));
            float subCore = gaussian(q.y, wSubCore) * lenSub;
            float subSheath = gaussian(q.y, wSubSheath) * lenSub;

            float wDiag = max(0.010 + 0.010 * exp(-abs(q45.y) * 7.5), distPx * 0.72);
            float diagRays = gaussian(q45.x, wDiag) * exp(-abs(q45.y) * 5.6) * (1.0 - smoothstep(0.36, 0.58, abs(q45.y)))
                           + gaussian(q45.y, wDiag) * exp(-abs(q45.x) * 5.6) * (1.0 - smoothstep(0.36, 0.58, abs(q45.x)));

            float aimGain = mix(1.0, 1.38, selBoost);
            vec3 rayCol = mix(SN_VOID_PURP, SN_MAGENTA, 0.44 + 0.30 * selBoost);
            light += pulse * aimGain * (
                SN_COLD_WHITE * (pinpoint * 2.85 + (mainCore + subCore * 0.88) * 1.95)
              + mix(SN_MAGENTA, SN_MAGENTA_HI, 0.45) * (innerGlow * 1.02 + diagRays * 1.25 + midBloom * 0.42)
              + rayCol * (mainSheath * 1.22 + subSheath * 0.98)
              + SN_VOID_PURP * (midBloom * 0.38 + wideBloom * 0.24)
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
                        float ringHalo = gaussian(distanceToRay - radius, ringW * 3.4) * segs * 0.26;
                        float cardTick = gaussian(distanceToRay - radius, ringW * 2.2)
                                       * pow(max(0.0, cos(bearing * 4.0)), 64.0) * 0.65;
                        float ringMask = clamp(ring + cardTick, 0.0, 1.0);
                        backAlpha = max(backAlpha, ringMask * 0.34);
                        light += SN_ABYSS * ringMask * 0.28
                               + mix(SN_VOID_PURP, SN_MAGENTA, 0.45) * (ring * 0.58 + ringHalo)
                               + SN_MAGENTA * cardTick * 0.58;
                    } else {
                        float lockPulse = 0.90 + 0.10 * sin(EffectAge * 10.0);
                        float mainArc = 1.0 - 0.60 * pow(max(0.0, cos(bearing * 4.0)), 96.0);
                        float lockCore = gaussian(distanceToRay - radius, ringW * 0.80) * mainArc;
                        float lockGlow = gaussian(distanceToRay - radius, ringW * 2.45) * mainArc;
                        float lockWide = gaussian(distanceToRay - radius, ringW * 6.20) * mainArc * 0.34;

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
                                 + SN_MAGENTA * (lockGlow * 1.15 + notchSharp * 1.18 + innerBracket * 0.88)
                                 + SN_VOID_PURP * (lockGlow * 0.48 + lockWide)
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
                float wSheath = max(0.105 * taper * (1.05 - 0.50 * u), distPx * 1.85);
                float wBloom = max(0.32 * taper * (1.05 - 0.45 * u), distPx * 4.6);

                float lineCore = gaussian(sp.y, wCore) * taper;
                float lineSheath = gaussian(sp.y, wSheath) * taper;
                float lineBloom = gaussian(sp.y, wBloom) * taper;
                float cutSpark = gaussian(rWorld, max(mix(0.11, 0.035, u), distPx * 1.4)) * (1.0 - u);
                float cutBloom = exp(-rWorld * 2.2) * (1.0 - smoothstep(0.8, 2.2, rWorld)) * (1.0 - u);
                float crossSpark = gaussian(sp.x, max(0.016 * (1.0 - 0.6 * u), distPx * 0.6))
                                 * exp(-abs(sp.y) * 5.2) * (1.0 - smoothstep(0.45, 0.85, abs(sp.y))) * (1.0 - u);

                float ringR = mix(0.24, 2.40, ease);
                float ringW = max(mix(0.030, 0.013, u), distPx * 0.82);
                float ringEnv = smoothstep(0.0, 0.018, actT) * (1.0 - smoothstep(0.06, 0.26, actT));
                float shockRing = gaussian(rWorld - ringR, ringW) * ringEnv;
                float shockBloom = gaussian(rWorld - ringR, ringW * 4.2) * ringEnv * 0.34;

                float slashBack = clamp((lineSheath * 0.42 + cutSpark * 0.30) * flashEnv, 0.0, 0.46);
                backAlpha = max(backAlpha, slashBack);
                light += SN_ABYSS * slashBack * 0.35
                       + flashEnv * (
                           SN_COLD_WHITE * (lineCore * 4.40 + cutSpark * 2.60 + crossSpark * 1.80)
                         + mix(SN_MAGENTA, SN_VOID_PURP, ax * 0.60) * (lineSheath * 2.05 + crossSpark * 0.95)
                         + SN_VOID_PURP * (lineBloom * 0.62 + cutBloom * 0.45)
                       )
                       + mix(SN_MAGENTA, SN_COLD_WHITE, 0.48 * (1.0 - u)) * shockRing * 1.35
                       + SN_VOID_PURP * shockBloom;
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
            float nHalo = visible * exp(-rWorld * 4.5) * (1.0 - smoothstep(0.55, 1.10, rWorld));

            float nBack = exp(-rWorld * rWorld / max(0.025 * nodeScale * nodeScale, 0.0005))
                        * 0.42 * focus * mix(0.50, 1.0, visible);
            backAlpha = max(backAlpha, nBack);
            light += pulse * focus * (
                SN_ABYSS * nBack
              + SN_COLD_WHITE * (nCore * 2.15 + nMain * 0.95)
              + mix(SN_VOID_PURP, SN_MAGENTA, 0.52) * (nMain * 0.95 + nDiag * 0.78)
              + mix(SN_VOID_PURP, SN_MAGENTA, 0.35) * nHalo * 0.38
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
            float trailHalo = gaussian(dist, sheathW * 2.6) * tipTaper * 0.36;
            float trailBloom = gaussian(dist, sheathW * 5.2) * tipTaper * 0.14;

            vec3 streamCol = mix(SN_MAGENTA_HI, SN_MAGENTA, smoothstep(0.05, 0.38, s));
            streamCol = mix(streamCol, SN_VOID_PURP, smoothstep(0.32, 0.85, s));

            float tBack = gaussian(dist, sheathW * 1.35) * tipTaper * 0.34;
            backAlpha = max(backAlpha, tBack);
            light += SN_ABYSS * tBack * 0.35
                   + SN_COLD_WHITE * (trailCore * 2.45 + stardust * 2.60)
                   + streamCol * trailSheath * 1.38
                   + mix(SN_VOID_PURP, SN_MAGENTA, 0.35 * (1.0 - s)) * trailHalo * 0.85
                   + SN_VOID_PURP * trailBloom;
        }
    }

    cloudAlpha = clamp(backAlpha * LifeOpacity, 0.0, 0.76);
    return light * LifeOpacity;
}

// ============================================================================
// Mode 2：被斩星辰腾空而起、沿三维螺旋上升弧线盘旋飞入超新星核心正中心的动态能量流（完整保留 + 补足多级通透辉光）
// ============================================================================
vec3 spiralArcPos(vec3 startPos, vec3 chord, vec3 sideU, vec3 sideV, vec3 archDir,
                  float u, float maxBulge, float basePhase, float hDir, float turns, float radialScale) {
    float cu = clamp(u, 0.0, 1.0);
    float env = sin(PI * pow(cu, 0.72)) * maxBulge * radialScale;
    float ang = basePhase + hDir * cu * turns * TAU;
    vec3 coilDir = sideU * cos(ang) + sideV * sin(ang);
    return startPos + chord * cu + (archDir * 0.36 + coilDir * 0.64) * env;
}

vec3 starlessBeam(vec3 ray, float sceneT, vec3 a, vec3 chord, float width, float strength) {
    float lengthSq = dot(chord, chord);
    if (lengthSq < 0.01 || strength <= 0.0001) return vec3(0.0);
    float L = sqrt(lengthSq);
    float actAge = max(ActivationAge, 0.0);
    if (actAge >= 2.08) return vec3(0.0);

    float maxBulge = clamp(L * 0.16, 1.8, 6.5);

    // 极速胶囊包围域预拒判
    float parallel = dot(ray, chord);
    float denom = max(0.00001, lengthSq - parallel * parallel);
    float chordFrac = clamp((parallel * dot(ray, a) - dot(chord, a)) / denom, 0.0, 1.0);
    vec3 chordPt = a + chord * chordFrac;
    float chordAlong = dot(chordPt, ray);
    float chordDist = length(chordPt - ray * max(chordAlong, 0.0));
    if (chordDist > maxBulge + 2.4) return vec3(0.0);

    vec3 axis = chord / L;
    vec3 refAxis = abs(axis.y) < 0.90 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 sideU = normalize(cross(refAxis, axis));
    vec3 sideV = cross(axis, sideU);

    float hDir = mod(floor(EffectSeed), 2.0) < 0.5 ? 1.0 : -1.0;
    float basePhase = fract(EffectSeed * 0.173) * TAU;
    float turns = mix(1.55, 2.15, fract(EffectSeed * 0.317));
    vec3 archDir = sideU * cos(basePhase) + sideV * sin(basePhase);

    const float T_FLIGHT = 1.05;
    float ft = clamp(actAge / T_FLIGHT, 0.0, 1.0);
    float uHead = clamp(pow(ft, 1.55), 0.0, 1.0);
    float tailSpan = mix(0.20, 0.58, smoothstep(0.0, 0.52, ft));
    float suckIn = smoothstep(0.86, 1.42, actAge);
    float uTail = clamp(uHead - tailSpan * (1.0 - suckIn), 0.0, 1.0);

    vec3 light = vec3(0.0);
    float backAlpha = 0.0;
    float baseW = max(width, 0.12);

    // 1. 飞行中的主螺旋彗星能量流 + 伴飞副螺旋细丝（12 段光滑弧线 + 三层光学辉光）
    if (uHead > uTail + 0.004 && actAge < 1.48) {
        float flightFade = smoothstep(0.0, 0.04, actAge) * (1.0 - smoothstep(1.22, 1.46, actAge));
        vec3 prevP = spiralArcPos(a, chord, sideU, sideV, archDir, uTail, maxBulge, basePhase, hDir, turns, 1.0);
        vec3 prevSub = spiralArcPos(a, chord, sideU, sideV, archDir, uTail, maxBulge, basePhase + 2.15, hDir, turns * 1.18, 0.80);

        for (int k = 1; k <= 12; k++) {
            float fk = float(k) / 12.0;
            float uk = mix(uTail, uHead, fk);
            vec3 curP = spiralArcPos(a, chord, sideU, sideV, archDir, uk, maxBulge, basePhase, hDir, turns, 1.0);

            vec3 seg = curP - prevP;
            float segLenSq = dot(seg, seg);
            if (segLenSq > 0.00001) {
                float sp = dot(ray, seg);
                float sd = max(0.00001, segLenSq - sp * sp);
                float sf = clamp((sp * dot(ray, prevP) - dot(seg, prevP)) / sd, 0.0, 1.0);
                vec3 pt = prevP + seg * sf;
                float along = dot(pt, ray);
                if (along > 0.12 && along <= sceneT + 0.05) {
                    float d = length(pt - ray * along);
                    float sLoc = (float(k - 1) + sf) / 12.0;
                    float pxW = clamp(along * 0.0018, 0.012, 0.09);
                    float wBloom = max(baseW * mix(1.9, 5.2, pow(sLoc, 0.72)), pxW * 5.0);
                    if (d < wBloom * 2.6) {
                        float nearFade = smoothstep(0.12, 1.25, along);
                        float wCore = max(baseW * mix(0.24, 0.85, pow(sLoc, 0.85)), pxW * 0.85);
                        float wSheath = max(baseW * mix(0.75, 2.35, pow(sLoc, 0.72)), pxW * 2.2);
                        float tailEnv = smoothstep(0.0, 0.20, sLoc) * pow(sLoc, 1.20) * flightFade * nearFade;
                        float shimmer = 0.80 + 0.25 * sin(sLoc * 24.0 - actAge * 18.0 + EffectSeed);
                        float core = gaussian(d, wCore);
                        float sheath = gaussian(d, wSheath);
                        float wideGlow = gaussian(d, wBloom) * 0.28;
                        vec3 sCol = mix(SN_VOID_PURP, SN_MAGENTA, smoothstep(0.12, 0.74, sLoc));
                        sCol = mix(sCol, SN_COLD_WHITE, smoothstep(0.78, 1.0, sLoc) * 0.85);
                        float bA = clamp(sheath * 0.24 * tailEnv, 0.0, 0.34);
                        backAlpha = max(backAlpha, bA);
                        light += (SN_COLD_WHITE * core * (1.30 + 1.55 * sLoc)
                                + sCol * sheath * (1.20 + 0.68 * sLoc) * shimmer
                                + mix(SN_VOID_PURP, SN_MAGENTA, 0.45 * sLoc) * wideGlow) * tailEnv;
                    }
                }
            }
            prevP = curP;

            vec3 curSub = spiralArcPos(a, chord, sideU, sideV, archDir, uk, maxBulge, basePhase + 2.15, hDir, turns * 1.18, 0.80);
            vec3 subSeg = curSub - prevSub;
            float subLenSq = dot(subSeg, subSeg);
            if (subLenSq > 0.00001) {
                float sp2 = dot(ray, subSeg);
                float sd2 = max(0.00001, subLenSq - sp2 * sp2);
                float sf2 = clamp((sp2 * dot(ray, prevSub) - dot(subSeg, prevSub)) / sd2, 0.0, 1.0);
                vec3 pt2 = prevSub + subSeg * sf2;
                float along2 = dot(pt2, ray);
                if (along2 > 0.12 && along2 <= sceneT + 0.05) {
                    float d2 = length(pt2 - ray * along2);
                    float sLoc2 = (float(k - 1) + sf2) / 12.0;
                    float pxW2 = clamp(along2 * 0.0014, 0.009, 0.06);
                    float w2 = max(baseW * mix(0.18, 0.55, sLoc2), pxW2);
                    if (d2 < w2 * 5.0) {
                        float nearFade2 = smoothstep(0.12, 1.25, along2);
                        float subEnv = smoothstep(0.04, 0.30, sLoc2) * (1.0 - smoothstep(0.92, 1.0, sLoc2)) * flightFade * nearFade2;
                        light += mix(SN_VOID_PURP, SN_MAGENTA_HI, sLoc2) * (gaussian(d2, w2) * 0.72 + gaussian(d2, w2 * 2.8) * 0.24) * subEnv
                               + SN_COLD_WHITE * gaussian(d2, w2 * 0.42) * 0.55 * subEnv;
                    }
                }
            }
            prevSub = curSub;
        }

        // 前锋极亮冷白×洋红彗星头 + 宽域柔和洋红→虚空紫大气辉光晕
        if (actAge < 1.12) {
            float headLife = smoothstep(0.0, 0.04, actAge) * (1.0 - smoothstep(0.98, 1.10, actAge));
            vec3 headPt = spiralArcPos(a, chord, sideU, sideV, archDir, uHead, maxBulge, basePhase, hDir, turns, 1.0);
            float hAlong = dot(headPt, ray);
            if (hAlong > 0.15 && hAlong <= sceneT + 0.05) {
                float nearH = smoothstep(0.15, 1.35, hAlong);
                float hd = length(headPt - ray * hAlong);
                float hPx = clamp(hAlong * 0.0024, 0.03, 0.18);
                float hPin = gaussian(hd, max(baseW * 1.10, hPx));
                float hMid = gaussian(hd, max(baseW * 3.4, hPx * 2.8));
                float hWide = gaussian(hd, max(baseW * 8.2, hPx * 6.5));
                light += headLife * nearH * (
                    SN_COLD_WHITE * hPin * 3.4
                  + mix(SN_MAGENTA, SN_MAGENTA_HI, 0.45) * hMid * 1.65
                  + SN_VOID_PURP * hWide * 0.62
                );
            }
        }
    }

    // 2. 飞抵超新星核心（u=1, actAge ≈ 1.05s）迸发的柔亮汇入辉光脉冲 + 极淡螺旋余韵丝消散
    if (actAge > 0.92 && actAge < 1.62) {
        float hitAge = actAge - 0.96;
        float hitEnv = smoothstep(0.0, 0.06, hitAge) * pow(1.0 - smoothstep(0.09, 0.60, hitAge), 1.5);
        vec3 endPt = a + chord;
        float eAlong = dot(endPt, ray);
        if (hitEnv > 0.002 && eAlong > 0.25 && eAlong <= sceneT + 0.15) {
            float nearE = smoothstep(0.25, 1.8, eAlong);
            float ed = length(endPt - ray * eAlong);
            float ringR = mix(0.40, 4.2, clamp(hitAge / 0.55, 0.0, 1.0));
            float ring = gaussian(ed - ringR, 0.24) * (1.0 - smoothstep(0.18, 0.55, hitAge));
            float ringGlow = gaussian(ed - ringR, 0.85) * (1.0 - smoothstep(0.18, 0.55, hitAge)) * 0.42;
            float flash = gaussian(ed, mix(1.55, 0.55, clamp(hitAge / 0.45, 0.0, 1.0)));
            float flashWide = gaussian(ed, 3.6) * 0.48;
            light += hitEnv * nearE * (
                SN_COLD_WHITE * (flash * 2.1 + ring * 1.15)
              + SN_MAGENTA * (flash * 1.35 + ring * 1.45 + ringGlow)
              + SN_VOID_PURP * flashWide
            );
        }
    }

    if (actAge > 0.95 && actAge < 2.02) {
        float resEnv = smoothstep(0.95, 1.12, actAge) * pow(1.0 - smoothstep(1.15, 2.00, actAge), 1.6) * 0.26;
        if (resEnv > 0.002) {
            vec3 pPrev = spiralArcPos(a, chord, sideU, sideV, archDir, 0.15, maxBulge, basePhase, hDir, turns, 1.0);
            for (int k = 1; k <= 12; k++) {
                float uk = mix(0.15, 1.0, float(k) / 12.0);
                vec3 pCur = spiralArcPos(a, chord, sideU, sideV, archDir, uk, maxBulge, basePhase, hDir, turns, 1.0);
                vec3 seg = pCur - pPrev;
                float sl2 = dot(seg, seg);
                if (sl2 > 0.00001) {
                    float sp = dot(ray, seg);
                    float sd = max(0.00001, sl2 - sp * sp);
                    float sf = clamp((sp * dot(ray, pPrev) - dot(seg, pPrev)) / sd, 0.0, 1.0);
                    vec3 pt = pPrev + seg * sf;
                    float along = dot(pt, ray);
                    if (along > 0.15 && along <= sceneT + 0.05) {
                        float d = length(pt - ray * along);
                        float wRes = max(baseW * 0.42, clamp(along * 0.0014, 0.01, 0.05));
                        if (d < wRes * 4.5) {
                            float uLoc = mix(0.15, 1.0, (float(k - 1) + sf) / 12.0);
                            float endFade = sin(PI * clamp((uLoc - 0.15) / 0.85, 0.0, 1.0));
                            light += mix(SN_VOID_PURP, SN_MAGENTA, uLoc) * gaussian(d, wRes * 1.25) * resEnv * endFade * smoothstep(0.15, 1.35, along);
                        }
                    }
                }
                pPrev = pCur;
            }
        }
    }

    cloudAlpha = clamp(backAlpha * strength, 0.0, 0.42);
    return light * strength;
}

// 有限世界线段的锐利星流/爆射星芒（100% 保留 nearFade 近镜头保护，补足宽域柔和辉光）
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
    float mask = (1.0 - smoothstep(width * 6.5, width * 9.5, d)) * nearFade;
    if (mask <= 0.0001) return vec3(0.0);
    float w = width * mix(0.55, 1.15, fraction);
    float core = gaussian(d, w * 0.72);
    float halo = gaussian(d, w * 2.8) * 0.34;
    float wideBloom = gaussian(d, w * 6.0) * 0.13;
    vec3 coreCol = mix(tint, SN_COLD_WHITE, clamp(0.45 + 0.52 * fraction * headBoost, 0.0, 0.96));
    return (coreCol * core + tint * halo + SN_VOID_PURP * wideBloom) * strength * mask * (0.45 + 0.55 * fraction);
}

// ============================================================================
// Mode 1：落地爆发（还原上一版重制超新星：单星清脆小爆 / 终焉纯黑奇点瞬缩+双正交无缝旋度撕裂星冕球壳+赤道激波+22 黄金角星芒）
//         100% 保留主代理全部球内/近距防闪烁保护（useOuter ? hit.x : hit.y、camWallFade、coreCamSafe、distFactor、billCamSafe、eqCamSafe）+ 多级柔和辉光！
// ============================================================================
vec3 supernova(vec3 ray, float sceneT) {
    float age = max(0.0, EffectAge);
    float isFinale = smoothstep(14.0, 24.0, EffectRadius);

    if (isFinale < 0.01 && age >= 0.85) return vec3(0.0);
    if (age >= 3.20) return vec3(0.0);

    vec3 light = vec3(0.0);
    float backAlpha = 0.0;
    float scale = max(EffectRadius / 3.6, 0.01);
    vec3 ro = -EffectCenter;

    if (isFinale < 0.5) {
        // A. 单星清脆小爆（EffectRadius ≈ 6 格，0~0.80s 利落收束 + 柔和紫洋红辉光）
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

            float crossEnv = smoothstep(0.0, 0.018, age) * pow(1.0 - smoothstep(0.06, 0.34, age), 1.5) * nearBillFade;
            if (crossEnv > 0.002) {
                float ang = fract(EffectSeed * 0.173) * PI;
                vec2 q = rotate2(ang) * pBill;
                float cLen = EffectRadius * mix(0.25, 0.85, ease);
                float spX = gaussian(q.y, max(0.055 * (1.0 - 0.6 * u), pxW)) * exp(-abs(q.x) / max(cLen * 0.35, 0.1));
                float spY = gaussian(q.x, max(0.042 * (1.0 - 0.6 * u), pxW)) * exp(-abs(q.y) / max(cLen * 0.26, 0.1));
                float coreHit = gaussian(r, max(EffectRadius * 0.09 * (1.0 - 0.55 * u), pxW * 1.5));
                float coreWide = exp(-r / max(EffectRadius * 0.38, 0.2)) * 0.38;
                backAlpha = max(backAlpha, clamp((coreHit * 0.52 + (spX + spY) * 0.25) * crossEnv, 0.0, 0.56));
                light += SN_ABYSS * backAlpha * 0.3
                       + crossEnv * (SN_COLD_WHITE * (coreHit * 3.0 + (spX + spY) * 2.1)
                                   + SN_MAGENTA * ((spX + spY) * 1.2 + coreWide)
                                   + SN_VOID_PURP * coreWide * 0.65);
            }

            float ringEnv = env * nearBillFade;
            if (vis > 0.5 && ringEnv > 0.002) {
                float ringR = EffectRadius * (0.14 + 0.78 * ease);
                float ringW = max(EffectRadius * mix(0.075, 0.022, u), pxW * 1.4);
                float ang = atan(pBill.y, pBill.x);
                float nebMod = texture(NebulaSampler, vec2(ang / TAU * 3.0 + EffectSeed * 0.07, u * 0.9 - age * 0.8)).g;
                float outerRing = gaussian(r - ringR, ringW) * (0.72 + 0.56 * nebMod);
                float ringBloom = gaussian(r - ringR, ringW * 3.6) * 0.42;
                float innerLip = gaussian(r - ringR * 0.88, ringW * 0.65) * 0.62;
                float innerDark = smoothstep(ringR * 0.25, ringR * 0.88, r) * (1.0 - smoothstep(ringR * 0.88, ringR * 1.02, r))
                                * 0.32 * (1.0 - u);
                backAlpha = max(backAlpha, clamp((outerRing * 0.38 + innerDark) * ringEnv, 0.0, 0.48));
                light += SN_ABYSS * innerDark * ringEnv * 0.4
                       + ringEnv * (
                           mix(SN_VOID_PURP, SN_MAGENTA, 0.58 + 0.32 * nebMod) * outerRing * 1.58
                         + SN_COLD_WHITE * gaussian(r - ringR, ringW * 0.34) * (1.0 - 0.55 * u) * 1.45
                         + SN_VOID_PURP * (innerLip * 0.75 + ringBloom)
                       );
            }
        }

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
    // B. 终焉超新星大爆（还原纯黑奇点瞬缩 + 高反差旋度撕裂星冕球壳 + 赤道激波环 + 22 黄金角星芒 + 多级柔和辉光）
    //    100% 保留主代理球内/近距防闪烁保护！
    // ----------------------------------------------------------------------
    mat3 sMat = mat3(seedRotation(vec3(1,0,0), EffectSeed),
                     seedRotation(vec3(0,1,0), EffectSeed),
                     seedRotation(vec3(0,0,1), EffectSeed));

    float camDist = length(EffectCenter);

    // Phase 1（0 ~ 0.22s）：纯黑奇点瞬缩吞光核 + 外扩多级洋红×虚空紫光子环辉光（严格保留 coreCamSafe）
    float alongCenter = dot(EffectCenter, ray);
    if (age < 0.22 && alongCenter > 0.05) {
        float impU = clamp(age / 0.14, 0.0, 1.0);
        float singR = scale * mix(0.88, 0.30, impU * impU);
        float coreCamSafe = smoothstep(singR * 0.95, singR * 2.10, camDist);
        float impEnv = (1.0 - smoothstep(0.11, 0.21, age)) * coreCamSafe;
        vec2 sHit = raySphere(ro, ray, singR * 2.20);
        if (impEnv > 0.002 && sHit.x > 0.05 && sHit.x < sceneT) {
            float perp = length(EffectCenter - ray * alongCenter);
            float blackCore = (1.0 - smoothstep(singR * 0.88, singR * 1.04, perp)) * impEnv;
            float outMask = smoothstep(singR * 0.92, singR * 1.06, perp);
            float photonRim = gaussian(perp - singR, singR * 0.09) * impEnv;
            float photonMid = gaussian(perp - singR * 1.04, singR * 0.28) * outMask * impEnv;
            float photonWide = gaussian(perp - singR * 1.15, singR * 0.72) * outMask * impEnv;
            backAlpha = max(backAlpha, blackCore * 0.96);
            light += SN_ABYSS * blackCore * 0.35
                   + mix(SN_MAGENTA, SN_COLD_WHITE, 0.72) * photonRim * (2.6 + 1.8 * impU)
                   + SN_MAGENTA * photonMid * (1.25 + 0.65 * impU)
                   + SN_VOID_PURP * photonWide * 0.72;
        }
    }

    // 中心穿墙锋利十字爆闪（保留 distFactor / billCamSafe 近距收敛保护，补足柔和辉光）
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
            float rBill = length(pBill);
            float corePin = gaussian(rBill, effSpan * mix(0.075, 0.024, clamp(bAge / 0.35, 0.0, 1.0))) * bEnv;
            float crossBloom = exp(-rBill / max(effSpan * 0.24, 0.3)) * bEnv * 0.48;
            backAlpha = max(backAlpha, clamp(corePin * 0.45, 0.0, 0.50));
            light += SN_COLD_WHITE * (cov * 2.8 + corePin * 2.2)
                   + SN_MAGENTA * (cov * 1.55 + crossBloom * 0.85)
                   + SN_VOID_PURP * crossBloom * 0.65;
        }
    }

    // Phase 2（0.08 ~ 3.05s）：深渊黑内腔衬托的高反差紫×洋红双正交无缝旋度撕裂星冕冲击波球壳 + 外缘大气辉光
    // 100% 保留主代理防闪烁逻辑：useOuter ? hit.x : hit.y、camWallFade 与双正交极轴互补权重采样！
    float expAge = max(age - 0.08, 0.0);
    if (age > 0.08 && age < 3.08) {
        float expand = 1.0 - exp(-expAge * 3.8);
        float shellR = scale * (0.28 + 2.95 * expand + expAge * 0.12);
        float life = smoothstep(0.08, 0.16, age) * (1.0 - smoothstep(2.15, 3.05, age));
        float breakup = smoothstep(1.15, 2.85, age);
        float camMargin = max(scale * 0.45, 3.2);

        // 外部观察时，在球壳外围叠合一层通透柔和的虚空紫×洋红星冕大气辉光外晕（不穿墙、球内平滑退隐）
        if (camDist > shellR + camMargin * 0.5 && alongCenter > 0.0 && life > 0.002) {
            float outGlowFade = smoothstep(shellR + camMargin * 0.5, shellR + camMargin * 1.6, camDist);
            float perpS = length(EffectCenter - ray * alongCenter);
            if (perpS >= shellR * 0.92 && perpS < shellR * 1.38 && alongCenter < sceneT + shellR) {
                float dShell = max(0.0, perpS - shellR) / max(shellR, 0.5);
                float atmMid = exp(-dShell * 11.5);
                float atmWide = exp(-dShell * 4.4) * (1.0 - smoothstep(0.22, 0.38, dShell));
                float gGain = life * outGlowFade * (1.0 - 0.65 * breakup);
                light += gGain * (SN_MAGENTA * atmMid * 0.42 + SN_VOID_PURP * atmWide * 0.45);
            }
        }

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

            // 双正交极轴互补权重球面无缝采样 NebulaSampler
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

            float shellMask = smoothstep(breakup * 0.62, breakup * 0.62 + 0.34, swirl * 0.72 + limb * 0.55);
            float embers = pow(smoothstep(0.55, 0.94, ridge * 0.6 + arcNoise * 0.55), 2.8) * smoothstep(0.65, 1.8, age) * (1.0 - smoothstep(2.4, 3.05, age));

            // 外部观看保留深渊黑内腔高反差；身处球壳内部时不压黑屏幕，仅在远处穹壁展现通透星冕裂纹！
            float effLife = life * camWallFade * (useOuter ? 1.0 : 0.48);
            float cavityDark = useOuter
                    ? ((0.38 + 0.44 * (1.0 - limb * 0.4)) * shellMask * effLife * (1.0 - 0.75 * breakup))
                    : 0.0;
            float coronaRim = pow(limb, 1.15) * (0.48 + 0.98 * ridge) * shellMask;
            float tearFilaments = pow(smoothstep(0.46, 0.92, ridge * 0.62 + arcNoise * 0.48), 2.0) * (0.28 + 0.85 * limb) * shellMask;
            // 星冕亮脊柔和洋红辉光扩散
            float ridgeSoftGlow = smoothstep(0.24, 0.84, ridge * 0.7 + swirl * 0.3) * (0.35 + 0.75 * limb) * shellMask;
            float hotFlash = exp(-expAge * 5.5);

            vec3 shellCol = mix(SN_ABYSS * 1.4, SN_DEEP_PURP, smoothstep(0.18, 0.76, swirl) * (0.5 + 0.5 * limb));
            vec3 coronaCol = mix(SN_VOID_PURP, SN_MAGENTA, smoothstep(0.26, 0.82, ridge + hotFlash * 0.35));
            vec3 arcCol = mix(SN_MAGENTA, SN_COLD_WHITE, clamp(0.32 + 0.55 * hotFlash + 0.35 * limb, 0.0, 0.94));

            float alphaHere = clamp(cavityDark + (coronaRim * 0.30 + tearFilaments * 0.22) * effLife, 0.0, 0.78);
            backAlpha = max(backAlpha, alphaHere);
            light += shellCol * cavityDark * 0.55
                   + (coronaCol * coronaRim * (1.20 + 1.15 * hotFlash)
                    + arcCol * tearFilaments * (0.98 + 1.35 * hotFlash)
                    + mix(SN_VOID_PURP, SN_MAGENTA, 0.55) * ridgeSoftGlow * 0.42
                    + mix(SN_VOID_PURP, SN_MAGENTA_HI, arcNoise) * embers * 1.48) * effLife;
        }

        // 赤道横扫的锋利洋红×冷白激波环 + 宽域柔和紫洋红辉光（100% 保留 eqCamSafe 防近镜头地平线横闪）
        vec3 eqNormal = normalize(vec3(sin(EffectSeed * 1.7) * 0.10, 1.0, cos(EffectSeed * 2.3) * 0.10));
        float denom = dot(ray, eqNormal);
        if (abs(denom) > 0.015) {
            float tEq = dot(EffectCenter, eqNormal) / denom;
            if (tEq > 0.65 && tEq <= sceneT + 0.05) {
                vec3 hitEq = ray * tEq - EffectCenter;
                float rEq = length(hitEq);
                float eqRadius = scale * (0.45 + 3.55 * (1.0 - exp(-expAge * 4.6)) + expAge * 0.24);
                float eqBand = eqRadius - rEq;
                if (eqBand > -scale * 0.65 && eqBand < scale * 1.55) {
                    float eqLife = smoothstep(0.08, 0.15, age) * (1.0 - smoothstep(1.35, 2.65, age));
                    float eqCamSafe = smoothstep(0.65, 3.6, tEq) * smoothstep(0.015, 0.14, abs(denom));
                    vec3 eqU = normalize(cross(eqNormal, abs(eqNormal.x) < 0.8 ? vec3(1,0,0) : vec3(0,0,1)));
                    vec3 eqV = cross(eqNormal, eqU);
                    float eqAng = atan(dot(hitEq, eqV), dot(hitEq, eqU));
                    float eqTex = texture(NebulaSampler, vec2(eqAng / TAU * 4.0 + expAge * 0.15, eqBand / max(scale, 0.1) * 0.65 - expAge * 0.45)).g;
                    float eqFront = gaussian(eqBand, scale * mix(0.11, 0.055, clamp(expAge / 1.8, 0.0, 1.0)));
                    float eqBloom = gaussian(eqBand, scale * 0.34);
                    float eqWake = smoothstep(0.0, scale * 0.08, eqBand) * exp(-max(eqBand, 0.0) / max(scale * 0.44, 0.1)) * (0.45 + 0.75 * eqTex);
                    float eqEdgeFade = 1.0 - smoothstep(0.75, 1.0, abs(denom));
                    float eqGain = eqLife * eqCamSafe * (0.68 + 0.32 * eqEdgeFade);
                    backAlpha = max(backAlpha, clamp((eqFront * 0.36 + eqWake * 0.28) * eqGain, 0.0, 0.48));
                    light += eqGain * (
                        SN_COLD_WHITE * eqFront * (1.85 + 1.15 * exp(-expAge * 4.0))
                      + mix(SN_MAGENTA, SN_VOID_PURP, clamp(eqBand / max(scale * 0.55, 0.1), 0.0, 1.0)) * (eqFront * 1.25 + eqWake * 1.18)
                      + mix(SN_VOID_PURP, SN_MAGENTA, 0.42) * eqBloom * 0.62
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
// Mode 4B：20 tick t² 俯冲坠落期（还原纯黑奇点核 + 3D 抛物面弓形激波 + 三层翻卷虚空烈焰长彗尾 + 多级通透辉光）
// ============================================================================
vec3 fallingNova(vec3 ray, float sceneT) {
    vec3 light = vec3(0.0);
    float backAlpha = 0.0;

    float fp = clamp(FallProgress, 0.0, 1.0);
    float tailLen = length(TailOffset);
    vec3 tailDir = tailLen > 0.01 ? (TailOffset / tailLen) : vec3(0.0, 1.0, 0.0);
    vec3 diveDir = -tailDir;
    vec3 refAxis = abs(tailDir.y) < 0.90 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 sideU = normalize(cross(refAxis, tailDir));
    vec3 sideV = cross(tailDir, sideU);

    float powerBoost = clamp((ChargePower - 1.0) * 0.35 + (RingMultiplier - 1.0) * 0.05, 0.0, 1.0);
    float coreScale = mix(1.0, 1.24, powerBoost);

    // 1. 初段坍缩蓄势（fp 0.00 ~ 0.18）：向纯黑奇点急速内缩 + 十字坍缩闪芒与柔和辉光
    float tBill;
    vec2 pBill;
    bool hasBill = billboard(ray, tBill, pBill);
    if (hasBill && fp < 0.24) {
        float colU = clamp(fp / 0.18, 0.0, 1.0);
        float flashEnv = smoothstep(0.0, 0.035, fp) * pow(1.0 - smoothstep(0.08, 0.23, fp), 1.4);
        float rWorld = length(pBill);
        float pxW = clamp(tBill * 0.0022, 0.04, 0.35);
        float nearSafe = smoothstep(1.2, 4.5, tBill);

        float impR = mix(10.5, 2.0, colU * colU) * coreScale;
        float impRing = gaussian(rWorld - impR, max(0.32 * (1.0 - 0.55 * colU), pxW * 1.4)) * (1.0 - smoothstep(0.14, 0.23, fp));
        float impGlow = gaussian(rWorld - impR, max(1.15 * (1.0 - 0.45 * colU), pxW * 3.5)) * (1.0 - smoothstep(0.14, 0.23, fp)) * 0.42;

        float sLenX = mix(4.5, 16.5, sin(colU * PI * 0.85)) * coreScale;
        float sLenY = sLenX * 0.65;
        float spikeX = gaussian(pBill.y, max(0.14 * (1.0 - 0.55 * colU), pxW)) * exp(-abs(pBill.x) / max(sLenX * 0.36, 0.1));
        float spikeY = gaussian(pBill.x, max(0.10 * (1.0 - 0.55 * colU), pxW)) * exp(-abs(pBill.y) / max(sLenY * 0.36, 0.1));
        float diag45 = (gaussian((pBill.x + pBill.y) * 0.7071, max(0.08, pxW)) * exp(-abs(pBill.x - pBill.y) / max(sLenY * 0.22, 0.1))
                      + gaussian((pBill.x - pBill.y) * 0.7071, max(0.08, pxW)) * exp(-abs(pBill.x + pBill.y) / max(sLenY * 0.22, 0.1)));

        backAlpha = max(backAlpha, clamp((spikeX + spikeY) * 0.32 * flashEnv * nearSafe, 0.0, 0.45));
        light += nearSafe * (
            flashEnv * (
                SN_COLD_WHITE * ((spikeX + spikeY * 0.85) * 3.1)
              + SN_MAGENTA * ((spikeX + spikeY) * 1.48 + diag45 * 1.35)
            )
          + mix(SN_VOID_PURP, SN_MAGENTA_HI, colU) * (impRing * 1.65 + impGlow)
        );
    }

    // 2. 修长撕裂的紫×洋红虚空烈焰长彗尾（先于黑核结算，保证黑核深邃吞光，主脊与烈焰补足柔和大气辉光）
    float singR = 1.45 * coreScale;
    float alongC = dot(EffectCenter, ray);
    float corePerp = alongC > 0.0 ? length(EffectCenter - ray * alongC) : 999.0;
    float outsideCore = smoothstep(singR * 0.78, singR * 1.05, corePerp);

    float tailVis = smoothstep(0.04, 0.20, fp) * smoothstep(0.20, 2.2, tailLen);
    if (tailVis > 0.002 && tailLen > 0.05) {
        float parallel = dot(ray, TailOffset);
        float lengthSq = tailLen * tailLen;
        float denom = max(0.0001, lengthSq - parallel * parallel);
        float s = clamp((parallel * dot(ray, EffectCenter) - dot(TailOffset, EffectCenter)) / denom, 0.0, 1.0);
        vec3 axisPt = EffectCenter + TailOffset * s;
        float along = dot(axisPt, ray);
        if (along > 0.15 && along <= sceneT + 0.15) {
            float nearT = smoothstep(0.15, 1.6, along);
            vec3 latVec = ray * along - axisPt;
            float dist = length(latVec);
            float worldS = s * tailLen;
            vec3 perpScreen = cross(ray, tailDir);
            float perpLen = length(perpScreen);
            float latSigned = perpLen > 0.001 ? dot(latVec, perpScreen / perpLen) : dot(latVec, sideU);

            float headJoin = smoothstep(0.0, 0.04, s);
            float endDissolve = (1.0 - smoothstep(0.50, 0.98, s)) * pow(max(0.0, 1.0 - s), 0.55);
            float tailEnv = endDissolve * tailVis * nearT;

            float plumeBaseR = mix(2.75, 0.62, pow(s, 0.68)) * coreScale;
            if (dist < plumeBaseR * 2.6 && tailEnv > 0.002) {
                vec2 fUv1 = vec2(latSigned / max(plumeBaseR * 1.35, 0.2) * 0.52 + 0.5,
                                 worldS * 0.090 - EffectAge * 3.8 + EffectSeed * 0.07);
                vec4 n1 = texture(NebulaSampler, fUv1);
                vec2 flowWarp = (n1.ba - 0.5) * vec2(0.36, 0.26) * (0.45 + 0.55 * s);
                vec2 fUv2 = vec2(latSigned / max(plumeBaseR * 0.95, 0.2) * 0.78 + 0.25,
                                 worldS * 0.180 - EffectAge * 6.4) + flowWarp;
                vec4 n2 = texture(NebulaSampler, fUv2);

                float edgeWarp = (n1.r - 0.42) * 0.72 + (n2.g - 0.45) * 0.52;
                float radialN = dist / max(plumeBaseR * (0.85 + 0.55 * edgeWarp), 0.18);

                float erodeCut = mix(0.10, 0.48, pow(s, 0.82)) + radialN * 0.48;
                float fireField = n1.r * 0.64 + n2.g * 0.58 + n2.a * 0.24 + (1.0 - clamp(radialN, 0.0, 1.0)) * 0.26 * (1.0 - 0.65 * s);
                float flameBody = smoothstep(erodeCut, erodeCut + 0.28, fireField) * (1.0 - smoothstep(0.88, 1.48, radialN));
                float flameCore = smoothstep(erodeCut + 0.10, erodeCut + 0.36, n2.g * 0.68 + n1.r * 0.48 + (1.0 - clamp(radialN, 0.0, 1.0)) * 0.22)
                                * (1.0 - smoothstep(0.42, 1.05, radialN)) * (1.0 - 0.48 * s);
                // 宽域柔和虚空紫大气辉光包络，让长彗尾散发自然光晕
                float tailAtmBloom = exp(-dist * dist / max(plumeBaseR * plumeBaseR * 2.4, 0.25)) * 0.42 * (1.0 - 0.4 * s);

                float flameBack = clamp(flameBody * (0.64 - 0.28 * s) * tailEnv, 0.0, 0.66);
                backAlpha = max(backAlpha, flameBack);

                vec3 flameCol = mix(SN_DEEP_PURP, SN_VOID_PURP, smoothstep(0.05, 0.52, flameBody + (1.0 - s) * 0.32));
                flameCol = mix(flameCol, SN_MAGENTA, smoothstep(0.22, 0.78, flameCore + (1.0 - s) * 0.24));
                flameCol = mix(flameCol, SN_MAGENTA_HI, smoothstep(0.65, 0.95, flameCore) * (1.0 - 0.45 * s));
                light += (SN_ABYSS * flameBack * 0.32
                        + (flameCol * flameBody * 1.65 + SN_COLD_WHITE * pow(flameCore, 2.2) * (1.0 - s) * 0.88
                         + mix(SN_VOID_PURP, SN_MAGENTA, 0.38 * (1.0 - s)) * tailAtmBloom) * tailEnv) * outsideCore;

                // 层 A（内层）：紧绷刺目的冷白→洋红高能等离子主脊 + 柔和辉光
                float spineOffset = (n1.b - 0.5) * 0.24 * coreScale * smoothstep(0.0, 0.30, s);
                float spineDist = abs(latSigned - spineOffset);
                float spineW = mix(0.46, 0.075, pow(s, 0.68)) * coreScale;
                float spineCore = gaussian(spineDist, spineW * 0.38) * gaussian(dist, spineW * 0.95) * (1.0 - smoothstep(0.42, 0.88, s));
                float spineGlow = gaussian(dist, spineW * 1.25) * pow(max(0.0, 1.0 - s), 1.05);
                float spineWide = gaussian(dist, spineW * 3.1) * pow(max(0.0, 1.0 - s), 1.0) * 0.42;
                vec3 spineCol = mix(SN_COLD_WHITE, SN_MAGENTA, smoothstep(0.10, 0.52, s));
                spineCol = mix(spineCol, SN_VOID_PURP, smoothstep(0.50, 0.92, s));
                light += (SN_COLD_WHITE * spineCore * 2.20 + spineCol * spineGlow * 1.18 + SN_MAGENTA * spineWide * 0.65)
                       * tailVis * nearT * (0.35 + 0.65 * headJoin) * outsideCore;
            }

            // 层 C（外层）：两股高速反向螺旋交织的紫白滑流细丝
            if (tailEnv > 0.005) {
                float helixR = plumeBaseR * (0.82 + 0.18 * sin(s * 8.0 - EffectAge * 4.0));
                float hFade = smoothstep(0.03, 0.14, s) * endDissolve * tailVis * nearT;
                for (int hi = 0; hi < 2; hi++) {
                    float dirSign = hi == 0 ? 1.0 : -1.0;
                    float hAng = dirSign * (worldS * 0.58 - EffectAge * 11.5) + float(hi) * PI + EffectSeed * 0.37;
                    vec3 hPt = axisPt + (sideU * cos(hAng) + sideV * sin(hAng)) * helixR;
                    float hAlong = dot(hPt, ray);
                    if (hAlong > 0.15 && hAlong <= sceneT + 0.15) {
                        float hd = length(hPt - ray * hAlong);
                        float hCore = gaussian(hd, max(0.055 * coreScale, hAlong * 0.0018));
                        float hGlow = gaussian(hd, max(0.22 * coreScale, hAlong * 0.0050));
                        vec3 hTint = hi == 0 ? SN_MAGENTA : SN_VOID_PURP;
                        light += (SN_COLD_WHITE * hCore * 1.48 + mix(hTint, SN_MAGENTA_HI, 0.45) * hGlow * 0.92) * hFade * outsideCore;
                    }
                }
            }
        }
    }

    // 3. 坠落正前方冷白×洋红「弓形破空激波锋面（Bow Shock）」+ 锋面外侧柔光辉光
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
                if (th <= 0.20 || th > sceneT + 0.05) continue;
                float nearB = smoothstep(0.20, 1.8, th);
                vec3 hp = roLoc + rdLoc * th;
                float zSpan = z0 + 3.4 * coreScale;
                float sBow = (z0 - hp.z) / max(zSpan, 0.1);
                if (sBow < 0.0 || sBow > 1.0) continue;
                vec3 pNorm = normalize(vec3(2.0 * kCurv * hp.x, 2.0 * kCurv * hp.y, 1.0));
                float fresnel = pow(1.0 - abs(dot(pNorm, rdLoc)), 1.60);
                float phi = atan(hp.y, hp.x);
                vec4 bNeb = texture(NebulaSampler, vec2(phi / TAU * 3.0 + EffectSeed * 0.07, sBow * 1.45 - EffectAge * 3.8));
                float nose = 1.0 - smoothstep(0.0, 0.34, sBow);
                float skirtTear = smoothstep(0.18 + sBow * 0.50, 0.45 + sBow * 0.42, bNeb.g * 0.65 + bNeb.r * 0.45 + nose * 0.58);
                float shockFade = (1.0 - smoothstep(0.55, 1.0, sBow)) * diveEnergy * nearB;
                float shockWeight = (0.16 + 1.28 * fresnel + 0.30 * nose * fresnel) * skirtTear * shockFade * (0.28 + 0.72 * outsideCore);
                vec3 bowCol = mix(SN_VOID_PURP, SN_MAGENTA, clamp(0.45 + 0.55 * (1.0 - sBow) + 0.3 * bNeb.g, 0.0, 1.0));
                bowCol = mix(bowCol, SN_COLD_WHITE, clamp(nose * 0.75 + fresnel * 0.58 * (1.0 - sBow * 0.65), 0.0, 0.96));
                backAlpha = max(backAlpha, clamp(shockWeight * 0.30, 0.0, 0.42));
                light += bowCol * shockWeight * 1.62
                       + mix(SN_VOID_PURP, SN_MAGENTA, 0.45) * pow(fresnel, 0.85) * shockFade * 0.38 * outsideCore;
            }
        }
    }

    // 4. 坠落星核本体（纯黑吞光奇点内芯 + 炽烈洋红冷白火环 + 外扩多级大气辉光）
    float fireR = 2.65 * coreScale;
    vec2 coreHit = raySphere(-EffectCenter, ray, fireR * 1.85);
    if (coreHit.y > 0.0 && max(0.0, coreHit.x) <= sceneT + 0.05 && alongC > 0.15) {
        float tNear = max(0.15, coreHit.x);
        float nearStar = smoothstep(0.15, 2.2, alongC);
        float blackCore = 1.0 - smoothstep(singR * 0.84, singR * 1.02, corePerp);
        vec3 hitN = normalize(ray * tNear - EffectCenter);
        vec2 cUv = vec2(atan(dot(hitN, sideV), dot(hitN, sideU)) / TAU + 0.5,
                        dot(hitN, tailDir) * 0.65 - EffectAge * 1.8);
        vec4 cNeb = texture(NebulaSampler, cUv * 2.0);
        float rimFire = gaussian(corePerp - singR * 1.04, singR * 0.25) * (0.78 + 0.48 * cNeb.g);
        float outerCorona = gaussian(corePerp - singR * 1.32, singR * 0.58) * (0.55 + 0.65 * cNeb.r);
        float wideBloom = exp(-max(corePerp - singR, 0.0) / max(singR * 1.15, 0.3)) * outsideCore * 0.55;

        // 纯黑奇点强压内部亮光，绝不洗灰黑眼
        light *= mix(1.0, 0.12, blackCore);
        backAlpha = max(backAlpha, clamp((blackCore * 0.96 + outerCorona * 0.38) * nearStar, 0.0, 0.96));
        light += nearStar * (
            SN_ABYSS * blackCore * 0.25
          + SN_COLD_WHITE * gaussian(corePerp - singR * 1.01, singR * 0.088) * 3.05
          + mix(SN_MAGENTA, SN_COLD_WHITE, 0.42 * cNeb.g) * rimFire * 2.40
          + mix(SN_VOID_PURP, SN_MAGENTA, 0.52) * outerCorona * 1.42
          + SN_VOID_PURP * wideBloom
        );
    }

    if (hasBill) {
        float pxW = clamp(tBill * 0.0022, 0.035, 0.32);
        float nearFlare = smoothstep(1.2, 4.5, tBill);
        float vis = (tBill <= sceneT + 0.05 ? 1.0 : 0.45) * nearFlare;
        float flareScale = coreScale * (0.78 + 0.32 * fp);
        float sX = gaussian(pBill.y, max(0.08 * flareScale, pxW)) * exp(-abs(pBill.x) / (4.4 * flareScale));
        float sY = gaussian(pBill.x, max(0.06 * flareScale, pxW)) * exp(-abs(pBill.y) / (3.0 * flareScale));
        light += vis * outsideCore * (SN_COLD_WHITE * (sX + sY * 0.8) * 1.50 + SN_MAGENTA * (sX + sY) * 0.92);
    }

    cloudAlpha = clamp(backAlpha * LifeOpacity, 0.0, 0.96);
    return light * LifeOpacity;
}

// ============================================================================
// Mode 4A：高空超新星汇聚期（还原纯黑事件视界奇点核 + 多级辉光光子环 + 向心旋涡暗流 + 清晰 HUD 读数环
//          + 重点精修：12 对丝滑贝塞尔璀璨汇聚星核粒子头/尾 + 28 枚螺旋向心星尘微粒 + 抵核光子环吸积脉冲！）
// ============================================================================
vec3 chargingNova(vec3 ray, float sceneT) {
    if (ChargeRemaining <= 0.0) {
        return fallingNova(ray, sceneT);
    }

    vec2 bound = raySphere(-EffectCenter, ray, EffectRadius * 1.32);
    if (bound.y <= 0.0) return vec3(0.0);

    float t;
    vec2 p;
    float scale = max(EffectRadius / 3.6, 0.01);
    vec3 light = vec3(0.0);
    float backAlpha = 0.0;

    // 计算当前帧来自最近 12 对向心星流抵达奇点光子环的真实吸积脉冲强度（每 0.28s 抵达一对）
    float newest = floor(max(EffectAge, 0.0) / 0.28);
    float arrivePulseSum = 0.0;
    for (int i = 0; i < 6; i++) {
        float id = newest - float(i);
        if (id < 0.0) break;
        float pSeed = EffectSeed + id * 13.73;
        float birth = id * 0.28 + hash11(pSeed + 1.0) * 0.20;
        float travel = 1.15 + hash11(pSeed + 2.0) * 1.6;
        float hitDelta = EffectAge - (birth + travel);
        if (hitDelta > -0.14 && hitDelta < 0.36) {
            arrivePulseSum += exp(-hitDelta * hitDelta / (hitDelta < 0.0 ? 0.006 : 0.028));
        }
    }
    float accretionKick = min(arrivePulseSum, 1.35);

    // 用于防止三维汇聚粒子洗灰纯黑事件视界的标志（在 billboard 结算黑核后再叠加前/外粒子）
    float blackEventMask = 0.0;
    float selBoost = Selected != 0 ? 1.0 : 0.0;
    float chargeNorm = clamp((ChargePower - 1.0) * 0.45 + (RingMultiplier - 1.0) * 0.055, 0.0, 1.0);
    float coreR = mix(0.19, 0.25, chargeNorm);

    if (billboard(ray, t, p)) {
        p /= max(EffectRadius / 4.0, 0.01);
        float r = length(p);
        float ang = atan(p.y, p.x);

        // --------------------------------------------------------------
        // 1. 外围向心旋转吸入的紫/洋红流体星云暗流（在 HUD 环 r=0.86 前干净隐去不糊数字）
        // --------------------------------------------------------------
        if (r > coreR * 0.82 && r < NOVA_CORE_RING_RADIUS * 0.88) {
            float logR = log(max(r, 0.05));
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
                   + vortCol * (streamMass * 0.38 + streamFil * 0.92) * vortMask * (0.85 + 0.55 * chargeNorm);
        }

        // --------------------------------------------------------------
        // 2. 纯黑事件视界奇点核 + 三层通透光学辉光光子环 + 吸积脉冲 + 不对称引力星芒
        // --------------------------------------------------------------
        blackEventMask = 1.0 - smoothstep(coreR * 0.86, coreR * 1.03, r);
        float outOfHole = smoothstep(coreR * 0.95, coreR * 1.12, r);
        float innerSwirl = texture(NebulaSampler, vec2(ang / TAU * 2.0 - EffectAge * 0.25, r * 3.5 + EffectAge * 0.4)).r;
        backAlpha = max(backAlpha, blackEventMask * 0.96);
        light += (SN_ABYSS * 0.35 + SN_DEEP_PURP * 0.05 * innerSwirl) * blackEventMask;

        // 紧致亮芯 + 中层洋红柔光 + 宽域虚空紫日冕大气辉光（严格位于纯黑奇点外缘，绝不把黑核洗灰！）
        float dr = r - coreR;
        float pFlicker = 0.84 + 0.32 * texture(NebulaSampler, vec2(ang / TAU * 3.0 + EffectAge * 0.35, EffectAge * 0.22)).g;
        float gain = (1.0 + 0.52 * chargeNorm) * (1.0 + 0.34 * selBoost) * (1.0 + 0.32 * accretionKick);
        float photonCore = gaussian(dr, mix(0.015, 0.021, selBoost)) * pFlicker;
        float photonMid = exp(-max(dr, 0.0) * 14.5) * outOfHole * (0.78 + 0.35 * pFlicker);
        float photonWide = exp(-max(dr, 0.0) * 5.2) * outOfHole * (1.0 - smoothstep(0.54, 0.82, r));

        light += gain * (
            SN_COLD_WHITE * photonCore * (2.65 + 0.65 * accretionKick)
          + mix(SN_MAGENTA, SN_MAGENTA_HI, 0.48) * (photonCore * 1.15 + photonMid * (1.18 + 0.42 * accretionKick))
          + SN_VOID_PURP * (photonMid * 0.45 + photonWide * 0.56)
        );

        // 不对称修长引力星芒（收束在 HUD 内圈 r < 0.78 且严格避让纯黑事件视界）
        float fAng = sin(EffectAge * 0.25 + EffectSeed) * 0.08;
        vec2 fq = rotate2(fAng) * p;
        vec2 fq45 = vec2(fq.x + fq.y, fq.y - fq.x) * 0.70710678;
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
        // 3. 28 枚外围向心螺旋吸入的闪烁紫/洋红/冷白星尘微粒（Stardust Motes）
        //    烘托漫天星屑被奇点引力源源不断抽吸的丰富粒子层次，接近光子环时拉长提亮并瞬间汇入！
        // --------------------------------------------------------------
        if (r > coreR * 0.96 && r < 1.48) {
            for (int mi = 0; mi < 28; mi++) {
                float fm = float(mi);
                float ms = EffectSeed * 0.37 + fm * 7.13;
                float speed = mix(0.26, 0.56, hash11(ms + 1.1));
                float mAge = fract(EffectAge * speed + hash11(ms + 2.3));
                float outerR = mix(0.88, 1.42, hash11(ms + 3.7));
                float rMote = mix(outerR, coreR * 1.02, pow(mAge, 1.55));
                // 跳过径向距离明显过远的微粒，大幅降低无谓三角运算
                if (abs(r - rMote) > 0.14) continue;
                float mDir = (mi & 1) == 0 ? 1.0 : -1.0;
                float mAng = hash11(ms + 4.9) * TAU + mDir * (pow(mAge, 1.25) * 2.35 + EffectAge * 0.12);
                vec2 mPos = vec2(cos(mAng), sin(mAng)) * rMote;
                vec2 delta = p - mPos;
                float dist2 = dot(delta, delta);
                if (dist2 > 0.022) continue;

                // 沿向心吸入切线方向微微拉长，越靠近奇点速度感越强
                vec2 tangDir = normalize(vec2(-sin(mAng) * mDir * 0.65 - cos(mAng) * 0.76,
                                               cos(mAng) * mDir * 0.65 - sin(mAng) * 0.76));
                vec2 perpDir = vec2(-tangDir.y, tangDir.x);
                float stretch = mix(1.0, 2.8, pow(mAge, 1.4));
                float dl = dot(delta, tangDir) / stretch;
                float dp = dot(delta, perpDir);
                float dEll = sqrt(dl * dl + dp * dp);

                float mLife = smoothstep(0.0, 0.16, mAge) * (1.0 - smoothstep(0.88, 1.0, mAge));
                float twinkle = 0.72 + 0.28 * sin(EffectAge * (6.0 + hash11(ms + 6.1) * 7.0) + fm * 3.1);
                float mSize = mix(0.008, 0.016, hash11(ms + 7.4)) * (0.85 + 0.45 * mAge);
                float mCore = gaussian(dEll, mSize);
                float mHalo = gaussian(dEll, mSize * 3.2) * 0.62;
                float mWide = gaussian(dEll, mSize * 6.8) * 0.22;
                // 压低落在 HUD 数字附近的微粒亮度，绝不干扰数字读数
                float hudQuiet = 1.0 - 0.55 * gaussian(r - NOVA_CORE_RING_RADIUS, 0.085);
                vec3 mCol = mix(SN_VOID_PURP, SN_MAGENTA, hash11(ms + 8.3));
                mCol = mix(mCol, SN_MAGENTA_HI, mAge * 0.45);
                light += outOfHole * mLife * twinkle * hudQuiet * (0.85 + 0.45 * chargeNorm) * (
                    SN_COLD_WHITE * mCore * (1.65 + 1.15 * mAge)
                  + mCol * mHalo * 1.15
                  + SN_VOID_PURP * mWide
                );
            }
        }

        // --------------------------------------------------------------
        // 4. 100% 保留世界空间 HUD 读数环布局 + 轻盈通透的微辉光（数字清晰锐利绝不发糊）
        // --------------------------------------------------------------
        if (t <= sceneT + 0.025 || OwnerMarker != 0) {
            float ringScale = NOVA_CORE_RING_RADIUS / NOVA_READOUT_LAYOUT_RADIUS;
            float ringCore = gaussian(r - NOVA_CORE_RING_RADIUS, (Selected != 0 ? 0.024 : 0.019) * ringScale);
            float ringGlow = gaussian(r - NOVA_CORE_RING_RADIUS, 0.056 * ringScale);
            float ringWide = gaussian(r - NOVA_CORE_RING_RADIUS, 0.145 * ringScale);
            float ringAngle = mod(atan(p.x, p.y) + TAU, TAU) / TAU;
            float progress = clamp(1.0 - ChargeRemaining / max(ChargeDuration, 0.001), 0.0, 1.0);
            float remaining = step(progress, ringAngle);
            float gap = max((1.0 - smoothstep(0.55 * ringScale, 0.75 * ringScale, abs(p.x)))
                                    * smoothstep(2.25 * ringScale, 2.38 * ringScale, abs(p.y)),
                            (1.0 - smoothstep(0.25 * ringScale, 0.50 * ringScale, abs(p.y)))
                                    * smoothstep(2.15 * ringScale, 2.30 * ringScale, abs(p.x)));
            ringCore *= 1.0 - gap;
            ringGlow *= 1.0 - gap;
            ringWide *= 1.0 - gap;

            float selMul = Selected != 0 ? 1.42 : 1.0;
            float tickMarks = pow(max(0.0, cos(ringAngle * TAU * 20.0)), 22.0) * (1.0 - gap);
            float ticks = gaussian(r - NOVA_CORE_RING_RADIUS * 1.055, 0.028 * ringScale) * tickMarks;

            float hudRingBack = clamp((ringGlow * 0.34 + ticks * 0.28) * (0.65 + 0.35 * remaining), 0.0, 0.44);
            backAlpha = max(backAlpha, hudRingBack);

            vec3 elapsedCol = SN_DEEP_PURP * 0.75;
            vec3 remainCol = mix(SN_VOID_PURP, SN_MAGENTA, 0.65 + 0.25 * selBoost);
            light += SN_ABYSS * hudRingBack * 0.35
                   + mix(elapsedCol, remainCol, remaining) * (ringCore * 1.28 + ringGlow * 0.62) * selMul
                   + mix(SN_VOID_PURP, SN_MAGENTA, 0.50) * ringWide * remaining * (0.24 + 0.16 * selBoost)
                   + SN_COLD_WHITE * ringCore * remaining * (0.68 + 0.55 * selBoost)
                   + mix(SN_VOID_PURP, SN_MAGENTA_HI, remaining) * ticks * (0.50 + 0.32 * selBoost);

            vec2 readoutP = p / ringScale;
            float digits = ringReadoutStyled(readoutP, 0.072, 0.112);
            float digitHalo = ringReadoutStyled(readoutP, 0.155, 0.255);
            if (digitHalo > 0.002) {
                float txtBack = clamp(digitHalo * 0.64, 0.0, 0.68);
                backAlpha = max(backAlpha, txtBack);
                light += SN_ABYSS * txtBack * 0.35
                       + mix(SN_VOID_PURP, SN_MAGENTA, 0.35) * digitHalo * (0.30 + 0.12 * selBoost)
                       + SN_COLD_WHITE * digits * (2.30 + 0.35 * selBoost);
            }
        }
    }

    // ------------------------------------------------------------------
    // 5. 重点精修：12 对三维贝塞尔向心汇聚星流（10 段丝滑弯尾 + 璀璨发光星核粒子头/微十字星闪/三层辉光晕）
    // ------------------------------------------------------------------
    float limit = OwnerMarker != 0 ? 100000.0 : sceneT;
    float allowOutsideBlack = 1.0 - blackEventMask * 0.88;
    for (int i = 0; i < 12; i++) {
        float id = newest - float(i);
        if (id < 0.0) break;
        float particleSeed = EffectSeed + id * 13.73;
        float birth = id * 0.28 + hash11(particleSeed + 1.0) * 0.20;
        float travel = 1.15 + hash11(particleSeed + 2.0) * 1.6;
        float elapsed = EffectAge - birth;
        if (elapsed < 0.0 || elapsed >= travel) continue;
        float uRaw = elapsed / travel;
        float u = uRaw * uRaw; // 接近奇点时加速吸入并增亮拉长
        float streamFade = smoothstep(0.0, 0.10, uRaw) * (1.0 - smoothstep(0.94, 1.0, uRaw));
        float accelBoost = 0.85 + 0.75 * u;

        vec3 a, b, c, d;
        randomParticlePath(particleSeed, a, b, c, d);
        vec3 tint = streamColor(floor(hash11(particleSeed + 9.0) * 7.0));
        float span = mix(0.14, 0.25, u);

        for (int member = 0; member < 2; member++) {
            float side = member == 0 ? 1.0 : -1.0;
            vec3 headPos = EffectCenter + bezier(a, b, c, d, u) * (scale * side);
            vec3 tailPos = EffectCenter + bezier(a, b, c, d, max(0.0, u - span)) * (scale * side);
            vec3 middle = (headPos + tailPos) * 0.5;
            vec2 trailHit = raySphere(-middle, ray, length(headPos - tailPos) * 0.5 + scale * 0.55);
            if (trailHit.y <= 0.0 || max(0.0, trailHit.x) >= limit) continue;

            // (A) 连续最小距离场单次着色弯曲流光尾（根除逐段累加端帽与分段粗细跳变导致的「竹节状/串珠状」伪影！）
            vec3 prevPt = tailPos;
            float bestDistSq = 1.0e9;
            float bestS = 0.0;
            float bestAlong = -1.0;
            for (int k = 1; k <= 10; k++) {
                float fk = float(k) / 10.0;
                float uCur = mix(max(0.0, u - span), u, fk);
                vec3 curPt = EffectCenter + bezier(a, b, c, d, uCur) * (scale * side);
                vec3 seg = curPt - prevPt;
                float segLenSq = dot(seg, seg);
                if (segLenSq > 0.000001) {
                    float sp = dot(ray, seg);
                    float sd = max(0.000001, segLenSq - sp * sp);
                    float sf = clamp((sp * dot(ray, prevPt) - dot(seg, prevPt)) / sd, 0.0, 1.0);
                    vec3 pt = prevPt + seg * sf;
                    float al = dot(pt, ray);
                    if (al > 0.12 && al <= limit + 0.025) {
                        vec3 diff = ray * al - pt;
                        float dSq = dot(diff, diff);
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            bestAlong = al;
                            bestS = (float(k - 1) + sf) / 10.0;
                        }
                    }
                }
                prevPt = curPt;
            }
            if (bestAlong > 0.12) {
                float dCurve = sqrt(bestDistSq);
                float tailW = scale * mix(0.0045, 0.022, pow(bestS, 0.80));
                if (dCurve < tailW * 7.5) {
                    float nearT = smoothstep(0.12, 1.35, bestAlong);
                    // 全局连续参数 bestS: 0(尾尖平滑归零) -> 1(紧接粒子亮头)，全段单次平滑衰减、零竹节断层
                    float envS = smoothstep(0.0, 0.18, bestS) * pow(bestS, 1.15) * nearT;
                    float maskT = 1.0 - smoothstep(tailW * 5.0, tailW * 7.5, dCurve);
                    float tCore = gaussian(dCurve, tailW * 0.68);
                    float tMid  = gaussian(dCurve, tailW * 2.15) * 0.42;
                    float tWide = gaussian(dCurve, tailW * 4.80) * 0.14;
                    vec3 segTint = mix(SN_VOID_PURP, tint, smoothstep(0.05, 0.85, bestS));
                    vec3 coreCol = mix(segTint, SN_COLD_WHITE, smoothstep(0.45, 1.0, bestS) * 0.92);
                    light += allowOutsideBlack * streamFade * accelBoost * envS * maskT * (
                        coreCol * tCore * 1.42
                      + mix(segTint, SN_MAGENTA_HI, 0.38 * bestS) * tMid * 1.25
                      + SN_VOID_PURP * tWide
                    );
                }
            }

            // (B) 前端璀璨发光的汇聚星核粒子头（冷白星芯 + 精致十字微星闪 + 三层洋红/虚空紫柔光辉光晕，近距按视角限幅杜绝贴脸巨型光斑）
            float hAlong = dot(headPos, ray);
            if (hAlong > 0.20 && hAlong <= limit + 0.05) {
                float nearH = smoothstep(0.20, 1.6, hAlong);
                vec3 hDelta = ray * hAlong - headPos;
                float hd = length(hDelta);
                float headR = min(scale * mix(0.021, 0.035, u), hAlong * 0.026);
                if (hd < headR * 8.5) {
                    vec2 hp2 = vec2(dot(hDelta, IViewRotMat[0]), dot(hDelta, IViewRotMat[1]));
                    float spX = gaussian(hp2.y, headR * 0.22) * exp(-abs(hp2.x) / max(headR * 2.2, 0.01));
                    float spY = gaussian(hp2.x, headR * 0.22) * exp(-abs(hp2.y) / max(headR * 2.2, 0.01));
                    float hPin = gaussian(hd, headR * 0.62);
                    float hMid = gaussian(hd, headR * 2.3);
                    float hWide = gaussian(hd, headR * 5.6);
                    light += allowOutsideBlack * streamFade * nearH * accelBoost * (
                        SN_COLD_WHITE * (hPin * 3.1 + (spX + spY) * 1.40)
                      + mix(tint, SN_MAGENTA_HI, 0.50) * (hMid * 1.35 + (spX + spY) * 0.72)
                      + SN_VOID_PURP * hWide * 0.44
                    );
                }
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

    // 软色调映射保留宽域紫洋红辉光饱和度，绝不局部叠爆成死白块
    emission = 1.0 - exp(-max(emission, vec3(0.0)) * 0.96);
    if (max(emission.r, max(emission.g, emission.b)) < 0.0001 && cloudAlpha < 0.0001) discard;
    fragColor = vec4(emission, clamp(cloudAlpha, 0.0, 0.98));
}
