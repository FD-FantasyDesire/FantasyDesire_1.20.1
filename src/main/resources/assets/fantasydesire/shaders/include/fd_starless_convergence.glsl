// 沿用 SuperNovaConvergence 的配对计划、三维贝塞尔轨迹与有限星芒。
float sat(float x) { return clamp(x, 0.0, 1.0); }
float sq(float x) { return x * x; }
float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    return fract(p * (p + p));
}
mat2 rotate2(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, s, -s, c);
}
vec3 seedRotation(vec3 p, float seed) {
    p.xz = rotate2(TAU * hash11(seed + 3.1)) * p.xz;
    p.yz = rotate2((hash11(seed + 7.8) - 0.5) * 1.3) * p.yz;
    p.xy = rotate2((hash11(seed + 1.9) - 0.5) * 0.8) * p.xy;
    return p;
}
vec3 streamColor(float i) {
    // 严格锁定无星之夜紫/洋红/冷白星流配色（彻底移除旧彩虹绿/橙/红/青杂色）
    if (i < 0.5) return vec3(0.478, 0.000, 1.000); // 虚空紫 #7A00FF
    if (i < 1.5) return vec3(1.000, 0.220, 0.910); // 炽洋红 #FF38E8
    if (i < 2.5) return vec3(0.680, 0.120, 1.000); // 深紫罗兰
    if (i < 3.5) return vec3(1.000, 0.480, 1.000); // 亮洋红 #FF7AFF
    if (i < 4.5) return vec3(0.360, 0.020, 0.880); // 暗虚空紫
    if (i < 5.5) return vec3(0.920, 0.260, 0.960); // 紫洋红
    return vec3(0.945, 0.900, 1.000);              // 极少量冷白紫芯
}

// x=出生时剩余秒数，y=抵达时剩余秒数。每对共享计划，最后一对恰好用尽倒计时。
vec2 pairSchedule(float pair, float seed, float explosionTime) {
    float slot = pair / float(PAIR_COUNT - 1);
    float birthRemaining = 0.94 - slot * 0.19 - hash11(seed + pair * 7.7) * 0.035;
    float arrivalRemaining = (1.0 - slot) * (0.40 + hash11(seed + pair * 2.3) * 0.03);
    return vec2(birthRemaining, arrivalRemaining) * explosionTime;
}
void particlePath(float i, float seed, out vec3 source,
                  out vec3 controlA, out vec3 controlB, out vec3 target) {
    float pair = floor(i * 0.5);
    float side = mod(i, 2.0) < 0.5 ? 1.0 : -1.0;
    float h = hash11(seed + pair * 11.31);
    float angle = pair / float(PAIR_COUNT) * PI + (h - 0.5) * 0.28;
    // 每对的另一条轨迹由整个控制多边形关于爆心反射得到，随机扰动也保持成对。
    vec3 radial = normalize(vec3(cos(angle), sin(angle), (hash11(h * 43.0) - 0.5) * 1.6));
    vec3 tangent = normalize(cross(radial, vec3(0.18, -0.12, 1.0)));
    float radius = 2.65 + hash11(seed + pair * 8.9) * 0.65;
    target = vec3(0.0);
    source = target + side * seedRotation(radial * radius, seed);
    controlA = target + side * seedRotation(radial * radius * 0.93 + tangent * (1.15 + h * 0.5), seed);
    controlB = target + side * seedRotation(radial * radius * 0.12 + tangent * (0.54 + h * 0.52), seed);
}
// 持续汇聚每对使用独立随机球面出生点，调用方将完整控制多边形镜像生成另一成员。
void randomParticlePath(float seed, out vec3 source, out vec3 controlA,
                        out vec3 controlB, out vec3 target) {
    float z = hash11(seed + 4.1) * 2.0 - 1.0;
    float angle = hash11(seed + 5.2) * TAU;
    float planar = sqrt(max(0.0, 1.0 - z * z));
    vec3 radial = vec3(planar * cos(angle), z, planar * sin(angle));
    vec3 axis = abs(radial.y) > 0.95 ? vec3(1,0,0) : vec3(0,1,0);
    vec3 tangent = normalize(cross(radial, axis));
    float radius = 2.3 + hash11(seed + 6.3) * 0.9;
    float bend = (hash11(seed + 7.4) - 0.5) * 2.4;
    source = radial * radius;
    controlA = source * 0.88 + tangent * bend;
    controlB = radial * 0.15 + tangent * bend * 0.4;
    target = vec3(0);
}
vec3 bezier(vec3 a, vec3 b, vec3 c, vec3 d, float t) {
    float v = 1.0 - t;
    return v*v*v*a + 3.0*v*v*t*b + 3.0*v*t*t*c + t*t*t*d;
}
float star(vec2 p, float size, float angle) {
    p = rotate2(angle) * p;
    // 菱形臂有有限端点，外层辉光也在同一包围域内归零。
    float x = abs(p.x), y = abs(p.y);
    float horizontal = x / size + y / (size * 0.065);
    float vertical = y / (size * 1.23) + x / (size * 0.065);
    // 距离场并集只计算一次覆盖率，交叉处不重复叠加颜色或透明度。
    float shape = 1.0 - smoothstep(0.72, 1.0, min(horizontal, vertical));
    float r = length(p);
    float halo = exp(-r * r / max(size * size * 0.1, 0.000001));
    float cutoff = 1.0 - smoothstep(size * 1.3, size * 1.8, r);
    return (shape + (1.0 - shape) * halo * 0.26) * cutoff;
}
