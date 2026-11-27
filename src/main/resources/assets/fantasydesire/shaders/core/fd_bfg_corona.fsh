#version 150
#moj_import <fantasydesire:fd_bfg_common.glsl>

uniform sampler2D PlasmaSampler;      // bfg_plasma_atlas.png
uniform sampler2D TendrilSampler;     // bfg_tendril_atlas.png
uniform sampler2D PlumeSampler;       // bfg_plume_flipbook.png (8x8 = 64 frames)
uniform sampler2D PlumeNormalSampler; // bfg_plume_normal.png

uniform vec3 CameraPosition;
uniform vec3 Center;
uniform float TimeSeconds;
uniform float Seed;
uniform float Chaining;
uniform vec4 TintColor;

in vec2 vUV;
in vec4 vColor;
in vec3 vWorldPos;
in vec3 vWorldNormal;
flat in int vSubMode;
flat in float vProgress;
flat in float vInstanceId;
flat in float vFade;

out vec4 fragColor;

vec4 sampleFlipbook(sampler2D tex, vec2 uv, float frameF) {
    float f0 = floor(clamp(frameF, 0.0, 63.0));
    float f1 = min(f0 + 1.0, 63.0);
    float blend = fract(clamp(frameF, 0.0, 63.0));
    vec2 cell0 = vec2(mod(f0, 8.0), floor(f0 / 8.0));
    vec2 cell1 = vec2(mod(f1, 8.0), floor(f1 / 8.0));
    vec2 uv0 = (cell0 + clamp(uv, 0.01, 0.99)) / 8.0;
    vec2 uv1 = (cell1 + clamp(uv, 0.01, 0.99)) / 8.0;
    return mix(texture(tex, uv0), texture(tex, uv1), blend);
}

void main() {
    if (vFade <= 0.002) discard;

    vec3 tint = bfgDoomTint(TintColor.rgb);
    vec3 darkCol = bfgDarkAnchor(tint);
    vec3 midCol = bfgMidPlasma(tint);
    vec3 hotCol = bfgHotCore(tint);
    vec3 viewDir = bfgSafeNorm(CameraPosition - vWorldPos, vec3(0.0, 0.0, 1.0));
    vec3 nrm = bfgSafeNorm(vWorldNormal, vec3(0.0, 1.0, 0.0));
    float ndv = abs(dot(nrm, viewDir));
    float fresnel = pow(1.0 - clamp(ndv, 0.0, 1.0), 2.3);

    // =========================================================================
    // SubMode 0: DOOM 2016/Eternal 三层沸腾亚金电浆球核（预乘：暗墨绿核底 + 炽白毒绿沸腾脉络！）
    // =========================================================================
    if (vSubMode == 0) {
        float layer = vColor.r;

        // 双层错位旋度沸腾采样（活体液态等离子滚动感！）
        vec2 uvA = vUV * vec2(2.0, 1.2) + vec2(TimeSeconds * 0.42, -TimeSeconds * 0.28);
        vec2 uvB = vUV * vec2(2.6, 1.6) + vec2(-TimeSeconds * 0.34 + 0.37, TimeSeconds * 0.31);
        vec4 pA = texture(PlasmaSampler, uvA);
        vec4 pB = texture(PlasmaSampler, uvB + (pA.rg - 0.5) * 0.16);
        float boilVeins = clamp(pA.r * 0.58 + pB.r * 0.62, 0.0, 1.0);
        float hotSpots = max(pA.b, pB.b);

        if (layer < 0.25) {
            // 最内层：紧凑极炽白绿亚金核芯
            vec3 coreCol = mix(midCol * 1.15, hotCol * 1.55, 0.60 + 0.40 * boilVeins);
            coreCol = bfgRollOff(coreCol);
            fragColor = vec4(coreCol, 0.94 * TintColor.a);
        } else if (layer < 0.75) {
            // 中层主沸腾壳：强对比深墨绿黑翡翠对流暗胞（55%深色锚点！）+ 刺眼荧光酸绿热脉 + 锐利毒绿电离边！
            float veinMask = smoothstep(0.46, 0.88, boilVeins);
            float whiteHot = smoothstep(0.80, 0.97, boilVeins) + hotSpots * 0.75;
            float darkCellAlpha = mix(0.90, 0.28, veinMask) * smoothstep(0.06, 0.34, ndv);
            vec3 bodyCol = darkCol * darkCellAlpha * 0.85
                         + midCol * (veinMask * 1.32 + fresnel * (1.15 + Chaining * 0.40))
                         + hotCol * whiteHot * 1.18;
            bodyCol = bfgRollOff(bodyCol);
            fragColor = vec4(bodyCol * TintColor.a, clamp(darkCellAlpha * TintColor.a, 0.0, 0.92));
        } else {
            // 外层电离气晕膜：严格边缘归零柔和辐射光晕（彻底消除玻璃泡泡硬圆边！）
            float softRim = pow(clamp(ndv, 0.0, 1.0), 1.85) * pow(1.0 - clamp(ndv, 0.0, 1.0), 1.35) * 4.2;
            float shimmer = 0.45 + 0.55 * boilVeins;
            vec3 haloCol = midCol * softRim * shimmer * (0.85 + Chaining * 0.40) + hotCol * hotSpots * softRim * 0.75;
            fragColor = vec4(bfgRollOff(haloCol) * TintColor.a, 0.0);
        }
        return;
    }

    // =========================================================================
    // SubMode 1: 球周 16 条狂暴扭曲三维电弧与外甩游离触须（采样 bfg_tendril_atlas.png）
    // =========================================================================
    if (vSubMode == 1) {
        float along = vColor.g;
        float isWhip = vColor.b;
        vec2 arcUV = vec2(vUV.x * 1.6 - TimeSeconds * (2.6 + mod(vInstanceId, 3.0) * 0.6), vUV.y);
        vec4 td = texture(TendrilSampler, arcUV);
        float endFade = isWhip > 0.5
            ? smoothstep(0.0, 0.14, along) * (1.0 - smoothstep(0.68, 1.0, along))
            : smoothstep(0.0, 0.10, along) * (1.0 - smoothstep(0.88, 1.0, along));

        float bolt = td.r;
        float forks = td.g;
        float glow = td.b;
        float darkEdge = td.a;
        if ((bolt + forks + glow + darkEdge) * endFade < 0.015) discard;

        // 预乘深墨绿暗边衬底 + 刺眼炽白绿折角高压闪电！
        float aDark = darkEdge * 0.44 * endFade * vFade * TintColor.a;
        vec3 col = darkCol * aDark
                 + midCol * (glow * 1.15 + forks * 1.55 + bolt * 1.30) * endFade * vFade
                 + hotCol * (bolt * 1.85 + forks * 0.85) * endFade * vFade;
        fragColor = vec4(bfgRollOff(col) * TintColor.a, clamp(aDark, 0.0, 0.55));
        return;
    }

    // =========================================================================
    // SubMode 2: 飞行球体后方三维交叉电浆尾流与螺旋尾弧
    // =========================================================================
    if (vSubMode == 2) {
        float isHelix = vColor.r;
        float along = vColor.g;
        float fade = smoothstep(0.0, 0.10, along) * (1.0 - smoothstep(0.45, 1.0, along));

        if (isHelix > 0.5) {
            vec4 td = texture(TendrilSampler, vec2(vUV.x * 2.2 - TimeSeconds * 3.8, vUV.y));
            float aDark = td.a * 0.32 * fade * TintColor.a;
            vec3 col = darkCol * aDark + (midCol * (td.b * 0.9 + td.g * 1.3 + td.r * 1.1) + hotCol * td.r * 1.5) * fade;
            fragColor = vec4(bfgRollOff(col) * TintColor.a, clamp(aDark, 0.0, 0.45));
        } else {
            float across = abs(vUV.x * 2.0 - 1.0);
            float shape = (1.0 - smoothstep(0.15, 0.92, across)) * fade;
            vec4 pl = texture(PlasmaSampler, vec2(vUV.x * 1.2, vUV.y * 2.0 - TimeSeconds * 2.8));
            float core = exp(-across * across * 7.0) * (1.0 - smoothstep(0.2, 0.85, along));
            float aDark = shape * (1.0 - pl.r * 0.5) * 0.35 * TintColor.a;
            vec3 col = darkCol * aDark + (midCol * pl.r * shape * 1.25 + hotCol * core * (0.8 + 0.5 * pl.r)) * 1.1;
            fragColor = vec4(bfgRollOff(col) * TintColor.a, clamp(aDark, 0.0, 0.48));
        }
        return;
    }

    // =========================================================================
    // SubMode 3: DOOM BFG-9000 终极撞击核爆（核球 + 双超压波盘 + 14 放射闪电柱）
    // =========================================================================
    if (vSubMode == 3) {
        float part = vColor.r;

        if (part < 0.20) {
            // 极炽白核爆奇点芯
            vec3 col = mix(midCol, vec3(1.0, 1.0, 0.96), 0.72 + 0.28 * ndv) * 1.85 * vFade;
            fragColor = vec4(bfgRollOff(col), clamp(0.85 * vFade, 0.0, 0.92));
            return;
        }
        if (part < 0.50) {
            // 沸腾亚金核爆穹球：前中期黑翡翠暗胞 + 剧毒酸绿龟裂热脉；后期按沸腾孔洞撕裂消散！
            vec2 uvA = vUV * vec2(2.4, 1.4) + vec2(TimeSeconds * 0.35, -TimeSeconds * 0.25);
            vec4 pl = texture(PlasmaSampler, uvA);
            float erode = smoothstep(0.32, 0.92, vProgress);
            float holeMask = smoothstep(erode - 0.14, erode + 0.10, pl.a * 0.88 + pl.r * 0.25);
            if (holeMask < 0.02) discard;

            // 破洞边缘灼热荧光绿撕裂亮锋！
            float rimBurn = smoothstep(erode - 0.12, erode + 0.02, pl.a * 0.88 + pl.r * 0.25)
                          * (1.0 - smoothstep(erode + 0.04, erode + 0.20, pl.a * 0.88 + pl.r * 0.25));
            float heat = 1.0 - smoothstep(0.10, 0.78, vProgress);
            float darkA = holeMask * (0.76 - 0.35 * pl.r) * vFade * TintColor.a;

            vec3 col = darkCol * darkA
                     + midCol * (pl.r * (1.2 + heat * 1.1) + fresnel * 1.35 + rimBurn * 1.85) * holeMask * vFade
                     + hotCol * (pow(pl.r, 2.2) * heat * 1.65 + rimBurn * 0.95) * holeMask * vFade;
            fragColor = vec4(bfgRollOff(col) * TintColor.a, clamp(darkA, 0.0, 0.86));
            return;
        }
        if (part < 0.80) {
            // 双层三维超压翠绿冲击波盘（外沿极锐白绿锋 + 内侧深墨绿暗波底）
            float rad = vUV.y; // 0 内沿 -> 1 外沿
            vec4 pl = texture(PlasmaSampler, vec2(vUV.x * 3.0 - TimeSeconds * 0.8, rad * 1.4 - vProgress * 1.8));
            float razor = exp(-pow((rad - 0.84) / 0.075, 2.0));
            float inner = smoothstep(0.08, 0.42, rad) * (1.0 - smoothstep(0.86, 1.0, rad));
            float darkA = inner * 0.42 * (1.0 - razor * 0.75) * vFade * TintColor.a;
            vec3 col = darkCol * darkA
                     + midCol * (inner * (0.65 + 0.65 * pl.r) + razor * 1.85) * vFade
                     + hotCol * razor * (1.25 + 0.45 * pl.r) * vFade;
            fragColor = vec4(bfgRollOff(col) * TintColor.a, clamp(darkA, 0.0, 0.56));
            return;
        }
        // 14 道放射状高压核爆闪电柱
        float along = vColor.g;
        float endFade = smoothstep(0.0, 0.10, along) * (1.0 - smoothstep(0.62, 1.0, along));
        vec4 td = texture(TendrilSampler, vec2(vUV.x * 1.5 - TimeSeconds * 3.4, vUV.y));
        float aDark = td.a * 0.45 * endFade * vFade * TintColor.a;
        vec3 col = darkCol * aDark
                 + (midCol * (td.b * 1.15 + td.g * 1.55 + td.r * 1.25) + hotCol * td.r * 2.0) * endFade * vFade;
        fragColor = vec4(bfgRollOff(col) * TintColor.a, clamp(aDark, 0.0, 0.55));
        return;
    }

    // =========================================================================
    // SubMode 4: 64 帧法线受光放射性暗绿核爆烟云 (0..23) + 毒绿余烬火花 (24..35)
    // =========================================================================
    float frameF = clamp(vProgress, 0.0, 1.0) * 63.0;
    vec4 pf = sampleFlipbook(PlumeSampler, vUV, frameF);

    if (vInstanceId < 24.0) {
        float smokeDens = pf.r * vFade;
        float innerHeat = pf.g * vFade;
        float sparks = pf.b * vFade;
        if (smokeDens < 0.015 && sparks < 0.02) discard;

        // 切线空间三维法线受光 + 爆心内部亚金毒绿辐射透射照明！
        vec4 pn = sampleFlipbook(PlumeNormalSampler, vUV, frameF);
        vec3 tn = bfgSafeNorm(pn.rgb * 2.0 - 1.0, vec3(0.0, 0.0, 1.0));
        float ao = pn.a;
        vec3 lightDir = normalize(vec3(0.35, 0.72, 0.60));
        float lit = clamp(dot(tn, lightDir) * 0.5 + 0.5, 0.0, 1.0);

        // 厚重深炭墨绿暗云主体（30%+ 暗部锚点！）+ 仅在爆炸初期透射内部毒绿核火，中后期沉为深邃放射性烟云！
        float earlyHeat = pow(1.0 - smoothstep(0.0, 0.48, vProgress), 1.8) * innerHeat;
        vec3 smokeShade = mix(darkCol * 0.38, mix(vec3(0.055, 0.115, 0.070), midCol * 0.26, 0.42), lit) * ao;
        float premulAlpha = clamp(smokeDens * 0.86 * TintColor.a, 0.0, 0.90);
        vec3 emission = (midCol * (earlyHeat * 1.55 + sparks * 1.25) + hotCol * (pow(earlyHeat, 1.8) * 1.15 + sparks * 0.85)) * TintColor.a;
        vec3 finalCol = smokeShade * premulAlpha + bfgRollOff(emission);
        fragColor = vec4(finalCol, premulAlpha);
    } else {
        // 离散高速毒绿辐射余烬火星群（纯加色输出 alpha = 0.0！）
        float sp = pf.b * vFade;
        if (sp < 0.02) discard;
        vec3 col = (midCol * 1.45 + hotCol * 1.20) * sp * TintColor.a;
        fragColor = vec4(bfgRollOff(col), 0.0);
    }
}
