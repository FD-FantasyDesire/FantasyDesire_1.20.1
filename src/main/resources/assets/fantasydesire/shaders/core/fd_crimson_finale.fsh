#version 150
uniform sampler2D SceneSampler; // AFTER_LEVEL 独立颜色快照（ShaderLab 中为 HDR 累积目标）
uniform float FinaleAge;        // 游戏 tick：-1 捕猎，0-19t 蓄极，20-40t 破界爆发与归零。
uniform float Strength;         // 距离衰减 0-1；多庭院取最强一次。
uniform vec2 Focus;             // 中心花冠屏幕 UV，左下为零。
uniform vec2 ScreenSize;
uniform float ShockRadius;      // 冻结中心花伤害域投影到屏幕的半径（按屏高计）。
uniform float DistortionStrength;
uniform float BloomStrength;    // ShaderLab 预览启用 1.0，Forge 由独立 fd_crimson_bloom 渲染时设 0.0。

out vec4 fragColor;

float luminance(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

// 仅提取高饱和猩红自发光，供 ShaderLab 单 pass 预览真实 Bloom 辉光（不污染天空与石砖）。
vec3 crimsonGlowSample(vec2 uv, vec2 pixel) {
    vec3 c = texture(SceneSampler, clamp(uv, pixel, vec2(1.0) - pixel)).rgb;
    float redExcess = max(0.0, c.r - max(c.g, c.b) * 0.72);
    float mask = smoothstep(0.26, 0.85, redExcess);
    return vec3(c.r, c.g * 0.72, c.b * 0.78) * mask;
}

vec3 computePreviewBloom(vec2 uv, vec2 pixel, vec2 aspect) {
    if (BloomStrength <= 0.001) return vec3(0.0);
    vec3 acc = vec3(0.0);
    float wSum = 0.0;
    // 双环 16 采样宽域丝滑猩红辉光（近环聚光 + 远环柔晕）
    const float RAD1 = 4.5;
    const float RAD2 = 11.5;
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.78539816 + 0.19635;
        vec2 d = vec2(cos(a), sin(a)) * pixel;
        acc += crimsonGlowSample(uv + d * RAD1, pixel) * 1.0;
        acc += crimsonGlowSample(uv + d * RAD2, pixel) * 0.55;
        wSum += 1.55;
    }
    vec3 glow = (acc / wSum) * BloomStrength * 0.92;
    return glow / (vec3(1.0) + glow * 0.45);
}

void main() {
    vec2 size = max(ScreenSize, vec2(1.0));
    vec2 uv = gl_FragCoord.xy / size;
    vec2 pixel = 1.0 / size;
    vec2 aspect = vec2(size.x / size.y, 1.0);
    vec4 original = texture(SceneSampler, uv);
    vec3 bloomAdd = computePreviewBloom(uv, pixel, aspect);

    // 非终幕或第 38.5t 后：仅保留可选预览 Bloom，彻底归零终幕畸变
    if (FinaleAge < 0.0 || FinaleAge >= 38.5 || Strength <= 0.001) {
        fragColor = vec4(original.rgb + bloomAdd, original.a);
        return;
    }

    vec2 p = (uv - Focus) * aspect;
    float dist = length(p);
    vec2 dir = p / max(dist, 0.0001);

    // ------------------------------------------------------------------------
    // Act 4 蓄极期（FinaleAge 0-19.99t）：克制引力透镜 + 极浅远角暗红张力
    // ------------------------------------------------------------------------
    if (FinaleAge < 20.0) {
        float gather = smoothstep(0.0, 19.5, FinaleAge);
        float pinch = smoothstep(15.0, 19.9, FinaleAge);
        float lensZone = exp(-pow(dist / 0.22, 2.0));
        float pull = (0.010 * gather + 0.015 * pinch) * lensZone * Strength * DistortionStrength;
        vec2 sampleUv = clamp(uv + (dir / aspect) * pull, pixel, vec2(1.0) - pixel);
        vec3 col = texture(SceneSampler, sampleUv).rgb + bloomAdd;

        float outerCorner = smoothstep(0.54, 1.18, dist);
        col *= 1.0 - outerCorner * (0.14 * gather * Strength);
        col += vec3(0.16, 0.004, 0.018) * outerCorner * (0.24 * gather * Strength);
        fragColor = vec4(col, original.a);
        return;
    }

    // ------------------------------------------------------------------------
    // Act 5 破界爆发（FinaleAge 20.0-38.5t）：
    // 纯净光学空间撕裂折射 + RGB 色散 + 高梯度轮廓反影闪光！
    // 彻底移除旧版波浪 9 瓣屏幕红圈（杜绝爆炸瞬间诡异的八瓣贴片图案）与全屏死黑！
    // ------------------------------------------------------------------------
    float tick = FinaleAge - 20.0;
    float travel = smoothstep(0.0, 13.5, tick);
    float maxR = max(0.22, ShockRadius) * 1.30;
    float front = mix(0.03, maxR, travel);
    float width = max(0.045, maxR * 0.16);
    float band = (dist - front) / width;

    // 1. 纯净平滑径向空间折射波（只弯曲已有场景像素，不在屏幕上画任何波浪花瓣圈！）
    float ringEnvelope = exp(-band * band * 2.2);
    float waveLife = smoothstep(0.0, 0.8, tick + 0.35) * (1.0 - smoothstep(9.0, 17.5, tick));
    float refractAmt = (-band * ringEnvelope) * width * 0.34 * waveLife * Strength * DistortionStrength;
    vec2 refractedUv = clamp(uv - (dir / aspect) * refractAmt, pixel, vec2(1.0) - pixel);

    // 2. 高梯度轮廓检测（仅增强 3D 爆炸球与景物边缘，暗背景零压黑）
    vec3 cCenter = texture(SceneSampler, refractedUv).rgb;
    vec3 cRight  = texture(SceneSampler, clamp(refractedUv + vec2(pixel.x * 1.5, 0.0), pixel, vec2(1.0) - pixel)).rgb;
    vec3 cLeft   = texture(SceneSampler, clamp(refractedUv - vec2(pixel.x * 1.5, 0.0), pixel, vec2(1.0) - pixel)).rgb;
    vec3 cUp     = texture(SceneSampler, clamp(refractedUv + vec2(0.0, pixel.y * 1.5), pixel, vec2(1.0) - pixel)).rgb;
    vec3 cDown   = texture(SceneSampler, clamp(refractedUv - vec2(0.0, pixel.y * 1.5), pixel, vec2(1.0) - pixel)).rgb;
    float grad = abs(luminance(cRight) - luminance(cLeft)) + abs(luminance(cUp) - luminance(cDown));
    float silhouetteMask = smoothstep(0.06, 0.24, grad);

    // 3. 环带 + 轮廓 RGB 空间撕裂色散
    float chromaLife = smoothstep(0.0, 0.6, tick + 0.3) * (1.0 - smoothstep(6.5, 14.5, tick));
    float chromaMask = clamp(ringEnvelope * 1.0 + silhouetteMask * 0.40 * exp(-tick * 0.28), 0.0, 1.0);
    float split = (0.009 * ringEnvelope + 0.0035 * silhouetteMask) * chromaLife * Strength * DistortionStrength;
    vec2 splitVec = (dir / aspect) * split;
    float rCh = texture(SceneSampler, clamp(refractedUv + splitVec * 1.45, pixel, vec2(1.0) - pixel)).r;
    float gCh = cCenter.g;
    float bCh = texture(SceneSampler, clamp(refractedUv - splitVec * 1.15, pixel, vec2(1.0) - pixel)).b;
    vec3 col = mix(cCenter, vec3(rCh, gCh, bCh), chromaMask);

    // 4. 克制的局部轮廓反影红闪 + 爆发期增强 Bloom 辉光（绝不画 2D 贴片环）
    float strikeLife = smoothstep(0.0, 0.4, tick + 0.3) * (1.0 - smoothstep(2.4, 6.8, tick));
    col += vec3(1.000, 0.024, 0.085) * silhouetteMask * strikeLife * (0.32 + 0.45 * ringEnvelope) * Strength;
    col += bloomAdd * (1.0 + 0.45 * strikeLife * Strength);

    float finalFade = 1.0 - smoothstep(14.5, 18.2, tick);
    vec3 finalRgb = mix(original.rgb + bloomAdd, col, finalFade);
    fragColor = vec4(finalRgb, original.a);
}
