#version 150
#moj_import <fantasydesire:fd_twin_celestial_common.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraPosition;
uniform vec3 CenterPoint;
uniform vec3 OriginPoint;
uniform int Mode;      // 1=持续相向引力牵引流(28x2)+众星弧形馈能弦(8x6)=104 copies, 4=CLASH相向突进脉冲束(28x2=56 copies), 3=奇点星针+外周日冕柔晕(3 copies)
uniform float TimeSeconds;
uniform float AgeTicks;
uniform float Charge;
uniform float Strength;
uniform float Radius;
uniform int IsFinale;

out vec2 vStreamUV;
out vec3 vHaloPolar;
flat out int vKind;      // 0=天狼亮青流, 1=猎户绯红引力流, 3=奇点夫琅禾费星针与球壳日冕大气柔晕
flat out float vGain;
flat out float vPulseHead;

const int MAIN_STREAM_SEGS = 28;
const int FEED_STREAM_SEGS = 8;
const int STREAM_TOTAL_COPIES = MAIN_STREAM_SEGS * 2 + FEED_STREAM_SEGS * 6; // 104 copies

void collapseVert() {
    vStreamUV = vec2(0.0);
    vHaloPolar = vec3(0.0, 1.0, 0.0);
    vKind = 0;
    vGain = 0.0;
    vPulseHead = 0.0;
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}

vec3 evalSpiralCurve(vec3 startP, vec3 axis, vec3 side, vec3 up, float len, float u, bool isOrion, float wobbleScale) {
    float pin = pow(max(sin(u * TWIN_PI), 0.0), 1.35);
    float dirSign = isOrion ? -1.0 : 1.0;
    float phase = u * TWIN_TAU * 0.95 - TimeSeconds * 3.8 + (isOrion ? TWIN_PI * 0.65 : 0.0);
    float amp = min(0.36, 0.06 + len * 0.048) * wobbleScale * pin;
    vec3 offset = (side * cos(phase * dirSign) + up * sin(phase * dirSign) * 0.72) * amp;
    return startP + axis * (u * len) + offset;
}

bool emitSpiralStream(vec3 startP, vec3 endP, int seg, int segCount,
                      float halfWidth, float along, float across, bool isOrion, float wobbleScale,
                      out vec3 worldPos, out float uOut) {
    vec3 delta = endP - startP;
    float len = length(delta);
    if (len < 0.05 || len > 384.0 || halfWidth <= 0.001) return false;
    vec3 axis = delta / len;
    vec3 upRef = abs(axis.y) < 0.92 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 side = twinSafeNormalize(cross(upRef, axis), vec3(1.0, 0.0, 0.0));
    vec3 up   = twinSafeNormalize(cross(axis, side), vec3(0.0, 1.0, 0.0));

    float u0 = float(seg) / float(segCount);
    float u1 = float(seg + 1) / float(segCount);
    uOut = mix(u0, u1, along);

    float eps = 0.004;
    float ua = max(0.0, uOut - eps);
    float ub = min(1.0, uOut + eps);
    vec3 center = evalSpiralCurve(startP, axis, side, up, len, uOut, isOrion, wobbleScale);
    vec3 cPrev  = evalSpiralCurve(startP, axis, side, up, len, ua, isOrion, wobbleScale);
    vec3 cNext  = evalSpiralCurve(startP, axis, side, up, len, ub, isOrion, wobbleScale);
    vec3 tang   = twinSafeNormalize(cNext - cPrev, axis);

    float taper = mix(0.24, 1.0, smoothstep(0.0, 0.14, uOut))
                * mix(0.20, 1.0, 1.0 - smoothstep(0.82, 1.0, uOut));
    float hw = halfWidth * taper;

    vec3 toCam = CameraPosition - center;
    vec3 perp = cross(tang, toCam);
    float pLen = length(perp);
    vec3 lateral = (pLen > 1e-4 ? perp / pLen : side) * hw;

    worldPos = center + lateral * across;
    return true;
}

void emitCameraStarQuad(vec3 center, float halfSize, float rollAngle, float along, float across, out vec3 worldPos) {
    vec3 toCam = twinSafeNormalize(CameraPosition - center, vec3(0.0, 0.0, 1.0));
    vec3 upRef = abs(toCam.y) < 0.94 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 camR = twinSafeNormalize(cross(upRef, toCam), vec3(1.0, 0.0, 0.0));
    vec3 camU = twinSafeNormalize(cross(toCam, camR), vec3(0.0, 1.0, 0.0));
    float c = cos(rollAngle);
    float s = sin(rollAngle);
    vec3 rRot = camR * c + camU * s;
    vec3 uRot = -camR * s + camU * c;
    worldPos = center + (rRot * (along * 2.0 - 1.0) + uRot * across) * halfSize;
}

void main() {
    int copyId = gl_VertexID / 6;
    float zeroKeep = (Position.x + Color.r - Position.x - Color.r) * 0.0;
    float along = clamp(UV0.x + zeroKeep, 0.0, 1.0);
    float across = UV0.y * 2.0 - 1.0;

    if (copyId >= STREAM_TOTAL_COPIES || Strength <= 0.001) {
        collapseVert();
        return;
    }

    vec3 ghostPoint = CenterPoint * 2.0 - OriginPoint;
    vHaloPolar = vec3(0.0, 1.0, 0.0);

    // Mode 1: 高细分丝滑相向引力牵引流 (0..27 本体天狼流, 28..55 镜像猎户流, 56..103 共 6 根 8 段弧形众星馈能弦)
    if (Mode == 1) {
        if (copyId < MAIN_STREAM_SEGS * 2) {
            bool isOrion = (copyId >= MAIN_STREAM_SEGS);
            int seg = copyId % MAIN_STREAM_SEGS;
            vec3 startP = isOrion ? ghostPoint : OriginPoint;
            float baseW = 0.15 + 0.08 * Charge;
            vec3 wp;
            float uCoord;
            if (!emitSpiralStream(startP, CenterPoint, seg, MAIN_STREAM_SEGS, baseW, along, across, isOrion, 0.92, wp, uCoord)) {
                collapseVert();
                return;
            }
            vStreamUV = vec2(uCoord, UV0.y);
            vKind = isOrion ? 1 : 0;
            vGain = (0.44 + 0.62 * Charge) * Strength;
            vPulseHead = Charge;
            gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
            return;
        }

        int feedLocal = copyId - MAIN_STREAM_SEGS * 2;
        int starIdx = feedLocal / FEED_STREAM_SEGS;
        int seg = feedLocal % FEED_STREAM_SEGS;
        float lit = twinStarActivation(starIdx, Charge);
        if (lit <= 0.02) {
            collapseVert();
            return;
        }
        bool isOrionStar = ((starIdx % 2) == 1);
        vec3 starPos = CenterPoint + twinConstellationStarOffset(starIdx, TimeSeconds, Charge);
        vec3 wp;
        float uCoord;
        if (!emitSpiralStream(starPos, CenterPoint, seg, FEED_STREAM_SEGS, 0.068 * lit, along, across, isOrionStar, 0.28, wp, uCoord)) {
            collapseVert();
            return;
        }
        vStreamUV = vec2(uCoord, UV0.y);
        vKind = isOrionStar ? 1 : 0;
        vGain = lit * (0.46 + 0.34 * Charge) * Strength;
        vPulseHead = 1.0;
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    // Mode 4: CLASH 高细分相向突进脉冲束 (0..27 本体, 28..55 镜像)
    if (Mode == 4) {
        if (AgeTicks < 0.0 || AgeTicks >= 9.0 || copyId >= MAIN_STREAM_SEGS * 2) {
            collapseVert();
            return;
        }
        bool isOrion = (copyId >= MAIN_STREAM_SEGS);
        int seg = copyId % MAIN_STREAM_SEGS;
        vec3 startP = isOrion ? ghostPoint : OriginPoint;
        float fade = 1.0 - smoothstep(2.2, 9.0, AgeTicks);
        vec3 wp;
        float uCoord;
        if (!emitSpiralStream(startP, CenterPoint, seg, MAIN_STREAM_SEGS, 0.21 * fade, along, across, isOrion, 0.38, wp, uCoord)) {
            collapseVert();
            return;
        }
        vStreamUV = vec2(uCoord, UV0.y);
        vKind = isOrion ? 1 : 0;
        vGain = (0.78 + 0.36 * Charge) * fade * Strength;
        vPulseHead = -1.0 - clamp(AgeTicks / 2.0, 0.0, 1.25);
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    // Mode 3: BURST / FINALE 引爆核心夫琅禾费星针 (copy 0,1) + 球壳外周双极日冕大气柔光晕 (copy 2)
    if (Mode == 3) {
        bool finale = (IsFinale != 0);
        float maxLife = finale ? 36.0 : 26.0;
        if (AgeTicks < 0.0 || AgeTicks >= maxLife || copyId >= 3) {
            collapseVert();
            return;
        }
        float pinchEnd = finale ? 4.0 : 3.0;
        float detonateTick = finale ? 4.4 : 3.4;
        float detonateSpan = maxLife - detonateTick;
        float R = max(Radius, 1.0);
        float camDist = length(CameraPosition - CenterPoint);

        // copyId == 2: 球壳外周双极日冕气辉广告牌（Pinch 托举黑洞光子晕，Burst/Finale 化作克制非对称双极星冕气辉）
        if (copyId == 2) {
            float shellR;
            float haloGain;
            float pinchFlag;
            float padMul;
            if (AgeTicks < detonateTick) {
                float pinchT = clamp(AgeTicks / pinchEnd, 0.0, 1.0);
                float pinchCurve = pow(pinchT, 1.85);
                shellR = mix(0.50, 0.055, pinchCurve) * R;
                haloGain = (0.56 + 0.50 * pinchT) * smoothstep(0.0, 0.25, AgeTicks);
                pinchFlag = 1.0;
                padMul = 1.62;
            } else {
                float expProgress = clamp((AgeTicks - detonateTick) / detonateSpan, 0.0, 1.0);
                float shellEase = 1.0 - pow(1.0 - clamp(expProgress * 1.35, 0.0, 1.0), 3.4);
                shellR = mix(0.08, 0.98, shellEase) * R;
                float shellLife = 1.0 - smoothstep(0.46, 0.93, expProgress);
                float burstPop = 1.0 + 0.30 * exp(-expProgress * 8.0);
                haloGain = 0.54 * burstPop * shellLife * (finale ? 1.08 : 1.0);
                pinchFlag = 0.0;
                padMul = 1.46;
            }

            // 相机靠近球壳前提前丝滑淡出，保证近战穿壳 100% 零跳闪、绝不糊屏
            float outsideFade = smoothstep(shellR + 0.80, shellR + 2.80, camDist);
            haloGain *= outsideFade * Strength;
            if (haloGain <= 0.004 || shellR <= 0.05) {
                collapseVert();
                return;
            }

            // 透视球面轮廓视半径补偿，使广告牌上 rShell 精准贴合三维球体真实屏幕外轮廓
            float sinAng = clamp(shellR / max(camDist, shellR * 1.05), 0.0, 0.92);
            float apparentR = shellR / sqrt(max(1.0 - sinAng * sinAng, 0.15));
            float halfSize = apparentR * padMul;

            vec3 wp;
            emitCameraStarQuad(CenterPoint, halfSize, 0.0, along, across, wp);

            vec3 wOff = wp - CenterPoint;
            vec3 dAxis = twinSafeNormalize(CenterPoint - OriginPoint, vec3(0.0, 0.0, 1.0));
            vec3 dRight = twinSafeNormalize(cross(vec3(0.0, 1.0, 0.0), dAxis), vec3(1.0, 0.0, 0.0));
            vHaloPolar = vec3(-dot(wOff, dAxis), wOff.y, dot(wOff, dRight));

            vStreamUV = UV0;
            vKind = 3;
            vGain = haloGain;
            vPulseHead = 2.0 + pinchFlag;
            gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
            return;
        }

        // copyId == 0, 1: 中心奇点夫琅禾费十字衍射星针
        float starIntensity;
        float halfSize;
        if (AgeTicks < detonateTick) {
            float pt = smoothstep(detonateTick - 0.9, detonateTick, AgeTicks);
            starIntensity = 0.85 * pt;
            halfSize = max(R, 2.0) * 0.18;
        } else {
            float post = AgeTicks - detonateTick;
            starIntensity = 1.15 * exp(-post * (finale ? 0.25 : 0.30)) * (1.0 - smoothstep(maxLife - 5.0, maxLife, AgeTicks));
            halfSize = max(R, 2.0) * (0.40 + 0.14 * (1.0 - exp(-post * 0.42))) * (copyId == 0 ? 1.0 : 0.70);
        }
        starIntensity *= smoothstep(0.45, 1.40, camDist);
        if (starIntensity <= 0.005) {
            collapseVert();
            return;
        }
        vec3 wp;
        emitCameraStarQuad(CenterPoint, halfSize, (copyId == 0 ? 0.18 : 0.96) + AgeTicks * 0.03, along, across, wp);
        vStreamUV = UV0;
        vKind = 3;
        vGain = starIntensity * Strength;
        vPulseHead = float(copyId);
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    collapseVert();
}
