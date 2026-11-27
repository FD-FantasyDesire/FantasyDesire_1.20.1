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
            // 中心视界吸光暗核球（单面裁剪减半片元开销）
            if (vCamOutside > 0.5 ? !gl_FrontFacing : gl_FrontFacing) discard;
            float darkAlpha = (0.72 + 0.20 * Charge) * Strength;
            float polarSplit = smoothstep(-0.25, 0.25, N.x * cos(TimeSeconds * 1.5) + N.z * sin(TimeSeconds * 1.5));
            vec3 rimCol = mix(ORION_PULSE_MAGENTA, SIRIUS_CORONA_CYAN, polarSplit);
            vec3 em = rimCol * (pow(1.0 - absNdotV, 3.2) * (1.35 + 0.85 * Charge) * Strength);
            fragColor = composePremultiplied(ORION_VOID_DARK, darkAlpha, em);
            return;
        }

        if (role < 0.44) {
            // 双生互绕伴星核
            bool isOrionTwin = role > 0.30;
            float tipHot = vColor.b;
            float fresnel = pow(1.0 - absNdotV, 2.2);
            vec3 col = isOrionTwin
                ? orionGravityRamp(0.58 + tipHot * 0.65 + fresnel * 0.35)
                : siriusCoronaRamp(0.60 + tipHot * 0.68 + fresnel * 0.35);
            col += SIRIUS_SOLAR_WHITE * (pow(tipHot, 2.5) * 0.45);
            fragColor = composePremultiplied(col, 0.88 * Strength, col * (0.35 * Strength));
            return;
        }

        if (role < 0.75) {
            // ±32° 双星共轨旋臂环带（恒定流速防 Charge 跳变）
            bool isOrionRing = role > 0.58;
            float flowDir = isOrionRing ? -1.0 : 1.0;
            vec4 corona = texture(CoronaSampler, vec2(vUV.x * 2.0 + flowDir * TimeSeconds * 0.48, clamp(vUV.y, 0.02, 0.98)));
            float mask = sin(clamp(vUV.y, 0.0, 1.0) * TWIN_PI) * mix(0.55, 1.0, corona.a);
            if (mask < 0.005) discard;

            float gain = (0.48 + 0.72 * Charge) * Strength * mask;
            if (isOrionRing) {
                float darkMoat = smoothstep(0.52, 0.12, vUV.y) * mask * 0.38 * Strength;
                vec3 em = orionGravityRamp(0.36 + corona.b * 0.95 + Charge * 0.25) * (0.40 + corona.b * 1.25) * gain;
                fragColor = composePremultiplied(ORION_VOID_DARK, darkMoat, em);
            } else {
                vec3 em = siriusCoronaRamp(0.40 + corona.r * 0.95 + Charge * 0.25) * (0.42 + corona.r * 1.30) * gain;
                fragColor = vec4(celestialRollOff(em), 0.0);
            }
            return;
        }

        if (role < 0.90) {
            // 6 枚立体八面众星星钻（slot=0,2,4 天狼亮青 3 颗；slot=1,3,5 猎户电品红 3 颗）
            int slot = clamp(int(floor(vColor.g * 6.0)), 0, 5);
            bool isOrionStar = ((slot % 2) == 1);
            float lit = vPhaseData;
            float tip = vColor.b;
            float fresnel = pow(1.0 - absNdotV, 2.2);

            vec3 dormantBase = isOrionStar ? ORION_HORIZON_SHADOW : SIRIUS_ABYSS_BLUE;
            vec3 dormantRim  = (isOrionStar ? ORION_DEEP_CRIMSON : SIRIUS_ION_BLUE) * (fresnel * 0.55);
            vec3 activeCol   = isOrionStar
                ? orionGravityRamp(0.56 + tip * 0.65 + fresnel * 0.35)
                : siriusCoronaRamp(0.58 + tip * 0.68 + fresnel * 0.35);
            activeCol += SIRIUS_SOLAR_WHITE * pow(tip, 2.2) * 0.55;

            float alpha = mix(0.70, 0.92, lit) * Strength;
            vec3 basePart = mix(dormantBase, activeCol * 0.65, lit);
            vec3 emPart = mix(dormantRim, activeCol * 0.68, lit) * Strength;
            fragColor = composePremultiplied(basePart, alpha, emPart);
            return;
        }

        // 6 枚众星点亮时的正交夫琅禾费星针翼（平滑三次方边界羽化，零圆形裁剪边）
        int slot = clamp(int(floor(vColor.g * 6.0)), 0, 5);
        bool isOrionStar = ((slot % 2) == 1);
        vec2 pWing = vUV * 2.0 - 1.0;
        float wingPad = pow(clamp(1.0 - dot(pWing, pWing), 0.0, 1.0), 2.4);
        if (wingPad <= 0.002) discard;
        vec4 starTex = texture(StarSampler, clamp(vUV, vec2(0.01), vec2(0.99)));
        vec3 spikeTint = isOrionStar ? ORION_PULSE_MAGENTA : SIRIUS_CORONA_CYAN;
        vec3 em = (spikeTint * (starTex.r * 1.35) + SIRIUS_SOLAR_WHITE * (starTex.b * 0.95)) * (wingPad * vPhaseData * Strength * 0.92);
        if (max(em.r, max(em.g, em.b)) < 0.002) discard;
        fragColor = vec4(celestialRollOff(em), 0.0);
        return;
    }

    // =========================================================================
    // SubMode 1: CLASH 对冲交锋 —— 两束三维立体新月剑气相向碰撞！
    // =========================================================================
    if (vSubMode == 1) {
        if (vColor.r >= 0.88) {
            // 两弯新月弓背切点碰撞处的精锐切线激波光缝（平滑径向羽化，消除任何边缘裁剪痕迹）
            vec2 pSeam = vUV * 2.0 - 1.0;
            float seamPad = pow(clamp(1.0 - dot(pSeam, pSeam), 0.0, 1.0), 2.6);
            if (seamPad <= 0.002) discard;
            vec4 starTex = texture(StarSampler, clamp(vUV, vec2(0.01), vec2(0.99)));
            float flashGain = vPhaseData * seamPad * Strength * 0.85;
            float spike = pow(starTex.r, 1.35);
            vec3 em = SIRIUS_SOLAR_WHITE * (spike * 1.35 + pow(starTex.b, 2.8) * 0.65)
                    + mix(SIRIUS_CORONA_CYAN, ORION_PULSE_MAGENTA, clamp(vUV.x, 0.0, 1.0)) * (spike * 0.68 + starTex.g * 0.50)
                    + CELESTIAL_CLASH_GOLD * (pow(starTex.b, 3.0) * 0.40);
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
        if (mask < 0.004) discard;

        // 碰撞瞬间月牙弓背中心（u ≈ 0.5, v -> 1.0）激发出白炽对冲激波高光！
        float centerContact = exp(-pow((vUV.x - 0.5) / 0.24, 2.0)) * smoothstep(0.65, 0.96, vUV.y);
        float clashFlash = exp(-max(0.0, age - 1.7) * 0.90) * smoothstep(0.2, 1.7, age);
        float leadCrest = smoothstep(0.68, 0.95, vUV.y);

        if (isOrion) {
            // 猎户新月剑气：内凹翼面带深暗吸光视界剪影衬底，外弧迸发电品红×深绯锐利月牙刃芒
            float darkWake = smoothstep(0.75, 0.14, vUV.y) * mask * 0.56 * Strength;
            float wave = arcTex.g;
            vec3 em = orionGravityRamp(0.38 + wave * 0.78 + leadCrest * 0.55)
                    * (0.45 + wave * 1.35 + leadCrest * 0.65) * mask * Strength;
            em += SIRIUS_SOLAR_WHITE * (centerContact * clashFlash * 1.15 * mask * Strength);
            fragColor = composePremultiplied(ORION_VOID_DARK, darkWake, em);
        } else {
            // 天狼新月剑气：高能亮青白日冕流线气浪 + 炽白月牙破空亮锋
            float wave = arcTex.r;
            vec3 em = siriusCoronaRamp(0.44 + wave * 0.82 + leadCrest * 0.58)
                    * (0.50 + wave * 1.40 + leadCrest * 0.72) * mask * Strength;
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

    // --- 阶段 1: 向心引力坍缩（Event Horizon Pinch, vPhaseData < 0.0） ---
    if (vPhaseData < 0.0) {
        float pinchT = clamp(vPhaseData + 1.0, 0.0, 1.0);

        if (role < 0.30) {
            if (vCamOutside > 0.5 ? !gl_FrontFacing : gl_FrontFacing) discard;
            float coreDark = smoothstep(0.08, 0.52, absNdotV) * (0.74 + 0.20 * pinchT) * Strength;
            float photonRim = pow(1.0 - absNdotV, 3.6) * (1.15 + 1.45 * pinchT);
            float polarity = smoothstep(-0.3, 0.3, normalize(vLocalDir + vec3(1e-5)).x);
            vec3 rimCol = mix(ORION_PULSE_MAGENTA, SIRIUS_CORONA_CYAN, polarity);
            vec3 em = (rimCol * photonRim + SIRIUS_SOLAR_WHITE * pow(1.0 - absNdotV, 6.0) * pinchT * 1.30) * gainBoost;
            fragColor = composePremultiplied(ORION_VOID_DARK * 0.5, coreDark, em);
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

    // Part 1: 三维封闭球壳菲涅尔星冕波（单面裁剪省 50% Overdraw！）
    if (role < 0.30) {
        if (vCamOutside > 0.5 ? !gl_FrontFacing : gl_FrontFacing) discard;
        float shellLife = 1.0 - smoothstep(0.52, 0.96, p);
        if (shellLife <= 0.003) discard;

        vec2 cUV = vec2(vUV.x * 2.0 + p * 0.28 + Seed * 0.11, clamp(abs(vUV.y * 2.0 - 1.0) * 0.85 + 0.08, 0.04, 0.96));
        vec4 corona = texture(CoronaSampler, cUV);
        float erode = pow(clamp((p - 0.24) / 0.72, 0.0, 1.0), 1.35);
        float spiralMask = smoothstep(erode - 0.18, erode + 0.08, corona.g);

        float fresnel = pow(1.0 - absNdotV, 2.75);
        float centerVoid = pow(absNdotV, 1.6) * (1.0 - smoothstep(0.0, 0.45, p)) * 0.30 * Strength;

        vec3 dirN = twinSafeNormalize(vLocalDir, vec3(0.0, 1.0, 0.0));
        float hemiMix = smoothstep(-0.42, 0.42, dirN.y * 0.65 + dirN.x * 0.55);
        vec3 shellTint = mix(
            orionGravityRamp(0.38 + corona.b * 0.75 + fresnel * 0.55),
            siriusCoronaRamp(0.38 + corona.r * 0.75 + fresnel * 0.55),
            hemiMix
        );

        float waveIntensity = (fresnel * (0.75 + 0.65 * (corona.r + corona.b)) + corona.b * 0.12) * spiralMask * shellLife;
        vec3 em = (shellTint * waveIntensity + SIRIUS_SOLAR_WHITE * (fresnel * burstFlash * 0.90)) * gainBoost * 0.88;
        if (centerVoid < 0.003 && max(em.r, max(em.g, em.b)) < 0.002) discard;
        fragColor = composePremultiplied(ORION_VOID_DARK, centerVoid, em);
        return;
    }

    // Part 2 & 3: +19° 三维倾斜赤道日冕冲击盘 & -26° 副交叉猎户引力激波环（仅 1 次 CoronaSampler 采样）
    if (role < 0.70) {
        bool isCrossOrion = role > 0.52;
        float ringEnd = isCrossOrion ? 0.95 : 1.00;
        float ringLife = 1.0 - smoothstep(ringEnd - 0.32, ringEnd, p);
        if (ringLife <= 0.003) discard;

        float spinShift = (isCrossOrion ? -0.45 : 0.38) * p;
        vec4 corona = texture(CoronaSampler, vec2(vUV.x * 2.0 + spinShift + Seed * 0.17, clamp(vUV.y, 0.01, 0.99)));

        float erode = pow(clamp((p - 0.30) / (ringEnd - 0.30), 0.0, 1.0), 1.32);
        float spiralKeep = smoothstep(erode - 0.15, erode + 0.06, corona.g * 0.78 + smoothstep(0.35, 0.85, vUV.y) * 0.26);
        float mask = smoothstep(0.02, 0.16, vUV.y) * corona.a * spiralKeep * ringLife;
        if (mask < 0.004) discard;

        if (!isCrossOrion) {
            float darkMoat = smoothstep(0.04, 0.18, vUV.y) * (1.0 - smoothstep(0.28, 0.62, vUV.y))
                           * (1.0 - smoothstep(0.25, 0.85, p)) * spiralKeep * 0.80 * Strength;
            float shockCrest = exp(-pow((vUV.y - 0.74) / 0.12, 2.0));
            vec3 em = siriusCoronaRamp(0.34 + corona.r * 0.72 + shockCrest * 0.62 + burstFlash * 0.25)
                    * (0.32 + corona.r * 1.15 + shockCrest * 1.25);
            em = mix(em, ORION_PULSE_MAGENTA * 1.08, smoothstep(0.48, 0.14, vUV.y) * 0.62);
            em += CELESTIAL_CLASH_GOLD * (corona.b * shockCrest * 0.38);
            em *= mask * gainBoost * 0.88;
            fragColor = composePremultiplied(ORION_VOID_DARK, darkMoat, em);
        } else {
            float shockCrest = exp(-pow((vUV.y - 0.74) / 0.13, 2.0));
            vec3 em = orionGravityRamp(0.38 + corona.b * 0.85 + shockCrest * 0.58)
                    * (0.38 + corona.b * 1.35 + shockCrest * 1.20) * mask * gainBoost * 0.92;
            if (max(em.r, max(em.g, em.b)) < 0.002) discard;
            fragColor = vec4(celestialRollOff(em), 0.0);
        }
        return;
    }

    // Part 4: 12 束三维放射状恒星日珥流光矛（仅 1 次 BladeArcSampler 采样）
    if (role < 0.90) {
        float raySeed = fract(vColor.g * 13.7 + Seed * 0.29);
        float rayEnd = 0.68 + 0.28 * raySeed;
        float rayLife = smoothstep(0.0, 0.06, p) * (1.0 - smoothstep(rayEnd - 0.26, rayEnd, p));
        if (rayLife <= 0.003) discard;

        vec4 arc = texture(BladeArcSampler, clamp(vUV, vec2(0.01), vec2(0.99)));
        float coreSpine = 1.0 - abs(vUV.y * 2.0 - 1.0);
        float mask = pow(clamp(coreSpine, 0.0, 1.0), 1.8) * sin(clamp(vUV.x, 0.0, 1.0) * TWIN_PI) * (0.45 + 0.55 * arc.b) * rayLife;
        if (mask < 0.004) discard;

        bool isOrionRay = fract(vColor.g * 9.0) > 0.5;
        vec3 rayCol = isOrionRay
            ? orionGravityRamp(0.48 + coreSpine * 0.78 + burstFlash * 0.30)
            : siriusCoronaRamp(0.52 + coreSpine * 0.82 + burstFlash * 0.30);
        vec3 em = (rayCol * (0.65 + arc.r * 0.85) + SIRIUS_SOLAR_WHITE * pow(coreSpine, 4.0) * 0.50) * mask * gainBoost;
        fragColor = vec4(celestialRollOff(em), 0.0);
        return;
    }

    // Part 5: FINALE 终幕专属 —— 交叉向外猛烈破空绽放的巨型三维双新月剑气波！（仅 1 次 BladeArcSampler 采样）
    float waveLife = 1.0 - smoothstep(0.55, 0.98, p);
    if (waveLife <= 0.003) discard;

    bool isOrionMacro = role > 0.945;
    vec4 arcTex = texture(BladeArcSampler, clamp(vUV, vec2(0.005), vec2(0.995)));
    float erode = pow(clamp((p - 0.28) / 0.68, 0.0, 1.0), 1.35);
    float keep = smoothstep(erode - 0.16, erode + 0.06, arcTex.b * 0.55 + vUV.y * 0.52);
    float mask = arcTex.a * keep * waveLife * vColor.a;
    if (mask < 0.004) discard;

    float leadCrest = smoothstep(0.68, 0.95, vUV.y);
    if (isOrionMacro) {
        float darkWake = smoothstep(0.72, 0.14, vUV.y) * mask * 0.52 * Strength;
        vec3 em = orionGravityRamp(0.42 + arcTex.g * 0.82 + leadCrest * 0.58)
                * (0.50 + arcTex.g * 1.35 + leadCrest * 0.85) * mask * gainBoost;
        fragColor = composePremultiplied(ORION_VOID_DARK, darkWake, em);
    } else {
        vec3 em = siriusCoronaRamp(0.48 + arcTex.r * 0.85 + leadCrest * 0.62)
                * (0.55 + arcTex.r * 1.40 + leadCrest * 0.95) * mask * gainBoost;
        fragColor = vec4(celestialRollOff(em), 0.0);
    }
}
