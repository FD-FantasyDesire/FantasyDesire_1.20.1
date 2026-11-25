#version 150
#moj_import <fantasydesire:fd_overcold_common.glsl>

uniform sampler2D BlizzardSampler;
uniform sampler2D BlizzardNormalSampler;
uniform sampler2D FrostRibbonSampler;
uniform float Age;
uniform float DisappearanceStart;
uniform float DisappearanceDuration;

in vec2 particleUV;
in vec3 worldPos;
in vec3 normalRight;
in vec3 normalUp;
flat in int kind;
flat in float pAge;
flat in float pLife;
flat in float pRand;
flat in float floorHeight;
out vec4 fragColor;

vec2 flipbookUV(float frame) {
    vec2 tile = vec2(mod(frame, 8.0), floor(frame / 8.0));
    return (tile + mix(vec2(1.5 / 64.0), vec2(62.5 / 64.0), particleUV)) / 8.0;
}

vec4 sampleAtlas(sampler2D tex, float frame, float blendF) {
    return mix(
        textureLod(tex, flipbookUV(floor(frame)), 0.0),
        textureLod(tex, flipbookUV(min(floor(frame) + 1.0, 63.0)), 0.0),
        blendF
    );
}

void main() {
    if (pAge <= 0.0 || pAge >= pLife || Age >= DisappearanceStart + DisappearanceDuration) discard;
    float globalFade = 1.0 - smoothstep(DisappearanceStart, DisappearanceStart + max(DisappearanceDuration, 0.001), Age);

    if (kind == 0) {
        float prog = clamp(pAge / pLife, 0.0, 1.0);
        float frame = clamp(prog * 63.0, 0.0, 63.0);
        vec4 field = sampleAtlas(BlizzardSampler, frame, fract(frame));
        float env = smoothstep(0.0, 0.14, pAge) * (1.0 - smoothstep(0.58, 1.0, prog)) * globalFade;
        // 地面软交界衰减：消除雾片底边切入石砖的硬折线
        float groundSoft = floorHeight > -500.0 ? smoothstep(floorHeight + 0.02, floorHeight + 0.42, worldPos.y) : 1.0;
        float alpha = clamp(field.a * 0.28 * env * groundSoft, 0.0, 0.36);
        if (alpha < 0.003) discard;

        vec3 localN = normalize(sampleAtlas(BlizzardNormalSampler, frame, fract(frame)).xyz * 2.0 - 1.0);
        vec3 N = normalize(normalRight * localN.x + normalUp * localN.y + normalize(cross(normalRight, normalUp)) * localN.z);
        vec3 L_sky = normalize(vec3(-0.32, 0.86, 0.40));
        float diff = max(dot(N, L_sky), 0.0);

        vec3 fogBody = mix(ABYSS_ICE_DARK * 1.45, vec3(0.46, 0.78, 0.96), clamp(0.24 + diff * 0.62 + field.b * 0.18, 0.0, 1.0));
        float burstScatter = exp(-pAge * 2.4) * smoothstep(0.32, 0.85, field.r);
        vec3 fogGlow = ARCTIC_CYAN * burstScatter * 0.75;

        fragColor = vec4(overcoldRollOff((fogBody + fogGlow) * alpha), alpha);
        return;
    }

    // kind == 1：高速迸射钻石冰晶飞片与星尘尾迹
    float prog = clamp(pAge / pLife, 0.0, 1.0);
    float across = exp(-pow((particleUV.y - 0.5) * 3.6, 2.0));
    float along = sin(particleUV.x * 3.14159265) * (0.45 + 0.85 * particleUV.x);
    vec4 tex = texture(FrostRibbonSampler, vec2(particleUV.x * 0.6 + pRand, 0.82));

    float twinkle = 0.65 + 0.35 * sin(pAge * (28.0 + pRand * 22.0) + pRand * 19.0);
    float lifeEnv = (1.0 - smoothstep(0.55, 1.0, prog)) * globalFade * twinkle;
    float mask = across * along * (0.58 + 0.68 * tex.r) * lifeEnv;
    if (mask < 0.004) discard;

    float heat = clamp(1.22 - prog * 0.68 + mask * 0.30, 0.25, 1.40);
    vec3 shardCol = overcoldEnergyRamp(heat) * mask * 2.25;
    fragColor = vec4(overcoldRollOff(shardCol), 0.0);
}
