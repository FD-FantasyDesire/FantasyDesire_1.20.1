#version 150
#moj_import <fantasydesire:fd_twin_celestial_common.glsl>

uniform sampler2D CoronaSampler;
uniform sampler2D BladeArcSampler;
uniform sampler2D StarSampler;
uniform vec3 CameraPosition;
uniform float TimeSeconds;
uniform float Charge;
uniform float Strength;
uniform float Seed;

in vec2 vUV;
in vec4 vColor;
in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec3 vLocalDir;
flat in int vSubMode;
flat in float vPhaseData;
flat in float vCamOutside;
flat in float vShellRadius;

out vec4 fragColor;

vec4 composePremultiplied(vec3 darkBase, float darkAlpha, vec3 emission) {
    float a = clamp(darkAlpha, 0.0, 0.94);
    return vec4(darkBase * a + celestialRollOff(emission), a);
}

void main() {
    if (vPhaseData < -1.5 || Strength <= 0.001) discard;

    vec3 N = twinSafeNormalize(vWorldNormal, vec3(0.0, 1.0, 0.0));
    vec3 V = twinSafeNormalize(CameraPosition - vWorldPos, vec3(0.0, 0.0, 1.0));
    float absNdotV = abs(dot(N, V));

    // =========================================================================
    // SubMode 0: 蓄能双星星仪 + ±32°双倾角星轨 + 4 枚众星节点（每像素至多 1 次纹理采样）
    // =========================================================================
    if (vSubMode == 0) {
        float role = vColor.r;

        if (role < 0.16) {
            // 中心视界吸光暗核球（连续淡出防穿核跳闪，严格保持纯黑深邃吸光锚点）
            if (!gl_FrontFacing) discard;
            float coreClear = smoothstep(0.06, 0.36, vCamOutside - vShellRadius);
            if (coreClear <= 0.003) discard;
            float darkAlpha = smoothstep(0.08, 0.40, absNdotV) * (0.80 + 0.15 * Charge) * Strength * coreClear;
            float polarSplit = smoothstep(-0.25, 0.25, N.x * cos(TimeSeconds * 1.5) + N.z * sin(TimeSeconds * 1.5));
            vec3 rimCol = mix(ORION_PULSE_MAGENTA, SIRIUS_CORONA_CYAN, polarSplit);
            float rimFeather = smoothstep(0.04, 0.28, absNdotV);
            vec3 em = rimCol * (pow(1.0 - absNdotV, 3.0) * rimFeather * (1.10 + 0.65 * Charge) * Strength * coreClear);
            fragColor = composePremultiplied(ORION_VOID_DARK, darkAlpha, em);
            return;
        }

        if (role < 0.44) {
            // 双生互绕伴星核（凝练高饱和晶核 + 轻盈棱角微光）
            bool isOrionTwin = role > 0.30;
            float tipHot = vColor.b;
            float fresnel = pow(1.0 - absNdotV, 2.2);
            vec3 col = isOrionTwin
                ? orionGravityRamp(0.54 + tipHot * 0.62 + fresnel * 0.32)
                : siriusCoronaRamp(0.56 + tipHot * 0.65 + fresnel * 0.32);
            col += SIRIUS_SOLAR_WHITE * (pow(tipHot, 2.8) * 0.36);
            fragColor = composePremultiplied(col, 0.86 * Strength, col * ((0.34 + 0.22 * fresnel) * Strength));
            return;
        }

        if (role < 0.75) {
            // ±32° 纤细双星共轨流丝环（大幅瘦身克制亮度，彻底杜绝发白粗环糊盖众星与黑核！）
            bool isOrionRing = role > 0.58;
            float flowDir = isOrionRing ? -1.0 : 1.0;
            vec4 corona = texture(CoronaSampler, vec2(vUV.x * 2.0 + flowDir * TimeSeconds * 0.52, clamp(vUV.y, 0.02, 0.98)));
            float fineTrack = exp(-pow((vUV.y - 0.56) / 0.15, 2.0))
                            + 0.42 * exp(-pow((vUV.y - 0.28) / 0.08, 2.0));
            float mask = fineTrack * mix(0.42, 1.0, corona.a);
            if (mask < 0.005) discard;

            float gain = (0.32 + 0.38 * Charge) * Strength * mask;
            if (isOrionRing) {
                float darkMoat = smoothstep(0.54, 0.12, vUV.y) * sin(clamp(vUV.y, 0.0, 1.0) * TWIN_PI) * 0.36 * Strength;
                vec3 em = orionGravityRamp(0.34 + pow(corona.b, 1.35) * 0.95 + Charge * 0.18)
                        * (0.36 + pow(corona.b, 1.35) * 1.15) * gain;
                fragColor = composePremultiplied(ORION_VOID_DARK, darkMoat, em);
            } else {
                vec3 em = siriusCoronaRamp(0.36 + pow(corona.r, 1.35) * 0.95 + Charge * 0.18)
                        * (0.38 + pow(corona.r, 1.35) * 1.20) * gain;
                fragColor = vec4(celestialRollOff(em), 0.0);
            }
            return;
        }

        if (role < 0.90) {
            // 6 枚立体八面众星星钻（未点亮态暗沉低调，点亮态棱角锐利高饱和、颗颗分明！）
            int slot = clamp(int(floor(vColor.g * 6.0)), 0, 5);
            bool isOrionStar = ((slot % 2) == 1);
            float lit = vPhaseData;
            float tip = vColor.b;
            float fresnel = pow(1.0 - absNdotV, 2.4);

            vec3 dormantBase = isOrionStar ? ORION_VOID_DARK * 1.6 : SIRIUS_ABYSS_BLUE * 0.72;
            vec3 dormantRim  = (isOrionStar ? ORION_DEEP_CRIMSON : SIRIUS_ION_BLUE) * (fresnel * 0.32);
            vec3 activeCol   = isOrionStar
                ? orionGravityRamp(0.52 + tip * 0.62 + fresnel * 0.32)
                : siriusCoronaRamp(0.54 + tip * 0.65 + fresnel * 0.32);
            activeCol += SIRIUS_SOLAR_WHITE * pow(tip, 2.6) * 0.44;

            float alpha = mix(0.62, 0.94, lit) * Strength;
            vec3 basePart = mix(dormantBase, activeCol * 0.72, lit);
            vec3 emPart = mix(dormantRim, activeCol * 0.56, lit) * Strength;
            fragColor = composePremultiplied(basePart, alpha, emPart);
            return;
        }

        // 6 枚众星点亮时的刀锋解析夫琅禾费十字星针 + 极紧凑柔和本色微星晕（6 颗六芒排布颗颗锐利绝不糊棉球！）
        int slot = clamp(int(floor(vColor.g * 6.0)), 0, 5);
        bool isOrionStar = ((slot % 2) == 1);
        vec2 pWing = vUV * 2.0 - 1.0;
        float rWingSq = dot(pWing, pWing);
        if (rWingSq >= 1.0) discard;
        float wingPad = pow(1.0 - rWingSq, 2.6);
        if (wingPad <= 0.002) discard;

        vec2 ap = abs(pWing);
        float mainCross = exp(-ap.y * 28.0) * exp(-ap.x * 3.1)
                        + exp(-ap.x * 28.0) * exp(-ap.y * 3.1);
        vec2 dp = abs(vec2(pWing.x + pWing.y, pWing.y - pWing.x) * 0.70710678);
        float diagCross = (exp(-dp.y * 36.0) * exp(-dp.x * 6.2)
                         + exp(-dp.x * 36.0) * exp(-dp.y * 6.2)) * 0.40;
        float fineSpike   = mainCross + diagCross;
        float compactHalo = exp(-rWingSq * 11.5);
        float corePin     = exp(-rWingSq * 48.0);

        vec3 spikeTint = isOrionStar ? ORION_PULSE_MAGENTA : SIRIUS_CORONA_CYAN;
        vec3 haloDeep  = isOrionStar ? ORION_DEEP_CRIMSON  : SIRIUS_ION_BLUE;
        vec3 haloPart  = mix(haloDeep, spikeTint, clamp(corePin * 0.75 + 0.25, 0.0, 1.0)) * (compactHalo * 0.44);
        vec3 spikePart = spikeTint * (fineSpike * 1.15)
                       + SIRIUS_SOLAR_WHITE * (pow(clamp(fineSpike, 0.0, 1.5), 2.4) * 0.46 + corePin * 0.62);
        vec3 em = (spikePart + haloPart) * (wingPad * vPhaseData * Strength * 0.90);
        if (max(em.r, max(em.g, em.b)) < 0.002) discard;
        fragColor = vec4(celestialRollOff(em), 0.0);
        return;
    }

    // =========================================================================
    // SubMode 1: CLASH 对冲交锋 —— 两束三维立体新月剑气相向碰撞！
    // =========================================================================
    if (vSubMode == 1) {
        if (vColor.r >= 0.88) {
            // 两弯新月弓背切点碰撞处的精锐切线激波光缝（平滑径向羽化 + 紧致切线柔晕，消除边缘裁剪痕迹）
            vec2 pSeam = vUV * 2.0 - 1.0;
            float rSeamSq = dot(pSeam, pSeam);
            if (rSeamSq >= 1.0) discard;
            float seamPad = pow(1.0 - rSeamSq, 2.6);
            if (seamPad <= 0.002) discard;
            vec4 starTex = texture(StarSampler, clamp(vUV, vec2(0.01), vec2(0.99)));
            float flashGain = vPhaseData * seamPad * Strength * 0.85;
            float spike = pow(starTex.r, 1.35);
            vec2 anisoP = pSeam * vec2(1.0, 1.45);
            float seamHalo = exp(-dot(anisoP, anisoP) * 4.5);
            vec3 dualTint = mix(SIRIUS_CORONA_CYAN, ORION_PULSE_MAGENTA, clamp(vUV.x, 0.0, 1.0));
            vec3 em = SIRIUS_SOLAR_WHITE * (spike * 1.32 + pow(starTex.b, 2.8) * 0.62)
                    + dualTint * (spike * 0.68 + starTex.g * 0.48 + seamHalo * 0.38)
                    + CELESTIAL_CLASH_GOLD * (pow(starTex.b, 3.0) * 0.38);
            em *= flashGain;
            if (max(em.r, max(em.g, em.b)) < 0.002) discard;
            fragColor = vec4(celestialRollOff(em), 0.0);
            return;
        }

        // 三维立体双新月剑气波（0.25 天狼亮青白新月剑气 × 0.75 猎户电品红新月剑气）
        bool isOrion = vColor.r > 0.5;
        float age = vPhaseData;
        float lifeFade = 1.0 - smoothstep(4.2, 9.0, age);
        float erode = pow(clamp((age - 2.8) / 6.2, 0.0, 1.0), 1.35);

        vec4 arcTex = texture(BladeArcSampler, clamp(vUV, vec2(0.005), vec2(0.995)));
        // 利用烘焙贴图 B 通道星火斑与刀幅梯度驱动丝缕消融，省去第二次纹理采样！
        float dissolveField = arcTex.b * 0.52 + vUV.y * 0.56;
        float keep = smoothstep(erode - 0.14, erode + 0.06, dissolveField);
        float mask = arcTex.a * keep * lifeFade * vColor.a;

        // 紧贴高亮锋刃外沿的克制锐利刀芒辉光过渡（与 binary_blade_arc.png 锋刃曲线对齐，在网格外缘 v=0.95 前归零）
        float edgePos = 0.89 - 0.12 * pow(abs(vUV.x * 2.0 - 1.0), 2.0);
        float distToEdge = vUV.y - edgePos;
        float crescentEnds = pow(sin(clamp(vUV.x, 0.0, 1.0) * TWIN_PI), 0.95)
                           * smoothstep(0.01, 0.10, vUV.x) * (1.0 - smoothstep(0.90, 0.99, vUV.x));
        float outerWing = exp(-pow(max(distToEdge, 0.0) / 0.042, 2.0)) * (1.0 - smoothstep(0.89, 0.95, vUV.y));
        float innerWing = exp(-pow(min(distToEdge, 0.0) / 0.055, 2.0));
        float bladeGlow = (distToEdge >= 0.0 ? outerWing : innerWing) * crescentEnds * keep * lifeFade * vColor.a;
        if (mask < 0.004 && bladeGlow < 0.004) discard;

        // 碰撞瞬间月牙弓背中心（u ≈ 0.5, v -> 1.0）激发出白炽对冲激波高光！
        float centerContact = exp(-pow((vUV.x - 0.5) / 0.24, 2.0)) * smoothstep(0.65, 0.96, vUV.y);
        float clashFlash = exp(-max(0.0, age - 1.7) * 0.90) * smoothstep(0.2, 1.7, age);
        float leadCrest = smoothstep(0.68, 0.95, vUV.y);
        float edgeCorePeak = exp(-pow(distToEdge / 0.020, 2.0));

        if (isOrion) {
            // 猎户新月剑气：严格保留内凹翼面深暗吸光视界剪影衬底，外弧紧贴锐利电品红刀芒辉光
            float darkWake = smoothstep(0.75, 0.14, vUV.y) * mask * 0.58 * Strength;
            float wave = arcTex.g;
            vec3 em = orionGravityRamp(0.38 + wave * 0.78 + leadCrest * 0.55)
                    * (0.45 + wave * 1.35 + leadCrest * 0.65) * mask * Strength;
            em += mix(ORION_PULSE_MAGENTA, ORION_FLARE_ROSE, edgeCorePeak * 0.35) * (bladeGlow * 0.42 * Strength);
            em += SIRIUS_SOLAR_WHITE * (centerContact * clashFlash * 1.15 * mask * Strength);
            fragColor = composePremultiplied(ORION_VOID_DARK, darkWake, em);
        } else {
            // 天狼新月剑气：高能亮青白日冕流线气浪 + 紧贴外沿锐利青白刀芒辉光
            float wave = arcTex.r;
            vec3 em = siriusCoronaRamp(0.44 + wave * 0.82 + leadCrest * 0.58)
                    * (0.50 + wave * 1.40 + leadCrest * 0.72) * mask * Strength;
            em += mix(SIRIUS_CORONA_CYAN, SIRIUS_SOLAR_WHITE, edgeCorePeak * 0.36) * (bladeGlow * 0.44 * Strength);
            em += SIRIUS_SOLAR_WHITE * (centerContact * clashFlash * 1.25 * mask * Strength);
            fragColor = vec4(celestialRollOff(em), 0.0);
        }
        return;
    }

    // =========================================================================
    // SubMode 2 (BURST 常规天体星爆) & SubMode 3 (FINALE 终幕双巨新月超新星)
    // =========================================================================
    bool isFinale = (vSubMode == 3);
    float role = vColor.r;
    float gainBoost = Strength * (isFinale ? 1.16 : 1.0);
    float fragDist = length(CameraPosition - vWorldPos);

    // --- 阶段 1: 向心引力坍缩（Event Horizon Pinch, vPhaseData < 0.0） ---
    if (vPhaseData < 0.0) {
        float pinchT = clamp(vPhaseData + 1.0, 0.0, 1.0);

        if (role < 0.30) {
            // 零硬切内外连续穿壳淡出：前壁逼近镜头时平滑消隐，进入球内后仅显克制远端内壁且关闭全屏压暗！
            float clearance = vCamOutside - vShellRadius;
            float transIn = min(1.80, max(0.50, vShellRadius * 0.45));
            float frontFade = smoothstep(0.18, transIn, clearance) * smoothstep(0.35, 1.75, fragDist);
            float backFade  = (1.0 - smoothstep(-0.30, transIn * 0.85, clearance)) * smoothstep(0.55, 2.20, fragDist);
            float sideFade  = gl_FrontFacing ? frontFade : backFade;
            if (sideFade <= 0.003) discard;

            float extFeather = pow(smoothstep(0.06, 0.44, absNdotV), 1.50);
            float intFeather = smoothstep(0.04, 0.32, absNdotV);
            float edgeFeather = gl_FrontFacing ? extFeather : intFeather;

            // 深邃纯黑事件视界核（球外保留 ORION_VOID_DARK 锚点；球内完全关闭压暗防糊脸）
            float coreDark = gl_FrontFacing
                ? smoothstep(0.18, 0.58, absNdotV) * (0.80 + 0.14 * pinchT) * Strength * sideFade
                : 0.0;
            float photonBand = exp(-pow((absNdotV - 0.36) / 0.18, 2.0)) * edgeFeather * (1.02 + 1.08 * pinchT);
            float hotCrest   = exp(-pow((absNdotV - 0.34) / 0.09, 2.0)) * edgeFeather * pinchT * 0.85;
            vec3 dirN = twinSafeNormalize(vLocalDir, vec3(0.0, 1.0, 0.0));
            float polarity = smoothstep(-0.38, 0.38, dirN.y * 0.55 + dirN.x * 0.62);
            vec3 rimCol = mix(ORION_PULSE_MAGENTA, SIRIUS_CORONA_CYAN, polarity);
            float interiorScale = gl_FrontFacing ? 1.0 : 0.48;
            vec3 em = (rimCol * photonBand + SIRIUS_SOLAR_WHITE * hotCrest) * gainBoost * interiorScale * sideFade;
            if (coreDark < 0.003 && max(em.r, max(em.g, em.b)) < 0.002) discard;
            fragColor = composePremultiplied(ORION_VOID_DARK * 0.45, coreDark, em);
            return;
        }

        if (role >= 0.90) {
            // 终幕双巨新月剑气在坍缩期从两侧向心聚拢切入奇点！
            bool isOrionWave = role > 0.945;
            vec4 arcTex = texture(BladeArcSampler, clamp(vUV, vec2(0.005), vec2(0.995)));
            float mask = arcTex.a * (0.35 + 0.65 * pinchT);
            if (mask < 0.005) discard;
            vec3 col = isOrionWave ? orionGravityRamp(0.55 + arcTex.g * 0.75) : siriusCoronaRamp(0.58 + arcTex.r * 0.78);
            fragColor = vec4(celestialRollOff(col * (mask * gainBoost * 1.1)), 0.0);
            return;
        }

        vec4 corona = texture(CoronaSampler, vec2(vUV.x * 2.0 - pinchT * 0.65, clamp(vUV.y, 0.03, 0.97)));
        float radialMask = smoothstep(0.22, 0.55, vUV.y) * (1.0 - smoothstep(0.78, 0.99, vUV.y));
        float streak = (role > 0.52 ? corona.b : corona.r) * radialMask * (0.35 + 0.65 * pinchT);
        vec3 inflowCol = (role > 0.52) ? orionGravityRamp(0.45 + streak * 0.85) : siriusCoronaRamp(0.45 + streak * 0.85);
        vec3 em = inflowCol * (streak * 0.95 * gainBoost);
        if (max(em.r, max(em.g, em.b)) < 0.002) discard;
        fragColor = vec4(celestialRollOff(em), 0.0);
        return;
    }

    // --- 阶段 2: 三维天体星爆释放与开普勒旋臂消散（每分支严格仅 1 次纹理采样！） ---
    float p = clamp(vPhaseData, 0.0, 1.0);
    float burstFlash = exp(-p * 9.5);

    // Part 1: 无极点双极旋涡星冕撕裂流场（彻底淘汰经线西瓜条纹与肥皂泡圆罩 + 零硬切穿壳平滑过渡！）
    if (role < 0.30) {
        float shellLife = 1.0 - smoothstep(0.46, 0.94, p);
        if (shellLife <= 0.003) discard;

        // 连续正背面穿壳过渡：前壁逼近镜头 2.2 格内丝滑淡出；进入球内后仅渲染克制远端内壁且关闭全屏压暗，严禁单帧 180° 硬翻转！
        float clearance = vCamOutside - vShellRadius;
        float transIn = min(2.20, max(0.65, vShellRadius * 0.35));
        float frontFade = smoothstep(0.20, transIn, clearance) * smoothstep(0.45, 2.10, fragDist);
        float backFade  = (1.0 - smoothstep(-0.35, transIn * 0.85, clearance)) * smoothstep(0.65, 2.50, fragDist);
        float sideFade  = gl_FrontFacing ? frontFade : backFade;
        if (sideFade <= 0.003) discard;

        // 绕 48° 倾斜旋涡轴旋转 + 强旋度开普勒扭曲采样：杜绝球顶/球底极点伞骨西瓜条纹！
        vec3 dirN = twinSafeNormalize(vLocalDir, vec3(0.0, 1.0, 0.0));
        vec3 vortexAxis = normalize(vec3(0.58, 0.36, -0.73));
        vec3 q = twinAxisRot(vortexAxis, 0.84 + p * 0.65) * dirN;
        float az = atan(q.z, q.x) / TWIN_TAU;
        float lat = q.y * 0.5 + 0.5;
        float vortexTwist = q.y * 1.65 - p * 0.95;
        vec2 cUV = vec2(az + vortexTwist + Seed * 0.13, clamp(lat * 0.82 + 0.09, 0.04, 0.96));
        vec4 corona = textureLod(CoronaSampler, cUV, 0.0);

        // 非对称双极撕裂流带与碎裂星火（彻底打碎塑料圆泡泡封闭感）
        float erode = pow(clamp((p - 0.16) / 0.76, 0.0, 1.0), 1.25);
        float ribbonWave = sin(az * TWIN_TAU * 2.0 + q.y * 3.8 - p * 3.2);
        float bipolarBelt = smoothstep(-0.32, 0.72, 1.0 - abs(q.y + 0.26 * ribbonWave) * 1.28);
        float tearField = corona.g * 0.72 + bipolarBelt * 0.34;
        float tearMask = smoothstep(0.32 + erode * 0.54, 0.68 + erode * 0.26, tearField);
        float embers = pow(corona.b, 3.0) * smoothstep(0.18, 0.72, corona.g) * (1.0 - smoothstep(0.58, 0.95, p));

        float extEdge = pow(smoothstep(0.10, 0.54, absNdotV), 1.65);
        float intEdge = smoothstep(0.06, 0.36, absNdotV);
        float edgeFeather = gl_FrontFacing ? extEdge : intEdge;
        float grazingArc = pow(1.0 - absNdotV, 1.55) * edgeFeather;

        float hemiMix = smoothstep(-0.42, 0.42, dirN.y * 0.62 + dirN.x * 0.56);
        vec3 shellTint = mix(
            orionGravityRamp(0.34 + corona.b * 0.70 + grazingArc * 0.48),
            siriusCoronaRamp(0.36 + corona.r * 0.72 + grazingArc * 0.48),
            hemiMix
        );

        // 球内关闭暗核压暗并克制远壁亮度，绝不糊脸遮视野
        float centerVoid = gl_FrontFacing
            ? pow(absNdotV, 2.1) * (1.0 - smoothstep(0.0, 0.36, p)) * 0.22 * Strength * sideFade
            : 0.0;
        float interiorScale = gl_FrontFacing ? 1.0 : 0.46;
        float arcIntensity = (grazingArc * (0.58 + 0.72 * corona.g) * tearMask + embers * (0.72 + 0.55 * grazingArc)) * shellLife;
        vec3 em = (shellTint * arcIntensity
                + mix(ORION_FLARE_ROSE, SIRIUS_SOLAR_WHITE, hemiMix) * (embers * 0.62 * shellLife)
                + SIRIUS_SOLAR_WHITE * (grazingArc * tearMask * burstFlash * 0.62))
                * gainBoost * 0.82 * interiorScale * sideFade;
        if (centerVoid < 0.003 && max(em.r, max(em.g, em.b)) < 0.002) discard;
        fragColor = composePremultiplied(ORION_VOID_DARK, centerVoid, em);
        return;
    }

    // Part 2 & 3: +19° 高速开普勒旋涡赤道激波盘 & -26° 副交叉猎户引力激波环（像素级解析真圆极坐标，零 40 边形梯田折角！）
    if (role < 0.70) {
        bool isCrossOrion = role > 0.52;
        float ringEnd = isCrossOrion ? 0.95 : 1.00;
        float ringLife = 1.0 - smoothstep(ringEnd - 0.32, ringEnd, p);
        if (ringLife <= 0.003) discard;

        // 使用线性插值圆盘平面坐标求解析真圆半径与极角：100% 消除粗多边形梯田折角与波浪锯齿！
        vec2 diskP = vLocalDir.xy;
        float rTrue = length(diskP);
        float angTrue = atan(diskP.y, diskP.x) / TWIN_TAU;
        float radN = isCrossOrion
            ? clamp((rTrue - 0.52) / 0.47, 0.0, 1.0)
            : clamp((rTrue - 0.14) / 0.88, 0.0, 1.0);
        if (radN <= 0.002 || radN >= 0.998) discard;

        // 强开普勒差速旋臂扭曲：沿真半径将纹理丝滑卷成高速旋转的银河星冕旋涡冲击波臂（textureLod 消除 atan/fract 导数接缝！）
        float keplerShear = (isCrossOrion ? 1.12 : -1.28) * pow(1.0 - radN, 1.28);
        float spinShift = (isCrossOrion ? -0.52 : 0.44) * p;
        vec4 corona = textureLod(CoronaSampler, vec2(angTrue * 2.0 + spinShift + keplerShear + Seed * 0.17, clamp(radN, 0.02, 0.98)), 0.0);

        float erode = pow(clamp((p - 0.26) / (ringEnd - 0.26), 0.0, 1.0), 1.28);
        float spiralKeep = smoothstep(erode - 0.14, erode + 0.07, corona.g * 0.82 + smoothstep(0.42, 0.88, radN) * 0.24);
        float radialEnv = smoothstep(0.02, 0.16, radN) * (1.0 - smoothstep(0.84, 0.995, radN));
        float mask = radialEnv * mix(0.45, 1.0, corona.a) * spiralKeep * ringLife;
        if (mask < 0.004) discard;

        float outerSoft = 1.0 - smoothstep(0.82, 0.99, radN);
        // 用光滑旋臂场 + 纤细星流丝构建银河涡旋层次（杜绝生硬阶梯纹）
        float spiralArms = pow(0.5 + 0.5 * cos((angTrue * 3.0 + keplerShear * 1.45 + spinShift * 1.6) * TWIN_TAU), 1.8);
        float fineFilaments = (pow(isCrossOrion ? corona.b : corona.r, 1.55) * 0.72 + spiralArms * 0.55) * (0.48 + 0.65 * corona.g);
        float sparkDust = pow(corona.b, 3.0) * smoothstep(0.22, 0.86, radN);
        float nearRingFade = smoothstep(0.20, 0.95, fragDist);

        if (!isCrossOrion) {
            float darkMoat = smoothstep(0.04, 0.18, radN) * (1.0 - smoothstep(0.30, 0.64, radN))
                           * (1.0 - smoothstep(0.25, 0.85, p)) * spiralKeep * 0.84 * Strength * nearRingFade;
            float shockBlade = exp(-pow((radN - 0.78) / 0.068, 2.0));
            float innerRibbon = exp(-pow((radN - 0.46) / 0.13, 2.0)) * (0.45 + 0.55 * corona.g);
            float crestHalo  = exp(-pow((radN - 0.78) / 0.22, 2.0)) * smoothstep(0.24, 0.52, radN) * outerSoft;

            vec3 em = siriusCoronaRamp(0.36 + fineFilaments * 0.82 + shockBlade * 0.68 + burstFlash * 0.25)
                    * (0.12 + fineFilaments * 1.25 + innerRibbon * 0.46 + shockBlade * 1.42);
            em = mix(em, ORION_PULSE_MAGENTA * 1.12, smoothstep(0.50, 0.16, radN) * 0.68);
            em += mix(ORION_PULSE_MAGENTA, SIRIUS_CORONA_CYAN, smoothstep(0.38, 0.80, radN)) * (crestHalo * 0.36);
            em += CELESTIAL_CLASH_GOLD * (sparkDust * 0.65 + corona.b * shockBlade * 0.42);
            em *= mask * gainBoost * 0.92 * nearRingFade;
            fragColor = composePremultiplied(ORION_VOID_DARK, darkMoat, em);
        } else {
            float shockBlade = exp(-pow((radN - 0.78) / 0.072, 2.0));
            float crestHalo  = exp(-pow((radN - 0.78) / 0.24, 2.0)) * smoothstep(0.22, 0.50, radN) * outerSoft;
            vec3 em = (orionGravityRamp(0.40 + fineFilaments * 0.84 + shockBlade * 0.65)
                    * (0.16 + fineFilaments * 1.32 + shockBlade * 1.35)
                    + mix(ORION_DEEP_CRIMSON, ORION_PULSE_MAGENTA, 0.74) * (crestHalo * 0.34)
                    + ORION_FLARE_ROSE * (sparkDust * 0.44))
                    * mask * gainBoost * 0.94 * nearRingFade;
            if (max(em.r, max(em.g, em.b)) < 0.002) discard;
            fragColor = vec4(celestialRollOff(em), 0.0);
        }
        return;
    }

    // Part 4: 12 束三维凌厉放射状恒星日珥流光长矛（极锐亮芯 + 高饱和双极色外晕）
    if (role < 0.90) {
        float raySeed = fract(vColor.g * 13.7 + Seed * 0.29);
        float rayEnd = 0.70 + 0.28 * raySeed;
        float rayLife = smoothstep(0.0, 0.05, p) * (1.0 - smoothstep(rayEnd - 0.28, rayEnd, p));
        if (rayLife <= 0.003) discard;

        vec4 arc = texture(BladeArcSampler, clamp(vUV, vec2(0.01), vec2(0.99)));
        float coreSpine  = clamp(1.0 - abs(vUV.y * 2.0 - 1.0), 0.0, 1.0);
        float alongEnv   = pow(sin(clamp(vUV.x, 0.0, 1.0) * TWIN_PI), 0.85);
        float sharpCore  = pow(coreSpine, 3.8);
        float softSheath = pow(coreSpine, 1.30) * smoothstep(0.0, 0.24, coreSpine);
        float detail     = (0.52 + 0.48 * arc.b) * alongEnv * rayLife * smoothstep(0.20, 0.90, fragDist);
        if ((sharpCore + softSheath) * detail < 0.004) discard;

        bool isOrionRay = fract(vColor.g * 9.0) > 0.5;
        vec3 rayCol = isOrionRay
            ? orionGravityRamp(0.50 + coreSpine * 0.78 + burstFlash * 0.30)
            : siriusCoronaRamp(0.54 + coreSpine * 0.82 + burstFlash * 0.30);
        vec3 haloTint = isOrionRay ? ORION_PULSE_MAGENTA : SIRIUS_CORONA_CYAN;
        vec3 em = (rayCol * sharpCore * (1.05 + arc.r * 0.95)
                + haloTint * softSheath * 0.50
                + SIRIUS_SOLAR_WHITE * pow(coreSpine, 5.5) * 0.78) * detail * gainBoost;
        fragColor = vec4(celestialRollOff(em), 0.0);
        return;
    }

    // Part 5: FINALE 终幕专属 —— 交叉向外猛烈破空绽放的巨型三维双新月剑气波！（紧贴锋刃外沿锐利刀芒辉光 + 暗部衬底）
    float waveLife = 1.0 - smoothstep(0.55, 0.98, p);
    if (waveLife <= 0.003) discard;

    bool isOrionMacro = role > 0.945;
    vec4 arcTex = texture(BladeArcSampler, clamp(vUV, vec2(0.005), vec2(0.995)));
    float erode = pow(clamp((p - 0.28) / 0.68, 0.0, 1.0), 1.35);
    float keep = smoothstep(erode - 0.16, erode + 0.06, arcTex.b * 0.55 + vUV.y * 0.52);
    float mask = arcTex.a * keep * waveLife * vColor.a;

    float edgePos = 0.89 - 0.12 * pow(abs(vUV.x * 2.0 - 1.0), 2.0);
    float distToEdge = vUV.y - edgePos;
    float crescentEnds = pow(sin(clamp(vUV.x, 0.0, 1.0) * TWIN_PI), 0.95)
                       * smoothstep(0.01, 0.10, vUV.x) * (1.0 - smoothstep(0.90, 0.99, vUV.x));
    float outerWing = exp(-pow(max(distToEdge, 0.0) / 0.042, 2.0)) * (1.0 - smoothstep(0.89, 0.95, vUV.y));
    float innerWing = exp(-pow(min(distToEdge, 0.0) / 0.052, 2.0));
    float bladeGlow = (distToEdge >= 0.0 ? outerWing : innerWing) * crescentEnds * keep * waveLife * vColor.a;
    if (mask < 0.004 && bladeGlow < 0.004) discard;

    float leadCrest = smoothstep(0.68, 0.95, vUV.y);
    float edgeCorePeak = exp(-pow(distToEdge / 0.020, 2.0));
    if (isOrionMacro) {
        float darkWake = smoothstep(0.72, 0.14, vUV.y) * mask * 0.54 * Strength;
        vec3 em = orionGravityRamp(0.42 + arcTex.g * 0.82 + leadCrest * 0.58)
                * (0.50 + arcTex.g * 1.35 + leadCrest * 0.85) * mask * gainBoost;
        em += mix(ORION_PULSE_MAGENTA, ORION_FLARE_ROSE, edgeCorePeak * 0.30) * (bladeGlow * 0.38 * gainBoost);
        fragColor = composePremultiplied(ORION_VOID_DARK, darkWake, em);
    } else {
        vec3 em = siriusCoronaRamp(0.48 + arcTex.r * 0.85 + leadCrest * 0.62)
                * (0.55 + arcTex.r * 1.40 + leadCrest * 0.95) * mask * gainBoost;
        em += mix(SIRIUS_CORONA_CYAN, SIRIUS_SOLAR_WHITE, edgeCorePeak * 0.32) * (bladeGlow * 0.38 * gainBoost);
        fragColor = vec4(celestialRollOff(em), 0.0);
    }
}
