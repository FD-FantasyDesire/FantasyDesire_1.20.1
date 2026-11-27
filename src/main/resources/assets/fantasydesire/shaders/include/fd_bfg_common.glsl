#ifndef FD_BFG_COMMON_GLSL
#define FD_BFG_COMMON_GLSL

// =============================================================================
// DOOM (2016) / Eternal 风格 BFG-9000 亚金电浆公共色板、高光滚降与空间工具
// 物理材质母题：炽白亚金核芯 + 剧毒酸绿/荧光翠绿沸腾电浆 + 深墨绿/黑翡翠暗部锚点
// =============================================================================

const float BFG_PI  = 3.14159265;
const float BFG_TAU = 6.28318530;

// DOOM BFG 标志性毒绿基准色阶（保留实体 Tint 色相调制，确保青/绿合击弹体亦可辨识色相）
vec3 bfgDoomTint(vec3 rawTint) {
    vec3 doomGreen = vec3(0.24, 1.00, 0.22);
    float m = max(max(rawTint.r, rawTint.g), rawTint.b);
    if (m < 0.05) return doomGreen;
    vec3 normTint = rawTint / m;
    // 在实体色相基础上锚定高饱和亚金酸绿活力
    return normalize(mix(normTint, doomGreen, 0.42)) * 1.15;
}

vec3 bfgDarkAnchor(vec3 tint) {
    // 深墨绿/黑翡翠吸光暗部锚点，彻底杜绝纯加色糊白！
    return mix(vec3(0.015, 0.058, 0.024), tint * 0.14, 0.35);
}

vec3 bfgMidPlasma(vec3 tint) {
    return clamp(tint * vec3(0.72, 1.05, 0.65), vec3(0.0), vec3(1.2));
}

vec3 bfgHotCore(vec3 tint) {
    return mix(tint, vec3(0.96, 1.00, 0.90), 0.78);
}

// > 0.75 高光软滚降并微向炽白绿退饱和，避免荧光刺眼过曝
vec3 bfgRollOff(vec3 c) {
    vec3 safe = max(c, vec3(0.0));
    float lum = max(max(safe.r, safe.g), safe.b);
    if (lum <= 0.75) return safe;
    float mapped = 0.75 + 0.56 * (1.0 - exp(-(lum - 0.75) * 1.35));
    vec3 scaled = safe * (mapped / max(lum, 1e-5));
    float desat = clamp((mapped - 0.88) * 0.52, 0.0, 0.45);
    float gray = dot(scaled, vec3(0.299, 0.587, 0.114));
    return mix(scaled, vec3(gray * 1.04), desat);
}

vec3 bfgSafeNorm(vec3 v, vec3 fallback) {
    float l2 = dot(v, v);
    return l2 > 1e-8 ? v * inversesqrt(l2) : fallback;
}

vec3 bfgRotX(vec3 p, float a) {
    float c = cos(a), s = sin(a);
    return vec3(p.x, p.y * c - p.z * s, p.y * s + p.z * c);
}

vec3 bfgRotY(vec3 p, float a) {
    float c = cos(a), s = sin(a);
    return vec3(p.x * c + p.z * s, p.y, -p.x * s + p.z * c);
}

vec3 bfgRotZ(vec3 p, float a) {
    float c = cos(a), s = sin(a);
    return vec3(p.x * c - p.y * s, p.x * s + p.y * c, p.z);
}

void bfgBuildBasis(vec3 dir, out vec3 right, out vec3 up, out vec3 fwd) {
    fwd = bfgSafeNorm(dir, vec3(0.0, 0.0, 1.0));
    vec3 refUp = abs(fwd.y) < 0.96 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    right = bfgSafeNorm(cross(refUp, fwd), vec3(1.0, 0.0, 0.0));
    up = cross(fwd, right);
}

float bfgHash(float n) {
    return fract(sin(n * 127.1 + 311.7) * 43758.5453);
}

vec3 bfgFibonacciDir(int index, int total, float seed) {
    float fi = float(index);
    float y = 1.0 - 2.0 * (fi + 0.5) / max(float(total), 1.0);
    float r = sqrt(max(0.0, 1.0 - y * y));
    float theta = fi * 2.3999632 + seed * 6.2831853;
    return vec3(cos(theta) * r, y, sin(theta) * r);
}

#endif
