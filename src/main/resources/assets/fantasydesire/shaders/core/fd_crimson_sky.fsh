#version 150
uniform sampler2D DepthSampler;
uniform sampler2D VoidBloodFlow;
uniform mat4 InvViewProj;
uniform vec2 DepthUvScale;
uniform float TimeSeconds;
uniform float SkyStrength; // 玩家位于庭院影响范围内时的天空盒与血雾融合强度，0-1
uniform float Charge;
uniform float FinaleAge;   // 游戏 tick，-1 为捕猎，0-40 为终幕
uniform vec3 MoonDir;      // 血红新月方向（世界空间单位向量）

in vec2 texCoord0;
out vec4 fragColor;

const float TAU = 6.28318530718;

vec2 hash22(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yzx + 33.33);
    return fract((q.xx + q.yz) * q.zy);
}

mat2 rot2(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, -s, s, c);
}

vec3 reconstruct(vec2 uv, float depth) {
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return p.xyz / (abs(p.w) < 0.000001 ? 0.000001 : p.w);
}

// 锐利三芒/三角星距离场（3 条 120° 尖芒，呈现暗淡猩红三角星与柔和星晕）
vec2 triangleStarLayer(vec2 p, float scale, float time, float seedOff) {
    vec2 g = p * scale;
    vec2 cell = floor(g);
    vec2 f = fract(g) - 0.5;
    vec2 best = vec2(0.0); // x = 星体核心, y = 柔和星晕

    for (int oy = -1; oy <= 1; oy++) {
        for (int ox = -1; ox <= 1; ox++) {
            vec2 id = cell + vec2(float(ox), float(oy));
            vec2 h1 = hash22(id + seedOff);
            if (h1.x < 0.54) continue; // 稀疏错落，确保整片天穹均匀点缀暗淡红色三角星
            vec2 h2 = hash22(id + seedOff + 37.13);
            vec2 pos = vec2(float(ox), float(oy)) + (h2 - 0.5) * 0.72;
            vec2 q = f - pos;
            float r = length(q);
            if (r > 0.38) continue;

            float rotAng = h1.y * TAU + time * 0.04 * (h2.x - 0.5);
            vec2 rq = rot2(rotAng) * q;
            // 三重对称折叠（120° = 2π/3）构造极锐三芒凹三角星！
            float ang = atan(rq.y, rq.x);
            float sector = mod(ang + 1.04719755, 2.0943951) - 1.04719755;
            vec2 triP = vec2(cos(sector), abs(sin(sector))) * r;

            float sz = mix(0.042, 0.098, pow(h2.y, 1.6));
            float armDist = triP.y / max(0.14, 1.0 - triP.x / sz);
            float arm = smoothstep(sz * 0.34, sz * 0.04, armDist)
                      * smoothstep(sz * 1.18, sz * 0.10, triP.x)
                      * step(-sz * 0.16, triP.x);
            float core = smoothstep(sz * 0.36, sz * 0.05, r);
            float starShape = max(arm, core * 0.94);

            // 舒缓呼吸微闪（零高频频闪）
            float twinkle = 0.68 + 0.32 * sin(time * (1.1 + h2.x * 1.3) + h1.y * 41.0);
            float normR = clamp((h1.x - 0.54) / 0.46, 0.0, 1.0);
            float bright = mix(0.42, 1.12, pow(normR, 1.45)) * twinkle;
            // 柔和扩散辉光晕（配合 fd_crimson_bloom 呈现通透猩红星晕）
            float halo = exp(-r / (sz * 1.85)) * 0.72 * bright;

            best.x = max(best.x, starShape * bright);
            best.y += halo;
        }
    }
    return best;
}

void main() {
    float strength = clamp(SkyStrength, 0.0, 1.0);
    if (strength <= 0.002) discard;

    vec2 uv = texCoord0 * DepthUvScale;
    float depth = texture(DepthSampler, uv).r;

    // 重建世界射线方向（与视角旋转对齐，零极点畸变）
    vec4 farPt = InvViewProj * vec4(texCoord0 * 2.0 - 1.0, 1.0, 1.0);
    vec3 ray = normalize(farPt.xyz / (abs(farPt.w) < 0.000001 ? 0.000001 : farPt.w));

    float t = TimeSeconds;
    float gatherBoost = (FinaleAge >= 0.0 && FinaleAge < 20.0) ? smoothstep(0.0, 19.0, FinaleAge) : 0.0;
    float breath = 0.5 + 0.5 * sin(t * 2.1);

    // ------------------------------------------------------------------------
    // 1. 非天空像素（远处地形、山体、树木等）：四周血红迷雾平滑包裹，衔接天际线！
    // ------------------------------------------------------------------------
    if (depth < 0.99995) {
        vec3 worldRel = reconstruct(texCoord0, depth);
        float dist = length(worldRel);
        // 近战范围（< 9 格）完全通透，不遮挡花体与战斗视线；向外围渐浓形成四周血红迷雾
        float distFog = smoothstep(9.0, 46.0, dist);
        if (distFog <= 0.002) discard;
        // 高度越低、越贴近地平线，血雾越浓郁；向上渐稀
        float heightMask = 1.0 - smoothstep(4.0, 26.0, worldRel.y);
        float az = atan(ray.z, ray.x) / TAU + 0.5;
        float mistTex = texture(VoidBloodFlow, vec2(az * 3.0 - t * 0.012, ray.y * 1.8 + t * 0.008)).b;
        float mistTex2 = texture(VoidBloodFlow, vec2(az * 5.5 + t * 0.009, ray.y * 2.6 - t * 0.006)).g;
        float mistDensity = distFog * mix(0.55, 1.0, heightMask) * (0.68 + 0.32 * mistTex) * strength;
        float fogAlpha = clamp(mistDensity * (0.72 + 0.14 * gatherBoost), 0.0, 0.86);
        if (fogAlpha <= 0.002) discard;

        vec3 fogDeep = vec3(0.075, 0.004, 0.012);
        vec3 fogMid  = vec3(0.280, 0.014, 0.032);
        vec3 fogCol = mix(fogDeep, fogMid, clamp(mistTex2 * 0.7 + distFog * 0.45 + 0.15 * gatherBoost, 0.0, 1.0));
        fogCol *= 0.88 + 0.16 * breath;
        fragColor = vec4(fogCol * fogAlpha, fogAlpha);
        return;
    }

    // ------------------------------------------------------------------------
    // 2. 天空盒像素：黑红流动能量星云 + 暗淡红色三角星 + 辉光血红新月 + 四周血红迷雾
    // ------------------------------------------------------------------------
    float skyEl = ray.y;
    float az = atan(ray.z, ray.x) / TAU + 0.5;

    // 上半球保角球极投影（天顶完全无极点收敛拉丝！）
    vec2 domeP = ray.xz / (1.0 + max(skyEl, -0.35));

    // A. 黑色与暗红色能量流动星云（双层旋度域扭曲，缓慢壮阔流动）
    vec2 warp1 = (texture(VoidBloodFlow, domeP * 0.24 + vec2(t * 0.010, -t * 0.007)).rg - 0.5) * 0.38;
    vec2 warp2 = (texture(VoidBloodFlow, rot2(0.75) * (domeP * 0.42) - vec2(t * 0.014, t * 0.009)).rg - 0.5) * 0.22;
    vec4 nebA = texture(VoidBloodFlow, domeP * 0.34 + warp1 + vec2(t * 0.006, t * 0.004));
    vec4 nebB = texture(VoidBloodFlow, rot2(-0.55) * (domeP * 0.62) + warp2 - vec2(t * 0.009, -t * 0.006));

    // 斜贯天穹的暗红星云主带
    float bandAxis = dot(ray, normalize(vec3(0.55, 0.62, -0.56)));
    float galacticBand = exp(-pow(bandAxis / 0.46, 2.0));
    float cloudDensity = clamp(nebA.b * 0.62 + nebB.b * 0.38, 0.0, 1.0);
    float energyFlow = smoothstep(0.26, 0.82, max(nebA.r * 0.85, nebB.r * 0.72));
    float subFlow = clamp(nebA.g * 0.55 + nebB.g * 0.45, 0.0, 1.0);

    // 宇宙深黑基底 (#020002) + 流动暗红能量星云（深邃黑底与暗红流动气带层次清晰）
    vec3 skyCol = vec3(0.008, 0.000, 0.008);
    vec3 nebDark = vec3(0.165, 0.005, 0.020);
    vec3 nebCrimson = vec3(0.440, 0.014, 0.046);
    float nebMask = smoothstep(0.20, 0.80, cloudDensity * (0.62 + 0.65 * galacticBand));
    skyCol += nebDark * nebMask * (0.85 + 0.40 * subFlow);
    skyCol += nebCrimson * (energyFlow * (0.48 + 0.52 * galacticBand) + subFlow * 0.24 * galacticBand)
            * (0.85 + 0.20 * breath + 0.40 * gatherBoost + 0.18 * Charge);

    // B. 血红新月（正交切平面精确圆弧，零畸变，自带月晕 + 触发 Bloom 辉光！）
    vec3 mDir = normalize(MoonDir);
    vec3 mRight = normalize(cross(vec3(0.0, 1.0, 0.0), mDir));
    vec3 mUp = normalize(cross(mDir, mRight));
    float mCos = dot(ray, mDir);
    float moonDiskMask = 0.0;
    vec3 moonEmission = vec3(0.0);

    if (mCos > 0.35) {
        vec2 mp = vec2(dot(ray, mRight), dot(ray, mUp)) / max(mCos, 0.35);
        float rOuter = 0.142;
        float rOcc = 0.136;
        // 纤锐哥特血红新月偏移：弯弧细锐如镰，两角修长
        vec2 occOffset = vec2(0.042, 0.026);
        float dOuter = length(mp);
        float dOcc = length(mp - occOffset);

        float outerIn = 1.0 - smoothstep(rOuter - 0.0032, rOuter + 0.0032, dOuter);
        float occOut = smoothstep(rOcc - 0.0038, rOcc + 0.0038, dOcc);
        float crescent = outerIn * occOut;
        moonDiskMask = outerIn;

        float moonTex = texture(VoidBloodFlow, mp * 3.8 + vec2(0.2, 0.1)).b;
        float rimEdge = smoothstep(rOuter - 0.026, rOuter - 0.002, dOuter) * crescent;

        // 血红新月本体：高饱和血红（>0.9 自动触发 fd_crimson_bloom 真实宽域辉光！）
        vec3 moonBody = mix(vec3(0.92, 0.025, 0.068), vec3(1.24, 0.070, 0.118), 0.45 + 0.55 * moonTex);
        moonBody += vec3(1.0, 0.56, 0.48) * rimEdge * 0.48;
        float eclipseRim = exp(-pow((dOuter - rOuter) / 0.0055, 2.0)) * (1.0 - occOut) * 0.20;

        float crescentGlowDist = max(dOuter - rOuter, rOcc - dOcc);
        float tightHalo = exp(-max(0.0, crescentGlowDist) / 0.038) * smoothstep(rOuter * 2.8, rOuter * 0.4, dOuter);
        float wideAura = exp(-dOuter / 0.34) * (0.45 + 0.12 * breath);
        float litSide = clamp(0.55 - dot(normalize(mp + vec2(0.0001)), normalize(occOffset)) * 0.45, 0.25, 1.0);

        moonEmission = moonBody * crescent * (1.08 + 0.24 * gatherBoost)
                     + vec3(0.96, 0.032, 0.092) * (tightHalo * 0.72 * litSide + eclipseRim)
                     + vec3(0.44, 0.010, 0.034) * wideAura * litSide;
    }

    // C. 暗淡的红色三角星（三层尺度保角球极三芒星 + 柔和红晕，避开月盘本体）
    float starSkyMask = smoothstep(0.01, 0.24, skyEl) * (1.0 - moonDiskMask * 0.96);
    if (starSkyMask > 0.005) {
        vec2 s1 = triangleStarLayer(domeP, 6.2, t, 11.3);
        vec2 s2 = triangleStarLayer(rot2(0.58) * domeP, 11.5, t, 47.9);
        vec2 s3 = triangleStarLayer(rot2(-0.92) * domeP, 18.0, t, 91.7);
        float starCore = max(max(s1.x, s2.x * 0.85), s3.x * 0.62);
        float starHalo = s1.y * 0.95 + s2.y * 0.65 + s3.y * 0.38;
        vec3 starCol = vec3(0.88, 0.038, 0.082) * starCore
                     + vec3(1.0, 0.42, 0.38) * pow(starCore, 2.4) * 0.42
                     + vec3(0.54, 0.014, 0.042) * starHalo;
        skyCol += starCol * starSkyMask * (0.95 + 0.25 * gatherBoost);
    }

    // 暗月圆盘压暗其背后星云，再叠加血红新月本体与辉光
    skyCol = mix(skyCol, vec3(0.008, 0.000, 0.008), moonDiskMask * 0.90);
    skyCol += moonEmission;

    // D. 四周血红地平线迷雾（环绕 360° 与远景地形迷雾浑然一体）
    float horizonMistA = texture(VoidBloodFlow, vec2(az * 3.0 - t * 0.012, skyEl * 1.8 + t * 0.008)).b;
    float horizonMistB = texture(VoidBloodFlow, vec2(az * 5.2 + t * 0.009, skyEl * 2.5 - t * 0.005)).g;
    float horizonBand = 1.0 - smoothstep(-0.08, 0.34 + (horizonMistA - 0.5) * 0.14, skyEl);
    float lowerGlow = 1.0 - smoothstep(-0.18, 0.14, skyEl);
    vec3 mistDeep = vec3(0.095, 0.004, 0.014);
    vec3 mistRed  = vec3(0.340, 0.014, 0.036);
    vec3 horizonCol = mix(mistDeep, mistRed, clamp(lowerGlow * 0.65 + horizonMistB * 0.45 + 0.18 * gatherBoost, 0.0, 1.0));
    horizonCol *= 0.88 + 0.16 * breath;

    skyCol = mix(skyCol, horizonCol, clamp(horizonBand * (0.78 + 0.16 * horizonMistA), 0.0, 0.92));

    fragColor = vec4(skyCol * strength, strength);
}
