#version 150
uniform sampler2D SourceSampler;
uniform sampler2D BloomSampler;
uniform int Pass;         // 0=4-tap降采样与全彩软膝提取, 1=水平13-tap高斯模糊, 2=垂直13-tap高斯模糊, 3=预乘锐利层+宽域真彩辉光回写主目标
uniform vec2 TexelSize;   // 当前输入纹理单像素步长 (1/w, 1/h)
uniform float BloomGain;  // 辉光增益
uniform float Threshold;  // 软膝高光提取起阈
uniform float Knee;       // 软膝过渡宽度
uniform float Saturation; // 辉光色纯度保持/微增强
uniform float RollOff;    // 防过曝色相保持软滚降系数
uniform float InkProtect; // 赛璐璐深色描边/暗核像素的辉光保护系数 (0=关闭通用模式, >0=保护深色描边不被泛白洗糊)

in vec2 texCoord0;
out vec4 fragColor;

// 色相无偏的全彩软膝高光提取：
// 严格以 max(r, max(g, b)) 驱动软膝，使绯红/群青/星芒紫与柠檬黄/翠绿在同等能量下获得一致真彩色辉光，同时跳过暗墨描边。
vec3 extractTrueColorGlow(vec3 c) {
    vec3 col = max(c, vec3(0.0));
    float peak = max(col.r, max(col.g, col.b));
    float soft = smoothstep(Threshold, Threshold + max(Knee, 0.04), peak);
    vec3 glow = col * soft;
    float gLuma = dot(glow, vec3(0.2126, 0.7152, 0.0722));
    glow = max(mix(vec3(gLuma), glow, clamp(Saturation, 0.5, 1.6)), vec3(0.0));
    return glow;
}

vec2 safeUv(vec2 uv) {
    vec2 pad = TexelSize * 0.5;
    return clamp(uv, pad, vec2(1.0) - pad);
}

void main() {
    if (Pass == 0) {
        // 4-tap 双线性盒滤波降采样 + 全彩软膝自发光提取
        vec2 o = TexelSize * 1.25;
        vec3 s = extractTrueColorGlow(texture(SourceSampler, safeUv(texCoord0 + vec2(-o.x, -o.y))).rgb)
               + extractTrueColorGlow(texture(SourceSampler, safeUv(texCoord0 + vec2( o.x, -o.y))).rgb)
               + extractTrueColorGlow(texture(SourceSampler, safeUv(texCoord0 + vec2(-o.x,  o.y))).rgb)
               + extractTrueColorGlow(texture(SourceSampler, safeUv(texCoord0 + vec2( o.x,  o.y))).rgb);
        fragColor = vec4(s * 0.25, 1.0);
        return;
    }

    if (Pass == 1 || Pass == 2) {
        // 13-tap 宽核分离高斯模糊（利用硬件线性采样，7 次采样覆盖 ±6 步宽光晕）
        vec2 dir = (Pass == 1) ? vec2(TexelSize.x, 0.0) : vec2(0.0, TexelSize.y);
        vec3 acc = texture(SourceSampler, safeUv(texCoord0)).rgb * 0.196482;
        acc += (texture(SourceSampler, safeUv(texCoord0 + dir * 1.411765)).rgb
              + texture(SourceSampler, safeUv(texCoord0 - dir * 1.411765)).rgb) * 0.296907;
        acc += (texture(SourceSampler, safeUv(texCoord0 + dir * 3.294118)).rgb
              + texture(SourceSampler, safeUv(texCoord0 - dir * 3.294118)).rgb) * 0.094470;
        acc += (texture(SourceSampler, safeUv(texCoord0 + dir * 5.176471)).rgb
              + texture(SourceSampler, safeUv(texCoord0 - dir * 5.176471)).rgb) * 0.010381;
        fragColor = vec4(acc, 1.0);
        return;
    }

    // Pass == 3: 锐利预乘前景 + 宽域真彩光学辉光一次性回写主目标（ONE / ONE_MINUS_SRC_ALPHA, ZERO / ONE）
    vec2 bPad = 0.5 / vec2(max(textureSize(BloomSampler, 0), ivec2(1)));
    vec2 bloomUv = clamp(texCoord0, bPad, vec2(1.0) - bPad);
    vec4 sharp = texture(SourceSampler, safeUv(texCoord0));
    vec3 bloom = texture(BloomSampler, bloomUv).rgb;

    // 色相保持型防过曝软滚降：按峰值等比压缩，杜绝高饱和彩光炸成死白团
    vec3 glow = max(bloom * max(BloomGain, 0.0), vec3(0.0));
    float gPeak = max(glow.r, max(glow.g, glow.b));
    if (gPeak > 1e-4) {
        float mapped = gPeak / (1.0 + gPeak * max(RollOff, 0.0));
        glow *= mapped / gPeak;
    }

    // 可选高对比深色卡通描边保护：描边外侧 (sharp.a == 0) 与亮芯 100% 绽放辉光，仅暗墨描边自身免被泛白洗糊
    float sharpPeak = max(sharp.r, max(sharp.g, sharp.b));
    float darkInkMask = clamp(sharp.a * (1.0 - smoothstep(0.12, 0.34, sharpPeak)), 0.0, 1.0);
    glow *= 1.0 - darkInkMask * clamp(InkProtect, 0.0, 0.92);

    vec3 finalRgb = sharp.rgb + glow;
    fragColor = vec4(finalRgb, clamp(sharp.a, 0.0, 1.0));
}
