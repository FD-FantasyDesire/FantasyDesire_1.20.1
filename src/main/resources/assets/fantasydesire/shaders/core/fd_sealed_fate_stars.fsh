#version 150

uniform int Mode;
uniform float Dissolve;

#moj_import <fantasydesire:fd_sealed_fate_common.glsl>

in vec2 vLocalMetric;
flat in float vTrailLen;
flat in float vHeadSize;
flat in float vAlpha;
flat in float vColorMix;
flat in float vSeedVal;
flat in vec3 vStreamParams;

out vec4 fragColor;

void main() {
    if (vAlpha <= 0.002) {
        discard;
    }

    vec3 baseTint = (vColorMix < 0.45) ? SF_GOLD : ((vColorMix < 0.86) ? SF_CYAN : SF_WHITE);

    if (Mode == 0) {
        // 四芒寒星头（位于 vLocalMetric = (0, 0)，单位为世界格）
        vec2 hp = vLocalMetric / max(vHeadSize, 0.02);
        vec2 ahp = abs(hp);
        float dist = length(hp);

        float crossArmX = exp(-ahp.y * 9.5) * exp(-ahp.x * 2.1);
        float crossArmY = exp(-ahp.x * 9.5) * exp(-ahp.y * 1.9);
        float diamondCore = 1.0 - smoothstep(0.06, 0.34, ahp.x + ahp.y);
        float softHalo = exp(-dist * 3.4) * 0.38;
        float starHead = clamp(crossArmX + crossArmY + diamondCore * 1.35 + softHalo, 0.0, 2.4)
                       * (1.0 - smoothstep(0.82, 1.32, max(ahp.x, ahp.y)));

        // 严格垂直向下的细长流光拖尾：vLocalMetric.y ∈ [-vTrailLen, 0]
        float trailShape = 0.0;
        if (vLocalMetric.y <= 0.04 && vTrailLen > 0.04) {
            float along = clamp(-vLocalMetric.y / vTrailLen, 0.0, 1.0);
            float halfWidth = mix(vHeadSize * 0.24, 0.004, pow(along, 0.65));
            float xNorm = abs(vLocalMetric.x) / max(halfWidth, 0.002);
            float coreLine = 1.0 - smoothstep(0.15, 1.0, xNorm);
            float outerSheath = exp(-abs(vLocalMetric.x) / max(halfWidth * 2.2, 0.008)) * 0.35;
            float tailFade = pow(1.0 - along, 1.65) * smoothstep(-0.04, 0.02, -vLocalMetric.y);
            trailShape = (coreLine * 0.95 + outerSheath) * tailFade;
        }

        float intensity = (starHead + trailShape) * vAlpha;
        if (intensity <= 0.003) {
            discard;
        }

        vec3 col = baseTint * (trailShape * 0.95 + softHalo * vAlpha)
                 + mix(baseTint, SF_WHITE, 0.68) * (starHead * vAlpha);
        fragColor = vec4(col, 1.0);
    } else if (Mode == 2) {
        // Mode 2：范围内随机生成的三维世界固定「45°斜升 + 随机整数时间刻度后 90°垂直转向」弯折能量线条
        const float INV_SQRT2 = 0.70710678;
        float tau = vStreamParams.x;
        float stepLen = vStreamParams.y;
        float cycSeed = vStreamParams.z;
        float tailSpan = vTrailLen;
        float startY = vHeadSize;

        float aa = clamp((fwidth(vLocalMetric.x) + fwidth(vLocalMetric.y)) * 0.55, 0.006, 0.065);
        float startU = (sfHash11(cycSeed + 19.7) - 0.5) * 0.55;
        vec2 cur = vec2(startU, startY);
        float firstSign = (sfHash11(cycSeed + 41.3) < 0.5) ? 1.0 : -1.0;

        float accTicks = 0.0;
        float bestCore = 0.0;
        float bestGlow = 0.0;
        float cornerSpark = 0.0;

        for (int seg = 0; seg < 9; seg++) {
            if (tau <= accTicks) {
                break;
            }
            float segHash = sfHash21(vec2(float(seg) * 7.3 + vSeedVal * 29.0, cycSeed));
            // 持续随机整数 {1, 2, 3} 个单位时间刻度后执行 90° 直角转向
            float durTicks = 1.0 + floor(segHash * 3.0);
            float segEndTick = accTicks + durTicks;

            float dirSign = (seg % 2 == 0) ? firstSign : -firstSign;
            vec2 dir = vec2(dirSign * INV_SQRT2, INV_SQRT2);
            vec2 nextPt = cur + dir * (durTicks * stepLen);

            if (tau - segEndTick < tailSpan) {
                float headFrac = clamp((tau - accTicks) / durTicks, 0.0, 1.0);
                vec2 activeEnd = mix(cur, nextPt, headFrac);

                float segT = 0.0;
                float d = sfSegmentDist(vLocalMetric, cur, activeEnd, segT);
                float sampleTick = accTicks + segT * durTicks * headFrac;
                float ageTicks = max(0.0, tau - sampleTick);
                float tailFade = clamp(1.0 - ageTicks / tailSpan, 0.0, 1.0);
                tailFade *= tailFade;

                float headBoost = 1.0 + 1.45 * exp(-ageTicks * 2.8);
                float lineW = mix(0.008, 0.022, tailFade);
                float core = (1.0 - smoothstep(max(0.0, lineW - aa), lineW + aa, d)) * tailFade * headBoost;
                float glow = exp(-d / max(0.052, aa * 1.9)) * tailFade * 0.28;

                // 防止贴近矩形左右边界时出现光晕硬裁切边
                float boxEdgeFade = 1.0 - smoothstep(2.60, 3.15, abs(vLocalMetric.x));
                bestCore = max(bestCore, core * boxEdgeFade);
                bestGlow = max(bestGlow, glow * boxEdgeFade);

                if (seg > 0) {
                    float cornerAge = abs(tau - accTicks);
                    float cornerFade = clamp(1.0 - max(0.0, tau - accTicks) / (tailSpan * 0.85), 0.0, 1.0);
                    vec2 cd = abs(vLocalMetric - cur);
                    float diamond = cd.x + cd.y;
                    float node = (1.0 - smoothstep(0.022 - aa, 0.055 + aa, diamond))
                               * cornerFade * (1.0 + 1.25 * exp(-cornerAge * 3.0)) * boxEdgeFade;
                    cornerSpark = max(cornerSpark, node);
                }
            }

            cur = nextPt;
            accTicks = segEndTick;
        }

        float gridKeep = sfGridDissolve(vLocalMetric * 2.1, Dissolve, cycSeed);
        float totalEnergy = (bestCore + bestGlow + cornerSpark) * vAlpha * gridKeep;
        if (totalEnergy <= 0.003) {
            discard;
        }

        vec3 col = baseTint * (bestGlow * vAlpha * gridKeep)
                 + mix(baseTint, SF_WHITE, 0.60) * (bestCore * vAlpha * gridKeep)
                 + SF_WHITE * (cornerSpark * 0.90 * vAlpha * gridKeep);
        fragColor = vec4(col, 1.0);
    } else {
        // Mode 1：几何方块/空心方框微尘（呼应尘封天命与次元方块解离）
        vec2 ap = abs(vLocalMetric);
        float box = max(ap.x, ap.y);
        float edge = 1.0 - smoothstep(0.72, 0.98, box);
        float hollow = (vSeedVal < 0.35) ? smoothstep(0.32, 0.52, box) : 1.0;
        float coreBoost = (vSeedVal >= 0.35) ? (1.0 - smoothstep(0.0, 0.55, box)) * 0.65 : 0.35;
        float shape = edge * hollow * vAlpha;
        if (shape <= 0.003) {
            discard;
        }
        vec3 col = mix(baseTint, SF_WHITE, coreBoost) * shape * 1.35;
        fragColor = vec4(col, 1.0);
    }
}
