#version 150

uniform float Resonance;
uniform float Dissolve;
uniform float Seed;

#moj_import <fantasydesire:fd_sealed_fate_common.glsl>

in vec3 vModelPos;
in vec3 vViewNormal;
in vec3 vViewPos;
flat in float vSpearIdx;
flat in float vPinImpact;
flat in float vVisible;

out vec4 fragColor;

void main() {
    if (vVisible <= 0.002 || Dissolve >= 0.999) {
        discard;
    }

    // 沿枪身纵向（vModelPos.z ∈ [-370, +120]）与横截面做三维方块网格解离，从枪尾向枪尖逐节化尘
    float axialNorm = clamp((vModelPos.z + 370.0) / 490.0, 0.0, 1.0);
    float localDissolve = clamp(Dissolve * 1.32 - axialNorm * 0.32, 0.0, 1.0);
    vec2 gridUV = vec2(vModelPos.z * 0.055, (vModelPos.x + vModelPos.y) * 0.085);
    float keep = sfGridDissolve(gridUV, localDissolve, vSpearIdx * 7.0 + Seed);
    if (keep <= 0.005) {
        discard;
    }

    // 第 1、2 根为先驱 <90% 纯金断点钉，其余金青交错呼应奇克芙蕾雅双色基因
    bool isGold = (int(vSpearIdx) == 1) || (int(vSpearIdx) == 2) || (int(vSpearIdx) % 2 == 0);
    vec3 primaryCol = isGold ? SF_GOLD : SF_CYAN;
    vec3 accentCol  = isGold ? SF_CYAN : SF_GOLD;

    vec3 V = normalize(-vViewPos);
    vec3 N = normalize(gl_FrontFacing ? vViewNormal : -vViewNormal);
    float ndv = clamp(dot(N, V), 0.0, 1.0);
    float fresnel = pow(1.0 - ndv, 2.2);

    // 立体棱面高光（塑造黑曜神铁骨感 + 枪尖与十字枪锷炽亮能量核，拒绝整根糊成纯白塑料棒）
    vec3 keyLight = normalize(vec3(0.38, 0.82, 0.42));
    float diff = clamp(dot(N, keyLight), 0.0, 1.0);
    float spec = pow(clamp(dot(reflect(-keyLight, N), V), 0.0, 1.0), 18.0);

    // 枪尖 (+35..+120) 与十字翼锷 (-30..+45) 高亮能量导流槽
    float tipGlow = smoothstep(20.0, 115.0, vModelPos.z);
    float guardGlow = exp(-abs(vModelPos.z - 12.0) * 0.032) * smoothstep(6.0, 26.0, length(vModelPos.xy));
    float shaftPulse = 0.35 + 0.65 * smoothstep(0.55, 0.98, sin(vModelPos.z * 0.045 - Resonance * 6.0));

    // 解离边缘炽白燃烧线
    float dissolveEdge = smoothstep(0.02, 0.25, localDissolve) * (1.0 - smoothstep(0.25, 0.85, keep));

    // 黑曜金属基底保证亮背景下同样锋利可读；控制纯白面积以保留金青双色长枪辨识度
    float alpha = 0.88 * vVisible * keep;
    vec3 obsidianBody = mix(SF_OBSIDIAN * 1.35, primaryCol * 0.34, diff * 0.72);
    vec3 emissive = primaryCol * (fresnel * 1.45 + tipGlow * 1.25 + shaftPulse * 0.48 + Resonance * 0.65)
                  + accentCol * (guardGlow * 1.15)
                  + SF_WHITE * (spec * 0.85 + tipGlow * 0.45 + vPinImpact * 0.85 + Resonance * 0.45 + dissolveEdge * 1.25);

    fragColor = vec4(obsidianBody * alpha + emissive * vVisible * keep, alpha);
}
