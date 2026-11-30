#version 150
#moj_import <fantasydesire:fd_twin_celestial_common.glsl>

in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 ArenaDir;
uniform float TimeSeconds;
uniform float SkyStrength;
uniform float Charge;
uniform float CollideElapsedSec; // < 0 表示未触发碰撞演出；>= 0 表示叠满众星爆炸触发后的平滑经过秒数
uniform float Seed;

out vec3 vSkyRay;
out vec2 vElemUV;
flat out int vLayerKind; // 0=宇宙星云与景观繁星, 1=天狼星彗尾, 2=猎户星彗尾, 3=天狼星本体与辉光, 4=猎户星本体与辉光, 5=双星碰撞星闪
flat out float vElemGain;
flat out float vElemAux;

const int TRAIL_SEGS = 36;
const int TOTAL_COPIES = 6 + TRAIL_SEGS * 2 + 4 + 4; // 86 copies
const float SKY_ORBIT_OMEGA = 2.25;
const float COLLIDE_APPROACH_SEC = 0.62;
const float COLLIDE_TOTAL_SEC = 1.85;

void collapseSkyVert() {
    vSkyRay = vec3(0.0, 1.0, 0.0);
    vElemUV = vec2(0.0);
    vLayerKind = 0;
    vElemGain = 0.0;
    vElemAux = 0.0;
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}

void buildArenaBasis(out vec3 center, out vec3 east, out vec3 north) {
    vec2 horiz = ArenaDir.xz;
    float hLen = length(horiz);
    vec2 hDir = hLen > 1e-4 ? (horiz / hLen) : vec2(0.0, -1.0);
    float elev = clamp(ArenaDir.y, 0.28, 0.78);
    float cosEl = sqrt(max(1.0 - elev * elev, 0.05));
    center = normalize(vec3(hDir.x * cosEl, elev, hDir.y * cosEl));
    vec3 upRef = vec3(0.0, 1.0, 0.0);
    east = twinSafeNormalize(cross(upRef, center), vec3(1.0, 0.0, 0.0));
    north = twinSafeNormalize(cross(center, east), vec3(0.0, 1.0, 0.0));
}

// ---------------------------------------------------------------------------
// 《Jade 之影：众星》零瞬移苍穹双星轨道方程：
//   1. 恒定角速度 SKY_ORBIT_OMEGA，彻底杜绝 Charge 增减时的相位跳变瞬移！
//   2. 平时仅平滑互相画圈追逐；仅当叠满众星引爆（且内置冷却就绪）使 CollideElapsedSec 从 0.0s 起步时：
//      - tau <= 0.0s 时收束量与一阶导数精确为 0（启动瞬间 100% 零位移跳变）；
//      - 0.00s -> 0.62s 沿平滑螺旋弧线从容收轨靠拢并在 0.62s 碰撞交汇；
//      - 0.62s -> 1.85s 顺着切线惯性平滑舒展回外圈轨道！
// ---------------------------------------------------------------------------
vec3 evalDuelStarDirection(bool isOrion, float dtSec, vec3 center, vec3 east, vec3 north) {
    float t = TimeSeconds - dtSec;
    float basePhase = t * SKY_ORBIT_OMEGA + Seed * 1.3 + (isOrion ? TWIN_PI : 0.0);
    float precess = t * 0.34 + Seed * 0.7;

    float collidePinch = 0.0;
    if (CollideElapsedSec >= 0.0) {
        float tau = CollideElapsedSec - dtSec;
        if (tau > 0.0 && tau < COLLIDE_TOTAL_SEC) {
            float approach = smoothstep(0.0, COLLIDE_APPROACH_SEC, tau);
            float depart   = 1.0 - smoothstep(COLLIDE_APPROACH_SEC, COLLIDE_TOTAL_SEC, tau);
            collidePinch = approach * depart * 0.96;
        }
    }

    float rMajor = (0.240 + 0.022 * sin(t * 1.25)) * (1.0 - collidePinch * 0.94);
    float rMinor = (0.122 + 0.018 * cos(t * 1.05)) * (1.0 - collidePinch * 0.98);

    float smoothPhase = basePhase + 0.22 * sin(t * 1.4);
    vec2 ellipse = vec2(cos(smoothPhase) * rMajor, sin(smoothPhase) * rMinor);

    float tiltWobble = sin(precess) * 0.26;
    float ct = cos(tiltWobble), st = sin(tiltWobble);
    vec2 rotated = vec2(ellipse.x * ct - ellipse.y * st, ellipse.x * st + ellipse.y * ct);
    return normalize(center + east * rotated.x + north * rotated.y);
}

void emitSkyBillboard(vec3 starDir, float angularHalfSize, float rollAngle, float along, float across, out vec3 outDir) {
    vec3 upRef = abs(starDir.y) < 0.94 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 right = twinSafeNormalize(cross(upRef, starDir), vec3(1.0, 0.0, 0.0));
    vec3 up    = twinSafeNormalize(cross(starDir, right), vec3(0.0, 1.0, 0.0));
    float c = cos(rollAngle);
    float s = sin(rollAngle);
    vec3 rRot = right * c + up * s;
    vec3 uRot = -right * s + up * c;
    outDir = normalize(starDir + (rRot * (along * 2.0 - 1.0) + uRot * across) * angularHalfSize);
}

void main() {
    int copyId = gl_VertexID / 6;
    float zeroKeep = (Position.x - Position.x) * 0.0;
    float along = clamp(UV0.x + zeroKeep, 0.0, 1.0);
    float across = UV0.y * 2.0 - 1.0;

    if (copyId >= TOTAL_COPIES || SkyStrength <= 0.002) {
        collapseSkyVert();
        return;
    }

    mat4 rotView = mat4(mat3(ModelViewMat));

    // 1. copyId = 0..5: 6 个立方体天空盒面（深邃宇宙星云背景 + 多层次景观繁星）
    if (copyId < 6) {
        vec2 q = UV0 * 2.0 - 1.0;
        vec3 dir;
        if (copyId == 0)      dir = vec3( 1.0,  q.y, -q.x);
        else if (copyId == 1) dir = vec3(-1.0,  q.y,  q.x);
        else if (copyId == 2) dir = vec3( q.x,  1.0, -q.y);
        else if (copyId == 3) dir = vec3( q.x, -1.0,  q.y);
        else if (copyId == 4) dir = vec3( q.x,  q.y,  1.0);
        else                  dir = vec3(-q.x,  q.y, -1.0);

        vSkyRay = dir;
        vElemUV = UV0;
        vLayerKind = 0;
        vElemGain = clamp(SkyStrength, 0.0, 1.0);
        vElemAux = Charge;

        vec4 clip = ProjMat * (rotView * vec4(dir * 80.0, 1.0));
        gl_Position = clip.xyww;
        return;
    }

    vec3 arenaCenter, arenaEast, arenaNorth;
    buildArenaBasis(arenaCenter, arenaEast, arenaNorth);

    // 碰撞交汇时刻（tau ≈ 0.62s）的平滑增亮系数
    float contactGlow = 0.0;
    if (CollideElapsedSec > 0.0 && CollideElapsedSec < COLLIDE_TOTAL_SEC) {
        contactGlow = exp(-pow((CollideElapsedSec - COLLIDE_APPROACH_SEC) / 0.22, 2.0));
    }

    // 2. copyId = 6..77: 两颗决斗星辰的 36 段连续历史弧形彗尾
    if (copyId < 6 + TRAIL_SEGS * 2) {
        int localId = copyId - 6;
        bool isOrion = (localId >= TRAIL_SEGS);
        int seg = localId % TRAIL_SEGS;

        float u0 = float(seg) / float(TRAIL_SEGS);
        float u1 = float(seg + 1) / float(TRAIL_SEGS);
        float u = mix(u0, u1, along);

        // 恒定历史时间跨度 0.96s，避免 Charge 跳变时尾迹长度抖动！
        float trailSpanSec = 0.96;
        float dt = u * trailSpanSec;
        float eps = 0.012;

        vec3 pCur  = evalDuelStarDirection(isOrion, dt, arenaCenter, arenaEast, arenaNorth);
        vec3 pPrev = evalDuelStarDirection(isOrion, max(0.0, dt - eps), arenaCenter, arenaEast, arenaNorth);
        vec3 pNext = evalDuelStarDirection(isOrion, dt + eps, arenaCenter, arenaEast, arenaNorth);

        vec3 tang = twinSafeNormalize(pNext - pPrev, arenaEast);
        vec3 binorm = twinSafeNormalize(cross(tang, pCur), arenaNorth);

        float widthProfile = mix(1.0, 0.16, pow(u, 0.78)) * mix(0.75, 1.0, smoothstep(0.0, 0.05, u));
        float halfAngWidth = 0.056 * widthProfile;

        vec3 finalDir = normalize(pCur + binorm * (across * halfAngWidth));
        vSkyRay = finalDir;
        vElemUV = vec2(u, UV0.y);
        vLayerKind = isOrion ? 2 : 1;
        vElemGain = clamp(SkyStrength, 0.0, 1.0) * (0.88 + 0.24 * Charge + 0.25 * contactGlow) * (1.0 - smoothstep(0.75, 1.0, u));
        vElemAux = Charge;

        vec4 clip = ProjMat * (rotView * vec4(finalDir * 80.0, 1.0));
        gl_Position = clip.xyww;
        return;
    }

    // 3. copyId = 78..81: 天狼星 Sirius 与猎户星 Orion 本体恒星核心 + 宽裕无裁剪辉光面片
    if (copyId < 82) {
        int starLocal = copyId - 78;
        bool isOrion = (starLocal >= 2);
        bool isOuterHalo = ((starLocal % 2) == 0);

        vec3 starDir = evalDuelStarDirection(isOrion, 0.0, arenaCenter, arenaEast, arenaNorth);
        float breathe = 1.0 + 0.07 * sin(TimeSeconds * 6.8 + (isOrion ? 2.1 : 0.0));
        float boost = 1.0 + 0.14 * contactGlow;

        // 赋予宽裕的面片半角尺寸，确保指数衰减日冕柔晕在抵达面片边界前彻底归零，绝不产生裁剪边
        float halfSize = (isOuterHalo ? 0.185 : 0.088) * breathe * boost;
        float spinAngle = (isOuterHalo ? -TimeSeconds * 0.30 : TimeSeconds * 0.48) + (isOrion ? 0.55 : 0.12);

        vec3 outDir;
        emitSkyBillboard(starDir, halfSize, spinAngle, along, across, outDir);
        vSkyRay = outDir;
        vElemUV = UV0;
        vLayerKind = isOrion ? 4 : 3;
        // 双星真正相撞峰值瞬间，双星本体微弱让路给 Layer 5 相撞星闪，防止 6 层叠加过曝成实心白斑
        float mergeYield = 1.0 - 0.38 * contactGlow;
        vElemGain = clamp(SkyStrength, 0.0, 1.0) * mergeYield * (0.90 + 0.15 * Charge);
        vElemAux = isOuterHalo ? 0.0 : 1.0;

        vec4 clip = ProjMat * (rotView * vec4(outDir * 80.0, 1.0));
        gl_Position = clip.xyww;
        return;
    }

    // 4. copyId = 82..85: 仅在双星平滑旋入真正碰在一起时（0.40s ~ 1.38s）绽放无裁剪天体交汇星芒与星冕波！
    int fxId = copyId - 82;
    float flashStart = COLLIDE_APPROACH_SEC - 0.18;
    float flashDur = 0.96;
    if (CollideElapsedSec < flashStart || CollideElapsedSec >= flashStart + flashDur) {
        collapseSkyVert();
        return;
    }

    float p = (CollideElapsedSec - flashStart) / flashDur;
    vec3 sDirA = evalDuelStarDirection(false, 0.0, arenaCenter, arenaEast, arenaNorth);
    vec3 sDirB = evalDuelStarDirection(true, 0.0, arenaCenter, arenaEast, arenaNorth);
    vec3 impactCenter = twinSafeNormalize(sDirA + sDirB, arenaCenter);

    float fade = smoothstep(0.0, 0.20, p) * (1.0 - smoothstep(0.32, 1.0, p));
    if (fade <= 0.004) {
        collapseSkyVert();
        return;
    }

    float halfSize;
    float auxType;
    if (fxId < 2) {
        // 宽裕承载面 + 内部收敛星针与双极日冕柔晕，100% 杜绝圆形裁剪框与硬光斑
        halfSize = (0.21 + 0.21 * (1.0 - pow(1.0 - p, 2.4))) * (fxId == 0 ? 1.0 : 0.78);
        auxType = float(fxId);
    } else {
        float ringExpand = 1.0 - pow(1.0 - p, 2.5);
        halfSize = 0.11 + (fxId == 2 ? 0.44 : 0.30) * ringExpand;
        auxType = fxId == 2 ? 2.0 : 3.0;
    }

    vec3 outDir;
    emitSkyBillboard(impactCenter, halfSize, Seed * 0.5 + float(fxId) * 0.785 + p * 0.25, along, across, outDir);
    vSkyRay = outDir;
    vElemUV = UV0;
    vLayerKind = 5;
    vElemGain = clamp(SkyStrength, 0.0, 1.0) * fade * 0.90;
    vElemAux = auxType;

    vec4 clip = ProjMat * (rotView * vec4(outDir * 80.0, 1.0));
    gl_Position = clip.xyww;
}
