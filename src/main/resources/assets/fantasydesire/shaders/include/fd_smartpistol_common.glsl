#ifndef FD_SMARTPISTOL_COMMON_GLSL
#define FD_SMARTPISTOL_COMMON_GLSL

// =============================================================================
// SmartPistol 超 SA「终焉裁决协议」公共色板、硬表面光照、电路矩阵解构与运动学工具
// 物理材质母题：哑光炭黑/冷银钛甲外骨骼 × 45° 切角战术 HUD × 电磁制退器枪焰
// =============================================================================

const vec3 SP_ARMOR_DARK   = vec3(0.075, 0.090, 0.114); // 深炭黑吸收暗部锚点
const vec3 SP_ARMOR_MID    = vec3(0.245, 0.280, 0.325); // 军工枪铁钛灰
const vec3 SP_ARMOR_SILVER = vec3(0.760, 0.825, 0.885); // 冷银金属倒角高光
const vec3 SP_HUD_BACK     = vec3(0.035, 0.055, 0.082); // 护目镜暗炭衬底

const vec3 SP_CYAN         = vec3(0.040, 0.960, 1.000); // 合击 A：冰川霓虹青 (#00F5FF)
const vec3 SP_ACID_GREEN   = vec3(0.600, 1.000, 0.080); // 合击 B：激光黄绿 (#99FF00)
const vec3 SP_AMBER        = vec3(1.000, 0.540, 0.040); // 哨兵常规：警示琥珀橙 (#FF8800)
const vec3 SP_OVERCLOCK    = vec3(1.000, 0.110, 0.040); // 哨兵过载：高危警戒红 (#FF1A00)
const vec3 SP_DEPLETED     = vec3(0.280, 0.095, 0.105); // 空匣休眠告警微红

const float SP_PI = 3.14159265;

vec3 spRotX(vec3 p, float a) {
    float c = cos(a), s = sin(a);
    return vec3(p.x, p.y * c - p.z * s, p.y * s + p.z * c);
}

vec3 spRotY(vec3 p, float a) {
    float c = cos(a), s = sin(a);
    return vec3(p.x * c + p.z * s, p.y, -p.x * s + p.z * c);
}

vec3 spRotZ(vec3 p, float a) {
    float c = cos(a), s = sin(a);
    return vec3(p.x * c - p.y * s, p.x * s + p.y * c, p.z);
}

vec3 spSafeNormalize(vec3 v, vec3 fallback) {
    float l2 = dot(v, v);
    return l2 > 1e-8 ? v * inversesqrt(l2) : fallback;
}

// 构造局部 +Z 指向 forward 的正交基 (right, up, fwd)
void spBuildBasis(vec3 dir, out vec3 right, out vec3 up, out vec3 fwd) {
    fwd = spSafeNormalize(dir, vec3(0.0, 0.0, 1.0));
    vec3 refUp = abs(fwd.y) < 0.96 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    right = spSafeNormalize(cross(refUp, fwd), vec3(1.0, 0.0, 0.0));
    up = cross(fwd, right);
}

// 玩家水平躯干空间 -> 相对世界空间（与 EntityPhantomGun.anchor 的 yRot(-yBodyRot) 严格同源！）
// Minecraft Vec3.yRot(rad): x' = x*cos + z*sin, z' = -x*sin + z*cos
vec3 spBodyToWorld(vec3 localPos, float bodyYawRad) {
    return spRotY(localPos, -bodyYawRad);
}

// 四枪在躯干局部空间的精确锚点（匹配 EntityPhantomGun.anchor）
vec3 spSlotAnchorLocal(int slot, float heightScale) {
    float bbH = 1.80 * max(0.4, heightScale);
    float side = ((slot == 0 || slot == 2) ? 1.0 : -1.0) * (slot < 2 ? 0.85 : 0.65);
    float h = slot < 2 ? (bbH * 0.75) : (bbH + 0.35);
    return vec3(side, h, -0.15);
}

// 统一槽位能量色：A 青 / B 绿 / 哨兵橙 / 过载红 / 空匣告警暗红
vec3 spSlotAccent(int slot, vec4 slotModes, float overclock, vec4 slotAmmo, float timeSec) {
    if (slot == 0) {
        vec3 c = mix(SP_CYAN, SP_ACID_GREEN, clamp(slotModes.x, 0.0, 1.0));
        float low = smoothstep(0.0, 0.04, slotAmmo.x);
        float blink = 0.55 + 0.45 * sin(timeSec * 8.0);
        return mix(SP_DEPLETED * blink, c, low);
    }
    if (slot == 1) {
        vec3 c = mix(SP_CYAN, SP_ACID_GREEN, clamp(slotModes.y, 0.0, 1.0));
        float low = smoothstep(0.0, 0.04, slotAmmo.y);
        float blink = 0.55 + 0.45 * sin(timeSec * 8.0 + 1.4);
        return mix(SP_DEPLETED * blink, c, low);
    }
    vec3 sentryBase = mix(SP_AMBER, SP_OVERCLOCK, clamp(overclock, 0.0, 1.0));
    float ammo = slot == 2 ? slotAmmo.z : slotAmmo.w;
    if (ammo <= 0.001) {
        float pulse = 0.35 + 0.35 * sin(timeSec * 4.5 + float(slot));
        return SP_DEPLETED * pulse;
    }
    return sentryBase;
}

// 高光 > 0.75 软滚降与克制退饱和，防止纯白刺眼或荧光溢出
vec3 spRollOff(vec3 c) {
    float lum = max(max(c.r, c.g), c.b);
    if (lum <= 0.75) return max(c, vec3(0.0));
    float excess = lum - 0.75;
    float mapped = 0.75 + 0.52 * (1.0 - exp(-excess * 1.45));
    vec3 scaled = c * (mapped / max(lum, 1e-5));
    float desat = clamp((mapped - 0.85) * 0.55, 0.0, 0.48);
    float gray = dot(scaled, vec3(0.299, 0.587, 0.114));
    return mix(scaled, vec3(gray * 1.06), desat);
}

// 军工硬表面三点战术光照（哑光碳黑暗部 + 冷银金属菲涅尔 + 微妙环境反射）
vec3 spHardSurfaceLight(vec3 N, vec3 V, vec3 albedo, float metallic, float roughness, float ao, vec3 accentHint) {
    vec3 n = spSafeNormalize(N, vec3(0.0, 1.0, 0.0));
    vec3 v = spSafeNormalize(V, vec3(0.0, 0.0, 1.0));
    if (dot(n, v) < 0.0) n = -n;

    vec3 keyDir = normalize(vec3(0.42, 0.78, 0.46));
    vec3 fillDir = normalize(vec3(-0.65, 0.25, -0.71));
    float ndlKey = max(dot(n, keyDir), 0.0);
    float ndlFill = max(dot(n, fillDir), 0.0);
    float ndv = clamp(dot(n, v), 0.0, 1.0);

    // 半球环境光（冷天顶 / 深炭地反射，保留暗部锚点层次）
    vec3 hemi = mix(vec3(0.11, 0.13, 0.16), vec3(0.36, 0.41, 0.48), n.y * 0.5 + 0.5);
    vec3 diff = albedo * (hemi + vec3(0.86, 0.90, 0.96) * ndlKey * 0.85 + vec3(0.32, 0.39, 0.48) * ndlFill * 0.35);

    // Blinn-Phong 硬表面金属镜面高光
    vec3 H = spSafeNormalize(keyDir + v, keyDir);
    float shininess = mix(96.0, 14.0, clamp(roughness, 0.0, 1.0));
    float spec = pow(max(dot(n, H), 0.0), shininess) * mix(0.22, 1.15, metallic);
    vec3 specCol = mix(vec3(0.85, 0.90, 0.96), SP_ARMOR_SILVER, metallic) * spec;

    // 锐利菲涅尔冷金属轮廓边 + 极克制的槽位环境回光
    float fresnel = pow(1.0 - ndv, 3.2);
    vec3 rim = mix(SP_ARMOR_SILVER * 0.45, accentHint * 0.55, 0.32) * fresnel * (0.45 + 0.55 * metallic);

    return (diff + specCol) * mix(0.42, 1.0, ao) + rim;
}

// 曼哈顿电路矩阵扫描构建 / 解构函数（返回 0..1 可见度，edgeGlow 返回紧凑锐利前沿）
float spCircuitDissolve(float latticeVal, float alongOrder, float progress, float edgeWidth, out float edgeGlow) {
    if (progress >= 0.995) {
        edgeGlow = 0.0;
        return 1.0;
    }
    if (progress <= 0.005) {
        edgeGlow = 0.0;
        return 0.0;
    }
    // 沿骨架顺序占主导，叠加烘焙电路矩阵块偏移形成阶梯状纳米装配前沿
    float threshold = alongOrder * 0.68 + latticeVal * 0.32;
    float frontier = progress * (1.0 + edgeWidth * 2.2) - edgeWidth;
    float vis = step(threshold, frontier);
    float bandDist = abs(threshold - frontier);
    float activeMask = smoothstep(0.01, 0.08, progress) * (1.0 - smoothstep(0.92, 0.995, progress));
    edgeGlow = exp(-pow(bandDist / max(edgeWidth * 0.45, 0.005), 2.0)) * activeMask;
    return vis;
}

// 双层精密电路扫描前沿（分离极锐扫描核心线 coreLine 与柔和克制电子余晖 softHalo）
float spCircuitDissolveLayered(
    float latticeVal,
    float alongOrder,
    float progress,
    float edgeWidth,
    out float coreLine,
    out float softHalo
) {
    if (progress >= 0.995) {
        coreLine = 0.0;
        softHalo = 0.0;
        return 1.0;
    }
    if (progress <= 0.005) {
        coreLine = 0.0;
        softHalo = 0.0;
        return 0.0;
    }
    float threshold = alongOrder * 0.68 + latticeVal * 0.32;
    float frontier = progress * (1.0 + edgeWidth * 2.2) - edgeWidth;
    float vis = step(threshold, frontier);
    float signedDist = frontier - threshold; // >0 为已构建/尚未消隐侧
    float activeMask = smoothstep(0.01, 0.07, progress) * (1.0 - smoothstep(0.92, 0.995, progress));
    // 极锐 1px 级激光扫描核心前沿
    coreLine = exp(-pow(abs(signedDist) / max(edgeWidth * 0.24, 0.004), 2.0)) * activeMask;
    // 紧随实体的柔和本色电路微芒余晖（偏向已显现侧，避免体外糊边）
    float trail = signedDist >= 0.0
        ? exp(-signedDist / max(edgeWidth * 0.95, 0.01))
        : exp(signedDist / max(edgeWidth * 0.22, 0.005)) * 0.35;
    softHalo = trail * activeMask;
    return vis;
}

// 弹性过冲展开曲线（带极克制的机械锁止阻尼震荡）
float spElasticDeploy(float t) {
    float x = clamp(t, 0.0, 1.0);
    float ease = 1.0 - pow(1.0 - x, 3.0);
    float overshoot = sin(x * SP_PI) * exp(-x * 3.8) * 0.095;
    return clamp(ease + overshoot, 0.0, 1.08);
}

// 6 条全后置压低姿态动力节肢在背甲的球窝根部局部坐标：
//   0/1 = 左右外侧低姿对, 2/3 = 左右中侧支撑对, 4/5 = 左右后尾斜撑对
vec3 spLimbHipLocal(int idx, float heightScale) {
    float dH = (max(0.4, heightScale) - 1.0) * 1.80;
    float side = (idx == 0 || idx == 2 || idx == 4) ? 1.0 : -1.0;
    if (idx < 2) {
        return vec3(side * 0.215, 0.96 + dH * 0.75, -0.275);
    }
    if (idx < 4) {
        return vec3(side * 0.200, 1.14 + dH * 0.75, -0.325);
    }
    return vec3(side * 0.155, 1.30 + dH * 0.75, -0.355);
}

// 6 条全后置动力节肢在背甲折叠收纳态的初始足端局部坐标（用于部署展开与解除收折）
vec3 spLimbFoldedFootLocal(int idx, float heightScale) {
    float dH = (max(0.4, heightScale) - 1.0) * 1.80;
    float side = (idx == 0 || idx == 2 || idx == 4) ? 1.0 : -1.0;
    if (idx < 2) {
        return vec3(side * 0.44, 0.72 + dH * 0.75, -0.42);
    }
    if (idx < 4) {
        return vec3(side * 0.46, 0.96 + dH * 0.75, -0.54);
    }
    return vec3(side * 0.34, 1.18 + dH * 0.75, -0.60);
}

// 构造局部 +Y 对齐 surfaceNormal 的正交基（用于吸附足与平面接触环）
void spBuildSurfaceBasis(vec3 normalDir, vec3 refFwd, out vec3 right, out vec3 up, out vec3 fwd) {
    up = spSafeNormalize(normalDir, vec3(0.0, 1.0, 0.0));
    vec3 proj = refFwd - up * dot(refFwd, up);
    if (dot(proj, proj) < 1e-5) {
        vec3 alt = abs(up.z) < 0.9 ? vec3(0.0, 0.0, 1.0) : vec3(1.0, 0.0, 0.0);
        proj = alt - up * dot(alt, up);
    }
    fwd = spSafeNormalize(proj, vec3(0.0, 0.0, 1.0));
    right = spSafeNormalize(cross(up, fwd), vec3(1.0, 0.0, 0.0));
    fwd = cross(right, up);
}

// 精确 2-Bone Analytical IK 求解器（零拉伸刚体股节 L1 + 胫节 L2，永不 NaN / 不反折）
void spSolveLimbIK(
    vec3 hip,
    vec3 targetFoot,
    vec3 poleDir,
    float L1,
    float L2,
    out vec3 knee,
    out vec3 clampedFoot,
    out vec3 bendDir
) {
    vec3 toFoot = targetFoot - hip;
    float rawDist = length(toFoot);
    vec3 dir = rawDist > 1e-4 ? (toFoot / rawDist) : spSafeNormalize(poleDir, vec3(0.0, -1.0, 0.0));
    float minD = abs(L2 - L1) + 0.12;
    float maxD = L1 + L2 - 0.025;
    float d = clamp(rawDist, minD, maxD);
    clampedFoot = hip + dir * d;

    float a = (L1 * L1 - L2 * L2 + d * d) / (2.0 * d);
    float h = sqrt(max(L1 * L1 - a * a, 0.0001));

    vec3 perp = poleDir - dir * dot(poleDir, dir);
    if (dot(perp, perp) < 1e-5) {
        vec3 alt = abs(dir.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
        perp = alt - dir * dot(alt, dir);
    }
    bendDir = spSafeNormalize(perp, vec3(0.0, 1.0, 0.0));
    knee = hip + dir * a + bendDir * h;
}

#endif
