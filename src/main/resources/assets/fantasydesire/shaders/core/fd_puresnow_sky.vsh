#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Time;
uniform float CoronaStrength;
uniform float FocusBoost;
uniform float Seed;

out vec3 vSkyDir;
out vec4 vArcCoord;       // x = 实际环弧进度 u (0..shootReach), y = 横向 across (-1..1), z = 当前可见段 uNorm (0..1), w = shootReach
flat out int vMode;       // 0 = 原版流动彩虹日冕天空盒, 1 = 以 XZ 地平线两点为直径直接越过天穹的环状日珥
flat out float vOpacity;
flat out float vColorSeed;
flat out float vThinning;

const int ARC_COUNT = 8;
const int ARC_SEGS  = 48;

// 以 XZ 地平线边缘点 A 到另一随机边缘点 B 为直径的半圆环，直接高高越过天穹！
vec3 evalVaultRing(vec3 centerM, vec3 axisU, vec3 axisY, float rRing, float u) {
    // 稍微向地平线以下延伸 0.045 rad，使环两端自然扎入地平线而不悬空
    float phi = mix(-0.045, PS_PI + 0.045, u);
    vec3 pos = centerM - cos(phi) * rRing * axisU + sin(phi) * rRing * axisY;
    return normalize(pos + vec3(0.0, 1e-5, 0.0));
}

void main() {
    int copyId = gl_VertexID / 6;
    if (copyId >= 6 + ARC_COUNT * ARC_SEGS || CoronaStrength <= 0.002) {
        vSkyDir = vec3(0.0, 1.0, 0.0);
        vArcCoord = vec4(0.0, 0.0, 0.0, 1.0);
        vMode = 0;
        vOpacity = 0.0;
        vColorSeed = 0.0;
        vThinning = 1.0;
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    mat4 rotView = mat4(mat3(ModelViewMat));

    // -------------------------------------------------------------------------
    // Mode 0 (copyId = 0..5) : 完整保留之前那版的天空盒流动彩虹日冕、太阳光轮与四角闪烁星！
    // -------------------------------------------------------------------------
    if (copyId < 6) {
        vec2 q = UV0 * 2.0 - 1.0;
        vec3 dir;
        if (copyId == 0)      dir = vec3( 1.0,  q.y, -q.x);
        else if (copyId == 1) dir = vec3(-1.0,  q.y,  q.x);
        else if (copyId == 2) dir = vec3( q.x,  1.0, -q.y);
        else if (copyId == 3) dir = vec3( q.x, -1.0,  q.y);
        else if (copyId == 4) dir = vec3( q.x,  q.y,  1.0);
        else                  dir = vec3(-q.x,  q.y, -1.0);

        vSkyDir = dir;
        vArcCoord = vec4(UV0, 0.0, 1.0);
        vMode = 0;
        vOpacity = clamp(CoronaStrength, 0.0, 1.25);
        vColorSeed = Seed;
        vThinning = 1.0;

        vec4 clip = ProjMat * (rotView * vec4(dir * 80.0, 1.0));
        gl_Position = clip.xyww;
        return;
    }

    // -------------------------------------------------------------------------
    // Mode 1 (copyId = 6..389) : 8 道越过天穹的巨型环状彩虹日珥
    //   - 几何：在 XZ 地平线圆周上取一个边缘点 A 与另一个随机远端边缘点 B，以 AB 为直径做成半圆环，直接越过天穹！
    //   - 演进：从 A 射出沿巨环越过天穹直抵 B -> 持续一段时间、彩虹光在环内滚滚流动 -> 慢慢变细变淡消失！
    // -------------------------------------------------------------------------
    int id = copyId - 6;
    int arcId = id / ARC_SEGS;
    int seg   = id % ARC_SEGS;

    float fa = float(arcId);
    float layerScale = arcId < 3 ? 1.22 : (arcId < 6 ? 0.90 : 0.62);
    float layerAlpha = arcId < 3 ? 0.96 : (arcId < 6 ? 0.76 : 0.56);

    float period = 3.2 + puresnowHash01(Seed + fa * 7.13) * 2.0;
    float tScaled = (Time + puresnowHash01(Seed + fa * 19.37) * 31.0) / period;
    float epoch = floor(tScaled);
    float cycle = fract(tScaled);

    if (cycle >= 0.86) {
        vSkyDir = vec3(0, 1, 0); vArcCoord = vec4(0, 0, 0, 1); vMode = 1; vOpacity = 0.0; vColorSeed = 0.0; vThinning = 0.0;
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }
    float life = cycle / 0.86; // 0.0 -> 1.0

    float eKey = Seed * 5.3 + fa * 31.7 + epoch * 59.1;

    // 1. XZ 平面圆周边缘起点 A
    float azA = fract((fa + 0.15 + 0.70 * puresnowHash01(eKey + 1.0)) / float(ARC_COUNT)) * PS_TAU + epoch * 2.39996;
    // 2. XZ 平面圆周另一侧随机边缘终点 B（跨度 112° ~ 170°，确保弦 AB 横跨天底、半圆环高高越过天穹且永不退化为过相机直线！）
    float sideSign = puresnowHash01(eKey + 2.0) > 0.5 ? 1.0 : -1.0;
    float deltaAz  = (1.96 + 1.01 * puresnowHash01(eKey + 3.0)) * sideSign;
    float azB = azA + deltaAz;

    vec3 pA = vec3(cos(azA), 0.0, sin(azA));
    vec3 pB = vec3(cos(azB), 0.0, sin(azB));

    // 以弦 AB 为直径构造越过天穹的半圆环：圆心 M = (A+B)/2，半径 rRing = |B-A|/2
    vec3 centerM = 0.5 * (pA + pB);
    vec3 halfVec = 0.5 * (pB - pA);
    float rRing  = max(length(halfVec), 0.25);
    vec3 axisU   = halfVec / rRing;

    // 环平面主轴向上越过天穹，辅以轻微倾角 (4°~13°) 让多道天穹巨环交错更富空间层次
    vec3 horizPerp = normalize(cross(vec3(0.0, 1.0, 0.0), axisU));
    if (dot(horizPerp, centerM) < 0.0) horizPerp = -horizPerp;
    float tilt = 0.07 + 0.15 * puresnowHash01(eKey + 4.0);
    vec3 axisY = normalize(cos(tilt) * vec3(0.0, 1.0, 0.0) + sin(tilt) * horizPerp);

    // 三阶段生命周期：
    // 1) 射出越穹阶段 (0.00 ~ 0.22)：从边缘点 A 飞速射出，划出巨环越过天穹直达另一边缘点 B
    float shootT = clamp(life / 0.22, 0.0, 1.0);
    float shootReach = 1.0 - pow(1.0 - shootT, 2.2);
    // 2) 持续流淌阶段 (0.22 ~ 0.56)：完整巨环横跨天穹，彩虹光在环内从 A 向 B 持续奔涌流淌
    // 3) 变细变淡消散阶段 (0.56 ~ 1.00)：整道天穹巨环慢慢变细为纤丝并淡出消隐
    float decay = clamp((life - 0.56) / 0.44, 0.0, 1.0);
    float easeRem = 1.0 - smoothstep(0.0, 1.0, decay);
    float birthSwell = smoothstep(0.0, 0.08, life);
    float breathe = 0.95 + 0.05 * sin(Time * 3.2 + fa * 1.7);

    float timeWidth = birthSwell * mix(0.03, 1.0, pow(easeRem, 0.84)) * breathe;
    float timeAlpha = birthSwell * pow(easeRem, 1.20);

    float along  = UV0.x;
    float across = UV0.y * 2.0 - 1.0;

    float u0 = float(seg) / float(ARC_SEGS);
    float u1 = float(seg + 1) / float(ARC_SEGS);
    float uNorm = mix(u0, u1, along);
    float u = uNorm * shootReach;
    if (shootReach <= 0.002) {
        vSkyDir = vec3(0, 1, 0); vArcCoord = vec4(0, 0, 0, 1); vMode = 1; vOpacity = 0.0; vColorSeed = 0.0; vThinning = 0.0;
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    vec3 dirCenter = evalVaultRing(centerM, axisU, axisY, rRing, u);
    vec3 dirPrev   = evalVaultRing(centerM, axisU, axisY, rRing, max(0.0, u - 0.012));
    vec3 dirNext   = evalVaultRing(centerM, axisU, axisY, rRing, min(1.0, u + 0.012));
    vec3 tang   = normalize(dirNext - dirPrev + vec3(1e-5));
    vec3 binorm = normalize(cross(tang, dirCenter));

    // 环顶略饱满、两端稳健扎入地平线；保持几何带宽非零避免梯形对角线折痕，射出前端尖梢在片元内逐像素裁出
    float archBelly = 0.82 + 0.26 * sin(u * PS_PI);
    float angularHalfWidth = (0.026 + 0.014 * puresnowHash01(eKey + 8.0))
                           * layerScale * archBelly * timeWidth * (1.0 + 0.15 * FocusBoost);

    vec3 finalDir = normalize(dirCenter + binorm * (across * angularHalfWidth));

    vSkyDir = finalDir;
    vArcCoord = vec4(u, across, uNorm, shootReach);
    vMode = 1;
    vOpacity = clamp(CoronaStrength, 0.0, 1.25) * layerAlpha * timeAlpha;
    vColorSeed = puresnowHash01(eKey + 9.0) * 10.0;
    vThinning = timeWidth;

    vec4 clip = ProjMat * (rotView * vec4(finalDir * 80.0, 1.0));
    gl_Position = clip.xyww;
}
