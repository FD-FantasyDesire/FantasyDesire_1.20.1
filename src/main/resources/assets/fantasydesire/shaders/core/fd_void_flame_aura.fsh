#version 150

// 无星之夜 SE「虚空强袭」全身环绕升腾虚空火焰包裹（v2 精修：防叠层过曝 + 正面清晰视野窗 + 参差真火焰轮廓）：
//   - 参照真实火焰包裹人体质感，与实体表面的虚空侵蚀纹理协同叠加
//   - 严格锁定主色调：深渊纯黑 + 虚空紫 (#7A00FF~#8000FF) + 洋红 (#FF38E8~#FF80FF) + 极少量冷白亮芯
//   - 正面实体中心自动减薄透出原皮与虚空侵蚀纹理（仅飘过数缕纤细火焰丝），两侧轮廓与头肩上方则高耸燃烧

uniform sampler2D FlameSampler;
uniform vec3 CameraPosition;
uniform vec3 Center;
uniform vec2 EntitySize;
uniform float EffectTime;
uniform float EffectSeed;
uniform float VoidStrength;
uniform float EchoStrength;
uniform vec4 EchoPulseAges;
uniform vec4 EchoPulses;

in vec2 vUv;
in vec4 vMeta;
in vec3 vWorldPos;
in vec3 vWorldNormal;
in float vHeightFrac;
in float vSparkLife;
in float vPower;

out vec4 fragColor;

const vec3 VOID_ABYSS      = vec3(0.015, 0.002, 0.038);
const vec3 VOID_DEEP_PURP  = vec3(0.280, 0.000, 0.680);
const vec3 VOID_PURPLE     = vec3(0.490, 0.000, 1.000); // #7D00FF
const vec3 VOID_MAGENTA    = vec3(1.000, 0.220, 0.910); // #FF38E8
const vec3 VOID_MAGENTA_HI = vec3(1.000, 0.480, 1.000); // #FF7AFF
const vec3 VOID_COLD_WHITE = vec3(0.950, 0.920, 1.000); // 极少量冷白亮芯

void main() {
    float power = vPower;
    if (power <= 0.001) {
        discard;
    }

    float layer = vMeta.r;
    float pSeed = vMeta.b;
    float weight = vMeta.a;
    float stacksNorm = clamp(VoidStrength * VoidStrength, 0.0, 1.0);
    float presence = smoothstep(0.0, 0.14, power);
    float midTier  = smoothstep(0.24, 0.72, stacksNorm);
    float maxTier  = smoothstep(0.84, 1.00, stacksNorm);

    float relY = (vWorldPos.y - Center.y) / max(EntitySize.y, 0.5);
    float echoPresence = smoothstep(0.0, 0.06, EchoStrength);
    float pulseWave = 0.0;
    for (int i = 0; i < 4; ++i) {
        float age = EchoPulseAges[i];
        float travel = -0.10 + age * 1.65;
        float wave = exp(-pow((relY - travel) * 3.4, 2.0));
        pulseWave += wave * EchoPulses[i] * (1.0 - smoothstep(0.75, 1.20, age));
    }
    pulseWave = min(pulseWave, 1.15) * echoPresence;

    // ------------------------------------------------------------------
    // 1. 外缘飘散上升的纤细虚空火星
    // ------------------------------------------------------------------
    if (layer > 0.88) {
        float sparkQuota = smoothstep(0.15, 0.90, power);
        if (pSeed > sparkQuota || vSparkLife <= 0.01) {
            discard;
        }
        vec2 d = (vUv - vec2(0.5)) * 2.0;
        float r2 = dot(d, d);
        if (r2 >= 1.0) discard;
        float glow = exp(-r2 * 5.2) * vSparkLife * presence;
        vec3 sCol = mix(VOID_PURPLE, VOID_MAGENTA, 0.45 + 0.55 * fract(pSeed * 7.3));
        sCol = mix(sCol, VOID_COLD_WHITE, smoothstep(0.65, 0.98, exp(-r2 * 9.0)) * 0.55);
        vec3 outS = sCol * glow * (0.95 + 0.40 * stacksNorm);
        if (max(outS.r, max(outS.g, outS.b)) < 0.003) discard;
        fragColor = vec4(outS, 0.0);
        return;
    }

    vec3 viewDir = normalize(CameraPosition - vWorldPos);
    vec3 nrm = normalize(vWorldNormal);
    float ndotv = abs(dot(nrm, viewDir));

    // ------------------------------------------------------------------
    // 2. 实体正面中心透视窗（复刻参考图：主体躯干/脸部始终清晰可读，火势集中于轮廓两侧与头肩上方！）
    // ------------------------------------------------------------------
    vec3 spinePt = vec3(Center.x, vWorldPos.y, Center.z);
    vec3 toCamFlat = CameraPosition - spinePt;
    toCamFlat.y = 0.0;
    vec3 camFwd = length(toCamFlat) > 1.0e-4 ? normalize(toCamFlat) : vec3(0.0, 0.0, 1.0);
    vec3 camRight = normalize(cross(vec3(0.0, 1.0, 0.0), camFwd));
    vec3 relFromSpine = vWorldPos - spinePt;
    float sideRatio = abs(dot(relFromSpine, camRight)) / max(EntitySize.x * 0.52, 0.25);
    float inFront = smoothstep(-0.06, 0.14, dot(relFromSpine, camFwd));
    // 身体高度范围内（relY < 0.96）打开正面清晰窗，头顶以上（relY > 0.96）自由合拢为高耸火冠
    float overBody = 1.0 - smoothstep(0.86, 1.06, relY);
    float centerMask = (1.0 - smoothstep(0.18, 0.88, sideRatio)) * inFront * overBody;

    // ------------------------------------------------------------------
    // 3. 双速旋度流体火焰纹理采样
    // ------------------------------------------------------------------
    float scrollSpeed = mix(0.68, 1.32, clamp(stacksNorm * 0.65 + EchoStrength * 0.35, 0.0, 1.0));
    float h = clamp(vHeightFrac, 0.0, 1.0);
    float uBase = vUv.x + pSeed * 1.37 + EffectSeed * 2.13;

    vec2 distortUv = vec2(uBase * 0.90, h * 0.78 - EffectTime * (scrollSpeed * 0.74));
    vec4 distSample = texture(FlameSampler, distortUv);
    vec2 flowWarp = (distSample.ba - 0.5) * vec2(0.18, 0.11) * (0.35 + 0.65 * h);

    vec2 uvMain = vec2(uBase, h * 0.98 - EffectTime * scrollSpeed) + flowWarp;
    vec2 uvSub  = vec2(uBase * 1.65 + 0.43, h * 1.56 - EffectTime * (scrollSpeed * 1.44)) - flowWarp * 0.85;

    vec4 fMain = texture(FlameSampler, uvMain);
    vec4 fSub  = texture(FlameSampler, uvSub);

    float fireBody  = clamp(fMain.r * 0.60 + fSub.r * 0.48, 0.0, 1.0);
    float fireCore  = clamp(fMain.g * 0.58 + fSub.g * 0.52, 0.0, 1.0);
    float fireBreak = clamp(fMain.a * 0.56 + fSub.b * 0.48, 0.0, 1.0);

    // 脚底向脚心柔和淡入（彻底消除俯视脚底硬圈），顶部自然撕裂收尖、正面仅保留飘逸细火丝
    float bottomFade = smoothstep(0.02, 0.22, h);
    float topFade = 1.0 - smoothstep(0.45, 0.98, h);
    float heightErode = pow(h, 1.25) * mix(0.74, 0.52, stacksNorm);

    float shapeEnv = bottomFade;
    if (layer < 0.40) {
        // 贴体焰幕：柔和羽化边缘，正面大幅减薄
        shapeEnv *= smoothstep(0.04, 0.34, ndotv) * 0.75;
    } else {
        // 立体弯曲火羽帘：两侧正弦羽化，掠射平滑隐去
        float sideFeather = pow(sin(clamp(vUv.x, 0.0, 1.0) * 3.14159265), 1.45);
        shapeEnv *= sideFeather * smoothstep(0.06, 0.38, ndotv);
    }

    // 叠层越高火舌越丰富；低层（10层）保留轻盈可辨的深紫侧缘火丝，正面中心抬高裁切阈值，只允许最纤细优雅的几缕焰丝舔过胸前！
    float stackCut = mix(0.49, 0.31, clamp(power * 0.55 + stacksNorm * 0.45, 0.0, 1.0));
    float frontCarve = centerMask * mix(0.32, 0.24, stacksNorm);
    float cut = stackCut + heightErode * 0.54 + frontCarve;

    float fireField = fireBody * 0.70 + fireBreak * 0.36;
    float flameAlpha = smoothstep(cut, cut + 0.30, fireField) * shapeEnv * (0.24 + 0.76 * topFade);

    // 顶部飘散纤细火缕
    float wisp = smoothstep(cut + 0.12, cut + 0.36, fireCore * 0.65 + fireBody * 0.42)
               * shapeEnv * smoothstep(0.18, 0.58, h) * (1.0 - smoothstep(0.70, 1.0, h)) * 0.55;

    // 正面中心额外柔化不透明度（保留几缕飘逸火丝，绝不挡脸或挡住虚空侵蚀纹理！）
    float frontVisibility = mix(1.0, mix(0.24, 0.36, stacksNorm), centerMask);
    float density = clamp(max(flameAlpha, wisp), 0.0, 1.0) * weight * presence * frontVisibility;

    if (density <= 0.004) {
        discard;
    }

    // ------------------------------------------------------------------
    // 5. 色彩与预乘透明度平衡（多层自然叠加呈浓郁紫+洋红火焰，绝不过曝发白！）
    // ------------------------------------------------------------------
    // 控制每层自发光增益并配合恰当预乘 alpha，使重叠火层互相柔和遮挡呈真实流体火，不再叠爆成白卵！
    float coreHeat = clamp(
        fireCore * (0.36 + 0.52 * midTier + 0.24 * EchoStrength) * (1.0 - 0.35 * h)
        + pulseWave * 0.46
        + maxTier * 0.08,
        0.0, 1.0
    );

    // 深渊纯黑火影底衬 + 预乘吸收（防止多层纯加色漂白，增强深邃虚空质感）
    float baseAlpha = clamp(density * mix(0.36, 0.58, clamp(stacksNorm * 0.6 + power * 0.4, 0.0, 1.0)), 0.0, 0.74);
    vec3 darkTint = mix(VOID_ABYSS, VOID_DEEP_PURP * 0.42, smoothstep(0.1, 0.72, density));

    // 主色梯度：外焰与火梢浓郁虚空紫 (#7A00FF) -> 翻卷中内焰炽亮洋红 (#FF38E8) -> 极少量冷白火芯丝
    vec3 flameCol = mix(VOID_DEEP_PURP, VOID_PURPLE, smoothstep(0.05, 0.52, density + coreHeat * 0.25));
    flameCol = mix(flameCol, VOID_MAGENTA, smoothstep(0.38, 0.82, coreHeat));
    flameCol = mix(flameCol, VOID_MAGENTA_HI, smoothstep(0.78, 0.97, coreHeat) * (0.35 + 0.42 * maxTier));

    // 仅在最炽热的火芯极细丝处点缀少量冷白（绝不大面积泛白）
    float coldSpot = smoothstep(0.84, 0.98, fireCore * smoothstep(0.30, 0.85, density))
                   * clamp(maxTier * 0.42 + midTier * 0.14 + pulseWave * 0.40, 0.0, 0.48)
                   * (1.0 - centerMask * 0.65);
    flameCol = mix(flameCol, VOID_COLD_WHITE, coldSpot);

    float breathe = 0.90 + 0.10 * sin(EffectTime * mix(5.5, 11.0, stacksNorm) - h * 5.0 + EffectSeed * 10.0);
    // 克制单层亮度，多层自然叠出丰富明暗层次
    float emitGain = mix(0.42, 0.68, clamp(power * 0.50 + stacksNorm * 0.50, 0.0, 1.0))
                   * breathe * (1.0 + pulseWave * 0.35);

    vec3 outRgb = darkTint * baseAlpha + flameCol * density * emitGain;
    // 软压限保护每层最大亮度不超过 0.92，确保 50 层满火依然保持浓郁深紫与洋红
    float peak = max(outRgb.r, max(outRgb.g, outRgb.b));
    if (peak > 0.92) {
        outRgb *= 0.92 / peak;
    }

    if (max(baseAlpha, max(outRgb.r, max(outRgb.g, outRgb.b))) < 0.002) {
        discard;
    }
    fragColor = vec4(outRgb, baseAlpha);
}
