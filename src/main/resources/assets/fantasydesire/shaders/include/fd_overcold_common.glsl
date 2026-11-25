// 永冻纪元（Overcold）共享冰渊色彩与光学高光软滚降函数
// 配色锚定武器贴图 overcold.png：极夜深海蓝宝石暗部 -> 冰川折射青蓝 -> 钻石霜白亮芯，辅以 10% 极光靛紫棱镜色散。

const vec3 ABYSS_ICE_DARK   = vec3(0.018, 0.048, 0.125);
const vec3 GLACIER_SAPPHIRE = vec3(0.068, 0.330, 0.780);
const vec3 ARCTIC_CYAN      = vec3(0.260, 0.840, 1.000);
const vec3 DIAMOND_FROST    = vec3(0.940, 0.990, 1.000);
const vec3 AURORA_VIOLET    = vec3(0.360, 0.240, 0.950);

vec3 overcoldEnergyRamp(float energy) {
    float e = clamp(energy, 0.0, 1.45);
    vec3 c = mix(AURORA_VIOLET * 0.65, GLACIER_SAPPHIRE, smoothstep(0.0, 0.30, e));
    c = mix(c, ARCTIC_CYAN, smoothstep(0.24, 0.72, e));
    c = mix(c, DIAMOND_FROST * 1.45, smoothstep(0.68, 1.25, e));
    return c;
}

vec3 overcoldRollOff(vec3 hdr) {
    vec3 c = max(hdr, vec3(0.0));
    float peak = max(c.r, max(c.g, c.b));
    if (peak <= 0.72) return c;
    float mapped = 0.72 + 0.28 * (1.0 - exp(-(peak - 0.72) * 1.35));
    vec3 preserved = c * (mapped / max(peak, 1e-5));
    float coreWhite = smoothstep(1.25, 3.80, peak) * 0.78;
    return mix(preserved, DIAMOND_FROST * mapped, coreWhite);
}
