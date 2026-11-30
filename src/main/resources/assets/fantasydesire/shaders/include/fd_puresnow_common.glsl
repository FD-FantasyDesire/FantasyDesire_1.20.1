// PureSnow（纯白之雪 · 光通量过载 / 七曜棱镜）赛璐璐卡通风格化（Cel-Shaded Anime VFX）共享库
// 特点：硬朗阶梯化色阶、深靛墨卡通描边锚点、高明度七曜动画色板、倾角进动浑仪星冕轨

const float PS_PI  = 3.14159265359;
const float PS_TAU = 6.28318530718;
const float PS_ORBIT_RADIUS = 2.65;
const float PS_ORBIT_SPEED  = 1.05;

// 卡通赛璐璐深靛紫描边墨色（替代写实黑灰，赋予鲜明二次元动画勾线对比）
const vec3 CEL_INK_DARK        = vec3(0.045, 0.032, 0.115);
const vec3 CEL_SHADOW_INDIGO   = vec3(0.085, 0.075, 0.210);

// 纯白亮芯与动画香槟亮金
const vec3 PURESNOW_WHITE      = vec3(0.950, 0.975, 1.000);
const vec3 COHERENT_CORE_WHITE = vec3(1.000, 1.000, 1.000);
const vec3 LENS_CHAMPAGNE_GOLD = vec3(0.990, 0.890, 0.560);

// 七曜明快赛璐璐动画色板（WRATH / LUST / SLOTH / GLUTTONY / GLOOM / PRIDE / ENVY）
vec3 puresnowWavelength(int slot) {
    if (slot == 0) return vec3(1.00, 0.24, 0.36); // 绯红
    if (slot == 1) return vec3(1.00, 0.58, 0.16); // 琥珀橙
    if (slot == 2) return vec3(1.00, 0.90, 0.22); // 柠檬黄
    if (slot == 3) return vec3(0.18, 0.95, 0.56); // 翠玉绿
    if (slot == 4) return vec3(0.16, 0.84, 1.00); // 天青蓝
    if (slot == 5) return vec3(0.42, 0.44, 1.00); // 群青蓝
    return vec3(0.88, 0.30, 1.00);                // 星芒紫
}

// 赛璐璐阶梯量化七色彩虹谱（7 段动画色带 + 抗锯齿微过渡，极具卡通风格化辨识度！）
vec3 puresnowCelSpectrum(float phase) {
    float p = fract(phase) * 7.0;
    int idx = int(floor(p)) % 7;
    int nxt = (idx + 1) % 7;
    float f = fract(p);
    // 前 72% 保持干净平涂卡通纯色阶，仅末 28% 做快速切变
    float blendT = smoothstep(0.70, 0.96, f);
    return mix(puresnowWavelength(idx), puresnowWavelength(nxt), blendT);
}

vec3 puresnowSpectrum(float phase) {
    vec3 smoothCol = 0.5 + 0.5 * cos(PS_TAU * (phase + vec3(0.0, 0.666667, 0.333333)));
    return mix(puresnowCelSpectrum(phase), pow(smoothCol, vec3(1.15)), 0.28);
}

vec3 puresnowMixedColor(int mask, out float count) {
    vec3 sum = vec3(0.0);
    count = 0.0;
    int firstSlot = 0;
    for (int j = 0; j < 7; ++j) {
        if ((mask & (1 << j)) != 0) {
            if (count < 0.5) firstSlot = j;
            sum += puresnowWavelength(j);
            count += 1.0;
        }
    }
    vec3 mean = sum / max(count, 1.0);
    // 互补色相加易退化为灰白；扣除部分共模白底并结合首槽主色相，保持 2~6 色部分合束依然饱和鲜明！
    float minC = min(mean.r, min(mean.g, mean.b));
    vec3 vivid = max(mean - vec3(minC * 0.62), vec3(0.0));
    float peak = max(vivid.r, max(vivid.g, max(vivid.b, 0.001)));
    vec3 normCol = peak > 0.08 ? (vivid / peak) : puresnowWavelength(firstSlot);
    return mix(normCol, PURESNOW_WHITE, 0.06);
}

vec3 puresnowRollOff(vec3 hdr) {
    vec3 c = max(hdr, vec3(0.0));
    float peak = max(c.r, max(c.g, c.b));
    if (peak <= 0.82) return c;
    float mapped = 0.82 + 0.18 * (1.0 - exp(-(peak - 0.82) * 1.35));
    vec3 preserved = c * (mapped / max(peak, 1e-5));
    float coreWhite = smoothstep(1.90, 4.50, peak) * 0.80;
    return mix(preserved, COHERENT_CORE_WHITE * mapped, coreWhite);
}

void puresnowBasis(vec3 axis, out vec3 side, out vec3 up) {
    vec3 ref = abs(axis.y) > 0.98 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
    side = normalize(cross(axis, ref));
    up = normalize(cross(side, axis));
}

float puresnowHashSigned(float key) {
    float h = fract(sin(key * 127.1 + 311.7) * 43758.5453123);
    return h * 2.0 - 1.0;
}

float puresnowHash01(float key) {
    return fract(sin(key * 91.7 + 157.3) * 43758.5453123);
}

vec3 puresnowSimNormal(int slot, float timeSec, float seed) {
    float t = max(timeSec, 0.0);
    float baseAz = puresnowHashSigned(seed * 7.13 + 11.0) * PS_PI;
    float basePh = puresnowHashSigned(seed * 7.13 + 29.0) * PS_PI;
    float spinSign = puresnowHashSigned(seed * 7.13 + 53.0) < 0.0 ? -1.0 : 1.0;

    float az = baseAz + spinSign * t * 0.16;
    float tilt = 0.288;
    vec3 ringAxis = vec3(sin(tilt) * cos(az), cos(tilt), sin(tilt) * sin(az));
    vec3 right = vec3(-sin(az), 0.0, cos(az));
    vec3 forward = cross(ringAxis, right);

    float theta = basePh + float(slot) * (PS_TAU / 7.0) + spinSign * t * (PS_ORBIT_SPEED / PS_ORBIT_RADIUS);
    float wave = 0.085 * sin(theta * 3.0 - t * 1.35);
    float ringR = sqrt(max(1.0 - wave * wave, 0.05));
    return normalize(ringAxis * wave + right * (cos(theta) * ringR) + forward * (sin(theta) * ringR));
}
