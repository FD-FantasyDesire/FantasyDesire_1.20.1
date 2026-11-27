#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraPosition;
uniform vec3 Center;         // 实体脚底中心（相机相对坐标，ShaderLab 为世界坐标）
uniform vec2 EntitySize;     // (实体宽度 bbWidth, 实体高度 bbHeight)
uniform float EffectTime;    // 秒
uniform float EffectSeed;    // 0~1
uniform float VoidStrength;  // sqrt(层数 / 50)，0~1
uniform float EchoStrength;  // 记账伤害 / (记账伤害 + 120)，0~1

out vec2 vUv;
out vec4 vMeta;              // r=layerTag, g=heightFrac, b=seedIndex, a=intensityWeight
out vec3 vWorldPos;
out vec3 vWorldNormal;
out float vHeightFrac;
out float vSparkLife;
out float vPower;

float snHash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    return fract(p * (p + p));
}

void main() {
    float layer = Color.r;
    float hFrac = Color.g;
    float pSeed = Color.b;

    float power = clamp(max(VoidStrength, EchoStrength * 0.85), 0.0, 1.0);
    float stacksNorm = clamp(VoidStrength * VoidStrength, 0.0, 1.0);

    // 尺寸适配：兼容僵尸、苦力怕、末影人及大型 Boss，同时保持紧凑不挡近战视野
    float wBase = max(EntitySize.x, 0.45);
    float hBase = max(EntitySize.y, 0.60);
    // 随层数平滑提升火焰包裹半径与头顶窜升高度（10层轻盈缠绕 -> 50层高耸燃烧如参考图）
    float widthMult = mix(0.92, 1.18, clamp(power * 0.65 + stacksNorm * 0.35, 0.0, 1.0));
    float heightMult = mix(0.76, 1.06, clamp(power * 0.50 + stacksNorm * 0.50, 0.0, 1.0));

    // 每实体稳定随机初始相位旋转
    float yaw = EffectSeed * 6.2831853;
    float cy = cos(yaw), sy = sin(yaw);
    vec3 p = Position;
    vec3 n = length(Normal) > 1.0e-5 ? normalize(Normal) : vec3(0.0, 1.0, 0.0);
    p.xz = vec2(p.x * cy - p.z * sy, p.x * sy + p.z * cy);
    n.xz = vec2(n.x * cy - n.z * sy, n.x * sy + n.z * cy);

    float sparkLife = 1.0;

    if (layer > 0.88) {
        // ------------------------------------------------------------------
        // 细碎上升火星微粒（循环飘起、微幅螺旋摆动并自然淡入淡出）
        // ------------------------------------------------------------------
        float h1 = snHash11(pSeed * 47.3 + EffectSeed * 19.0);
        float h2 = snHash11(pSeed * 83.1 + EffectSeed * 31.0);
        float speed = mix(0.45, 0.92, h1) * mix(0.75, 1.25, stacksNorm);
        float age = fract(EffectTime * speed + pSeed * 3.7 + h2);
        sparkLife = smoothstep(0.0, 0.14, age) * (1.0 - smoothstep(0.55, 1.0, age));

        // 沿火焰外廓自然飘升并略微向外扩散
        float swirl = age * 4.5 + pSeed * 18.0;
        vec3 drift = vec3(
            sin(swirl) * 0.12 * age * wBase,
            (age * 0.88 - 0.18) * hBase * heightMult,
            cos(swirl * 0.85) * 0.12 * age * wBase
        );
        // 火星本体尺寸随层数略微放大
        float sparkScale = mix(0.75, 1.25, stacksNorm) * (1.0 - 0.45 * age);
        // p 围绕自身局部位置微小缩放（直接以位置缩放半径并叠加漂移）
        vec3 scaled = vec3(p.x * wBase * widthMult * (1.0 + 0.22 * age),
                           p.y * hBase * heightMult,
                           p.z * wBase * widthMult * (1.0 + 0.22 * age));
        p = scaled + drift * sparkScale;
    } else {
        // ------------------------------------------------------------------
        // 内外双层焰幕 + 立体弯曲升腾火羽帘（底部内收 + 上段舒展摇曳，呈现自然「下收上张」火炬包裹势）
        // ------------------------------------------------------------------
        // 底部 hFrac < 0.32 区域水平 XZ 半径向实体中心平滑内收，彻底消除 45° 俯视脚底圆筒感
        // （仅作用于身躯焰幕与身侧火羽 layer < 0.65，头肩火冠 layer > 0.65 保持高耸张力）
        float bottomPinch = layer < 0.65 ? mix(0.60, 1.0, smoothstep(0.0, 0.32, hFrac)) : 1.0;
        // 中上段轻微向外舒展，强化下窄上张的火炬升腾势态
        float upperFlare = layer < 0.65 ? mix(1.0, 1.08, smoothstep(0.32, 0.72, hFrac)) : 1.0;
        float radialScale = wBase * widthMult * bottomPinch * upperFlare;

        float swayAmp = (0.015 + 0.105 * hFrac * hFrac) * wBase * (0.75 + 0.45 * stacksNorm);
        float swayFreq = mix(3.4, 5.8, stacksNorm);
        float phase = EffectTime * swayFreq - hFrac * 4.2 + pSeed * 13.7 + EffectSeed * 19.0;
        vec3 sway = vec3(
            sin(phase) * swayAmp,
            sin(phase * 1.35 + 1.1) * 0.03 * hBase * hFrac,
            cos(phase * 0.88 + 0.7) * swayAmp
        );

        // 头顶主火羽（layer > 0.65）随满层优雅窜高，与身体比例和谐
        float extraCrown = layer > 0.65 ? mix(0.84, 1.06, stacksNorm) : 1.0;
        p = vec3(
            p.x * radialScale,
            p.y * hBase * heightMult * extraCrown,
            p.z * radialScale
        ) + sway;
    }

    vec3 worldPos = Center + p;
    gl_Position = ProjMat * ModelViewMat * vec4(worldPos, 1.0);
    vUv = UV0;
    vMeta = Color;
    vWorldPos = worldPos;
    vWorldNormal = normalize(n);
    vHeightFrac = hFrac;
    vSparkLife = sparkLife;
    vPower = power;
}
