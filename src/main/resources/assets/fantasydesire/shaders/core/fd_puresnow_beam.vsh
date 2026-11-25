#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraPosition;
uniform float Time;
uniform float PumpGain;
uniform float BeamIgnite;
uniform float ShutterClose;
uniform float Focus;
uniform float OrbitSim;
uniform float Seed;
uniform vec3 OrbitCenter;
uniform float RainbowActive;
uniform vec3 RainbowSource;
uniform vec3 RainbowTarget;
uniform vec3 Source0, Source1, Source2, Source3, Source4, Source5, Source6;
uniform vec3 Entry0, Entry1, Entry2, Entry3, Entry4, Entry5, Entry6;
uniform vec4 Meeting0, Meeting1, Meeting2, Meeting3, Meeting4, Meeting5, Meeting6;
uniform vec4 Target0, Target1, Target2, Target3, Target4, Target5, Target6;

out vec2 vBeamUV;
out vec3 vTint;
out float vEndFade;
out float vExitZone;     // 0.0 = 命中前高压主喷流段, 0.0->1.0 = 射穿目标后穿出的分叉激流尾羽段！
flat out int vKind;      // 0=高压喷射激流主面, 1=正交喷流飞翼, 2=星冕轨环/源光丝, 3=全长不断裂螺旋激流彩带
flat out float vRainbow;
flat out float vGain;
flat out float vPinch;
flat out float vSlotSeed;

vec3 getSource(int i) {
    if (OrbitSim > 0.5) return OrbitCenter + puresnowSimNormal(i, Time, Seed) * PS_ORBIT_RADIUS;
    if (i == 0) return Source0; if (i == 1) return Source1; if (i == 2) return Source2;
    if (i == 3) return Source3; if (i == 4) return Source4; if (i == 5) return Source5;
    return Source6;
}

vec3 getEntry(int i) {
    if (i == 0) return Entry0; if (i == 1) return Entry1; if (i == 2) return Entry2;
    if (i == 3) return Entry3; if (i == 4) return Entry4; if (i == 5) return Entry5;
    return Entry6;
}

vec4 getMeeting(int i) {
    if (i == 0) return Meeting0; if (i == 1) return Meeting1; if (i == 2) return Meeting2;
    if (i == 3) return Meeting3; if (i == 4) return Meeting4; if (i == 5) return Meeting5;
    return Meeting6;
}

vec4 getTarget(int i) {
    if (i == 0) return Target0; if (i == 1) return Target1; if (i == 2) return Target2;
    if (i == 3) return Target3; if (i == 4) return Target4; if (i == 5) return Target5;
    return Target6;
}

void discardVert() {
    vBeamUV = vec2(0.0); vTint = vec3(0.0); vEndFade = 1.0; vExitZone = 0.0;
    vKind = 0; vRainbow = 0.0; vGain = 0.0; vPinch = 0.0; vSlotSeed = 0.0;
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}

// 高压喷射激流轨迹与脉冲截面（紧绷高速推进，每槽独有激波节与穿透目标后的暴涨喷流尾羽！）
vec3 evalJetPoint(vec3 effStart, vec3 axis, vec3 side, vec3 up, float totalLen,
                  float u, float uHit, float slotKey, float jitterAmp, out float jetWidthScale) {
    float h1 = puresnowHash01(slotKey * 3.17 + 1.0);
    float h2 = puresnowHash01(slotKey * 5.41 + 2.0);
    float h3 = puresnowHash01(slotKey * 7.83 + 3.0);
    float signDir = h1 > 0.5 ? 1.0 : -1.0;

    float worldDist = u * totalLen;
    // 喷射激流保持强劲直线动量，仅带高频微颤与穿出目标后的尾流甩动！
    float exitT = uHit < 0.995 ? clamp((u - uHit) / max(1.0 - uHit, 0.02), 0.0, 1.0) : 0.0;
    float envPin = sin(min(u / max(uHit, 0.05), 1.0) * PS_PI) * 0.55 + exitT * 1.35;

    float cycles = 1.5 + floor(h1 * 2.0);
    float spd = (7.5 + h2 * 5.5) * signDir;
    float wSide = sin(u * PS_TAU * cycles - Time * spd + h1 * PS_TAU);
    float wUp   = cos(u * PS_TAU * (cycles + 1.0) - Time * spd * 0.9 + h2 * PS_TAU) * 0.7;
    vec3 jitter = (side * wSide + up * wUp) * (jitterAmp * envPin);

    // 喷口高压收束 -> 高速马赫激波节奔涌 -> 射穿目标瞬间激流炸开鼓包 -> 穿出段锥形喷射收尖！
    float nozzle = mix(0.45, 1.05, smoothstep(0.0, 0.09, u));
    float surgeFreq = 2.5 + floor(h2 * 3.0);
    float surgeSpd  = 8.5 + h3 * 5.5;
    float machSurge = 0.86 + 0.32 * pow(0.5 + 0.5 * sin(worldDist * 0.85 * (0.8 + 0.4 * h1) - Time * surgeSpd + h3 * 6.0), 1.8);

    // 贯穿目标瞬间 (u == uHit) 激流破体微鼓，随后在穿出段 (exitT: 0->1) 呈高压水炮尾羽收尖
    float pierceSplash = uHit < 0.995 ? (1.0 + 0.38 * exp(-pow((u - uHit) / 0.075, 2.0))) : 1.0;
    float exitTaper = uHit < 0.995 ? (1.0 - smoothstep(0.18, 1.0, exitT) * 0.88) : (1.0 - smoothstep(0.84, 1.0, u));

    jetWidthScale = nozzle * machSurge * pierceSplash * exitTaper;
    return effStart + axis * worldDist + jitter;
}

bool emitJetTorrent(vec3 startP, vec3 hitEndP, float overshoot, int seg, int segCount, int planeMode,
                    float baseHalfW, float along, float across,
                    float endKeepAtJoin, float shutter, float slotKey, float jitterAmp,
                    out vec3 worldPos, out float uCoord, out float exitZoneOut) {
    vec3 rawDelta = hitEndP - startP;
    float hitLen = length(rawDelta);
    if (hitLen < 0.02 || baseHalfW <= 0.0004) return false;
    vec3 axis = rawDelta / hitLen;

    // 真实射穿目标后的总终点 = 命中点 + 沿射向继续穿出 overshoot 格！
    float totalLen = hitLen + max(overshoot, 0.0);
    vec3 fullEndP = startP + axis * totalLen;
    float uHit = overshoot > 0.01 ? clamp(hitLen / totalLen, 0.15, 0.99) : 1.0;

    float shutterStart = smoothstep(0.18, 0.96, shutter);
    vec3 effStart = mix(startP, fullEndP, shutterStart);
    vec3 delta = fullEndP - effStart;
    float len = length(delta);
    if (len < 0.02) return false;

    vec3 side, up;
    puresnowBasis(axis, side, up);

    float u0 = float(seg) / float(segCount);
    float u1 = float(seg + 1) / float(segCount);
    uCoord = mix(u0, u1, along);
    exitZoneOut = uHit < 0.995 ? clamp((uCoord - uHit) / max(1.0 - uHit, 0.015), 0.0, 1.0) : 0.0;

    float wScale, dA, dB;
    vec3 center = evalJetPoint(effStart, axis, side, up, len, uCoord, uHit, slotKey, jitterAmp, wScale);
    vec3 cMinus = evalJetPoint(effStart, axis, side, up, len, max(0.0, uCoord - 0.012), uHit, slotKey, jitterAmp, dA);
    vec3 cPlus  = evalJetPoint(effStart, axis, side, up, len, min(1.0, uCoord + 0.012), uHit, slotKey, jitterAmp, dB);
    vec3 localTang = normalize(cPlus - cMinus + axis * 1e-4);

    if (endKeepAtJoin > 0.01) {
        // 汇入合束焦点的入射段不穿出，保持饱满光学颈部接入焦点
        wScale = mix(0.45, 1.0, smoothstep(0.0, 0.10, uCoord))
               * mix(endKeepAtJoin, 1.0, 1.0 - smoothstep(0.80, 1.0, uCoord))
               * (0.88 + 0.26 * sin(uCoord * 12.0 - Time * 9.0 + slotKey));
    }

    float linePinch = mix(1.0, 0.05, smoothstep(0.0, 0.72, shutter));
    float hw = baseHalfW * wScale * linePinch;

    vec3 lateral;
    if (planeMode == 0) {
        vec3 toEye = CameraPosition - center;
        vec3 perp = cross(localTang, toEye);
        float pLen = length(perp);
        lateral = (pLen > 1e-4 ? perp / pLen : side) * (hw * 1.95);
    } else {
        float rot = Time * (2.6 + puresnowHash01(slotKey) * 2.0) + slotKey;
        lateral = (side * cos(rot) + up * sin(rot)) * (hw * 1.30);
    }

    worldPos = center + lateral * across;
    return true;
}

void main() {
    int copyId = gl_VertexID / 6;
    float along = UV0.x + (Color.r - 1.0) * 0.0;
    float across = UV0.y * 2.0 - 1.0;

    if (copyId >= 701 || ShutterClose >= 0.998) {
        discardVert();
        return;
    }

    float closeFade = 1.0 - smoothstep(0.78, 0.995, ShutterClose);
    float pinchBoost = smoothstep(0.05, 0.55, ShutterClose) * (1.0 - smoothstep(0.65, 0.98, ShutterClose));

    // -------------------------------------------------------------------------
    // 1. copyId = 0..48 : 倾角七曜浑仪星冕轨环 (0..27) + 7 道纯白辐条源光丝 (28..48)
    // -------------------------------------------------------------------------
    if (copyId < 49) {
        float pGain = clamp(PumpGain, 0.0, 1.5) * closeFade;
        if (pGain <= 0.004) { discardVert(); return; }

        if (copyId < 28) {
            int sector = copyId / 4;
            int subSeg = copyId % 4;
            vec3 v0 = getSource(sector) - OrbitCenter;
            vec3 v1 = getSource((sector + 1) % 7) - OrbitCenter;
            float r0 = max(length(v0), 0.1);
            float r1 = max(length(v1), 0.1);

            float tA = float(subSeg) / 4.0;
            float tB = float(subSeg + 1) / 4.0;
            vec3 dirA = normalize(mix(v0 / r0, v1 / r1, tA));
            vec3 dirB = normalize(mix(v0 / r0, v1 / r1, tB));
            float ringCollapse = mix(1.0, 0.04, smoothstep(0.10, 0.92, ShutterClose));
            vec3 ptA = OrbitCenter + dirA * (mix(r0, r1, tA) * ringCollapse);
            vec3 ptB = OrbitCenter + dirB * (mix(r0, r1, tB) * ringCollapse);

            vec3 mid = (ptA + ptB) * 0.5;
            vec3 tang = ptB - ptA;
            if (length(tang) < 1e-4) { discardVert(); return; }
            vec3 perp = cross(tang, CameraPosition - mid);
            float pLen = length(perp);
            perp = pLen > 1e-5 ? perp / pLen : vec3(0.0, 1.0, 0.0);

            vec3 wp = mix(ptA, ptB, along) + perp * (across * 0.032);
            float arcU = (float(copyId) + along) / 28.0;
            vBeamUV = vec2(arcU * 7.0, across);
            vTint = mix(PURESNOW_WHITE, mix(puresnowWavelength(sector), puresnowWavelength((sector + 1) % 7), mix(tA, tB, along)), 0.42);
            vEndFade = 1.0;
            vExitZone = 0.0;
            vKind = 2;
            vRainbow = 0.0;
            vGain = pGain * 0.85;
            vPinch = pinchBoost;
            vSlotSeed = float(sector) * 0.17;
            gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
            return;
        }

        int pIdx = copyId - 28;
        int slot = pIdx / 3;
        int seg  = pIdx % 3;
        vec3 prismPos = getSource(slot);
        vec3 pumpEnd = mix(OrbitCenter, prismPos, clamp(pGain, 0.0, 1.0));
        vec3 wp;
        float uCoord, exZ;
        if (!emitJetTorrent(OrbitCenter, pumpEnd, 0.0, seg, 3, 0, 0.042, along, across, 0.45, ShutterClose, float(slot) + 31.0, 0.02, wp, uCoord, exZ)) {
            discardVert();
            return;
        }

        vBeamUV = vec2(uCoord * 2.0, across);
        vTint = mix(PURESNOW_WHITE, LENS_CHAMPAGNE_GOLD, 0.25);
        vEndFade = smoothstep(0.0, 0.12, uCoord);
        vExitZone = 0.0;
        vKind = 2;
        vRainbow = 0.0;
        vGain = pGain * 0.70;
        vPinch = pinchBoost;
        vSlotSeed = float(slot) * 0.23;
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    if (BeamIgnite <= 0.002) {
        discardVert();
        return;
    }

    // -------------------------------------------------------------------------
    // 2. copyId = 49..188 : 7 道高压喷射激流束（单色直束自动射穿目标并向后喷出 1.75 格分叉尾流！）
    // -------------------------------------------------------------------------
    if (copyId < 189) {
        int id = copyId - 49;
        int slot = id / 20;
        int sub  = id % 20;
        int seg  = sub / 2;
        int plane = sub % 2;

        vec4 tgt = getTarget(slot);
        if (tgt.w < 0.05) { discardVert(); return; }

        vec3 src = getSource(slot);
        vec3 baseEntry = getEntry(slot);
        vec3 dynEntry = OrbitSim > 0.5
            ? mix(baseEntry, RainbowSource, clamp(Focus * RainbowActive, 0.0, 1.0))
            : baseEntry;

        float slotIgnite = clamp(BeamIgnite * 1.20 - float(slot) * 0.025, 0.0, 1.0);
        if (slotIgnite <= 0.01) { discardVert(); return; }
        vec3 curEnd = mix(src, dynEntry, 1.0 - pow(1.0 - slotIgnite, 3.0));

        bool joinsLens = (getMeeting(slot).w > 0.5) || (OrbitSim > 0.5 && Focus * RainbowActive > 0.35);
        // Target.w = 1.0 + overshootBlocks；直射敌人的单色激流贯穿目标穿出一小段距离！
        float overshoot = joinsLens ? 0.0 : max(tgt.w - 1.0, 0.0) * slotIgnite;

        float slotKey = Seed * 0.71 + float(slot + 1) * 11.3;
        float widthVar = 0.88 + 0.26 * puresnowHash01(slotKey + 9.0);
        float width = mix(0.185, 0.138, clamp(Focus, 0.0, 1.0)) * widthVar;
        float jitter = mix(0.065, 0.042, clamp(Focus, 0.0, 1.0)) * (0.75 + 0.55 * puresnowHash01(slotKey + 4.0));

        vec3 wp;
        float uCoord, exitZ;
        if (!emitJetTorrent(src, curEnd, overshoot, seg, 10, plane, width, along, across, joinsLens ? 0.54 : 0.0, ShutterClose, slotKey, jitter, wp, uCoord, exitZ)) {
            discardVert();
            return;
        }

        float totalLen = max(length(curEnd - src) + overshoot, 0.25);
        vBeamUV = vec2(uCoord * totalLen * (0.52 + 0.18 * puresnowHash01(slotKey)), across);
        vTint = puresnowWavelength(slot);
        vEndFade = smoothstep(0.0, 0.04, uCoord) * (joinsLens ? 1.0 : (1.0 - smoothstep(0.75, 1.0, exitZ) * 0.75));
        vExitZone = exitZ;
        vKind = (plane == 0) ? 0 : 1;
        vRainbow = 0.0;
        vGain = slotIgnite * closeFade * (plane == 0 ? 1.05 : 0.76);
        vPinch = pinchBoost;
        vSlotSeed = fract(slotKey * 0.19);
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    // -------------------------------------------------------------------------
    // 3. copyId = 189..412 : 合束/完整虹色高压主喷射激流（射穿目标并向后暴烈穿出 2.0~2.65 格激流尾羽！）
    // -------------------------------------------------------------------------
    if (copyId < 413) {
        int id = copyId - 189;
        int slot = id / 32;
        int sub  = id % 32;
        int seg  = sub / 2;
        int plane = sub % 2;

        vec4 meet = getMeeting(slot);
        int mask = int(meet.w + 0.5);
        vec4 tgt = getTarget(slot);
        vec3 trunkStart = meet.xyz;
        vec3 trunkHitEnd = tgt.xyz;
        float rbFlag = 0.0;
        float count = 1.0;
        vec3 tint = PURESNOW_WHITE;
        float activeGain = 0.0;
        float overshoot = 0.0;

        if (OrbitSim > 0.5 && RainbowActive > 0.01 && mask == 0) {
            if (slot != 0) { discardVert(); return; }
            float reach = smoothstep(0.0, 0.28, RainbowActive);
            trunkStart = RainbowSource;
            trunkHitEnd = mix(RainbowSource, RainbowTarget, reach);
            rbFlag = 1.0;
            count = 7.0;
            activeGain = clamp(RainbowActive, 0.0, 1.0) * BeamIgnite;
            overshoot = max(Target3.w - 1.0, 0.0) * reach;
        } else {
            if (tgt.w < 0.05 || mask == 0 || (mask & ((1 << slot) - 1)) != 0) {
                discardVert();
                return;
            }
            if (mask == 127) {
                rbFlag = 1.0;
                count = 7.0;
                trunkStart = RainbowActive > 0.5 ? RainbowSource : meet.xyz;
                trunkHitEnd = RainbowActive > 0.5 ? RainbowTarget : trunkHitEnd;
            } else {
                tint = puresnowMixedColor(mask, count);
            }
            activeGain = BeamIgnite;
            overshoot = max(tgt.w - 1.0, 0.0);
        }

        float slotKey = Seed * 1.13 + float(slot + 1) * 23.7;
        float baseW = rbFlag > 0.5 ? 0.42 : (0.185 * sqrt(max(count, 1.0)));
        float jitter = rbFlag > 0.5 ? 0.055 : 0.065;

        vec3 wp;
        float uCoord, exitZ;
        if (!emitJetTorrent(trunkStart, trunkHitEnd, overshoot, seg, 16, plane, baseW, along, across, 0.0, ShutterClose, slotKey, jitter, wp, uCoord, exitZ)) {
            discardVert();
            return;
        }

        float totalLen = max(length(trunkHitEnd - trunkStart) + overshoot, 0.25);
        vBeamUV = vec2(uCoord * totalLen * 0.48, across);
        vTint = tint;
        vEndFade = smoothstep(0.0, 0.04, uCoord) * (1.0 - smoothstep(0.72, 1.0, exitZ) * 0.78);
        vExitZone = exitZ;
        vKind = (plane == 0) ? 0 : 1;
        vRainbow = rbFlag;
        vGain = activeGain * closeFade * (plane == 0 ? 1.15 : 0.82);
        vPinch = pinchBoost;
        vSlotSeed = fract(slotKey * 0.27);
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    // -------------------------------------------------------------------------
    // 4. copyId = 413..700 : 全距离不断裂 6 股螺旋激流彩带（一并射穿目标并在穿出段向外张开喷流尾花！）
    // -------------------------------------------------------------------------
    int hid = copyId - 413;
    if (hid >= 288) { discardVert(); return; }

    float rbPower = clamp(RainbowActive, 0.0, 1.0) * BeamIgnite * closeFade;
    if (rbPower <= 0.01) { discardVert(); return; }

    float rbOvershoot = OrbitSim > 0.5 ? max(Target3.w - 1.0, 0.0) : max(Target0.w - 1.0, 0.0);
    vec3 hitDelta = RainbowTarget - RainbowSource;
    float hitLen = length(hitDelta);
    if (hitLen < 0.08) { discardVert(); return; }
    vec3 rbAxis = hitDelta / hitLen;
    vec3 fullTarget = RainbowTarget + rbAxis * rbOvershoot;

    float shutterStart = smoothstep(0.18, 0.96, ShutterClose);
    vec3 sStart = mix(RainbowSource, fullTarget, shutterStart);
    vec3 rbDelta = fullTarget - sStart;
    float rbExtent = length(rbDelta);
    if (rbExtent < 0.08) { discardVert(); return; }
    vec3 rbSide, rbUp;
    puresnowBasis(rbAxis, rbSide, rbUp);

    float uHit = rbOvershoot > 0.01 ? clamp(hitLen / (hitLen + rbOvershoot), 0.15, 0.99) : 1.0;

    int strand = hid / 48;
    int seg    = hid % 48;
    float u0 = float(seg) / 48.0;
    float u1 = float(seg + 1) / 48.0;

    float pinch = mix(1.0, 0.04, smoothstep(0.0, 0.72, ShutterClose));
    float sKey = Seed * 0.9 + float(strand + 1) * 19.1;
    float rHash1 = puresnowHash01(sKey + 1.0);
    float rHash2 = puresnowHash01(sKey + 5.0);
    bool isWhiteAccent = (strand == 5);
    float spinDir = (strand % 2 == 0) ? 1.0 : -1.0;

    float pitchBlocks = 3.8 + rHash1 * 2.4;
    float spinSpeed   = (6.2 + rHash2 * 4.5) * spinDir;
    float baseRad     = isWhiteAccent ? 0.26 : (0.36 + 0.24 * rHash1);
    float trunkKey    = Seed * 1.13 + 23.7;

    float alongU = mix(u0, u1, along);
    float exitZ = uHit < 0.995 ? clamp((alongU - uHit) / max(1.0 - uHit, 0.015), 0.0, 1.0) : 0.0;

    vec3 spiralPts[3];
    float spiralEnv = 0.0;
    for (int k = 0; k < 3; ++k) {
        float uk = k == 0 ? alongU : (k == 1 ? max(0.0, alongU - 0.008) : min(1.0, alongU + 0.008));
        float dk = uk * rbExtent;
        float dummyScale;
        vec3 spineCenter = evalJetPoint(sStart, rbAxis, rbSide, rbUp, rbExtent, uk, uHit, trunkKey, 0.055, dummyScale);

        float exUk = uHit < 0.995 ? clamp((uk - uHit) / max(1.0 - uHit, 0.015), 0.0, 1.0) : 0.0;
        float startCap = smoothstep(0.0, min(0.45, rbExtent * 0.20), dk);
        // 穿出目标后螺旋激流先略微向外炸开飞溅 (1.0 + 0.55*exUk)，随后迅速削尖消散！
        float exitSpray = (1.0 + 0.55 * exUk) * (1.0 - smoothstep(0.25, 1.0, exUk));
        float endEnv = startCap * (uHit < 0.995 ? exitSpray : (1.0 - smoothstep(rbExtent - 0.55, rbExtent, dk)));
        if (k == 0) spiralEnv = clamp(endEnv, 0.0, 1.4);

        float breath = 0.76 + 0.34 * abs(sin(dk * 0.65 - Time * 4.5 + float(strand) * 1.1));
        float ph = (dk / pitchBlocks) * PS_TAU - Time * spinSpeed + float(strand) * (PS_TAU / 6.0);
        float rad = baseRad * breath * endEnv * pinch;
        spiralPts[k] = spineCenter + (rbSide * cos(ph) + rbUp * sin(ph)) * rad;
    }

    vec3 tang = spiralPts[2] - spiralPts[1];
    if (length(tang) < 1e-5) { discardVert(); return; }
    vec3 perp = cross(tang, CameraPosition - spiralPts[0]);
    float pLen = length(perp);
    perp = pLen > 1e-5 ? perp / pLen : rbSide;

    float worldAlong = alongU * rbExtent;
    float ribbonW = (isWhiteAccent ? 0.046 : (0.058 + 0.028 * rHash2)) * min(spiralEnv, 1.0) * pinch;
    vec3 wp = spiralPts[0] + perp * (across * ribbonW);

    vBeamUV = vec2(worldAlong * 0.55, across);
    vTint = isWhiteAccent
        ? COHERENT_CORE_WHITE
        : puresnowCelSpectrum(float(strand) / 5.0 + worldAlong * 0.065 - Time * 0.35);
    vEndFade = clamp(spiralEnv, 0.0, 1.0);
    vExitZone = exitZ;
    vKind = 3;
    vRainbow = isWhiteAccent ? 0.0 : 1.0;
    vGain = rbPower * (isWhiteAccent ? 1.05 : 1.18);
    vPinch = pinchBoost;
    vSlotSeed = rHash1;
    gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
}
