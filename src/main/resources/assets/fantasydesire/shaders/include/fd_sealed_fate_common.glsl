// 尘封天命 · 保存神域（Sealed Fate / Sanctum of Conservation）公共函数与配色契约
const float SF_PI  = 3.14159265359;
const float SF_TAU = 6.28318530718;

// 奇克芙蕾雅 × 先驱王座 × 黑色之神（黑曜衬底 + 耀金/天青/圣白高对比色谱）
const vec3 SF_GOLD     = vec3(1.00, 0.89, 0.32);
const vec3 SF_CYAN     = vec3(0.20, 0.96, 1.00);
const vec3 SF_WHITE    = vec3(1.00, 0.99, 0.96);
const vec3 SF_OBSIDIAN = vec3(0.025, 0.042, 0.095);

float sfHash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float sfHash21(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec2 sfHash22(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}

// 点 p 到有向线段 a -> b 的欧氏距离，同时输出归一化参数 t ∈ [0, 1]
float sfSegmentDist(vec2 p, vec2 a, vec2 b, out float segT) {
    vec2 ab = b - a;
    float lenSq = max(dot(ab, ab), 1.0e-6);
    segT = clamp(dot(p - a, ab) / lenSq, 0.0, 1.0);
    return length((p - a) - ab * segT);
}

// 规则方块网格侵蚀遮罩（呼应 Tech/次元方块解离基因）：dissolve=0 完全保留，dissolve>=1 完全归零
float sfGridDissolve(vec2 gridCoord, float dissolve, float seedOffset) {
    if (dissolve <= 0.0001) return 1.0;
    if (dissolve >= 0.9999) return 0.0;
    vec2 cell = floor(gridCoord);
    vec2 local = fract(gridCoord) - 0.5;
    float rnd = sfHash21(cell + seedOffset);
    // 按阈值逐格收缩方块边长，边缘保留锐利几何感而非糊成一团雾
    float threshold = dissolve * 1.22 - rnd * 0.22;
    float halfSize = clamp(0.5 * (1.0 - threshold * 1.35), 0.0, 0.5);
    if (halfSize <= 0.001) return 0.0;
    float boxD = max(abs(local.x), abs(local.y));
    return 1.0 - smoothstep(max(0.0, halfSize - 0.06), halfSize + 0.02, boxD);
}
