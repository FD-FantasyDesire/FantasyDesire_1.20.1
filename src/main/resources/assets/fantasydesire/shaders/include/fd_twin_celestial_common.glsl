// 双子核心超 SA「调和程式 · 天体冲突（Celestial Clash）」公共色彩、双星轨道与光学滚降头文件
// 视觉母题源自 Warframe Sirius & Orion 4 技能「天体冲突」与武器贴图 twinbladeleft.png / twinbladeright.png：
//   - 天狼侧（Sirius）：高能亮青白（0x00C8FF -> 炽白日冕亮锋）、柔和圆弧半月与日冕磁环
//   - 猎户侧（Orion） ：深绯红/电品红（0xFF0089 -> 深绯引力锋）、锐角三角巨镰与深暗吸光视界内圈
//   - 明暗对比锚点    ：60% 双极主调色 + 30% 猎户视界深暗吸光底色 + 10% 对撞白金星火，>0.72 指数软滚降

const float TWIN_PI  = 3.14159265;
const float TWIN_TAU = 6.28318530;

// 30% 深色吸光视界锚点（绝不使用灰黑烟雾，靠天体黑洞视界深紫绛建立高反差）
const vec3 ORION_VOID_DARK      = vec3(0.022, 0.005, 0.036);
const vec3 ORION_HORIZON_SHADOW = vec3(0.145, 0.014, 0.088);
const vec3 SIRIUS_ABYSS_BLUE    = vec3(0.012, 0.065, 0.145);

// 60% 双极高反差主调色（严格对齐双刀贴图与 0x00C8FF / 0xFF0089）
const vec3 SIRIUS_ION_BLUE      = vec3(0.015, 0.560, 0.960);
const vec3 SIRIUS_CORONA_CYAN   = vec3(0.160, 0.880, 1.000);
const vec3 SIRIUS_SOLAR_WHITE   = vec3(0.930, 0.990, 1.000);

const vec3 ORION_DEEP_CRIMSON   = vec3(0.760, 0.025, 0.280);
const vec3 ORION_PULSE_MAGENTA  = vec3(1.000, 0.085, 0.540);
const vec3 ORION_FLARE_ROSE     = vec3(1.000, 0.760, 0.900);

// 10% 双星对撞奇点白金暖闪点缀
const vec3 CELESTIAL_CLASH_GOLD = vec3(1.000, 0.890, 0.720);

vec3 siriusCoronaRamp(float energy) {
    float e = clamp(energy, 0.0, 1.5);
    vec3 c = mix(SIRIUS_ABYSS_BLUE, SIRIUS_ION_BLUE, smoothstep(0.0, 0.32, e));
    c = mix(c, SIRIUS_CORONA_CYAN, smoothstep(0.26, 0.76, e));
    c = mix(c, SIRIUS_SOLAR_WHITE * 1.38, smoothstep(0.72, 1.32, e));
    return c;
}

vec3 orionGravityRamp(float energy) {
    float e = clamp(energy, 0.0, 1.5);
    vec3 c = mix(ORION_HORIZON_SHADOW, ORION_DEEP_CRIMSON, smoothstep(0.0, 0.34, e));
    c = mix(c, ORION_PULSE_MAGENTA, smoothstep(0.28, 0.78, e));
    c = mix(c, ORION_FLARE_ROSE * 1.32, smoothstep(0.76, 1.36, e));
    return c;
}

// >0.72 高光软滚降退饱和：防止多组件叠加过曝成惨白死斑
vec3 celestialRollOff(vec3 hdr) {
    vec3 c = max(hdr, vec3(0.0));
    float peak = max(c.r, max(c.g, c.b));
    if (peak <= 0.72) return c;
    float mapped = 0.72 + 0.28 * (1.0 - exp(-(peak - 0.72) * 1.30));
    vec3 preserved = c * (mapped / max(peak, 1e-5));
    float desat = smoothstep(1.25, 3.60, peak) * 0.72;
    return mix(preserved, SIRIUS_SOLAR_WHITE * mapped, desat);
}

vec3 twinSafeNormalize(vec3 v, vec3 fallback) {
    float lenSq = dot(v, v);
    return lenSq > 1e-8 ? v * inversesqrt(lenSq) : fallback;
}

mat3 twinAxisRot(vec3 axis, float angle) {
    vec3 a = twinSafeNormalize(axis, vec3(0.0, 1.0, 0.0));
    float s = sin(angle);
    float c = cos(angle);
    float oc = 1.0 - c;
    // GLSL 列主序构造旋转矩阵
    return mat3(
        oc * a.x * a.x + c,        oc * a.x * a.y + a.z * s,  oc * a.z * a.x - a.y * s,
        oc * a.x * a.y - a.z * s,  oc * a.y * a.y + c,        oc * a.y * a.z + a.x * s,
        oc * a.z * a.x + a.y * s,  oc * a.y * a.z - a.x * s,  oc * a.z * a.z + c
    );
}

// 由三维决斗轴 DuelAxis 与斩击滚转角 RollRadians 构造真实三维挥砍正交基
void twinBuildSlashBasis(vec3 duelAxis, float rollRad, out vec3 slashX, out vec3 slashY, out vec3 slashZ) {
    slashZ = twinSafeNormalize(duelAxis, vec3(0.0, 0.0, 1.0));
    vec3 upRef = abs(slashZ.y) < 0.92 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 baseRight = twinSafeNormalize(cross(upRef, slashZ), vec3(1.0, 0.0, 0.0));
    vec3 baseUp = twinSafeNormalize(cross(slashZ, baseRight), vec3(0.0, 1.0, 0.0));
    float cr = cos(rollRad);
    float sr = sin(rollRad);
    slashX = baseRight * cr + baseUp * sr;
    slashY = -baseRight * sr + baseUp * cr;
}

// 4 枚环绕中心的“众星（Constellation Stars）”点亮曲线（对应 4 次交锋 Charge = 0.25, 0.50, 0.75, 1.00）
float twinStarActivation(int slot, float charge) {
    float threshold = float(slot) * 0.25;
    return smoothstep(threshold + 0.02, threshold + 0.20, clamp(charge, 0.0, 1.0));
}

// 实体星钻与正交衍射星芒翼共享的三维双倾角共轨坐标（确保桶 A 与桶 B 严丝合缝对齐）
vec3 twinConstellationStarOffset(int slot, float timeSec, float charge) {
    bool isOrionSlot = (slot == 1 || slot == 3);
    float fullResonance = smoothstep(0.92, 1.0, charge);
    float orbitRadius = mix(1.30, 1.12, fullResonance);
    float baseAngle = float(slot) * (TWIN_PI * 0.5) + (isOrionSlot ? -timeSec * 1.15 : timeSec * 1.15);
    float bob = 0.06 * sin(timeSec * 2.8 + float(slot) * 1.7);
    vec3 ringLocal = vec3(cos(baseAngle) * orbitRadius, bob, sin(baseAngle) * orbitRadius);
    float tiltX = radians(isOrionSlot ? -32.0 : 32.0);
    float tiltZ = tiltX * (isOrionSlot ? 0.45 : -0.35);
    mat3 rx = twinAxisRot(vec3(1.0, 0.0, 0.0), tiltX);
    mat3 rz = twinAxisRot(vec3(0.0, 0.0, 1.0), tiltZ);
    // 整个星仪缓慢进动
    mat3 precess = twinAxisRot(vec3(0.0, 1.0, 0.0), timeSec * 0.32);
    return precess * (rz * (rx * ringLocal));
}
