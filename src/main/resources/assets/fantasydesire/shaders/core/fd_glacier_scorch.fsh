#version 150
#moj_import <fantasydesire:fd_overcold_common.glsl>

uniform sampler2D IceSheetSampler;
uniform sampler2D FrostRibbonSampler;
uniform sampler2D SigilSampler;
uniform float Age;
uniform float PropagationTime;
uniform float DisappearanceStart;
uniform float DisappearanceDuration;
uniform int Seed;

in vec2 scarUV;
in vec2 localPolar;
in float localAge;
flat in int vMode;
out vec4 fragColor;

mat2 rot2(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, -s, s, c);
}

void main() {
    if (localAge < -0.05 || Age >= DisappearanceStart + DisappearanceDuration) discard;
    float dissolveT = smoothstep(DisappearanceStart, DisappearanceStart + max(DisappearanceDuration, 0.001), Age);
    float seedShift = float(Seed & 1023) * 0.013;

    if (vMode == 1) {
        float r = length(localPolar);
        if (r > 1.0) discard;

        vec2 spinUV = rot2(Age * 0.16) * (localPolar * 0.52) + 0.5;
        vec4 sigil = texture(SigilSampler, clamp(spinUV, vec2(0.005), vec2(0.995)));
        vec4 ice = texture(IceSheetSampler, localPolar * 1.65 + vec2(seedShift));
        vec4 iceFine = texture(IceSheetSampler, localPolar * 3.4 - vec2(seedShift * 0.7));

        float front = clamp(Age / max(PropagationTime, 0.05), 0.0, 1.15);
        float reveal = smoothstep(r + (ice.a - 0.5) * 0.14 - 0.12, r + (ice.a - 0.5) * 0.14 - 0.01, front);
        float shatter = smoothstep(dissolveT - 0.14, dissolveT + 0.05, ice.a * 0.78 + (1.0 - r) * 0.22);
        float env = sigil.a * reveal * shatter;
        if (env <= 0.003) discard;

        float waveCrest = exp(-pow((r - front) * 8.5, 2.0)) * (1.0 - smoothstep(0.85, 1.15, front));
        float cool = 1.0 - smoothstep(0.35, 3.2, Age) * 0.58;
        float cracks = max(ice.r, iceFine.r * 0.55);

        float darkAlpha = clamp((0.46 + sigil.b * 0.28 + cracks * 0.18) * env, 0.0, 0.84);
        vec3 base = mix(ABYSS_ICE_DARK, GLACIER_SAPPHIRE * 0.52, ice.b * 0.65) * darkAlpha;

        float energy = (sigil.r * 1.15 + cracks * 0.68 + iceFine.g * 0.32) * cool + waveCrest * 1.35;
        vec3 emission = overcoldEnergyRamp(energy * 0.85) * energy * env * 1.15;
        fragColor = vec4(overcoldRollOff(base + emission), darkAlpha);
        return;
    }

    // Mode 0: 32m 冰川断层焦痕 —— 保持每米纹素密度不变，V 形破冰推进前锋 + 矛尖分叉碎冰收尾
    float along = localPolar.x;
    float across = abs(localPolar.y);

    vec4 ribbon = texture(FrostRibbonSampler, vec2(along * 5.2 + seedShift, 1.0 - clamp(across, 0.02, 0.98)));
    vec4 ice = texture(IceSheetSampler, vec2(along * 7.6 + seedShift, localPolar.y * 1.65 + 0.5));
    vec4 iceFine = texture(IceSheetSampler, vec2(along * 15.0 - seedShift, localPolar.y * 3.2 + 0.25));

    float vLag = along + 0.14 * across * across + (0.5 - ice.a) * 0.06;
    float cellAge = Age - vLag * PropagationTime;
    if (cellAge <= 0.0) discard;

    float startBound = 0.015 + 0.045 * across * across + (ice.a - 0.5) * 0.035;
    float endBound   = 1.02 - 0.24 * across * across + (ice.a - 0.5) * 0.12 + (iceFine.r - 0.5) * 0.07;
    float startFade  = smoothstep(startBound, startBound + 0.045, along);
    float endFade    = 1.0 - smoothstep(endBound - 0.12, endBound, along);

    float sideFeather = ribbon.a * (1.0 - smoothstep(0.72, 0.99, across));
    float grow = smoothstep(0.0, 0.10, cellAge);
    float shatter = smoothstep(dissolveT - 0.14, dissolveT + 0.06, ice.a * 0.72 + (1.0 - across) * 0.28);
    float mask = startFade * endFade * sideFeather * grow * shatter;
    if (mask <= 0.004) discard;

    float faultCore = exp(-across * 7.8) * (0.68 + 0.55 * ice.r);
    float cracks = max(ice.r, iceFine.r * 0.58) * (1.0 - across * 0.45);
    float headFlash = exp(-cellAge * 7.0);
    float cool = 1.0 - smoothstep(0.4, 3.6, cellAge) * 0.55;

    float darkAlpha = clamp((0.52 + (1.0 - ice.b) * 0.22 + faultCore * 0.20) * mask, 0.0, 0.85);
    vec3 darkBase = mix(ABYSS_ICE_DARK, GLACIER_SAPPHIRE * 0.48, ice.b * 0.6) * darkAlpha;

    float veinEnergy = (faultCore * 1.18 + cracks * 0.72 + iceFine.g * 0.30) * cool + headFlash * 0.90;
    vec3 emission = overcoldEnergyRamp(veinEnergy * 0.88) * veinEnergy * mask * 1.20;
    fragColor = vec4(overcoldRollOff(darkBase + emission), darkAlpha);
}
