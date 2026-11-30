#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

uniform sampler2D SkySampler;
uniform float Time;
uniform float CoronaStrength;
uniform float FocusBoost;
uniform float Seed;

in vec3 vSkyDir;
in vec4 vArcCoord;
flat in int vMode;
flat in float vOpacity;
flat in float vColorSeed;
flat in float vThinning;

out vec4 fragColor;

mat2 rotSky(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, -s, s, c);
}

void main() {
    if (vOpacity <= 0.002) discard;

    vec3 ray = normalize(vSkyDir);

    // -------------------------------------------------------------------------
    // Mode 1 : 以 XZ 边缘两点为直径、直接越过天穹的环状彩虹日珥能量线（纤细流光核 + 柔和克制虹彩辉光晕）
    // -------------------------------------------------------------------------
    if (vMode == 1) {
        float horizonFade = smoothstep(-0.03, 0.09, ray.y);
        if (horizonFade <= 0.002) discard;

        float u          = vArcCoord.x;
        float across     = vArcCoord.y;
        float uNorm      = vArcCoord.z;
        float shootReach = vArcCoord.w;

        // 射出飞行阶段 (shootReach < 1) 前端平滑收尖；当抵达对侧 XZ 边缘点后平滑过渡为完整连续环宽！
        float landed = smoothstep(0.88, 0.995, shootReach);
        float headTaper = mix(pow(max(1.0 - uNorm, 0.0), 0.72), 1.0, landed);
        float stripFrac = clamp(headTaper * 0.92, 0.0, 0.94);
        if (stripFrac <= 0.004) discard;

        float normAcross = across / stripFrac;
        float normR = abs(normAcross);
        if (normR > 1.0) discard;

        // 核心丝带按几何放宽倍数 (1.95x) 缩回原纤细宽度，外侧留出柔和克制的虹彩辉光空间！
        float coreR = normR * 1.95;

        // 双速差频滚动采样：驱动彩虹等离子流丝沿整道跨天穹圆环从 A 端源源不断流向 B 端！
        float sampleV = clamp(normAcross * 1.68, -1.0, 1.0);
        vec4 flowA = textureLod(SkySampler, vec2(u * 2.40 - Time * 0.95 + vColorSeed, sampleV * 0.28 + 0.5), 0.0);
        vec4 flowB = textureLod(SkySampler, vec2(u * 4.30 - Time * 1.72 - vColorSeed * 0.7, sampleV * 0.45 + 0.5), 0.0);
        float energyStream = flowA.g * 0.55 + flowB.a * 0.50;

        float aa = clamp(fwidth(coreR) * 1.2, 0.06, 0.24);
        float warpedR = coreR - (energyStream - 0.50) * 0.15;

        float outerSilk = 1.0 - smoothstep(0.72 - aa, 0.98 + aa, warpedR);
        float innerBand = 1.0 - smoothstep(0.34 - aa, 0.58 + aa, warpedR);
        float slimCore  = (1.0 - smoothstep(0.06 - aa * 0.5, 0.16 + aa * 0.5, warpedR))
                        * smoothstep(0.45, 0.88, vThinning);

        // 柔和克制的环状日珥虹彩外晕（边缘平滑归零，清爽通透不过曝）
        float haloZero = 1.0 - smoothstep(0.46, 1.0, normR);
        haloZero *= haloZero;
        float haloDist = max(normR - 0.20, 0.0) / 0.80;
        float arcNearGlow = exp(-haloDist * 4.2) * haloZero;
        float arcWideGlow = exp(-haloDist * 1.90) * haloZero;

        float headAlphaFade = mix(1.0 - smoothstep(0.86, 1.0, uNorm), 1.0, landed);
        float envMask = headAlphaFade * horizonFade * vOpacity;
        if ((outerSilk + arcWideGlow) * envMask < 0.002) discard;

        float rainbowPhase = u * 2.15 - Time * 0.92 + vColorSeed
                           + (flowA.g - flowB.g) * 0.18 + normAcross * 0.12;
        vec3 outerHue = puresnowSpectrum(rainbowPhase);
        vec3 innerHue = puresnowCelSpectrum(rainbowPhase + 0.09);

        vec3 ribbonRgb = mix(outerHue * (0.64 + 0.50 * energyStream),
                             innerHue * (0.90 + 0.34 * energyStream),
                             innerBand);
        ribbonRgb = mix(ribbonRgb, COHERENT_CORE_WHITE * 1.12, slimCore * 0.48);

        vec3 auroraHalo = outerHue * ((arcNearGlow * 0.44 + arcWideGlow * 0.20) * (0.76 + 0.34 * energyStream));
        vec3 col = (ribbonRgb * outerSilk + auroraHalo) * envMask;
        if (max(col.r, max(col.g, col.b)) < 0.002) discard;
        fragColor = vec4(puresnowRollOff(col), 0.0);
        return;
    }

    // -------------------------------------------------------------------------
    // Mode 0 : 100% 原样恢复清爽干净的赛璐璐天空盒（360° 彩虹日冕丝带 + 天顶七瓣星环与 14 道涡旋光芒 + 四角闪烁星）
    // -------------------------------------------------------------------------
    float strength = clamp(CoronaStrength, 0.0, 1.25);
    if (strength <= 0.002) discard;

    float horizonFade = smoothstep(0.01, 0.18, ray.y);
    if (horizonFade <= 0.002) discard;

    float seedOff = fract(Seed * 0.137);
    float skyAz = atan(ray.z, ray.x) / PS_TAU + 0.5;
    float skyEl = clamp(ray.y, 0.0, 1.0);

    // 上半球保角球极投影 (Conformal Stereographic Projection)：天顶完全平坦，任意角度均无极点收敛畸变！
    vec2 domeP = ray.xz / (1.0 + max(ray.y, 0.0));

    // A. 横贯 360° 中低空至高空的「卡通流淌彩虹日冕丝带」
    float waveCurve = 0.25 + 0.13 * sin(skyAz * PS_TAU * 2.0 - Time * 0.35 + seedOff * PS_TAU)
                    + 0.06 * cos(skyAz * PS_TAU * 5.0 + Time * 0.52);
    float bandDist = skyEl - waveCurve;

    vec4 sTex1 = textureLod(SkySampler, vec2(skyAz * 4.0 - Time * 0.045 + seedOff, skyEl * 1.4 - Time * 0.06), 0.0);
    vec4 sTex2 = textureLod(SkySampler, vec2(skyAz * 7.0 + Time * 0.032 - seedOff, skyEl * 2.1 - Time * 0.04), 0.0);
    // 高空平顺让位，不遮盖天顶主太阳棱镜光轮
    float midSkyMask = 1.0 - smoothstep(0.66, 0.88, skyEl);

    float warpBand = bandDist + (sTex1.g - 0.5) * 0.15 + (sTex2.g - 0.5) * 0.07;
    float mainCurtain = exp(-pow(warpBand / 0.21, 2.0)) * (0.42 + 0.58 * smoothstep(0.36, 0.48, mix(sTex1.r, sTex2.r, 0.45))) * midSkyMask;
    float celRibbonEdge = (1.0 - smoothstep(0.018, 0.036, abs(warpBand + 0.04))) * 0.85 * midSkyMask;
    float upperStreaks = smoothstep(0.56, 0.65, mix(sTex1.r, sTex2.r, 0.5)) * smoothstep(0.10, 0.32, skyEl) * midSkyMask * 0.52;

    vec3 curtainHue = puresnowCelSpectrum(skyAz * 2.0 + warpBand * 1.3 - Time * 0.10);
    vec3 ribbonCoreHue = mix(puresnowCelSpectrum(skyAz * 2.0 - Time * 0.10 + 0.14), COHERENT_CORE_WHITE, 0.48);

    // B. 天顶主日冕「太阳棱镜涡旋光轮」(七瓣星芒波动双日冕环与 14 道旋转放射涡旋光束)
    vec2 sunCenter = vec2(0.06, 0.14);
    vec2 sunDelta = domeP - sunCenter;
    float sunR = length(sunDelta);
    float sunA = atan(sunDelta.y, sunDelta.x) / PS_TAU + 0.5;

    vec4 zFlow = textureLod(SkySampler, rotSky(Time * 0.03) * (sunDelta * 1.35) + vec2(Time * 0.02, -Time * 0.03), 0.0);
    float promWave = 0.022 * sin(sunA * PS_TAU * 7.0 + Time * 1.1) + (zFlow.g - 0.5) * 0.032;

    float innerR = 0.16 + 0.02 * FocusBoost + promWave;
    float outerR = 0.32 + 0.04 * FocusBoost - promWave * 0.7;
    float innerHalo = 1.0 - smoothstep(0.010, 0.022, abs(sunR - innerR));
    float outerHalo = (1.0 - smoothstep(0.014, 0.030, abs(sunR - outerR))) * 0.82;

    // 14 道卡通阶梯化太阳日冕放射光芒（带柔和弯曲的彩虹旋流扇叶）
    float raySpin = sunA * PS_TAU * 14.0 - Time * 0.75 + sin(sunR * 8.0 - Time * 2.0) * 0.55;
    float sunRays = smoothstep(0.58, 0.76, 0.5 + 0.5 * cos(raySpin))
                  * smoothstep(0.12, 0.20, sunR) * (1.0 - smoothstep(0.34, 0.68, sunR)) * 0.52;
    float zenithCoronaGlow = exp(-pow(max(sunR - innerR, 0.0) / 0.28, 1.6)) * smoothstep(0.08, 0.16, sunR) * 0.35;

    vec3 zenithHue = puresnowCelSpectrum(sunA * 1.0 + sunR * 0.8 - Time * 0.12);

    // C. 保角球极投影四角卡通星点（全天均匀四角菱星，零极点拉丝！）
    vec4 starMapA = textureLod(SkySampler, rotSky(0.35) * (domeP * 1.65) + vec2(seedOff, Time * 0.008), 0.0);
    vec4 starMapB = textureLod(SkySampler, rotSky(-0.62) * (domeP * 2.45) - vec2(Time * 0.006, seedOff), 0.0);
    float twinkleA = 0.55 + 0.45 * sin(Time * 4.2 + domeP.x * 19.0 + domeP.y * 13.0);
    float twinkleB = 0.55 + 0.45 * cos(Time * 5.1 - domeP.x * 15.0 + domeP.y * 23.0);
    float stars = max(starMapA.b * twinkleA, starMapB.b * twinkleB * 0.85) * smoothstep(0.08, 0.26, skyEl);

    vec3 col = curtainHue * ((mainCurtain + upperStreaks) * (0.48 + 0.20 * FocusBoost));
    col += ribbonCoreHue * (celRibbonEdge * (0.62 + 0.22 * FocusBoost));
    col += zenithHue * ((outerHalo + sunRays + zenithCoronaGlow) * (0.80 + 0.30 * FocusBoost));
    col += mix(zenithHue, COHERENT_CORE_WHITE, 0.65) * (innerHalo * (1.05 + 0.35 * FocusBoost));
    col += COHERENT_CORE_WHITE * (stars * 0.90);

    col *= horizonFade * strength;
    if (max(col.r, max(col.g, col.b)) < 0.002) discard;

    fragColor = vec4(puresnowRollOff(col), 0.0);
}
