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
    // SubMode 0: 战术全息 HUD（预乘暗炭护目镜底板 + 45° 切角线框 + 12 段弹药弧）
    // =========================================================================
    if (vSubMode == 0) {
        vec4 hud = texture(HudSampler, vUV);
        float reticle = hud.r;
        float ammoArc = hud.g;
        float warnCh  = hud.b;
        float backing = hud.a;

        if (backing < 0.01 && reticle < 0.01 && ammoArc < 0.01 && warnCh < 0.01) discard;

        bool isCore = vSlot < 0;
        vec3 accent = isCore
            ? mix(mix(SP_CYAN, SP_ACID_GREEN, 0.5 + 0.5 * sin(TimeSeconds * 2.0)), SP_OVERCLOCK, OverclockHeat)
            : spSlotAccent(vSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);

        vec2 c = vUV * 2.0 - 1.0;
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

        float ocBlink = 0.55 + 0.45 * sin(TimeSeconds * 18.0);
        float warnBoost = (isCore || vSlot >= 2) ? (0.28 + OverclockHeat * 1.35 * ocBlink) : 0.24;

        // 护目镜轻盈环形衬底（中央完全通透，绝无底部空块遮挡感！）
        float layerAlpha = backing * (isCore ? (vColor.g > 0.5 ? 0.18 : 0.36) : 0.30) * vGain;
        vec3 bgPremul = SP_HUD_BACK * layerAlpha;

        vec3 lineCol = accent * (reticle * 1.05 + arcGlow * 1.12)
                     + mix(accent, SP_OVERCLOCK, OverclockHeat) * warnCh * warnBoost;
        float scanWave = 0.88 + 0.12 * sin(vUV.y * 42.0 - TimeSeconds * 12.0);
        lineCol *= scanWave * vGain * (vColor.g > 0.5 ? 0.62 : 1.0);
        lineCol = spRollOff(lineCol);

        fragColor = vec4(bgPremul + lineCol, clamp(layerAlpha, 0.0, 0.72));
        return;
    }

    // =========================================================================
    // SubMode 1: 三维制退器枪口爆焰 & 马赫推进环（纯加色输出 alpha = 0.0）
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
    // SubMode 2: 贴臂供能总线（纯加色 alpha = 0.0）
    // =========================================================================
    if (vSubMode == 2) {
        float across = abs(vUV.x * 2.0 - 1.0);
        float along = vUV.y;
        float coreLine = exp(-across * across * 16.0);
        float outerGlow = exp(-across * across * 4.2) * 0.45;

        vec3 accent = spSlotAccent(vSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
        float endFade = smoothstep(0.0, 0.14, along) * (1.0 - smoothstep(0.84, 1.0, along));
        float packet = 0.35 + 0.65 * pow(max(0.0, sin(along * 18.0 - TimeSeconds * (10.0 + OverclockHeat * 12.0) + float(vSlot) * 1.7)), 4.0);
        vec3 col = (accent * (outerGlow + coreLine * 1.15) + vec3(0.75) * coreLine * 0.45) * packet * endFade * vGain;
        fragColor = vec4(spRollOff(col), 0.0);
        return;
    }

    // =========================================================================
    // SubMode 3: 三维切角八边形战术冲击环 & 放射游标针
    // =========================================================================
    if (vSubMode == 3) {
        float part = vColor.r;
        vec3 ringColor = (SurgeMode == 1)
            ? SP_OVERCLOCK
            : (SurgeMode == 2 ? SP_CYAN * 0.85 : mix(SP_CYAN, SP_ACID_GREEN, 0.32));

        if (part < 0.75) {
            float radial = vUV.y;
            float sharpEdge = exp(-pow((radial - 0.86) / 0.075, 2.0));
            float innerTrack = exp(-pow((radial - 0.34) / 0.055, 2.0)) * 0.65;
            float midBand = smoothstep(0.18, 0.42, radial) * (1.0 - smoothstep(0.88, 1.0, radial));
            float segMask = 0.55 + 0.45 * smoothstep(0.12, 0.26, fract(vUV.x * 8.0));

            float darkAlpha = midBand * 0.36 * vGain * (1.0 - sharpEdge * 0.75);
            vec3 darkPremul = SP_HUD_BACK * darkAlpha;
            vec3 bright = (ringColor * (midBand * 0.38 + innerTrack * 0.95 + sharpEdge * 1.65)
                         + vec3(0.94, 0.98, 1.0) * sharpEdge * 0.85) * segMask * vGain;
            fragColor = vec4(darkPremul + spRollOff(bright), clamp(darkAlpha, 0.0, 0.48));
        } else {
            float across = abs(vUV.x * 2.0 - 1.0);
            float along = vUV.y;
            float needle = (1.0 - smoothstep(0.15, 0.85, across)) * smoothstep(0.0, 0.25, along) * (1.0 - smoothstep(0.75, 1.0, along));
            vec3 col = (ringColor * 1.45 + vec3(0.75) * pow(needle, 2.0)) * needle * vGain;
            fragColor = vec4(spRollOff(col), 0.0);
        }
        return;
    }

    // =========================================================================
    // SubMode 4: 4 枚动力节肢平面电磁吸附接触环（预乘暗环 + 高亮八角电磁锁环）
    // =========================================================================
    vec4 hud = texture(HudSampler, vUV);
    float reticle = hud.r;
    float arc     = hud.g;
    float backing = hud.a;
    if (backing < 0.01 && reticle < 0.01 && arc < 0.01) discard;

    int sideSlot = (vSlot == 0 || vSlot == 2 || vSlot == 4) ? 0 : 1;
    vec3 sideCol = spSlotAccent(sideSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
    vec3 accent = mix(sideCol, SP_OVERCLOCK, OverclockHeat);

    float pulse = 0.76 + 0.24 * sin(TimeSeconds * (6.0 + OverclockHeat * 14.0) + float(vSlot) * 1.5);
    float darkA = backing * 0.30 * vGain;
    vec3 darkPremul = SP_HUD_BACK * darkA;
    vec3 glow = (accent * (reticle * 1.25 + arc * 0.85) + vec3(0.85, 0.96, 1.0) * reticle * 0.30) * pulse * vGain;
    fragColor = vec4(darkPremul + spRollOff(glow), clamp(darkA, 0.0, 0.42));
}
