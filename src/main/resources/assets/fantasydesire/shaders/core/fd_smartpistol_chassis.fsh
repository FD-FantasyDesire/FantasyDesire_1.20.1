#version 150
#moj_import <fantasydesire:fd_smartpistol_common.glsl>

uniform sampler2D ChassisSampler;   // exo_chassis_atlas.png
uniform sampler2D GunAlbedoSampler; // smartpistol_phantom.png
uniform sampler2D GunMaskSampler;   // gun_emissive_mask.png

uniform vec3 CameraPosition;
uniform float TimeSeconds;
uniform float DeployProgress;
uniform float DissolveProgress;
uniform float OverclockHeat;
uniform vec4 SlotModes;
uniform vec4 SlotAmmo;
uniform vec4 SlotRecoil;
uniform vec4 SlotMorph;

in vec2 vUV;
in vec4 vColor;
in vec3 vWorldPos;
in vec3 vWorldNormal;
flat in int vSubMode;
flat in int vSlot;
flat in float vLocalDeploy;
flat in float vHideMask;
flat in float vAnchorState;

out vec4 fragColor;

void main() {
    if (vHideMask > 0.5) discard;

    vec3 viewDir = spSafeNormalize(CameraPosition - vWorldPos, vec3(0.0, 0.0, 1.0));

    // =========================================================================
    // SubMode 0 & 2: 军工硬表面外骨骼主体支架 & 4 条可吸附多关节动力节肢
    // =========================================================================
    if (vSubMode == 0 || vSubMode == 2) {
        vec4 tex = texture(ChassisSampler, vUV * 1.45);
        float panelAlbedo = tex.r;
        float roughness = tex.g;
        float panelEmissive = tex.b;
        float circuitField = tex.a;

        float modId = vColor.r;
        float along = vColor.g;
        float matType = vColor.b; // 0.05 碳灰暗甲 / 0.45 冷银金属 / 0.95 高亮导光件

        // 曼哈顿电路矩阵构建/解构扫描
        float buildLevel = clamp(min(DissolveProgress, smoothstep(0.0, 0.95, vLocalDeploy)), 0.0, 1.0);
        float edgeGlow = 0.0;
        float vis = spCircuitDissolve(circuitField, along, buildLevel, 0.075, edgeGlow);
        if (vis < 0.5 && edgeGlow < 0.08) discard;

        vec3 accent = SP_CYAN;
        float pulseBoost = 0.0;
        if (vSubMode == 2) {
            // 6 条全后置动力节肢配色：左侧 3 条 (0,2,4) 承接左合击色，右侧 3 条 (1,3,5) 承接右合击色，过载转高危猩红！
            int sideSlot = (vSlot == 0 || vSlot == 2 || vSlot == 4) ? 0 : 1;
            vec3 sideCol = spSlotAccent(sideSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
            accent = mix(sideCol, SP_OVERCLOCK, OverclockHeat);
            float anchorSurge = vAnchorState * smoothstep(0.70, 1.0, along) * (0.65 + 0.35 * sin(TimeSeconds * 7.0 + float(vSlot)));
            pulseBoost = anchorSurge + OverclockHeat * (0.75 + 0.35 * sin(TimeSeconds * 18.0 + along * 8.0));
        } else if (modId < 0.35) {
            vec3 dualMix = mix(SP_CYAN, SP_ACID_GREEN, 0.5 + 0.5 * sin(TimeSeconds * 2.2));
            accent = mix(dualMix, SP_OVERCLOCK, OverclockHeat);
            pulseBoost = OverclockHeat * (0.65 + 0.35 * sin(TimeSeconds * 16.0));
        } else {
            accent = spSlotAccent(vSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
            float rec = (vSlot == 0) ? SlotRecoil.x : (vSlot == 1 ? SlotRecoil.y : (vSlot == 2 ? SlotRecoil.z : SlotRecoil.w));
            pulseBoost = rec * 0.95;
            if (vSlot >= 2) pulseBoost += OverclockHeat * 0.55;
        }

        // 硬表面双材质分级：深炭哑光主甲 vs 冷银拉丝关节
        float isSilver = smoothstep(0.25, 0.55, matType) * (1.0 - smoothstep(0.75, 0.90, matType));
        float isGlowPart = smoothstep(0.75, 0.92, matType);

        vec3 baseMetal = mix(SP_ARMOR_DARK, SP_ARMOR_MID, panelAlbedo);
        vec3 silverMetal = mix(SP_ARMOR_MID * 1.15, SP_ARMOR_SILVER, 0.45 + 0.55 * panelAlbedo);
        vec3 albedo = mix(baseMetal, silverMetal, isSilver);
        float metallic = mix(0.44, 0.88, isSilver);
        float rough = mix(roughness, roughness * 0.52, isSilver);

        vec3 lit = spHardSurfaceLight(vWorldNormal, viewDir, albedo, metallic, rough, 0.35 + 0.65 * panelAlbedo, accent);

        // 导光脊线 + 面板散热百叶发光 + 动力节肢沿腿流向吸附爪的高能脉动流光
        float glowStrength = isGlowPart * (1.12 + pulseBoost * 0.85)
                           + panelEmissive * (0.50 + pulseBoost * 0.72);
        float flowWave = pow(max(0.0, sin(along * 11.0 - TimeSeconds * (6.5 + OverclockHeat * 9.0))), 6.0);
        glowStrength += isGlowPart * flowWave * (0.38 + pulseBoost * 0.55);

        vec3 col = lit * (1.0 - isGlowPart * 0.55) + accent * glowStrength;

        // 电路打印/解构前沿高能扫描线
        vec3 scanCol = mix(SP_CYAN, accent, 0.65) * 1.65 + vec3(0.35);
        col = mix(col, scanCol, clamp(edgeGlow * 1.15, 0.0, 1.0));

        col = spRollOff(col);
        fragColor = vec4(col, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 1: 四把高精度 SmartPistol（深炭枪铁枪身 + 像素级导光槽 + 极性换形扫描）
    // =========================================================================
    vec4 gunTex = texture(GunAlbedoSampler, vUV);
    if (gunTex.a < 0.15) discard;

    vec4 maskTex = texture(GunMaskSampler, vUV);
    float emissiveMask = maskTex.r;
    float metallicMask = maskTex.g;
    float gunAO        = maskTex.b;
    float circuitField = maskTex.a;

    float isEffectMesh = vColor.r;
    float axialT       = vColor.g; // 0 枪尾握把 -> 1 枪口

    float buildLevel = clamp(min(DissolveProgress, smoothstep(0.0, 0.96, vLocalDeploy)), 0.0, 1.0);
    float edgeGlow = 0.0;
    float vis = spCircuitDissolve(circuitField, axialT, buildLevel, 0.085, edgeGlow);
    if (vis < 0.5 && edgeGlow < 0.08) discard;

    vec3 accent = spSlotAccent(vSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
    float rec    = (vSlot == 0) ? SlotRecoil.x : (vSlot == 1 ? SlotRecoil.y : (vSlot == 2 ? SlotRecoil.z : SlotRecoil.w));
    float morph  = (vSlot == 0) ? SlotMorph.x  : (vSlot == 1 ? SlotMorph.y  : 0.0);
    float reload = (vSlot == 0) ? SlotMorph.z  : (vSlot == 1 ? SlotMorph.w  : 0.0);
    float ammo   = (vSlot == 0) ? SlotAmmo.x   : (vSlot == 1 ? SlotAmmo.y   : (vSlot == 2 ? SlotAmmo.z : SlotAmmo.w));

    // 换形瞬间：沿枪管自尾(0)至枪口(1)扫过一道极亮极性转换扫描波（波后已刷新为新色、波前保留旧色！）
    float morphWave = 0.0;
    if (morph > 0.001 && morph < 0.999) {
        float sweepFront = morph * 1.25 - 0.12;
        morphWave = exp(-pow((axialT - sweepFront) / 0.10, 2.0));
        float slotModeVal = (vSlot == 0) ? SlotModes.x : SlotModes.y;
        vec3 oldAccent = (vSlot == 0 || vSlot == 1)
            ? mix(SP_ACID_GREEN, SP_CYAN, clamp(slotModeVal, 0.0, 1.0))
            : accent;
        accent = mix(accent, oldAccent, smoothstep(sweepFront - 0.06, sweepFront + 0.06, axialT));
    }

    float gray = dot(gunTex.rgb, vec3(0.299, 0.587, 0.114));
    vec3 metalAlbedo = mix(SP_ARMOR_DARK * 0.72, vec3(0.46, 0.51, 0.57), smoothstep(0.08, 0.90, gray));
    vec3 litBody = spHardSurfaceLight(vWorldNormal, viewDir, metalAlbedo, 0.38 + 0.55 * metallicMask, 0.34, gunAO, accent);

    float glowWeight = clamp(smoothstep(0.18, 0.72, emissiveMask) * (1.05 + isEffectMesh * 0.25), 0.0, 1.0);

    float activeGlow = 1.0;
    if (vSlot < 2 && reload > 0.001) {
        float chargeFill = step(axialT, reload);
        activeGlow = mix(0.15, 1.15, chargeFill) * (0.75 + 0.25 * sin(TimeSeconds * 14.0));
    } else if (ammo <= 0.001) {
        activeGlow = 0.20 + 0.18 * sin(TimeSeconds * 5.0 + float(vSlot));
    }

    float muzzleHeat = rec * smoothstep(0.58, 1.0, axialT) * 0.95;
    float ocPulse = (vSlot >= 2 ? OverclockHeat * (0.48 + 0.32 * sin(TimeSeconds * 18.0 + axialT * 6.0)) : 0.0);

    vec3 glowColor = accent * (1.42 * activeGlow + rec * 0.85 + ocPulse) * glowWeight;
    glowColor += (accent + vec3(0.32)) * muzzleHeat * (0.18 + 0.82 * glowWeight);
    glowColor += (accent * 1.40 + vec3(0.45)) * morphWave * 1.35;

    vec3 finalCol = mix(litBody, litBody * 0.18, glowWeight * 0.85) + glowColor;

    vec3 scanCol = accent * 1.55 + vec3(0.42);
    finalCol = mix(finalCol, scanCol, clamp(edgeGlow * 1.2, 0.0, 1.0));

    finalCol = spRollOff(finalCol);
    fragColor = vec4(finalCol, 1.0);
}
