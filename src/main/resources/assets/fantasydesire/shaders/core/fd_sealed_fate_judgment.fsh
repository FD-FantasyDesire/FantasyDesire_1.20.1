#version 150

uniform float SigilCharge;
uniform float HammerFlash;
uniform float PillarIntensity;
uniform float ShockExpand;
uniform float Dissolve;
uniform float AnimTime;
uniform float Seed;

#moj_import <fantasydesire:fd_sealed_fate_common.glsl>

in vec2 vUV;
flat in int vPart;
flat in float vPartIndex;

out vec4 fragColor;

void main() {
    if (vPart < 0 || Dissolve >= 0.999) {
        discard;
    }

    if (vPart == 0) {
        // 地面「九钉保存锁印」+ 第三拍十字断界冲击环
        float worldSpan = mix(3.6, 8.8, ShockExpand);
        vec2 p = vUV * worldSpan;
        float r = length(p);
        float aa = clamp(fwidth(r) * 1.2, 0.012, 0.09);

        float keep = sfGridDissolve(p * 2.1, Dissolve, Seed + 11.0);
        if (keep <= 0.005) discard;

        float sigilR = 2.55 * smoothstep(0.0, 0.35, max(SigilCharge, PillarIntensity));
        float angle = mod(atan(p.y, p.x) + SF_TAU, SF_TAU);

        // 双层逆向咬合天命锁环 + 9 等分神父钉契刻度楔
        float ringOuter = 1.0 - smoothstep(0.03 - aa * 0.5, 0.075 + aa, abs(r - sigilR));
        float ringInner = 1.0 - smoothstep(0.025 - aa * 0.5, 0.065 + aa, abs(r - sigilR * 0.66));

        float wedgeAng = abs(fract((angle + AnimTime * 0.18) * 9.0 / SF_TAU + 0.5) - 0.5) * (SF_TAU / 9.0) * max(r, 0.1);
        float inWedgeR = smoothstep(sigilR * 0.64, sigilR * 0.68, r) * (1.0 - smoothstep(sigilR * 0.98, sigilR * 1.02, r));
        float wedges = (1.0 - smoothstep(0.03, 0.075 + aa, wedgeAng)) * inWedgeR;

        // 中心先驱十字死兆星徽（SigilCharge 蓄满或终幕时完全锁定成形）
        vec2 ap = abs(p);
        float crest = (1.0 - smoothstep(0.04, 0.11 + aa, min(ap.x, ap.y)))
                    * (1.0 - smoothstep(sigilR * 0.72, sigilR * 1.08, r))
                    * smoothstep(0.25, 0.85, max(SigilCharge, PillarIntensity));

        // 第三拍贯爆时的贴地十字断界裂光 + 双速扩散冲击波环
        float shockActive = step(0.005, ShockExpand) * (1.0 - smoothstep(0.68, 1.0, ShockExpand));
        float waveR1 = ShockExpand * 8.4;
        float waveR2 = pow(ShockExpand, 0.62) * 6.2;
        float shockRing1 = (1.0 - smoothstep(0.04, 0.18 + aa, abs(r - waveR1))) * shockActive;
        float shockRing2 = (1.0 - smoothstep(0.03, 0.13 + aa, abs(r - waveR2))) * shockActive * 0.85;
        float crossRupture = (exp(-ap.x * 7.5) * (1.0 - smoothstep(0.4, waveR1, ap.y))
                            + exp(-ap.y * 7.5) * (1.0 - smoothstep(0.4, waveR1, ap.x)))
                           * PillarIntensity * 0.62;

        // 中心暗曜负空间衬底保证亮色法阵在石砖上锐利无比
        float darkPad = (1.0 - smoothstep(sigilR * 0.5, sigilR * 1.15, r)) * 0.38 * SigilCharge * (1.0 - smoothstep(0.0, 0.6, Dissolve));
        float sigilGlow = (ringOuter + ringInner * 0.85 + wedges * 0.95 + crest * 0.95)
                        * max(SigilCharge, PillarIntensity * 0.72) * (1.0 - smoothstep(0.25, 0.92, Dissolve));

        vec3 col = SF_OBSIDIAN * darkPad
                 + mix(SF_GOLD, SF_CYAN, 0.5 + 0.5 * cos(angle * 3.0)) * sigilGlow * (1.0 + HammerFlash * 0.45) * keep
                 + mix(SF_CYAN, SF_GOLD, 0.35) * (shockRing1 * 2.1 + shockRing2 * 1.35) * keep
                 + mix(SF_GOLD, SF_WHITE, 0.45) * crossRupture * keep;

        if (max(darkPad, max(col.r, max(col.g, col.b))) <= 0.003) discard;
        fragColor = vec4(col, darkPad);
    } else if (vPart == 1) {
        // 高空「先驱王座 · 天命星门」
        float r = length(vUV);
        if (r > 1.02) discard;
        float aa = clamp(fwidth(r) * 1.25, 0.008, 0.045);
        float keep = sfGridDissolve(vUV * 7.5, Dissolve, Seed + 53.0) * (1.0 - smoothstep(0.35, 0.95, Dissolve));
        if (keep <= 0.005) discard;

        float angle = atan(vUV.y, vUV.x);
        float outerHalo = 1.0 - smoothstep(0.84 - aa, 0.90 + aa, abs(r - 0.87));
        float innerDial = 1.0 - smoothstep(0.52 - aa, 0.57 + aa, abs(r - 0.545));
        float ticks = (1.0 - smoothstep(0.04, 0.11, abs(fract((angle - AnimTime * 0.25) * 12.0 / SF_TAU + 0.5) - 0.5)))
                    * smoothstep(0.54, 0.58, r) * (1.0 - smoothstep(0.84, 0.88, r));
        float starAperture = (1.0 - smoothstep(0.0, 0.36, abs(vUV.x) + abs(vUV.y))) * (0.45 + 1.15 * PillarIntensity);
        float darkIris = (1.0 - smoothstep(0.45, 0.92, r)) * 0.42 * max(SigilCharge, PillarIntensity) * keep;

        float power = max(SigilCharge * 0.85, PillarIntensity * 1.25) * keep;
        vec3 col = SF_OBSIDIAN * darkIris
                 + SF_GOLD * (outerHalo * 1.2 + ticks * 0.75) * power
                 + SF_CYAN * (innerDial * 1.1) * power
                 + SF_WHITE * starAperture * power;

        if (max(darkIris, max(col.r, max(col.g, col.b))) <= 0.003) discard;
        fragColor = vec4(col, darkIris);
    } else if (vPart == 2) {
        // 零延迟贯通天地的「尘封天命 · 苍穹裁决主枪柱」
        // vUV.x ∈ [-1, 1] 为径向半宽，h ∈ [0, 1] 为从地面到高空天门的高度归一化
        float h = vUV.y * 0.5 + 0.5;
        float ax = abs(vUV.x);

        // 雕刻立体巨枪轮廓：底部入地收尖、高度 h=0.22 处展开十字护手宽翼、向上收敛接天门
        float spearBlade = mix(0.12, 0.28, smoothstep(0.0, 0.15, h)) * (1.0 - 0.36 * smoothstep(0.32, 1.0, h));
        float crossGuard = 0.44 * exp(-pow((h - 0.22) / 0.048, 2.0));
        float profileW = clamp(spearBlade + crossGuard, 0.06, 0.82);

        if (ax > profileW * 1.35) discard;

        // 错开各棱面纵向网格相位，避免 16 片交叠形成水平条纹
        float phaseY = sfHash11(vPartIndex * 11.3 + Seed) * 7.0;
        vec2 cellCoord = vec2(vUV.x * 5.5 + vPartIndex * 0.73, h * 15.0 + phaseY);
        float keep = sfGridDissolve(cellCoord, Dissolve, Seed + vPartIndex * 5.0) * (1.0 - smoothstep(0.32, 0.92, Dissolve));
        if (keep <= 0.005) discard;

        // 收紧纯白束芯半径，强化金青螺旋能量鞘与外缘黑曜断界包边对比
        float core = exp(-pow(ax / max(profileW * 0.17, 0.015), 2.0));
        float body = 1.0 - smoothstep(profileW * 0.22, profileW * 0.92, ax);
        float obsidianRim = smoothstep(profileW * 0.48, profileW * 0.88, ax) * (1.0 - smoothstep(profileW * 0.92, profileW * 1.30, ax));

        float spiral = 0.5 + 0.5 * sin(h * 26.0 - AnimTime * 18.0 + vPartIndex * 0.785);
        vec3 sheathCol = mix(SF_GOLD, SF_CYAN, spiral);

        float endFade = smoothstep(0.0, 0.03, h) * (1.0 - smoothstep(0.92, 1.0, h));
        float sliceWeight = 0.16 * PillarIntensity * endFade * keep;
        float rimAlpha = obsidianRim * 0.22 * PillarIntensity * endFade * keep;

        vec3 col = SF_OBSIDIAN * rimAlpha
                 + sheathCol * (body * 1.35) * sliceWeight
                 + SF_WHITE * (core * 1.65) * sliceWeight;

        if (max(rimAlpha, max(col.r, max(col.g, col.b))) <= 0.002) discard;
        fragColor = vec4(col, rimAlpha);
    } else {
        // 三拍重锤与贯爆瞬间的锐利十字变形闪光（控制面积避免淹没中心长枪轮廓）
        vec2 a = abs(vUV);
        float flashPower = max(HammerFlash * 0.72, PillarIntensity * 0.65 * (1.0 - smoothstep(0.0, 0.30, ShockExpand)));
        float horizSpike = exp(-a.y * 22.0) * (1.0 - smoothstep(0.0, 1.0, a.x));
        float vertSpike  = exp(-a.x * 24.0) * (1.0 - smoothstep(0.0, 0.82, a.y));
        float centerStar = (1.0 - smoothstep(0.0, 0.18, length(vUV))) * 0.85;

        float intensity = (horizSpike * 1.25 + vertSpike * 0.85 + centerStar) * flashPower * (1.0 - smoothstep(0.0, 0.45, Dissolve));
        if (intensity <= 0.004) discard;

        vec3 tint = (int(vPartIndex) % 2 == 0) ? SF_GOLD : SF_CYAN;
        vec3 col = mix(tint, SF_WHITE, 0.45) * intensity * 0.48;
        fragColor = vec4(col, 0.0);
    }
}
