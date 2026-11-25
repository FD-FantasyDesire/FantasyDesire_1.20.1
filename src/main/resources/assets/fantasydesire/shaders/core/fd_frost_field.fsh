#version 150
#moj_import <fantasydesire:fd_overcold_common.glsl>

uniform sampler2D DepthSampler;
uniform sampler2D BlockDepthSampler;
uniform sampler2D IceSheetSampler;
uniform sampler2D FrostRibbonSampler;
uniform sampler2D SigilSampler;

uniform mat4 InvViewProj;
uniform vec3 PatternOrigin;
uniform vec3 FieldCenter;
uniform float FieldRadius;
uniform float FieldTime;      // 客户端游戏时间，单位 tick；乘 0.05 转为秒。
uniform float FieldAge;       // 本次领域激活后的 tick，含 partialTick。
uniform float PulseRadius;    // Java 维护的唯一外扩波峰半径，单位：格。
uniform float StormStrength;  // 风暴强度 1.0 ~ 10.0，控制环流速度与能量微增。
uniform vec2 DepthUvScale;

in vec2 texCoord0;
out vec4 fragColor;

const float TAU = 6.28318530718;

vec3 reconstructRelativePosition(vec2 uv, float depth) {
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return p.xyz / (abs(p.w) < 0.000001 ? 0.000001 : p.w);
}

mat2 rot2(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, -s, s, c);
}

// 单个有限宽度冰震脉冲波：前锋锐利霜白，尾迹带一缕极光靛紫棱镜色散。
vec3 outwardPulse(float radius) {
    float dist = radius - PulseRadius;
    float absDist = abs(dist);
    float env = smoothstep(0.0, 0.25, PulseRadius)
            * (1.0 - smoothstep(FieldRadius, FieldRadius + 1.2, PulseRadius))
            * (1.0 - smoothstep(0.90, 1.28, absDist));
    float sharpCrest = exp(-absDist * absDist * 34.0);
    float softWake = exp(-max(-dist, 0.0) * 2.6) * step(dist, 0.08);
    float dispersion = exp(-pow(dist + 0.22, 2.0) * 18.0);
    return vec3(sharpCrest, softWake, dispersion) * env;
}

// 三平面无缝采样离线烘焙冰层贴图，台阶与立柱侧面不产生 UV 拉伸。
vec4 sampleTriplanarIce(vec3 worldPos, vec3 absNormal, float scale) {
    vec3 w = pow(max(absNormal, vec3(0.0001)), vec3(4.0));
    w /= max(w.x + w.y + w.z, 0.0001);
    return texture(IceSheetSampler, worldPos.zy * scale) * w.x
         + texture(IceSheetSampler, worldPos.xz * scale) * w.y
         + texture(IceSheetSampler, worldPos.xy * scale) * w.z;
}

vec4 groundPermafrost(vec3 position, vec3 normal, float pixelWidth, float time, float boost) {
    vec3 local = position - FieldCenter;
    float radius = max(FieldRadius, 0.001);
    float dist3D = length(local);
    float radial = length(local.xz);
    float birthRadius = min(radius, max(FieldAge, 0.0) * 0.05 * 10.5);
    if (dist3D > birthRadius + 0.08) return vec4(0.0);

    vec3 world = PatternOrigin + position;
    vec3 absN = abs(normal);
    vec4 iceMacro = sampleTriplanarIce(world, absN, 0.145);
    vec4 iceFine  = sampleTriplanarIce(world + vec3(3.7, 1.3, -2.9), absN, 0.34);

    // 外缘按结晶冰板不规则碎边收口，避免死板圆边
    float edgeNoise = (iceMacro.a - 0.5) * 0.28;
    float reveal = 1.0 - smoothstep(birthRadius - 0.42, birthRadius + 0.04, dist3D + edgeNoise);
    if (reveal <= 0.002) return vec4(0.0);

    float upward = smoothstep(0.42, 0.88, absN.y);
    float crack = max(iceMacro.r, iceFine.r * 0.55);
    float dendrite = iceFine.g * upward;
    float caustic = mix(iceMacro.b, iceFine.b, 0.42);

    // 施法者脚下中心至外围投射缓慢旋转的六芒永冻星盘
    float sigilScale = clamp(radial / max(radius * 0.88, 1.2), 0.0, 1.2);
    float sigilMask = 0.0;
    float sigilDark = 0.0;
    if (upward > 0.02 && sigilScale < 0.98) {
        vec2 sigilUV = rot2(time * 0.14) * (local.xz / max(radius * 1.76, 2.4)) + 0.5;
        vec4 sigil = texture(SigilSampler, sigilUV);
        vec2 sigilInnerUV = rot2(-time * 0.24) * (local.xz / max(radius * 0.86, 1.4)) + 0.5;
        float innerLines = all(greaterThan(sigilInnerUV, vec2(0.02))) && all(lessThan(sigilInnerUV, vec2(0.98)))
                ? texture(SigilSampler, sigilInnerUV).r * 0.65 : 0.0;
        sigilMask = (sigil.r + innerLines) * upward;
        sigilDark = sigil.b * upward;
    }

    vec3 pulse = outwardPulse(radial);
    float rimDist = abs(dist3D - birthRadius);
    float perimeterFrost = exp(-rimDist * rimDist / max(0.022, pixelWidth * pixelWidth * 3.5));
    float perimeterHalo  = exp(-rimDist * rimDist * 4.8);

    // 极夜深蓝黑冰遮盖层：压暗浅灰石砖形成深邃冰渊，凸显上方冰裂与星盘亮纹
    float darkCoverage = reveal * (0.34 + (1.0 - caustic) * 0.16 + sigilDark * 0.18) * (0.68 + upward * 0.32);
    float alpha = clamp(darkCoverage + crack * reveal * 0.22 + perimeterFrost * 0.30, 0.0, 0.78);

    vec3 baseIce = mix(ABYSS_ICE_DARK, GLACIER_SAPPHIRE * 0.55, caustic * 0.68 + dendrite * 0.22);
    vec3 emission = GLACIER_SAPPHIRE * (caustic * 0.12 + dendrite * 0.14 + pulse.y * 0.18);
    emission += ARCTIC_CYAN * (crack * (0.24 + pulse.y * 0.25) + sigilMask * (0.34 + 0.22 * boost) + perimeterHalo * 0.24);
    emission += DIAMOND_FROST * (crack * pulse.x * 0.92 + sigilMask * pulse.x * 0.68 + perimeterFrost * 0.58);
    emission += AURORA_VIOLET * (pulse.z * 0.30 + perimeterHalo * 0.12);

    vec3 color = overcoldRollOff(baseIce * alpha + emission * reveal);
    return vec4(color, alpha);
}

vec4 glacialDomeShell(float rayDistance, float sceneLimit, vec3 rayOrigin, vec3 rayDirection,
        float time, bool inside, float boost) {
    if (rayDistance <= 0.0 || rayDistance > sceneLimit) return vec4(0.0);
    vec3 hitRel = rayOrigin + rayDirection * rayDistance - FieldCenter;
    vec3 n = normalize(hitRel / max(FieldRadius, 0.001));

    float ndotv = abs(dot(n, rayDirection));
    // 高阶掠射菲涅尔：保持球心视线清澈通透，仅在球壳边缘凝结高折射冰晶冠冕
    float fresnel = pow(clamp(1.0 - ndotv, 0.0, 1.0), 3.15);
    float rimThin = pow(clamp(1.0 - ndotv, 0.0, 1.0), 7.5);

    // 地形/立柱与球壳三维相交结冰轮廓线（现代护盾/领域核心锚定特征）
    float sceneGap = max(sceneLimit - rayDistance, 0.0);
    float contactLine = exp(-sceneGap * 9.5);
    float contactGlow = exp(-sceneGap * 2.8) * 0.45;

    // 球壳两组交错倾角的暴风雪急流带（采样离线烘焙各向异性风切贴图）
    float flowSpeed = 0.22 + 0.08 * boost;
    vec3 tA = vec3(n.x, n.y * 0.906 - n.z * 0.423, n.y * 0.423 + n.z * 0.906);
    float azA = atan(tA.z, tA.x) / TAU + 0.5;
    float latA = clamp(abs(tA.y) * 1.15, 0.02, 0.98);
    vec4 jetA = textureLod(FrostRibbonSampler, vec2(azA * 2.0 - time * flowSpeed, 1.0 - latA), 0.0);

    vec3 tB = vec3(n.x * 0.899 + n.y * 0.438, -n.x * 0.438 + n.y * 0.899, n.z);
    float azB = atan(tB.z, tB.x) / TAU + 0.5;
    float latB = clamp(abs(tB.y) * 1.25, 0.02, 0.98);
    vec4 jetB = textureLod(FrostRibbonSampler, vec2(azB * 3.0 + time * flowSpeed * 0.78 + 0.37, 1.0 - latB), 0.0);

    float jetBandA = exp(-pow((abs(tA.y) - 0.24) * 3.1, 2.0));
    float jetBandB = exp(-pow((abs(tB.y) + 0.18) * 3.4, 2.0));
    float jetStreams = (jetA.r * jetA.a * jetBandA + jetB.r * jetB.a * jetBandB * 0.78) * (0.22 + 0.88 * fresnel);
    float diamondDust = (jetA.b * jetBandA + jetB.b * jetBandB) * (0.35 + 0.65 * fresnel);

    // 仅在掠射边缘与地形交界处浮现冰裂纹理，彻底告别全屏鸡笼网格感
    vec4 shellIce = sampleTriplanarIce(hitRel * 0.95, abs(n), 0.26);
    float edgeCracks = shellIce.r * (fresnel * 0.85 + contactGlow * 1.15);

    vec3 pulse = outwardPulse(length(hitRel.xz));
    float reveal = smoothstep(0.0, 12.0, FieldAge);
    float visibility = (inside ? 0.44 : 1.0) * reveal;

    float alpha = clamp((fresnel * 0.22 + jetStreams * 0.14 + edgeCracks * 0.12 + contactLine * 0.34) * visibility, 0.0, 0.68);
    vec3 shellTint = mix(ABYSS_ICE_DARK, GLACIER_SAPPHIRE, 0.45 + 0.55 * shellIce.b);
    vec3 emission = GLACIER_SAPPHIRE * (fresnel * 0.26 + jetStreams * 0.34 + contactGlow * 0.28);
    emission += ARCTIC_CYAN * (rimThin * 0.42 + jetStreams * 0.42 + edgeCracks * (0.28 + pulse.x * 0.45) + contactLine * 0.52);
    emission += DIAMOND_FROST * (diamondDust * 0.36 + contactLine * 0.48 + pulse.x * (0.24 * fresnel + 0.35 * edgeCracks));
    emission += AURORA_VIOLET * (pow(clamp(1.0 - ndotv, 0.0, 1.0), 4.5) * 0.22 + pulse.z * 0.18);

    vec3 color = overcoldRollOff(shellTint * alpha + emission * visibility);
    return vec4(color, alpha);
}

vec4 over(vec4 front, vec4 back) {
    return front + back * (1.0 - front.a);
}

void main() {
    vec2 depthUv = clamp(texCoord0, vec2(0.0), vec2(1.0)) * DepthUvScale;
    float depth = texture(DepthSampler, depthUv).r;
    float blockDepth = texture(BlockDepthSampler, depthUv).r;
    vec3 rayOrigin = reconstructRelativePosition(texCoord0, 0.0);
    vec3 farPosition = reconstructRelativePosition(texCoord0, 1.0);
    vec3 rayDirection = normalize(farPosition - rayOrigin);
    vec3 scenePosition = reconstructRelativePosition(texCoord0, depth);
    vec3 blockPosition = reconstructRelativePosition(texCoord0, blockDepth);
    float sceneLimit = depth < 0.99999 ? max(dot(scenePosition - rayOrigin, rayDirection), 0.0) : 1000000.0;
    float blockLimit = dot(blockPosition - rayOrigin, rayDirection);

    vec3 dx = dFdx(blockPosition);
    vec3 dy = dFdy(blockPosition);
    vec3 crossNormal = cross(dx, dy);
    vec3 normal = crossNormal / max(length(crossNormal), 0.000001);
    float pixelWidth = max(min(length(dx), length(dy)), 0.002);

    vec3 toCenter = FieldCenter - rayOrigin;
    float projectedCenter = dot(toCenter, rayDirection);
    float radiusSquared = FieldRadius * FieldRadius;
    float intersectionSquared = radiusSquared - (dot(toCenter, toCenter) - projectedCenter * projectedCenter);
    if (intersectionSquared < 0.0 || FieldRadius <= 0.01) discard;
    float offset = sqrt(max(intersectionSquared, 0.0));
    float nearDistance = projectedCenter - offset;
    float farDistance = projectedCenter + offset;
    if (farDistance <= 0.0 || nearDistance > sceneLimit) discard;

    float time = FieldTime * 0.05;
    float boost = clamp((StormStrength - 1.0) / 9.0, 0.0, 1.0);
    bool inside = dot(FieldCenter, FieldCenter) < radiusSquared;
    vec4 result = vec4(0.0);

    if (blockDepth < 0.99999 && blockLimit <= sceneLimit + 0.025) {
        result = groundPermafrost(blockPosition, normal, pixelWidth, time, boost);
    }
    vec4 backShell = glacialDomeShell(farDistance, sceneLimit, rayOrigin, rayDirection, time, inside, boost);
    result = over(backShell * 0.55, result);
    result = over(glacialDomeShell(nearDistance, sceneLimit, rayOrigin, rayDirection, time, inside, boost), result);

    if (max(max(result.r, result.g), result.b) < 0.001 && result.a < 0.001) discard;
    fragColor = result;
}
