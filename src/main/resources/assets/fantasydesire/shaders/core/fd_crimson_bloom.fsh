#version 150
uniform sampler2D SourceSampler;
uniform sampler2D BloomSampler;
uniform int Pass;         // 0=降采样提亮, 1=水平高斯模糊, 2=垂直高斯模糊, 3=叠加回写主目标
uniform vec2 TexelSize;   // 当前输入纹理单像素步长 (1/w, 1/h)
uniform float BloomGain;  // 辉光强度，默认 0.85

in vec2 texCoord0;
out vec4 fragColor;

// 仅提取猩红高能自发光部分，避免暗黑血墨/纯黑奇点核被糊灰。
vec3 extractCrimsonGlow(vec3 c) {
    float rBias = max(0.0, c.r - max(c.g, c.b) * 0.35);
    float energy = max(rBias, max(c.r, max(c.g, c.b)));
    float knee = smoothstep(0.24, 0.85, energy);
    vec3 glow = c * knee;
    // 保留纯正猩红辉光，微抑制绿蓝漂移防止泛粉
    glow.gb *= 0.88;
    return glow;
}

void main() {
    if (Pass == 0) {
        // 4-tap 双线性盒滤波降采样 + 软膝自发光提取
        vec2 o = TexelSize * 1.25;
        vec3 s = extractCrimsonGlow(texture(SourceSampler, texCoord0 + vec2(-o.x, -o.y)).rgb)
               + extractCrimsonGlow(texture(SourceSampler, texCoord0 + vec2( o.x, -o.y)).rgb)
               + extractCrimsonGlow(texture(SourceSampler, texCoord0 + vec2(-o.x,  o.y)).rgb)
               + extractCrimsonGlow(texture(SourceSampler, texCoord0 + vec2( o.x,  o.y)).rgb);
        fragColor = vec4(s * 0.25, 1.0);
        return;
    }

    if (Pass == 1 || Pass == 2) {
        // 13-tap 宽核分离高斯模糊（利用硬件线性采样，7 次采样覆盖 ±6 步宽光晕）
        vec2 dir = (Pass == 1) ? vec2(TexelSize.x, 0.0) : vec2(0.0, TexelSize.y);
        vec3 acc = texture(SourceSampler, texCoord0).rgb * 0.196482;
        acc += (texture(SourceSampler, texCoord0 + dir * 1.411765).rgb
              + texture(SourceSampler, texCoord0 - dir * 1.411765).rgb) * 0.296907;
        acc += (texture(SourceSampler, texCoord0 + dir * 3.294118).rgb
              + texture(SourceSampler, texCoord0 - dir * 3.294118).rgb) * 0.094470;
        acc += (texture(SourceSampler, texCoord0 + dir * 5.176471).rgb
              + texture(SourceSampler, texCoord0 - dir * 5.176471).rgb) * 0.010381;
        fragColor = vec4(acc, 1.0);
        return;
    }

    // Pass == 3: 锐利预乘前景 + 宽域猩红辉光回写主目标（ONE / ONE_MINUS_SRC_ALPHA, ZERO / ONE）
    vec4 sharp = texture(SourceSampler, texCoord0);
    vec3 bloom = texture(BloomSampler, texCoord0).rgb;
    // 柔和防过曝软滚降，让高强爆发既有辉煌红晕又不发白泛粉
    vec3 glow = bloom * BloomGain;
    glow = glow / (vec3(1.0) + glow * 0.42);
    vec3 finalRgb = sharp.rgb + glow;
    fragColor = vec4(finalRgb, clamp(sharp.a, 0.0, 1.0));
}
