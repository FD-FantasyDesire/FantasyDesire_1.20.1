#version 150
#moj_import <fantasydesire:fd_overcold_common.glsl>

uniform sampler2D FrostRibbonSampler;
uniform sampler2D IceSheetSampler;
uniform vec3 CameraPosition;
uniform float Age;
uniform float PropagationTime;

in vec2 waveUV;
in vec4 vColor;
in vec3 worldPos;
in vec3 worldNormal;
flat in float shockLife;
flat in int vMode;
out vec4 fragColor;

void main() {
    if (shockLife <= 0.01) discard;

    if (vMode == 1) {
        float t = clamp(Age / 1.25, 0.0, 1.0);
        bool isCrown = vColor.r > 0.5;
        vec2 uv = isCrown
            ? vec2(waveUV.x - Age * 0.65, waveUV.y)
            : vec2(waveUV.x * 2.0 + Age * 1.4, waveUV.y);
        vec4 atlas = texture(FrostRibbonSampler, uv);
        vec4 detail = texture(FrostRibbonSampler, vec2(waveUV.x * 2.7 - Age * 1.0, clamp(waveUV.y * 0.9 + 0.05, 0.0, 1.0)));

        float erode = pow(t, 1.35) * 1.08 + (isCrown ? 0.0 : 0.10);
        float field = isCrown ? (atlas.g * 0.82 + waveUV.y * 0.24) : (mix(atlas.r, detail.r, 0.5) * 0.78 + waveUV.y * 0.30);
        float shard = smoothstep(erode - 0.16, erode + 0.05, field);
        float baseFade = smoothstep(0.0, isCrown ? 0.18 : 0.32, waveUV.y);
        float mask = atlas.a * shard * baseFade;
        if (mask < 0.004) discard;

        float crest = smoothstep(0.84, 0.98, waveUV.y);
        float streaks = mix(atlas.r, detail.r, 0.45);
        float gain = smoothstep(0.0, 0.05, Age) * (1.0 - smoothstep(0.55, 1.25, Age)) * (isCrown ? 0.92 : 0.58);
        float energy = clamp(streaks * 0.65 + crest * 0.72 - t * 0.30, 0.0, 1.32);

        vec3 col = overcoldEnergyRamp(energy) * (0.30 + streaks * 1.05 + crest * 1.35 + detail.b * 0.42);
        if (!isCrown) col = mix(col, AURORA_VIOLET * 1.15 + GLACIER_SAPPHIRE * 0.95, (1.0 - crest) * 0.58);
        col *= mask * gain;
        if (max(col.r, max(col.g, col.b)) < 0.002) discard;
        // 统一预乘混合下 alpha=0 即为纯加色发光
        fragColor = vec4(overcoldRollOff(col), 0.0);
        return;
    }

    float shatterDur = 0.28;
    float postT = clamp((Age - PropagationTime) / shatterDur, 0.0, 1.0);
    bool isLanceCore = vColor.g > 0.75;

    if (isLanceCore) {
        // 核心六棱钻石破空冰锥：深海蓝宝石实体晶面 + 高反光棱脊 + 钻石白破风尖端，抵达终点时碎裂消散
        vec4 shardTex = texture(FrostRibbonSampler, vec2(waveUV.x * 0.5 + 0.23, waveUV.y * 0.8 + 0.1));
        float shatterField = shardTex.g * 0.72 + (1.0 - vColor.b) * 0.28;
        if (postT > 0.001 && shatterField < postT * 1.08) discard;

        vec3 N = normalize(worldNormal);
        if (!gl_FrontFacing) N = -N;
        vec3 V = normalize(CameraPosition - worldPos + vec3(1e-5));
        vec3 L_sky = normalize(vec3(-0.35, 0.85, 0.40));
        vec3 H = normalize(L_sky + V);

        float diff = max(dot(N, L_sky), 0.0);
        float spec = pow(max(dot(N, H), 0.0), 56.0);
        float fresnel = pow(clamp(1.0 - max(dot(N, V), 0.0), 0.0, 1.0), 2.6);

        vec4 iceTex = texture(IceSheetSampler, vec2(waveUV.x * 0.8, vColor.b * 1.4));
        float edgeDist = min(waveUV.x, 1.0 - waveUV.x);
        float ridge = 1.0 - smoothstep(0.01, 0.055 + clamp(fwidth(waveUV.x), 0.008, 0.08), edgeDist);
        float tipHot = smoothstep(0.58, 0.98, vColor.b);

        float alpha = 0.94 * (1.0 - smoothstep(0.75, 1.0, postT));
        vec3 body = mix(ABYSS_ICE_DARK * 0.9, GLACIER_SAPPHIRE, clamp(pow(diff, 1.2) * 0.7 + iceTex.b * 0.35, 0.0, 1.0));
        body = mix(body, ARCTIC_CYAN, clamp(tipHot * 0.65 + fresnel * 0.40, 0.0, 1.0));

        vec3 emission = ARCTIC_CYAN * (ridge * 0.65 + tipHot * 0.85 + fresnel * 0.38);
        emission += DIAMOND_FROST * (spec * 1.25 + ridge * 0.55 + pow(tipHot, 2.0) * 1.35);
        emission += AURORA_VIOLET * (pow(clamp(1.0 - max(dot(N, V), 0.0), 0.0, 1.0), 4.0) * 0.35);

        if (postT > 0.001) {
            float cutRim = 1.0 - smoothstep(postT * 1.08, postT * 1.08 + 0.06, shatterField);
            emission += DIAMOND_FROST * cutRim * 1.4;
        }
        fragColor = vec4(overcoldRollOff(body * alpha + emission), alpha);
        return;
    }

    // 同轴超音速马赫激波风锥：向后高速滚动寒风丝缕并拖出靛紫极光尾流
    vec4 atlas = texture(FrostRibbonSampler, vec2(waveUV.x + Age * 2.2, clamp(waveUV.y, 0.02, 0.98)));
    vec4 detail = texture(FrostRibbonSampler, vec2(waveUV.x * 2.3 - Age * 3.8, clamp(waveUV.y * 0.9 + 0.05, 0.02, 0.98)));

    float erode = postT * 1.15;
    float shard = smoothstep(erode - 0.16, erode + 0.06, atlas.g * 0.75 + waveUV.y * 0.30);
    float coneTaper = smoothstep(0.0, 0.25, waveUV.y) * (1.0 - smoothstep(0.92, 1.0, waveUV.y));
    float mask = atlas.a * coneTaper * shard * smoothstep(0.0, 0.05, Age) * (1.0 - smoothstep(0.82, 1.0, postT));
    if (mask < 0.004) discard;

    float streaks = mix(atlas.r, detail.r, 0.48);
    float noseHot = smoothstep(0.65, 0.95, waveUV.y);
    float energy = clamp(streaks * 0.72 + noseHot * 0.68 - postT * 0.35, 0.0, 1.35);
    vec3 col = overcoldEnergyRamp(energy) * (0.35 + streaks * 1.20 + noseHot * 1.30 + detail.b * 0.50);
    col = mix(col, AURORA_VIOLET * 1.25, (1.0 - noseHot) * 0.45);
    col *= mask * 1.15;
    if (max(col.r, max(col.g, col.b)) < 0.002) discard;
    fragColor = vec4(overcoldRollOff(col), 0.0);
}
