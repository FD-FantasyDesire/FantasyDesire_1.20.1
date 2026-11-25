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
uniform int Mode;      // 1=持续相向引力牵引流+众星馈能丝(16 copies), 4=CLASH相向突进脉冲束(12 copies), 3=奇点衍射星针(2 copies)
uniform float TimeSeconds;
uniform float AgeTicks;
uniform float Charge;
uniform float Strength;
uniform float Radius;
uniform int IsFinale;

out vec2 vStreamUV;
flat out int vKind;      // 0=天狼亮青流, 1=猎户绯红引力流, 3=奇点夫琅禾费星针
flat out float vGain;
flat out float vPulseHead;

void collapseVert() {
    vStreamUV = vec2(0.0);
    vKind = 0;
    vGain = 0.0;
    vPulseHead = 0.0;
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}

vec3 evalSpiralCurve(vec3 startP, vec3 axis, vec3 side, vec3 up, float len, float u, bool isOrion, float wobbleScale) {
    float pin = sin(u * TWIN_PI);
    float dirSign = isOrion ? -1.0 : 1.0;
    float phase = u * TWIN_TAU * 1.30 - TimeSeconds * 4.0 + (isOrion ? TWIN_PI * 0.65 : 0.0);
    float amp = min(0.38, 0.07 + len * 0.05) * wobbleScale * pin;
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

    vec3 center = evalSpiralCurve(startP, axis, side, up, len, uOut, isOrion, wobbleScale);
    vec3 cPrev  = evalSpiralCurve(startP, axis, side, up, len, max(0.0, uOut - 0.025), isOrion, wobbleScale);
    vec3 cNext  = evalSpiralCurve(startP, axis, side, up, len, min(1.0, uOut + 0.025), isOrion, wobbleScale);
    vec3 tang   = twinSafeNormalize(cNext - cPrev, axis);

    float taper = mix(0.28, 1.0, smoothstep(0.0, 0.16, uOut))
                * mix(0.22, 1.0, 1.0 - smoothstep(0.80, 1.0, uOut));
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

    if (copyId >= 16 || Strength <= 0.001) {
        collapseVert();
        return;
    }

    vec3 ghostPoint = CenterPoint * 2.0 - OriginPoint;

    // Mode 1: 持续相向引力牵引流 (0..5 本体天狼流, 6..11 镜像猎户流, 12..15 众星向心馈能丝)
    if (Mode == 1) {
        if (copyId < 12) {
            bool isOrion = (copyId >= 6);
            int seg = copyId % 6;
            vec3 startP = isOrion ? ghostPoint : OriginPoint;
            float baseW = 0.22 + 0.14 * Charge;
            vec3 wp;
            float uCoord;
            if (!emitSpiralStream(startP, CenterPoint, seg, 6, baseW, along, across, isOrion, 1.0, wp, uCoord)) {
                collapseVert();
                return;
            }
            vStreamUV = vec2(uCoord, UV0.y);
            vKind = isOrion ? 1 : 0;
            vGain = (0.48 + 0.72 * Charge) * Strength;
            vPulseHead = Charge;
            gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
            return;
        }

        int starIdx = copyId - 12;
        float lit = twinStarActivation(starIdx, Charge);
        if (lit <= 0.02) {
            collapseVert();
            return;
        }
        bool isOrionStar = (starIdx == 1 || starIdx == 3);
        vec3 starPos = CenterPoint + twinConstellationStarOffset(starIdx, TimeSeconds, Charge);
        vec3 wp;
        float uCoord;
        if (!emitSpiralStream(starPos, CenterPoint, 0, 1, 0.11 * lit, along, across, isOrionStar, 0.0, wp, uCoord)) {
            collapseVert();
            return;
        }
        vStreamUV = vec2(uCoord, UV0.y);
        vKind = isOrionStar ? 1 : 0;
        vGain = lit * (0.58 + 0.42 * Charge) * Strength;
        vPulseHead = 1.0;
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    // Mode 4: CLASH 相向突进脉冲束 (0..5 本体, 6..11 镜像)
    if (Mode == 4) {
        if (AgeTicks < 0.0 || AgeTicks >= 9.0 || copyId >= 12) {
            collapseVert();
            return;
        }
        bool isOrion = (copyId >= 6);
        int seg = copyId % 6;
        vec3 startP = isOrion ? ghostPoint : OriginPoint;
        float fade = 1.0 - smoothstep(2.2, 9.0, AgeTicks);
        vec3 wp;
        float uCoord;
        if (!emitSpiralStream(startP, CenterPoint, seg, 6, 0.28 * fade, along, across, isOrion, 0.42, wp, uCoord)) {
            collapseVert();
            return;
        }
        vStreamUV = vec2(uCoord, UV0.y);
        vKind = isOrion ? 1 : 0;
        vGain = (0.85 + 0.40 * Charge) * fade * Strength;
        vPulseHead = -1.0 - clamp(AgeTicks / 2.0, 0.0, 1.25);
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    // Mode 3: BURST / FINALE 引爆核心夫琅禾费星针
    if (Mode == 3) {
        bool finale = (IsFinale != 0);
        float maxLife = finale ? 36.0 : 26.0;
        if (AgeTicks < 0.0 || AgeTicks >= maxLife || copyId >= 2) {
            collapseVert();
            return;
        }
        float detonateTick = finale ? 4.4 : 3.4;
        float starIntensity;
        float halfSize;
        if (AgeTicks < detonateTick) {
            float pt = smoothstep(detonateTick - 0.8, detonateTick, AgeTicks);
            starIntensity = 0.80 * pt;
            halfSize = max(Radius, 2.0) * 0.15;
        } else {
            float post = AgeTicks - detonateTick;
            starIntensity = 1.10 * exp(-post * (finale ? 0.36 : 0.44)) * (1.0 - smoothstep(maxLife - 5.0, maxLife, AgeTicks));
            halfSize = max(Radius, 2.0) * (0.34 + 0.10 * (1.0 - exp(-post * 0.4))) * (copyId == 0 ? 1.0 : 0.68);
        }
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
