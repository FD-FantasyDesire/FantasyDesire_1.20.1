#version 150
#moj_import <fantasydesire:fd_smartpistol_common.glsl>

uniform sampler2D OrdnanceSampler; // missile_ordnance_atlas.png

uniform vec3 CameraPosition;
uniform vec4 TintColor;

in vec2 vUV;
in vec4 vColor;
in vec3 vWorldPos;
in vec3 vWorldNormal;
flat in int vSubMode;
flat in float vProgress;
flat in float vFade;
flat in float vInstanceId;

out vec4 fragColor;

void main() {
    if (vFade <= 0.002) discard;

    vec3 tint = TintColor.rgb;
    float m = max(max(tint.r, tint.g), tint.b);
    tint = m > 0.05 ? (tint / m) : SP_CYAN;
    // 互补暖橙高温聚能核心点缀（10% 互补点缀法则！）
    vec3 hotCore = mix(vec3(1.0, 0.72, 0.34), vec3(1.0, 0.97, 0.92), 0.55);
    vec3 charDark = vec3(0.055, 0.068, 0.088); // 深炭黑军工硝烟/焦壳暗部锚点

    vec3 viewDir = spSafeNormalize(CameraPosition - vWorldPos, vec3(0.0, 0.0, 1.0));
    vec3 nrm = spSafeNormalize(vWorldNormal, vec3(0.0, 1.0, 0.0));
    float ndv = abs(dot(nrm, viewDir));
    float fresnel = pow(1.0 - clamp(ndv, 0.0, 1.0), 2.1);

    // =========================================================================
    // SubMode 0: 二十面体硬朗切角聚能冲击壳（深炭暗壳 + 六角亮棱 + 军工电路碎裂消散）
    // =========================================================================
    if (vSubMode == 0) {
        float part = vColor.r;
        if (part < 0.40) {
            // 聚能内爆白橙核芯
            vec3 coreCol = mix(tint, hotCore, 0.65 + 0.35 * ndv) * 1.75 * vFade;
            fragColor = vec4(spRollOff(coreCol) * TintColor.a, clamp(0.85 * vFade * TintColor.a, 0.0, 0.90));
            return;
        }

        vec4 ord = texture(OrdnanceSampler, vUV * vec2(2.0, 1.5));
        float hexGrid = ord.r;
        float cellDissolve = ord.b;

        // 提早从 0.14 开始沿军工电路格碎裂露缝，让内部白橙聚能核芯与外侧八角超压盘交相辉映！
        float cut = smoothstep(0.14, 0.94, vProgress);
        float keep = smoothstep(cut - 0.08, cut + 0.04, cellDissolve);
        if (keep < 0.02) discard;
        float burnEdge = smoothstep(cut - 0.07, cut + 0.01, cellDissolve)
                       * (1.0 - smoothstep(cut + 0.03, cut + 0.15, cellDissolve));

        // 切面受光 + 深炭黑底壳压住亮度 + 锐利六角能量棱线
        float facetLit = 0.55 + 0.45 * max(dot(nrm, normalize(vec3(0.4, 0.8, 0.5))), 0.0);
        float darkA = keep * (0.58 - 0.32 * hexGrid) * vFade * TintColor.a;
        vec3 col = charDark * darkA * facetLit
                 + tint * (hexGrid * 1.35 + fresnel * 1.45 + burnEdge * 1.65) * keep * vFade
                 + hotCore * (pow(hexGrid, 2.4) * (1.0 - vProgress) * 1.15 + burnEdge * 0.95) * keep * vFade;
        fragColor = vec4(spRollOff(col) * TintColor.a, clamp(darkA, 0.0, 0.72));
        return;
    }

    // =========================================================================
    // SubMode 1: 双层三维八边形切角战术超压激波盘 + 游标刻度
    // =========================================================================
    if (vSubMode == 1) {
        vec4 ord = texture(OrdnanceSampler, vec2(vUV.x, vUV.y));
        float wave = ord.g;
        if (wave < 0.015 && vUV.y < 0.12) discard;

        float innerDark = smoothstep(0.12, 0.45, vUV.y) * (1.0 - smoothstep(0.84, 0.98, vUV.y));
        float darkA = innerDark * 0.34 * (1.0 - wave * 0.75) * vFade * TintColor.a;
        vec3 col = charDark * darkA
                 + tint * (wave * 1.65 + innerDark * 0.25) * vFade
                 + hotCore * pow(wave, 2.2) * (1.15 - 0.55 * vProgress) * vFade;
        fragColor = vec4(spRollOff(col) * TintColor.a, clamp(darkA, 0.0, 0.48));
        return;
    }

    // =========================================================================
    // SubMode 2: 24 枚三维高速棱锥金属弹片 + 交叉炽热离子拖尾
    // =========================================================================
    if (vSubMode == 2) {
        float isTrail = vColor.r;
        if (isTrail < 0.5) {
            // 炽热实心金属破片弹头（深枪铁暗面 + 炽热白橙锋尖）
            float tipHot = smoothstep(0.45, 1.0, vColor.g);
            vec3 metal = mix(SP_ARMOR_DARK, SP_ARMOR_SILVER, 0.35 + 0.65 * ndv);
            vec3 col = metal * 0.65 + mix(tint, hotCore, 0.65) * (0.85 + 1.35 * tipHot) * vFade;
            fragColor = vec4(spRollOff(col) * TintColor.a, clamp(0.92 * vFade * TintColor.a, 0.0, 0.95));
        } else {
            // 交叉高速离子尾迹针（纯加色 alpha = 0.0）
            float across = abs(vUV.x * 2.0 - 1.0);
            float along = vUV.y; // 0 尾端 -> 1 弹片根部
            float streak = exp(-across * across * 9.0) * smoothstep(0.0, 0.35, along) * (1.0 - smoothstep(0.92, 1.0, along));
            if (streak < 0.015) discard;
            vec3 col = (tint * 1.35 + hotCore * pow(along, 2.0) * 1.25) * streak * vFade;
            fragColor = vec4(spRollOff(col) * TintColor.a, 0.0);
        }
        return;
    }

    // =========================================================================
    // SubMode 3: 18 簇受光深炭黑战术硝烟团（平滑云团自然羽化消散，无硬方格锯齿！）
    // =========================================================================
    vec4 ord = texture(OrdnanceSampler, vUV);
    float puff = ord.a;
    // 用旋转扰动后的柔和烟雾自身密度梯度做自然消散，避免电路 B 通道方格纹漏进硝烟！
    float puffSoft = texture(OrdnanceSampler, vUV * 1.18 - vec2(0.09, 0.09)).a;
    float erode = smoothstep(0.28, 0.98, vProgress) * 0.88;
    float density = puff * smoothstep(erode - 0.16, erode + 0.16, puff * 0.68 + puffSoft * 0.42) * vFade;
    if (density < 0.015) discard;

    // 简易球体受光 + 爆心高温反照（爆炸前 0.45 内部被青/绿/暖橙照亮，随后沉为干脆深炭硝烟）
    vec2 centered = vUV * 2.0 - 1.0;
    float r2 = clamp(dot(centered, centered), 0.0, 1.0);
    float dome = sqrt(1.0 - r2);
    float topLit = clamp(0.45 - centered.y * 0.38 + dome * 0.25, 0.0, 1.0);
    float heatFade = pow(1.0 - smoothstep(0.0, 0.58, vProgress), 1.6);
    float coreBounce = (1.0 - r2) * heatFade;

    vec3 smokeCol = mix(vec3(0.032, 0.038, 0.048), vec3(0.14, 0.16, 0.19), topLit);
    float premulA = clamp(density * 0.78 * TintColor.a, 0.0, 0.84);
    vec3 bounceGlow = mix(tint, hotCore, 0.40) * coreBounce * 1.35 * density * TintColor.a;
    fragColor = vec4(smokeCol * premulA + spRollOff(bounceGlow), premulA);
}
