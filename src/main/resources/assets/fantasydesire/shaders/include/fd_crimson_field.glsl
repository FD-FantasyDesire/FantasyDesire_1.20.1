// 永恒庭院共享数学与异界黑红色彩纪律（虚无化身 / 梅瑟莫暗火 / 克利弗魔树 / 遗迹2）
// 严守：纯黑虚无吞光核(#030002) + 暗褐凝血肉萼(#380308) + 高饱和荧光猩红(#FF081C) + 极少量赤白奇点芯。

const vec3 FD_VOID_BLACK   = vec3(0.012, 0.000, 0.008); // #030002 纯黑虚无吞光核
const vec3 FD_CLOT_CALYX   = vec3(0.220, 0.012, 0.031); // #380308 暗褐凝血泼墨肉萼
const vec3 FD_DEEP_BLOOD   = vec3(0.480, 0.006, 0.032); // 深凝血皮下暗红
const vec3 FD_CRIMSON_MAIN = vec3(1.000, 0.016, 0.072); // #FF081C 纯正高饱和荧光猩红主调（严禁泛粉）
const vec3 FD_CRIMSON_HOT  = vec3(1.000, 0.840, 0.800); // 仅奇点裂隙/星芯极少量赤白过曝亮芯

// 高光软滚降：严守猩红纯度，防止高能量叠加漂移为粉红色。
vec3 crimsonRollOff(vec3 c) {
    float peak = max(c.r, max(c.g, c.b));
    if (peak <= 0.90) return c;
    float rolled = 0.90 + (peak - 0.90) / (1.0 + (peak - 0.90) * 1.65);
    return c * (rolled / peak);
}

vec3 nodePos(int i) {
    return vec3(NodeX[i], NodeY[i], NodeZ[i]);
}

float nodeRangeScale(int i) {
    return i == 0 ? CenterRangeScale : 1.0;
}

float nodeRadius(int i) {
    return min(16.0, Radius + GrowthStep * NodeStages[i]) * nodeRangeScale(i);
}

float captureRadius(int i) {
    return min(24.0, min(16.0, Radius + GrowthStep * NodeStages[i]) * CaptureScale) * nodeRangeScale(i);
}

// 每个花域按三维球距贡献覆盖权重；展开在并集前计算，交叠处不跳变。
float nodeCoverage(vec3 p, int i) {
    float d = length(p - nodePos(i));
    float r = nodeRadius(i);
    float outer = captureRadius(i);
    float mask = 1.0 - smoothstep(r - 0.05, max(r + 0.01, outer), d);
    float radial = d / max(outer, 1.0) * 0.72;
    float reveal = i == 0 ? Reveal : smoothstep(0.0, 12.0, NodeAges[i]);
    return mask * smoothstep(radial, radial + 0.24, reveal);
}

float fieldCoverage(vec3 p) {
    float best = 0.0;
    for (int i = 0; i < 25; i++) {
        if (float(i) >= NodeCount) break;
        best = max(best, nodeCoverage(p, i));
    }
    return best;
}

vec2 crimsonHash2(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yzx + 33.33);
    return fract((q.xx + q.yz) * q.zy);
}

mat2 crimsonRot2(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, -s, s, c);
}
