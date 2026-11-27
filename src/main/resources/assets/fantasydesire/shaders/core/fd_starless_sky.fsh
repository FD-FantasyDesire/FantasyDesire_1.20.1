#version 150

// 无星之夜超 SA 32 格圆柱体领域天空盒（碎裂天穹空洞揭示同源深空宇宙 + 四周柔和深紫虚空地平线薄雾）：
//   - 玩家处于超新星当前 XZ 水平半径 32 格圆柱体范围内时由 SkyStrength 平滑驱动展现（跨越边界/起手/落地平滑渐变）
//   - 近战视野（< 11 格）完全通透不遮挡；远处地形柔和融入深紫虚空薄雾
//   - 天空主体为深邃无星黑夜天幕，天顶上方撕裂出 15 条蜿蜒主裂与碎玻璃透光扇片，空洞内部直接展现同源深空宇宙星空

uniform sampler2D DepthSampler;
uniform sampler2D RiftSampler;
uniform sampler2D NebulaSampler;
uniform mat4 InvViewProj;
uniform vec2 ScreenSize;
uniform vec3 RiftDir;       // 碎裂天穹中心方向（世界空间单位向量，固定指向正上方天顶 (0, 1, 0)）
uniform float RiftScale;    // 天穹碎裂在切平面上的角尺度（默认 1.78）
uniform float EffectAge;    // 施放后的游戏秒数（驱动 0~0.48s 裂纹爆裂蔓延与空洞撕开动画）
uniform float SkyTime;      // 单调宇宙星空动画秒数
uniform float SkyStrength;  // 32 格圆柱范围与起止平滑融合强度 [0..1]
uniform float Seed;
uniform int SkyPass;        // 0=合批（光影包/ShaderLab）, 1=仅天穹（无光影 AFTER_SKY）, 2=仅远景紫雾（Fancy AFTER_TRANSLUCENT_BLOCKS / Fabulous AFTER_LEVEL）

in vec2 texCoord0;
out vec4 fragColor;

#moj_import <fantasydesire:fd_starless_cosmos.glsl>

const vec3 SN_SKY_ABYSS     = vec3(0.010, 0.002, 0.026);
const vec3 SN_SKY_HORIZON   = vec3(0.095, 0.014, 0.215);
const vec3 SN_SKY_MIST_MID  = vec3(0.220, 0.025, 0.440);
const vec3 SN_RIFT_PURPLE   = vec3(0.490, 0.000, 1.000); // #7D00FF
const vec3 SN_RIFT_MAGENTA  = vec3(1.000, 0.220, 0.910); // #FF38E8
const vec3 SN_RIFT_WHITE    = vec3(0.955, 0.930, 1.000); // 冷白裂芯

vec3 reconstructWorldRel(vec2 uv, float depth) {
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return p.xyz / (abs(p.w) < 0.000001 ? 0.000001 : p.w);
}

void main() {
    float strength = clamp(SkyStrength, 0.0, 1.0);
    if (strength <= 0.002) {
        discard;
    }

    vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0));
    float depth = SkyPass == 1 ? 1.0 : texture(DepthSampler, uv).r;

    // 仅远景紫雾阶段（SkyPass == 2）：直接跳过天空像素，不覆盖粒子/虚空焰火冠/延迟斩击
    if (SkyPass == 2 && depth >= 0.99995) {
        discard;
    }

    vec4 farPt = InvViewProj * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    if (abs(farPt.w) < 0.000001) discard;
    vec3 ray = normalize(farPt.xyz * (farPt.w < 0.0 ? -1.0 : 1.0) / abs(farPt.w));
    float pixelAngle = max(length(fwidth(ray)), 0.0001);

    float t = max(SkyTime, 0.0);
    float az = atan(ray.z, ray.x) / SN_COSMOS_TAU + 0.5;
    float breath = 0.5 + 0.5 * sin(t * 1.9);

    // ========================================================================
    // 1. 非天空像素（远处山体、方块、方块实体箱子/信标、远景水体）：近战 11 格内通透，远景柔和融入深紫虚空薄雾
    // ========================================================================
    if (SkyPass != 1 && depth < 0.99995) {
        vec3 worldRel = reconstructWorldRel(uv, depth);
        float dist = length(worldRel);
        // 近战 11 格内严格 0 遮挡，保持战斗绝对清晰
        float distFog = smoothstep(11.0, 52.0, dist);
        if (distFog <= 0.002) discard;

        float heightMask = 1.0 - smoothstep(4.0, 28.0, worldRel.y);
        float mistA = texture(NebulaSampler, vec2(az * 2.5 - t * 0.010, ray.y * 1.6 + t * 0.006)).b;
        float mistB = texture(NebulaSampler, vec2(az * 4.8 + t * 0.008, ray.y * 2.4 - t * 0.005)).g;
        float fogAlpha = clamp(distFog * mix(0.52, 1.0, heightMask) * (0.68 + 0.32 * mistA) * strength * 0.76, 0.0, 0.82);
        if (fogAlpha <= 0.002) discard;

        vec3 fogCol = mix(SN_SKY_ABYSS * 1.8, SN_SKY_HORIZON, 0.55 + 0.45 * distFog);
        fogCol = mix(fogCol, SN_SKY_MIST_MID, clamp(mistB * 0.48 + distFog * 0.25, 0.0, 1.0) * 0.65);
        fogCol *= 0.90 + 0.12 * breath;
        fragColor = vec4(fogCol * fogAlpha, fogAlpha);
        return;
    }

    // ========================================================================
    // 2. 天空盒像素：无星深暗虚空夜幕 + 天顶碎裂天穹（空洞内展现同源深空宇宙星空）
    // ========================================================================
    float skyEl = ray.y;

    // 2A. 外部「无星之夜」深暗天幕（刻意无星，唯有深邃纯黑与地平线柔和深紫薄雾，极力衬托碎裂空洞内的璀璨星海！）
    vec2 domeUv = ray.xz / (1.0 + max(skyEl, -0.35));
    float veilTex = texture(NebulaSampler, domeUv * 0.36 + vec2(t * 0.007, -t * 0.005)).b;
    float mistTexA = texture(NebulaSampler, vec2(az * 2.5 - t * 0.010, skyEl * 1.6 + t * 0.006)).b;
    float mistTexB = texture(NebulaSampler, vec2(az * 4.5 + t * 0.008, skyEl * 2.4 - t * 0.005)).g;

    vec3 starlessSky = SN_SKY_ABYSS + vec3(0.022, 0.003, 0.056) * smoothstep(0.30, 0.85, veilTex) * smoothstep(0.0, 0.55, skyEl);
    float horizonBand = 1.0 - smoothstep(-0.08, 0.36 + (mistTexA - 0.5) * 0.14, skyEl);
    float lowerRim = 1.0 - smoothstep(-0.18, 0.12, skyEl);
    vec3 horizonCol = mix(SN_SKY_HORIZON, SN_SKY_MIST_MID, clamp(lowerRim * 0.55 + mistTexB * 0.45, 0.0, 1.0) * 0.72);
    horizonCol *= 0.90 + 0.12 * breath;
    vec3 skyCol = mix(starlessSky, horizonCol, clamp(horizonBand * (0.76 + 0.18 * mistTexA), 0.0, 0.90));

    // 2B. 碎裂天穹空洞（参考神明吞噬者碎裂天穹造型：中心不规则碎洞展现宇宙星空 + 15 条蜿蜒主裂 + 碎玻璃紫洋红透光）
    vec3 rDir = length(RiftDir) > 1.0e-4 ? normalize(RiftDir) : vec3(0.0, 1.0, 0.0);
    vec3 refAxis = abs(rDir.y) < 0.92 ? vec3(0.0, 1.0, 0.0) : vec3(0.0, 0.0, -1.0);
    vec3 rEast = normalize(cross(refAxis, rDir));
    vec3 rNorth = cross(rDir, rEast);

    float cosA = dot(ray, rDir);
    if (cosA > 0.08 && EffectAge > 0.0) {
        // 保角球极投影（大视场角无边缘拉伸变形，平视与仰视均自然震撼）
        vec2 tanP = vec2(dot(ray, rEast), dot(ray, rNorth)) / (1.0 + max(cosA, 0.08)) * 2.0;
        float scale = max(RiftScale, 0.25);

        // 施放撕裂动画：前 0.48s 整体裂洞由小到大全速撑裂（裂纹与空洞同步贴合，绝无黑环断层！）
        float openEase = 1.0 - pow(1.0 - clamp(EffectAge / 0.48, 0.0, 1.0), 2.8);
        float crackSpread = smoothstep(0.0, 0.34, EffectAge);
        float dynamicScale = scale * mix(0.28, 1.0, openEase);

        vec2 p = snCosRot2(Seed * 0.17) * (tanP / dynamicScale);
        float pRad = length(p);

        if (pRad < 1.02) {
            vec2 riftUv = p * 0.5 + 0.5;
            vec4 rift = texture(RiftSampler, riftUv);
            float impactFlash = exp(-max(EffectAge - 0.05, 0.0) * 6.5) * smoothstep(0.0, 0.04, EffectAge);

            // R 通道：0.50 精确落在 15 尖角内凹碎洞轮廓线上
            float aa = clamp(length(fwidth(p)) * 0.68, 0.0018, 0.022);
            float holeMask = (1.0 - smoothstep(0.50 - aa, 0.50 + aa, rift.r))
                           * smoothstep(0.02, 0.14, openEase);

            // 空洞内部：纯净深邃的同源宇宙星空
            if (holeMask > 0.002) {
                vec3 cosmos = starlessCosmos(ray, pixelAngle, t, Seed);
                // 洞口贴边处极柔和虚空紫空间断层纵深微光
                float innerRimGlow = exp(-max(0.50 - rift.r, 0.0) * 20.0);
                cosmos += mix(SN_RIFT_PURPLE, SN_RIFT_MAGENTA, 0.35) * innerRimGlow * 0.18;
                skyCol = mix(skyCol, cosmos, holeMask);
            }

            // 空洞外围：深暗无星天穹上由洞口边缘向外渗出的迷蒙紫/洋红虚空能量晕 + 纤细蜿蜒冷白裂痕
            float outerArea = 1.0 - holeMask;
            float spreadMask = 1.0 - smoothstep(crackSpread * 1.08 - 0.16, crackSpread * 1.08 + 0.04, pRad);
            float energyPulse = 0.86 + 0.14 * sin(t * 2.4 - pRad * 6.0);

            // 动态卷涌暗雾调制，让外围碎玻璃透光呈现参考图般迷蒙灵动的能量渗光（而非呆板均匀填色块！）
            vec2 flowUv1 = p * 1.15 + vec2(t * 0.045, -t * 0.032);
            vec2 flowUv2 = snCosRot2(0.85) * p * 1.95 - vec2(t * 0.06, t * 0.04);
            float mistMod = texture(NebulaSampler, flowUv1).r * 0.62 + texture(NebulaSampler, flowUv2).g * 0.48;
            float arcFlicker = texture(NebulaSampler, p * 1.7 + vec2(t * 0.09, -t * 0.07)).a;

            // 1. 碎玻璃扇片背光渗光（B 通道）：以深邃虚空紫 (#7A00FF) 为主、紧贴碎洞最亮处泛洋红 (#FF38E8)，向外柔和隐入纯黑夜空
            float bleedShape = pow(rift.b, 1.35) * (0.48 + 0.85 * mistMod) * outerArea * spreadMask;
            float hotNearRim = clamp(rift.b * 1.35 * (0.55 + 0.55 * mistMod) + impactFlash * 0.40, 0.0, 1.0);
            vec3 bleedCol = mix(vec3(0.24, 0.005, 0.62), SN_RIFT_PURPLE, smoothstep(0.06, 0.55, hotNearRim));
            bleedCol = mix(bleedCol, SN_RIFT_MAGENTA, smoothstep(0.58, 0.96, hotNearRim) * 0.72);
            skyCol += bleedCol * bleedShape * (0.82 + 0.75 * impactFlash) * energyPulse;

            // 2. 外围蛛网状次级环裂（A 通道）：压暗为幽幽若隐若现的暗紫折裂丝（绝不喧宾夺主！）
            float webLine = pow(rift.a, 1.35) * outerArea * spreadMask;
            vec3 webCol = mix(SN_RIFT_PURPLE * 0.85, SN_RIFT_MAGENTA, 0.35 + 0.30 * arcFlicker);
            skyCol += webCol * webLine * (0.38 + 0.25 * arcFlicker + 0.45 * impactFlash);

            // 3. 15 条纤细蜿蜒主裂痕（G 通道）：极锐纤细冷白裂芯 + 紧贴裂边的紫洋红微晕（复刻参考图锋利细裂！）
            float mainCrack = rift.g * outerArea * spreadMask;
            float razorCore = pow(smoothstep(0.32, 0.94, mainCrack), 1.45);
            float crackGlow = smoothstep(0.08, 0.65, mainCrack);
            vec3 crackTint = mix(SN_RIFT_MAGENTA, SN_RIFT_WHITE, smoothstep(0.15, 0.75, razorCore));
            skyCol += SN_RIFT_PURPLE * crackGlow * 0.48
                    + crackTint * razorCore * (1.28 + 0.75 * impactFlash + 0.24 * arcFlicker);

            // 4. 紧贴洞口碎边的纤细冷白洋红亮锋（勾勒出刀锋般利落的碎洞剪影）
            float rimEdge = exp(-pow((rift.r - 0.50) / max(aa * 1.25, 0.0065), 2.0)) * openEase;
            vec3 rimCol = mix(SN_RIFT_MAGENTA, SN_RIFT_WHITE, 0.45 + 0.35 * arcFlicker);
            skyCol += rimCol * rimEdge * (0.68 + 0.55 * impactFlash);
        }
    }

    // 柔和压缩避免裂芯过曝溢出
    skyCol = vec3(1.0) - exp(-max(skyCol, vec3(0.0)) * 1.25);
    fragColor = vec4(skyCol * strength, strength);
}
