#version 150
#moj_import <fantasydesire:fd_overcold_common.glsl>

uniform sampler2D IceSheetSampler;
uniform sampler2D FrostRibbonSampler;
uniform vec3 CameraPosition;
uniform vec3 FieldCenter;
uniform float FieldRadius;
uniform float PulseRadius;

in vec3 worldPosition;
in vec3 fieldPosition;
in vec3 facetNormal;
in vec2 facetUV;
in vec4 vColor;
out vec4 fragColor;

void main() {
    // 与超 SA 冰晶完全同源的多边形冰板侵蚀与深海折射材质！
    // vColor: r=晶体固定种子, g=出土爆发闪光(0..1), b=可见度(0..1, <1 时按多边形冰晶崩解退场)
    float visibility = clamp(vColor.b, 0.0, 1.0);
    float boundary = 1.0 - smoothstep(FieldRadius - 0.55, FieldRadius + 0.02, length(fieldPosition));
    float dissolveT = 1.0 - visibility * boundary;
    if (dissolveT >= 0.998) discard;

    float crystalSeed = vColor.r;
    vec4 shardMap = texture(FrostRibbonSampler, vec2(facetUV.x * 0.35 + crystalSeed, facetUV.y * 0.78 + 0.1));
    float shatterField = shardMap.g * 0.68 + (1.0 - facetUV.y) * 0.32;
    if (dissolveT > 0.001 && shatterField < dissolveT) discard;

    vec3 N = normalize(facetNormal);
    if (!gl_FrontFacing) N = -N;
    vec3 V = normalize(CameraPosition - worldPosition + vec3(1e-5));
    vec3 L_sky = normalize(vec3(-0.36, 0.84, 0.40));
    vec3 H = normalize(L_sky + V);

    float diff = max(dot(N, L_sky), 0.0);
    float backSubsurface = pow(max(dot(-N, L_sky), 0.0) * 0.65 + 0.35, 2.2);
    float spec = pow(max(dot(N, H), 0.0), 54.0);
    float fresnel = pow(clamp(1.0 - max(dot(N, V), 0.0), 0.0, 1.0), 3.0);

    vec4 iceTex = texture(IceSheetSampler, fieldPosition.xz * 0.24 + vec2(fieldPosition.y * 0.20 + crystalSeed));

    float edgeDist = min(facetUV.x, 1.0 - facetUV.x);
    float edgeAA = clamp(fwidth(facetUV.x), 0.006, 0.065);
    float prismRidge = (1.0 - smoothstep(0.008, 0.032 + edgeAA, edgeDist)) * (1.0 - smoothstep(0.88, 0.995, facetUV.y));

    float hRatio = clamp(facetUV.y, 0.0, 1.0);
    float rootGlow = pow(1.0 - hRatio, 2.4);
    float tipFrost = smoothstep(0.72, 0.99, hRatio);
    float birthFlash = vColor.g;

    // 领域外扩冰震脉冲掠过晶簇时激起钻石白共鸣闪光
    float ring = abs(length(fieldPosition.xz) - PulseRadius);
    float pulse = exp(-ring * ring * 9.0) * smoothstep(0.0, 0.25, PulseRadius)
            * (1.0 - smoothstep(FieldRadius, FieldRadius + 1.2, PulseRadius))
            * (1.0 - smoothstep(0.85, 1.2, ring));

    float litFactor = clamp(pow(diff, 1.25) * 0.68 + iceTex.b * 0.36, 0.0, 1.0);
    vec3 body = mix(ABYSS_ICE_DARK * 0.85, GLACIER_SAPPHIRE * 0.95, litFactor);
    body = mix(body, ARCTIC_CYAN, clamp(tipFrost * 0.52 + backSubsurface * 0.20 * hRatio + fresnel * 0.38, 0.0, 1.0));

    vec3 emission = GLACIER_SAPPHIRE * (rootGlow * 0.65 + iceTex.r * 0.26);
    emission += ARCTIC_CYAN * (rootGlow * 0.78 + prismRidge * 0.48 + (birthFlash + pulse) * 0.55 + fresnel * 0.30);
    emission += DIAMOND_FROST * (spec * 1.15 + prismRidge * (0.46 + (birthFlash + pulse) * 0.52) + tipFrost * 0.42 + iceTex.r * rootGlow * 0.52);
    emission += AURORA_VIOLET * (pow(clamp(1.0 - max(dot(N, V), 0.0), 0.0, 1.0), 4.2) * 0.34 + rootGlow * 0.24);

    if (dissolveT > 0.001) {
        float fractureRim = 1.0 - smoothstep(dissolveT, dissolveT + 0.045, shatterField);
        emission += DIAMOND_FROST * fractureRim * 1.15 + ARCTIC_CYAN * fractureRim * 0.65;
    }

    fragColor = vec4(overcoldRollOff(body + emission), 1.0);
}
