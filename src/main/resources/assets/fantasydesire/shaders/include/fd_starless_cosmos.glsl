// 无星之夜（StarlessNight）同源深空宇宙背景头文件（供碎裂天穹空洞与宇宙切痕共用）
// 视觉基调严格锁定：深渊纯黑 (#020007) + 虚空紫 (#7A00FF) + 洋红 (#FF38E8) + 冷白锐星芯
// 调用方须在 #moj_import 前声明 uniform sampler2D NebulaSampler;

const float SN_COSMOS_TAU = 6.28318530718;

vec3 snCosHash23(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xxy + p3.yzz) * p3.zyx);
}

mat2 snCosRot2(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, -s, s, c);
}

// 立方体面分格星点层：天顶零极点聚集，冷白/淡紫/柔和洋红星点清晰闪烁
vec3 snStarLayer(vec2 uv, float scale, float footprint, float time, float seed, float layerId, float density) {
    if (footprint >= 0.28 || density <= 0.001) return vec3(0.0);
    vec2 p = uv * scale;
    vec2 cell = floor(p);
    vec3 h = snCosHash23(cell + seed * vec2(2.17, 1.73) + layerId * 23.7);
    if (h.z >= clamp(density, 0.0, 0.95)) return vec3(0.0);

    vec2 delta = fract(p) - mix(vec2(0.20), vec2(0.80), h.xy);
    float r = length(delta);
    if (r >= 0.24) return vec3(0.0);

    float bright = pow(fract(h.x * 3.7 + h.y * 7.1), 3.6);
    float size = mix(0.015, 0.044, bright);
    float aa = max(footprint * 0.65, 0.0014);
    float core = (1.0 - smoothstep(max(0.0, size - aa), size + aa, r)) * min(1.0, size * size / (aa * aa));
    float halo = exp(-r * 24.0) * bright * 0.52;

    vec2 d = abs(delta);
    float crossStar = (exp(-d.x / max(0.009, aa * 0.32) - d.y * 17.0)
                     + exp(-d.y / max(0.009, aa * 0.32) - d.x * 17.0)) * bright * bright * 0.85;

    float twinkle = 0.78 + 0.22 * sin(time * (1.6 + h.x * 3.8) + h.y * 37.0);
    vec3 starTint = mix(vec3(0.94, 0.97, 1.00), vec3(0.68, 0.38, 1.00), smoothstep(0.18, 0.62, h.y));
    starTint = mix(starTint, vec3(1.00, 0.44, 0.94), smoothstep(0.72, 0.95, h.y));

    vec3 outStar = mix(starTint, vec3(1.00, 0.99, 1.00), 0.72) * core * (1.65 + bright * 2.25)
                 + starTint * (halo * 1.25 + crossStar * 1.35);
    return outStar * twinkle * (1.0 - smoothstep(0.14, 0.24, r)) * (1.0 - smoothstep(0.16, 0.28, footprint));
}

// 远空紫/洋红旋涡星系点缀
vec3 snSpiralGalaxy(vec3 ray, vec3 axis, float arms, float tilt, float scale, float time, float seed) {
    float align = dot(ray, axis);
    if (align < 0.90) return vec3(0.0);
    vec3 ref = abs(axis.y) < 0.92 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 east = normalize(cross(ref, axis));
    vec3 north = cross(axis, east);
    vec2 p = vec2(dot(ray, east), dot(ray, north)) * scale;
    p = snCosRot2(tilt) * p;
    vec2 disk = p * vec2(1.0, 1.65);
    float r = length(disk);
    if (r > 1.75) return vec3(0.0);

    float ang = r > 1.0e-5 ? atan(disk.y, disk.x) : 0.0;
    float rot = mod(time * 0.16, SN_COSMOS_TAU);
    vec2 nebUv = snCosRot2(rot) * disk * 0.35 + vec2(0.5 + seed * 0.11);
    vec4 tex = texture(NebulaSampler, nebUv);

    float phase = arms * (ang - rot + 1.35 * log(r + 0.055)) + tex.r * 1.45;
    float arm = pow(0.5 + 0.5 * cos(phase), 3.4);
    float dust = pow(0.5 + 0.5 * cos(phase + 0.95), 9.0);
    float env = (1.0 - smoothstep(1.10, 1.75, r)) * exp(-r * 1.25);

    vec3 armCol = mix(vec3(0.46, 0.04, 0.96), vec3(0.98, 0.26, 0.90), smoothstep(0.28, 0.78, tex.g));
    vec3 gal = armCol * arm * env * (0.35 + tex.g * 1.25) * (1.0 - 0.78 * dust);
    gal += vec3(0.96, 0.88, 1.00) * exp(-r * r * 68.0) * 1.35;
    gal += vec3(0.85, 0.28, 0.98) * exp(-r * 5.2) * 0.45;
    return gal * smoothstep(0.90, 0.96, align);
}

// 纤细间歇流星（冷白拖紫尾）
vec3 snCosmicMeteor(vec3 ray, vec3 axis, float pixelAngle, float time, float lane, float seed) {
    float clock = time + lane;
    float age = mod(clock, 6.8);
    if (age >= 1.05 || dot(ray, axis) < 0.88) return vec3(0.0);
    vec3 h = snCosHash23(vec2(floor(clock / 6.8) + seed, lane));
    vec3 ref = abs(axis.y) < 0.92 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 east = normalize(cross(ref, axis));
    vec3 north = cross(axis, east);
    vec2 p = vec2(dot(ray, east), dot(ray, north)) - vec2(0.0, (h.y - 0.5) * 0.22);
    vec2 dir = normalize(vec2(0.82, h.x < 0.5 ? -0.57 : 0.57));
    float t = age / 1.05;
    float behind = mix(-0.22, 0.24, t) - dot(p, dir);
    float lateral = abs(p.y * dir.x - p.x * dir.y);
    float aa = max(pixelAngle * 0.55, 0.00025);
    float tail = smoothstep(-aa, aa, behind) * (1.0 - smoothstep(0.0, 0.13, behind));
    float line = 1.0 - smoothstep(0.0009, 0.0009 + aa, lateral);
    float head = 1.0 - smoothstep(0.0022, 0.0022 + aa, length(vec2(behind, lateral)));
    float life = smoothstep(0.0, 0.14, t) * (1.0 - smoothstep(0.70, 1.0, t));
    vec3 tint = mix(vec3(0.55, 0.12, 1.00), vec3(1.00, 0.34, 0.92), h.z);
    return (tint * tail * (line * 0.95 + exp(-lateral * 360.0) * 0.20) + vec3(0.98, 0.96, 1.00) * head * 1.8) * life;
}

// 参数化同源深空宇宙（支持粒子选项 StarDensity / NebulaStrength / SceneryStrength）
vec3 starlessCosmos(vec3 ray, float pixelAngle, float time, float seed,
        float starDensity, float nebulaStrength, float sceneryStrength) {
    vec3 rgb = vec3(0.006, 0.0015, 0.016);
    float nebGain = max(nebulaStrength, 0.0);
    float starScale = clamp(starDensity, 0.0, 1.5);
    float scenGain = max(sceneryStrength, 0.0);

    if (nebGain > 0.001) {
        vec2 domeUv = ray.xz / (1.0 + abs(ray.y) + 0.15);
        float tFlow = time * 0.012;
        vec2 warp = (texture(NebulaSampler, domeUv * 0.32 + vec2(tFlow, -tFlow * 0.7)).ba - 0.5) * 0.24;
        vec4 neb1 = texture(NebulaSampler, domeUv * 0.48 + warp + vec2(tFlow * 0.8, tFlow * 0.5) + seed * 0.037);
        vec4 neb2 = texture(NebulaSampler, snCosRot2(0.68) * (domeUv * 0.78) - warp * 0.8 - vec2(tFlow * 1.1, -tFlow * 0.6));

        float band = exp(-pow(dot(ray, normalize(vec3(0.52, 0.36, -0.77))) / 0.56, 2.0));
        float nebMass = clamp(neb1.r * 0.65 + neb2.r * 0.45, 0.0, 1.0) * (0.42 + 0.75 * band);
        float nebFilament = clamp(neb1.g * 0.60 + neb2.g * 0.50, 0.0, 1.0) * (0.35 + 0.85 * band);
        float darkDust = smoothstep(0.32, 0.76, neb2.b);

        vec3 deepVoidNeb = vec3(0.130, 0.012, 0.340);
        vec3 richPurple  = vec3(0.460, 0.025, 0.950);
        vec3 accentMag   = vec3(0.920, 0.160, 0.840);

        vec3 nebColor = mix(deepVoidNeb, richPurple, smoothstep(0.20, 0.72, nebMass));
        nebColor = mix(nebColor, accentMag, smoothstep(0.48, 0.88, nebFilament) * 0.68);
        rgb += (nebColor * smoothstep(0.18, 0.80, nebMass) * (0.28 + 0.72 * darkDust) * 0.68
              + accentMag * pow(nebFilament, 2.2) * darkDust * 0.34) * nebGain;
    }

    if (starScale > 0.001) {
        vec3 a = abs(ray);
        vec2 cubeUv;
        float face;
        if (a.x >= max(a.y, a.z)) { cubeUv = ray.yz / a.x; face = ray.x > 0.0 ? 0.0 : 1.0; }
        else if (a.y >= a.z)      { cubeUv = ray.zx / a.y; face = ray.y > 0.0 ? 2.0 : 3.0; }
        else                      { cubeUv = ray.xy / a.z; face = ray.z > 0.0 ? 4.0 : 5.0; }
        cubeUv = cubeUv * 0.5 + 0.5;
        float footprint = pixelAngle * 0.5 / max(max(a.x, a.y), a.z);

        float dNorm = starScale / 0.67;
        rgb += snStarLayer(cubeUv, 22.0, footprint * 22.0, time, seed, face * 3.0,       0.52 * dNorm) * 1.25;
        rgb += snStarLayer(cubeUv, 56.0, footprint * 56.0, time, seed, face * 3.0 + 1.0, 0.54 * dNorm) * 0.95;
        rgb += snStarLayer(cubeUv, 98.0, footprint * 98.0, time, seed, face * 3.0 + 2.0, 0.44 * dNorm) * 0.52;

        rgb += snCosmicMeteor(ray, normalize(vec3(-0.18, 0.96, -0.20)), pixelAngle, time, 1.4, seed);
        rgb += snCosmicMeteor(ray, normalize(vec3(0.22, 0.94, 0.25)), pixelAngle, time, 4.7, seed);
    }

    if (scenGain > 0.001) {
        rgb += snSpiralGalaxy(ray, normalize(vec3(-0.24, 0.94, 0.22)), 2.0, 0.42, 5.4, time, seed) * scenGain;
        rgb += snSpiralGalaxy(ray, normalize(vec3(0.32, 0.90, -0.28)), 3.0, -0.65, 6.8, time, seed + 5.0) * scenGain;
    }

    return vec3(1.0) - exp(-max(rgb, vec3(0.0)) * 1.55);
}

vec3 starlessCosmos(vec3 ray, float pixelAngle, float time, float seed) {
    return starlessCosmos(ray, pixelAngle, time, seed, 0.72, 1.0, 1.0);
}
