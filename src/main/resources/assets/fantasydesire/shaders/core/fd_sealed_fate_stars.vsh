#version 150
in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float DomainTime;
uniform float SanctumRadius;
uniform float Gain;
uniform int Mode;
uniform float Dissolve;
uniform float Seed;

#moj_import <fantasydesire:fd_sealed_fate_common.glsl>

out vec2 vLocalMetric;
flat out float vTrailLen;
flat out float vHeadSize;
flat out float vAlpha;
flat out float vColorMix;
flat out float vSeedVal;
flat out vec3 vStreamParams;

void main() {
    float id = float(gl_VertexID / 6);
    float r0 = sfHash11(id * 1.37 + Seed * 3.1);
    float r1 = sfHash11(id * 7.91 + Seed * 5.7);
    float r2 = sfHash11(id * 17.3 + Seed * 11.9);

    vStreamParams = vec3(0.0);

    if (Gain <= 0.001 || Dissolve >= 0.999) {
        vLocalMetric = vec2(0.0);
        vTrailLen = 0.1;
        vHeadSize = 0.1;
        vAlpha = 0.0;
        vColorMix = 0.0;
        vSeedVal = r0;
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    if (Mode == 0) {
        // Mode 0：保存神域地表随机位置 90° 垂直向上升起的四芒拖尾寒星
        float period = 2.1 + r0 * 1.6;
        float rawT = DomainTime + r1 * period;
        float cyc = floor(rawT / period);
        float age = rawT - cyc * period;
        float p = clamp(age / period, 0.0, 1.0);

        vec2 h = sfHash22(vec2(id + cyc * 19.0, Seed + cyc * 7.0));
        // 在神域地面圆盘内按面积均匀随机分布（留出外缘呼吸感）
        float rad = SanctumRadius * (0.08 + 0.86 * sqrt(h.x));
        float ang = h.y * SF_TAU;
        vec2 xz = vec2(cos(ang), sin(ang)) * rad;

        // 缓起加速垂直攀升（严格沿 +Y 轴 90° 竖直向上）
        float maxClimb = 6.2 + r2 * 7.5;
        float climbCurve = p * p * (0.45 + 0.55 * p);
        float headY = 0.08 + maxClimb * climbCurve;
        float speedNorm = clamp(2.0 * p, 0.2, 1.35);

        float headR = 0.18 + 0.13 * r0;
        float trailL = (1.6 + 2.8 * r2) * speedNorm * smoothstep(0.0, 0.16, p);
        trailL = min(trailL, max(0.06, headY - 0.02));

        float fadeIn = smoothstep(0.0, 0.10, p);
        float fadeOut = 1.0 - smoothstep(0.68, 1.0, p);
        float twinkle = 0.80 + 0.20 * sin(age * (14.0 + r1 * 10.0) + id);
        float keep = 1.0 - smoothstep(r1 * 0.45, r1 * 0.45 + 0.55, Dissolve);

        vAlpha = fadeIn * fadeOut * twinkle * Gain * keep;
        vTrailLen = trailL;
        vHeadSize = headR;
        vColorMix = r2;
        vSeedVal = r0;

        float quadHalfW = headR * 1.35;
        float topY = headY + headR * 1.35;
        float botY = headY - trailL;
        float worldY = mix(botY, topY, UV0.y);

        vec3 spineWorld = vec3(xz.x, worldY, xz.y);
        vec3 viewSpine = (ModelViewMat * vec4(spineWorld, 1.0)).xyz;
        float nearCamFade = smoothstep(1.8, 4.0, length(viewSpine));
        vAlpha *= nearCamFade;
        if (vAlpha <= 0.002) {
            vLocalMetric = vec2(0.0);
            gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
            return;
        }
        vec3 viewUp = mat3(ModelViewMat) * vec3(0.0, 1.0, 0.0);
        vec3 side = cross(viewSpine, viewUp);
        float sideLen = length(side);
        side = (sideLen > 1.0e-5) ? (side / sideLen) : vec3(1.0, 0.0, 0.0);

        float offsetX = (UV0.x - 0.5) * 2.0 * quadHalfW;
        vec3 finalView = viewSpine + side * offsetX;

        vLocalMetric = vec2(offsetX, worldY - headY);
        gl_Position = ProjMat * vec4(finalView, 1.0);
    } else if (Mode == 2) {
        // Mode 2：神域范围内随机生成的世界固定「45°斜升 + 随机单位时间刻度后 90°直角折转」空间能量线条
        const float INV_SQRT2 = 0.70710678;
        float timeTicks = DomainTime * 3.8;
        // 含错峰休止期：每轮攀升约 15 拍，随后静默 9~15 拍再换随机坐标新生，留出通透呼吸负空间
        float activeSpanTicks = 15.5;
        float periodTicks = activeSpanTicks + 9.0 + floor(r0 * 7.0);
        float rawTick = timeTicks * (0.86 + 0.28 * r1) + r2 * periodTicks;
        float cyc = floor(rawTick / periodTicks);
        float tau = rawTick - cyc * periodTicks;

        if (tau >= activeSpanTicks) {
            vLocalMetric = vec2(0.0);
            vAlpha = 0.0;
            gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
            return;
        }

        vec2 hPos = sfHash22(vec2(id * 2.13 + cyc * 17.0, Seed + cyc * 11.0));
        // 与升星一致：在神域圆盘范围内按面积均匀随机生成，并固定在世界空间
        float rad = SanctumRadius * (0.06 + 0.90 * sqrt(hPos.x));
        float ang = hPos.y * SF_TAU;
        vec2 baseXZ = vec2(cos(ang), sin(ang)) * rad;

        // 每条折线位于自身世界固定朝向的竖直平面内，行走环视时呈现真实三维纵深与透视交错
        float planeAng = sfHash21(vec2(id * 5.71 + cyc * 3.0, Seed + 73.0)) * SF_TAU;
        vec2 planeDirXZ = vec2(cos(planeAng), sin(planeAng));

        float stepLen = 0.52 + 0.22 * r0;
        float tailSpan = 7.2;
        float cycSeed = cyc * 7.13 + id * 13.7 + Seed;

        // 任何 ±45° 爬升段的垂直速度恒为 stepLen * INV_SQRT2，可精确裁剪最小活跃矩形包围盒
        float startY = 0.06 + 0.32 * sfHash11(cycSeed + 3.1);
        float climbRateY = stepLen * INV_SQRT2;
        float maxActiveTau = activeSpanTicks - 1.5;
        float activeHeadY = startY + min(tau, maxActiveTau) * climbRateY;
        float activeBotY = max(0.0, startY + max(0.0, tau - tailSpan - 1.2) * climbRateY - 0.35);

        float quadHalfW = 3.20;
        float quadBotY = activeBotY;
        float quadTopY = activeHeadY + 0.50;

        float lifeFade = smoothstep(0.0, 1.2, tau) * (1.0 - smoothstep(activeSpanTicks - 4.2, activeSpanTicks - 0.2, tau));
        float keep = 1.0 - smoothstep(r1 * 0.42, r1 * 0.42 + 0.56, Dissolve);

        vec3 anchorMidWorld = vec3(baseXZ.x, 0.5 * (quadBotY + quadTopY), baseXZ.y);
        vec3 viewMid = (ModelViewMat * vec4(anchorMidWorld, 1.0)).xyz;
        float camDist = length(viewMid);
        float nearFade = smoothstep(2.0, 4.4, camDist);

        // 掠射角柔化：当镜头视线几乎平行于该竖直平面（<12°）时平滑淡出，消除极限窄边锯齿
        vec3 viewPlaneNormal = mat3(ModelViewMat) * vec3(-planeDirXZ.y, 0.0, planeDirXZ.x);
        float cosGraze = abs(dot(normalize(viewPlaneNormal), viewMid / max(camDist, 1.0e-4)));
        float grazeFade = smoothstep(0.08, 0.26, cosGraze);

        vAlpha = lifeFade * nearFade * grazeFade * Gain * keep;
        if (vAlpha <= 0.002) {
            vLocalMetric = vec2(0.0);
            gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
            return;
        }

        float localU = (UV0.x - 0.5) * 2.0 * quadHalfW;
        float worldY = mix(quadBotY, quadTopY, UV0.y);
        vec3 worldPos = vec3(baseXZ.x + planeDirXZ.x * localU, worldY, baseXZ.y + planeDirXZ.y * localU);
        vec3 finalView = (ModelViewMat * vec4(worldPos, 1.0)).xyz;

        vLocalMetric = vec2(localU, worldY);
        vTrailLen = tailSpan;
        vHeadSize = startY;
        vColorMix = r2;
        vSeedVal = r0;
        vStreamParams = vec3(min(tau, maxActiveTau), stepLen, cycSeed);
        gl_Position = ProjMat * vec4(finalView, 1.0);
    } else {
        // Mode 1：终幕「化尘归封」—— 九枪与主光柱崩解后垂直漂浮上升的金青几何方块微尘
        float birth = r0 * 0.32;
        float life = 0.85 + r1 * 0.75;
        float t = DomainTime - birth;
        if (t <= 0.0 || t >= life) {
            vLocalMetric = vec2(0.0);
            vTrailLen = 0.1;
            vHeadSize = 0.1;
            vAlpha = 0.0;
            vColorMix = r2;
            vSeedVal = r0;
            gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
            return;
        }
        float p = t / life;
        vec2 h = sfHash22(vec2(id * 3.1, Seed + 29.0));
        float rad = SanctumRadius * pow(h.x, 0.65);
        float ang = h.y * SF_TAU + p * (r2 - 0.5) * 0.55;
        float startY = 0.12 + sfHash11(id * 23.0 + Seed) * 5.8;
        float riseY = startY + (1.8 + 3.6 * r1) * (1.0 - (1.0 - p) * (1.0 - p));

        float moteHalf = (0.045 + 0.085 * r0) * (1.0 - 0.55 * p);
        float fade = smoothstep(0.0, 0.12, p) * (1.0 - smoothstep(0.52, 1.0, p));

        vec4 viewCenter = ModelViewMat * vec4(cos(ang) * rad, riseY, sin(ang) * rad, 1.0);
        float rot = p * 3.2 + r1 * SF_TAU;
        mat2 rm = mat2(cos(rot), -sin(rot), sin(rot), cos(rot));
        vec2 quadOff = (UV0 - 0.5) * 2.0 * moteHalf;
        viewCenter.xy += rm * quadOff;

        vLocalMetric = (UV0 - 0.5) * 2.0;
        vTrailLen = 0.0;
        vHeadSize = moteHalf;
        vAlpha = fade * Gain;
        vColorMix = r2;
        vSeedVal = r0;
        gl_Position = ProjMat * viewCenter;
    }
}
