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
uniform float FirstPersonMask;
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

    // 第一人称近裁面防穿模护栏：任意极端转头/潜行靠近相机 < 0.34 格的机甲片元干净消隐，永不糊脸！
    vec3 toCam = CameraPosition - vWorldPos;
    float camDist = length(toCam);
    if (FirstPersonMask > 0.5 && camDist < 0.34) discard;

    vec3 viewDir = camDist > 1e-4 ? (toCam / camDist) : vec3(0.0, 0.0, 1.0);

    // =========================================================================
    // SubMode 0 & 2: 军工硬表面外骨骼主体支架 & 6 条可吸附多关节动力节肢
    // 严格保护 SP_ARMOR_DARK 深炭主甲与冷银关节的硬朗锐度，仅精修导光槽与扫描前沿！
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

        // 双层精密曼哈顿电路矩阵构建/解构扫描
        float buildLevel = clamp(min(DissolveProgress, smoothstep(0.0, 0.95, vLocalDeploy)), 0.0, 1.0);
        float scanCore = 0.0;
        float scanHalo = 0.0;
        float vis = spCircuitDissolveLayered(circuitField, along, buildLevel, 0.072, scanCore, scanHalo);
        if (vis < 0.5 && scanCore < 0.08 && scanHalo < 0.10) discard;

        vec3 accent = SP_CYAN;
        float pulseBoost = 0.0;
        if (vSubMode == 2) {
            // 6 条全后置动力节肢配色：左侧 3 条 (0,2,4) 承接左合击色，右侧 3 条 (1,3,5) 承接右合击色，过载转高危猩红！
            int sideSlot = (vSlot == 0 || vSlot == 2 || vSlot == 4) ? 0 : 1;
            vec3 sideCol = spSlotAccent(sideSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
            accent = mix(sideCol, SP_OVERCLOCK, OverclockHeat);
            float anchorSurge = vAnchorState * smoothstep(0.68, 1.0, along) * (0.68 + 0.32 * sin(TimeSeconds * 7.2 + float(vSlot)));
            pulseBoost = anchorSurge + OverclockHeat * (0.78 + 0.34 * sin(TimeSeconds * 18.0 + along * 8.0));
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

        // 硬表面双材质分级：深炭哑光主甲 vs 冷银拉丝关节（保持冷峻锐利，绝不洗糊！）
        float isSilver = smoothstep(0.25, 0.55, matType) * (1.0 - smoothstep(0.75, 0.90, matType));
        float isGlowPart = smoothstep(0.75, 0.92, matType);

        vec3 baseMetal = mix(SP_ARMOR_DARK, SP_ARMOR_MID, panelAlbedo);
        vec3 silverMetal = mix(SP_ARMOR_MID * 1.15, SP_ARMOR_SILVER, 0.45 + 0.55 * panelAlbedo);
        vec3 albedo = mix(baseMetal, silverMetal, isSilver);
        float metallic = mix(0.44, 0.88, isSilver);
        float rough = mix(roughness, roughness * 0.52, isSilver);

        vec3 lit = spHardSurfaceLight(vWorldNormal, viewDir, albedo, metallic, rough, 0.35 + 0.65 * panelAlbedo, accent);

        // 导光脊线 + 面板散热百叶 + 沿节肢流向吸附爪的双频高能脉动流光（微白核心 + 通透本色微晕）
        float flowSpeed = 6.8 + OverclockHeat * 9.5;
        float flowPrimary = pow(max(0.0, sin(along * 11.5 - TimeSeconds * flowSpeed + float(max(vSlot, 0)) * 0.9)), 6.0);
        float flowFine = pow(max(0.0, sin(along * 26.0 - TimeSeconds * (flowSpeed * 1.65))), 10.0);
        float glowStrength = isGlowPart * (1.08 + pulseBoost * 0.78 + flowPrimary * (0.48 + pulseBoost * 0.45) + flowFine * 0.24)
                           + panelEmissive * (0.52 + pulseBoost * 0.68 + flowPrimary * 0.26);
        float hotCore = (isGlowPart * (0.22 + flowPrimary * 0.42 + flowFine * 0.28) + panelEmissive * 0.16) * (0.75 + pulseBoost * 0.35);
        vec3 emissiveCol = accent * glowStrength + mix(accent, vec3(0.95, 0.99, 1.0), 0.72) * hotCore;

        vec3 col = lit * (1.0 - isGlowPart * 0.58) + emissiveCol;

        // 精密双层电路构建/拆解退场扫描前沿（锐利激光细锋 + 干净本色电路微芒，告别糊白块！）
        float latticeSpark = 0.72 + 0.28 * smoothstep(0.35, 0.85, fract(circuitField * 7.0 + TimeSeconds * 2.5));
        vec3 scanAccent = mix(SP_CYAN, accent, 0.62);
        col += scanAccent * scanHalo * 0.92 * latticeSpark;
        vec3 laserFront = mix(scanAccent, vec3(0.94, 0.99, 1.0), 0.68) * 1.48;
        col = mix(col, laserFront, clamp(scanCore * 0.95, 0.0, 1.0));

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
    float scanCore = 0.0;
    float scanHalo = 0.0;
    float vis = spCircuitDissolveLayered(circuitField, axialT, buildLevel, 0.080, scanCore, scanHalo);
    if (vis < 0.5 && scanCore < 0.08 && scanHalo < 0.10) discard;

    vec3 accent = spSlotAccent(vSlot, SlotModes, OverclockHeat, SlotAmmo, TimeSeconds);
    float rec    = (vSlot == 0) ? SlotRecoil.x : (vSlot == 1 ? SlotRecoil.y : (vSlot == 2 ? SlotRecoil.z : SlotRecoil.w));
    float morph  = (vSlot == 0) ? SlotMorph.x  : (vSlot == 1 ? SlotMorph.y  : 0.0);
    float reload = (vSlot == 0) ? SlotMorph.z  : (vSlot == 1 ? SlotMorph.w  : 0.0);
    float ammo   = (vSlot == 0) ? SlotAmmo.x   : (vSlot == 1 ? SlotAmmo.y   : (vSlot == 2 ? SlotAmmo.z : SlotAmmo.w));

    // 换形瞬间：沿枪管自尾(0)至枪口(1)扫过一道极亮极性转换扫描波（波后已刷新为新色、波前保留旧色！）
    float morphWave = 0.0;
    if (morph > 0.001 && morph < 0.999) {
        float sweepFront = morph * 1.25 - 0.12;
        morphWave = exp(-pow((axialT - sweepFront) / 0.085, 2.0));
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

    vec3 glowColor = accent * (1.38 * activeGlow + rec * 0.85 + ocPulse) * glowWeight;
    glowColor += mix(accent, vec3(0.95, 0.99, 1.0), 0.52) * (0.28 * activeGlow + rec * 0.35) * pow(glowWeight, 2.0);
    glowColor += (accent + vec3(0.32)) * muzzleHeat * (0.18 + 0.82 * glowWeight);
    glowColor += (accent * 1.40 + vec3(0.45)) * morphWave * 1.35;

    vec3 finalCol = mix(litBody, litBody * 0.18, glowWeight * 0.85) + glowColor;

    // 精密双层电路扫描前沿
    finalCol += accent * scanHalo * 0.88;
    vec3 scanCol = mix(accent, vec3(0.95, 0.99, 1.0), 0.68) * 1.45;
    finalCol = mix(finalCol, scanCol, clamp(scanCore * 0.95, 0.0, 1.0));

    finalCol = spRollOff(finalCol);
    fragColor = vec4(finalCol, 1.0);
}
