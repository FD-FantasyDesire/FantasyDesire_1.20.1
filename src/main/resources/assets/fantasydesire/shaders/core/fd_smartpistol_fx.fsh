#version 150
#moj_import <fantasydesire:fd_smartpistol_common.glsl>

uniform sampler2D HudSampler;    // tactical_hud_atlas.png
uniform sampler2D MuzzleSampler; // muzzle_ballistic_atlas.png

uniform float TimeSeconds;
uniform float OverclockHeat;
uniform int SurgeMode;
uniform vec4 SlotModes;
uniform vec4 SlotAmmo;
uniform vec4 SlotMorph;

in vec2 vUV;
in vec4 vColor;
flat in int vSubMode;
flat in int vSlot;
flat in float vAge;
flat in float vGain;

out vec4 fragColor;

void main() {
    if (vGain <= 0.002) discard;

    // =========================================================================
    // SubMode 0: 战术全息 HUD（1px 极锐高光亮芯 + 无限分辨率解析本色霓虹柔光晕）
    // =========================================================================
    if (vSubMode == 0) {
        vec4 hud = texture(HudSampler, vUV);
        float reticle = hud.r;
        float ammoArc = hud.g;
        float warnCh  = hud.b;
        float backing = hud.a;

        vec2 c = vUV * 2.0 - 1.0;
        float r = length(c);
        float ax = abs(c.x);
        float ay = abs(c.y);
        float octD = max(max(ax, ay), (ax + ay) * 0.70710678);
        float edgeGuard = 1.0 - smoothstep(0.90, 0.97, max(ax, ay));
        if (edgeGuard <= 0.005) discard;

        bool isCore = vSlot < 0;
        vec3 accent = isCore
            ? mix(mix(SP_CYAN, SP_ACID_GREEN, 0.5 + 0.5 * sin(TimeSeconds * 2.0)), SP_OVERCLOCK, OverclockHeat)
            : spSlotAccent(vSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);

        float ang01 = fract((atan(c.x, c.y) / (2.0 * SP_PI)) + 1.0);
        float fillRatio = 1.0;
        if (!isCore) {
            float ammo = (vSlot == 0) ? SlotAmmo.x : (vSlot == 1 ? SlotAmmo.y : (vSlot == 2 ? SlotAmmo.z : SlotAmmo.w));
            float reload = (vSlot == 0) ? SlotMorph.z : (vSlot == 1 ? SlotMorph.w : 0.0);
            fillRatio = (vSlot < 2 && reload > 0.001) ? reload : ammo;
        } else {
            fillRatio = mix(0.85, 1.0, OverclockHeat);
        }

        float segLit = smoothstep(ang01 - 0.03, ang01 + 0.01, fillRatio);
        float arcGlow = ammoArc * mix(0.14, 1.18, segLit);

        // 解析距离场全息霓虹柔光晕（无贴图锯齿，克制优雅不糊暗底！）
        float gapMask = smoothstep(0.09, 0.16, min(ax, ay));
        float octHalo   = exp(-abs(octD - 0.875) * 20.0) * (0.28 + 0.72 * gapMask);
        float arcHalo   = exp(-abs(r - 0.609) * 16.5) * mix(0.10, 0.56, segLit);
        float innerHalo = exp(-abs(r - 0.470) * 24.0) * 0.34;
        float haloSum   = (octHalo * 0.40 + arcHalo * 0.44 + innerHalo * 0.28) * edgeGuard;

        if (backing < 0.008 && reticle < 0.008 && ammoArc < 0.008 && warnCh < 0.008 && haloSum < 0.012) discard;

        float ocBlink = 0.55 + 0.45 * sin(TimeSeconds * 18.0);
        float warnBoost = (isCore || vSlot >= 2) ? (0.30 + OverclockHeat * 1.38 * ocBlink) : 0.26;

        // 轻盈通透护目镜环形衬底（中央完全通透无遮挡！）
        float layerAlpha = backing * (isCore ? (vColor.g > 0.5 ? 0.16 : 0.32) : 0.26) * vGain;
        vec3 bgPremul = SP_HUD_BACK * layerAlpha;

        // 1px 极锐微白亮芯 + 本色全息柔光外晕
        vec3 coreTint = mix(accent, vec3(0.95, 0.99, 1.0), 0.34);
        vec3 sharpLine = coreTint * (reticle * 1.12 + arcGlow * 1.18)
                       + mix(accent, SP_OVERCLOCK, OverclockHeat) * warnCh * warnBoost;
        vec3 softBloom = accent * haloSum * (0.85 + OverclockHeat * 0.32);

        float scanWave = 0.90 + 0.10 * sin(vUV.y * 46.0 - TimeSeconds * 11.5);
        vec3 totalGlow = (sharpLine + softBloom) * scanWave * vGain * (vColor.g > 0.5 ? 0.62 : 1.0);
        totalGlow = spRollOff(totalGlow);

        fragColor = vec4(bgPremul + totalGlow, clamp(layerAlpha, 0.0, 0.65));
        return;
    }

    // =========================================================================
    // SubMode 1: 三维制退器枪口爆焰 & 马赫推进环（纯加色输出 alpha = 0.0，保持原版造型）
    // =========================================================================
    if (vSubMode == 1) {
        vec4 mz = texture(MuzzleSampler, vUV);
        float plume = mz.r;
        float shock = mz.g;
        float spark = mz.b;
        float mask  = mz.a;

        if (mask < 0.01 && shock < 0.01) discard;

        vec3 accent = spSlotAccent(vSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
        float part = vColor.r;

        vec3 emission = vec3(0.0);
        if (part < 0.75) {
            float coreHot = pow(plume, 2.2) * (1.0 - vAge * 0.55);
            vec3 hotWhite = mix(vec3(0.95, 0.98, 1.0), vec3(1.0, 0.92, 0.82), step(1.5, float(vSlot)));
            emission = accent * (plume * 1.35 + spark * 1.65) + hotWhite * coreHot * 1.45;
            if (part > 0.25) {
                emission *= 1.18;
            }
        } else {
            float ringFade = (1.0 - smoothstep(0.15, 0.95, vAge));
            emission = mix(accent, vec3(1.0), 0.35) * shock * 1.45 * ringFade;
        }

        emission *= vGain;
        emission = spRollOff(emission);
        fragColor = vec4(emission, 0.0);
        return;
    }

    // =========================================================================
    // SubMode 2: 贴臂供能总线（极锐导芯 + 顺滑本色霓虹包络晕 + 双频能量流包，纯加色）
    // =========================================================================
    if (vSubMode == 2) {
        float across = abs(vUV.x * 2.0 - 1.0);
        float along = vUV.y;
        float coreLine  = exp(-across * across * 24.0);
        float midSheath = exp(-across * across * 7.2) * 0.56;
        float outerGlow = exp(-across * across * 2.8) * 0.24 * (1.0 - smoothstep(0.75, 1.0, across));

        vec3 accent = spSlotAccent(vSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
        float endFade = smoothstep(0.0, 0.14, along) * (1.0 - smoothstep(0.84, 1.0, along));
        float speed = 10.5 + OverclockHeat * 13.0;
        float pktMain = pow(max(0.0, sin(along * 16.0 - TimeSeconds * speed + float(vSlot) * 1.7)), 4.0);
        float pktFast = pow(max(0.0, sin(along * 34.0 - TimeSeconds * (speed * 1.85) + float(vSlot) * 0.8)), 8.0);
        float energy = 0.36 + 0.64 * pktMain + 0.32 * pktFast;

        vec3 coreTint = mix(accent, vec3(0.95, 0.99, 1.0), 0.68);
        vec3 col = (accent * (outerGlow + midSheath + coreLine * 0.85) + coreTint * coreLine * 0.72) * energy * endFade * vGain;
        fragColor = vec4(spRollOff(col), 0.0);
        return;
    }

    // =========================================================================
    // SubMode 3: 精密赛博战术全息脉冲扫描场 & 12 枚纤细全息光针（纯通透光学霓虹，零塑料圈感！）
    // =========================================================================
    if (vSubMode == 3) {
        float part = vColor.r;
        bool isOC = (SurgeMode == 1);
        bool isDisengage = (SurgeMode == 2);

        vec3 mainCol  = isOC ? SP_OVERCLOCK : (isDisengage ? SP_CYAN * 0.92 : SP_CYAN);
        vec3 subCol   = isOC ? vec3(0.92, 0.04, 0.07) : (isDisengage ? vec3(0.12, 0.82, 0.96) : mix(SP_CYAN, SP_ACID_GREEN, 0.42));
        vec3 coreCol  = isOC ? vec3(1.00, 0.90, 0.86) : vec3(0.90, 1.00, 0.99);

        if (part < 0.75) {
            // 高精度 48 边连续极坐标解析全息扫描环（彻底告别硬折角塑料呼啦圈！）
            float radial = vUV.y;
            float theta  = vUV.x;
            float edgeFade = smoothstep(0.0, 0.08, radial) * (1.0 - smoothstep(0.92, 1.0, radial));
            if (edgeFade <= 0.002) discard;

            // 极微妙顺滑的圆润战术 8 瓣几何韵律（1.3% 优雅微弧，绝无粗硬折角！）+ 过载高频电弧微颤
            float smoothOct = cos(theta * 8.0 * 2.0 * SP_PI) * 0.013;
            float ocRipple  = isOC
                ? (sin(theta * 24.0 * 2.0 * SP_PI + TimeSeconds * 24.0) * 0.011
                 + cos(theta * 16.0 * 2.0 * SP_PI - TimeSeconds * 19.0) * 0.006)
                : 0.0;
            float rFront = 0.78 + smoothOct + ocRipple;

            // 1) 剃刀般纤细锐利的主激波亮锋
            float primaryCore = exp(-pow((radial - rFront) / (isOC ? 0.014 : 0.015), 2.0));

            // 2) 外侧与内侧平滑指数衰减的本色霓虹光学柔光晕（收紧内缘空透感，100% 透出深炭外骨骼主体！）
            float dOut = max(0.0, radial - rFront);
            float dIn  = max(0.0, rFront - radial);
            float haloOut = exp(-dOut * 17.5) * (1.0 - smoothstep(0.86, 1.0, radial));
            float haloIn  = exp(-dIn * 10.8) * smoothstep(0.08, 0.36, radial);
            float optHalo = (haloOut * 0.50 + haloIn * 0.32) * edgeFade;

            // 3) 精密战术内辅细轨 + 超前细感环 + 64 格旋转游标短刻度
            float innerTrack = exp(-pow((radial - 0.54) / 0.0080, 2.0)) * 0.50;
            float outerHair  = exp(-pow((radial - 0.895) / 0.0055, 2.0)) * (isOC ? 0.46 : 0.32);

            float tickPhase = fract(theta * 64.0 + TimeSeconds * (isOC ? -0.85 : 0.42));
            float majorPhase = fract(theta * 8.0 + TimeSeconds * (isOC ? -0.106 : 0.0525));
            float tickLine = 1.0 - smoothstep(0.09, 0.22, abs(tickPhase - 0.5));
            float majorBoost = 1.0 - smoothstep(0.04, 0.14, abs(majorPhase - 0.5));
            float tickBand = smoothstep(0.57, 0.60, radial) * (1.0 - smoothstep(0.71, 0.74, radial));
            float vernier = tickLine * tickBand * (0.28 + 0.48 * majorBoost);

            // 柔和 8 扇区呼吸节奏（顺滑无硬断口）
            float sectorFlow = 0.74 + 0.26 * cos(theta * 8.0 * 2.0 * SP_PI - TimeSeconds * (isOC ? 6.0 : 3.2));

            // 立面环（part >= 0.25）强度略收轻盈，避免抢夺/遮挡外骨骼主体细节
            float planeWeight = (part >= 0.25) ? 0.76 : 0.94;

            vec3 col = subCol * (optHalo * 0.82 + innerTrack * 0.42 + vernier * 0.62)
                     + mainCol * (primaryCore * 1.36 + innerTrack * 0.52 + outerHair * 0.82 + vernier * 0.55) * sectorFlow
                     + coreCol * (primaryCore * 0.88 + outerHair * 0.24);
            col *= vGain * planeWeight;

            // 纯通透全息光学加色输出（彻底消灭厚重塑料底板感！）
            fragColor = vec4(spRollOff(col), 0.0);
        } else {
            // 12 枚纤细锐利、带能量脉冲渐隐的全息游标光针（纯加色 alpha = 0.0）
            float across = abs(vUV.x * 2.0 - 1.0);
            float along  = vUV.y;
            float phase  = vColor.b;

            float endGuard = smoothstep(0.0, 0.14, along) * (1.0 - smoothstep(0.76, 1.0, along));
            if (endGuard <= 0.003) discard;

            float pinCore = exp(-across * across * 30.0);
            float pinHalo = exp(-across * across * 5.0) * 0.46 * (1.0 - smoothstep(0.70, 1.0, across));
            // 沿光针向外高速掠过的聚焦能量微脉动
            float pulseFront = fract(vAge * 1.45 + phase * 0.35);
            float travelDot = exp(-pow((along - pulseFront) / 0.16, 2.0)) * 0.82;
            float tipBoost = 0.68 + 0.50 * smoothstep(0.25, 0.82, along);

            vec3 col = (subCol * pinHalo + mainCol * (pinCore * 1.42 + pinHalo * 0.62) + coreCol * pinCore * (0.84 + travelDot * 0.60))
                     * (tipBoost + travelDot * 0.48) * endGuard * vGain;
            fragColor = vec4(spRollOff(col), 0.0);
        }
        return;
    }

    // =========================================================================
    // SubMode 4: 6 枚动力节肢平面电磁吸附接触环（1px 极锐锁环亮芯 + 解析霓虹辉光 + 电磁锁紧微波）
    // =========================================================================
    vec4 hud = texture(HudSampler, vUV);
    float reticle = hud.r;
    float arc     = hud.g;
    float backing = hud.a;

    vec2 c = vUV * 2.0 - 1.0;
    float r = length(c);
    float ax = abs(c.x);
    float ay = abs(c.y);
    float octD = max(max(ax, ay), (ax + ay) * 0.70710678);
    float edgeGuard = 1.0 - smoothstep(0.90, 0.97, max(ax, ay));
    if (edgeGuard <= 0.005) discard;

    int sideSlot = (vSlot == 0 || vSlot == 2 || vSlot == 4) ? 0 : 1;
    vec3 sideCol = spSlotAccent(sideSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
    vec3 accent = mix(sideCol, SP_OVERCLOCK, OverclockHeat);

    // 解析八角锁环与内圈的克制本色全息霓虹柔晕
    float octHalo   = exp(-abs(octD - 0.875) * 18.0) * 0.44;
    float innerHalo = exp(-abs(r - 0.59) * 15.0) * 0.32;
    // 周期性向外轻扫的电磁吸附锁定微脉冲环
    float lockWaveR = fract(TimeSeconds * (0.72 + OverclockHeat * 0.65) + float(vSlot) * 0.17);
    float lockPulse = exp(-pow((r - mix(0.26, 0.88, lockWaveR)) / 0.032, 2.0))
                    * smoothstep(0.0, 0.18, lockWaveR) * (1.0 - smoothstep(0.68, 1.0, lockWaveR)) * 0.55;
    float haloTotal = (octHalo + innerHalo + lockPulse) * edgeGuard;

    if (backing < 0.008 && reticle < 0.008 && arc < 0.008 && haloTotal < 0.012) discard;

    float pulse = 0.80 + 0.20 * sin(TimeSeconds * (6.0 + OverclockHeat * 14.0) + float(vSlot) * 1.5);
    float darkA = backing * 0.24 * vGain;
    vec3 darkPremul = SP_HUD_BACK * darkA;

    vec3 coreTint = mix(accent, vec3(0.95, 0.99, 1.0), 0.38);
    vec3 sharpRing = coreTint * (reticle * 1.24 + arc * 0.88);
    vec3 neonHalo  = accent * haloTotal * (0.95 + OverclockHeat * 0.42);
    vec3 glow = (sharpRing + neonHalo) * pulse * vGain;

    fragColor = vec4(darkPremul + spRollOff(glow), clamp(darkA, 0.0, 0.36));
}
