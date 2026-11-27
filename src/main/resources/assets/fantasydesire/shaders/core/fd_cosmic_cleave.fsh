#version 150

// 无星之夜「宇宙切痕（Cosmic Cleave）」高性能合并区域合成着色器（笔直锐角棱形精雕版）：
//   1. CoveragePass 采用 depthFunc(GL_LEQUAL) + depthMask(false) + GL_MAX 并集混合（随后 depth-only pass 回写切痕深度）：
//      彻底杜绝近处低透明旧切痕啃穿远处满亮度新切痕的 P0 Bug，同时保持精准前景方块/实体遮挡；
//   2. 淘汰死板均宽粉白塑料框，做出真实空间撕裂纵深感：
//      - 3~7px 切口内缘深邃暗紫/洋红玻璃断层内凹暗影过渡，衬托内部深空星海的深不见底；
//      - 高光亮锋强弱呼吸与尖端汇聚：中段收束至极细 ~0.8px 冷冽刀线，两端锐角针尖与初斩 0.16s 迸发刺目冷白锐芒，
//        局部边缘向外撕扯出不规则的纤细紫洋红电弧裂丝；
//   3. 完整接回 StarDensity / NebulaStrength / PlanetStrength 粒子参数至 fd_starless_cosmos.glsl。

uniform sampler2D CoverageSampler;
uniform sampler2D VisibilityDepthSampler;
uniform sampler2D NebulaSampler;
uniform vec4 CoverageRect;
uniform mat4 InvViewProj;
uniform float SkyTime, Seed, Intensity, StarDensity, NebulaStrength, PlanetStrength;

out vec4 fragColor;

#moj_import <fantasydesire:fd_starless_cosmos.glsl>

const vec3 CLEAVE_ABYSS      = vec3(0.010, 0.002, 0.028);
const vec3 CLEAVE_DEEP_PURP  = vec3(0.220, 0.006, 0.520);
const vec3 CLEAVE_PURPLE     = vec3(0.490, 0.000, 1.000); // #7D00FF
const vec3 CLEAVE_MAGENTA    = vec3(1.000, 0.220, 0.910); // #FF38E8
const vec3 CLEAVE_WHITE      = vec3(0.965, 0.955, 1.000); // 尖端与初斩冷白锐芒

const vec2 DIR8[8] = vec2[8](
    vec2( 1.0,  0.0), vec2(-1.0,  0.0), vec2( 0.0,  1.0), vec2( 0.0, -1.0),
    vec2( 0.7071,  0.7071), vec2(-0.7071,  0.7071), vec2( 0.7071, -0.7071), vec2(-0.7071, -0.7071)
);

vec4 sampleCov(vec2 uv, vec2 rectMin, vec2 rectMax) {
    if (any(lessThan(uv, rectMin)) || any(greaterThan(uv, rectMax))) return vec4(0.0);
    return textureLod(CoverageSampler, uv, 0.0);
}

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    ivec2 texSize = textureSize(CoverageSampler, 0);
    ivec2 lastPixel = texSize - ivec2(1);
    vec2 invSize = 1.0 / vec2(max(texSize, ivec2(1)));
    ivec4 rect = CoverageRect.z > 0.0 ? ivec4(CoverageRect) : ivec4(0, 0, texSize);
    vec2 centerUv = (vec2(p) + 0.5) * invSize;
    vec2 rectMinUv = (vec2(rect.xy) + 0.5) * invSize;
    vec2 rectMaxUv = (vec2(rect.zw) - 0.5) * invSize;

    vec4 cov = texelFetch(CoverageSampler, clamp(p, ivec2(0), lastPixel), 0);
    float opacity = cov.a;
    bool inside = opacity > 0.004;

    // ------------------------------------------------------------------
    // 1. 极速空像素拒判（4~8 次线性采样，98%+ 空背景立即退出零深度查询）
    // ------------------------------------------------------------------
    if (!inside) {
        vec4 c0 = sampleCov(centerUv + vec2( 4.0,  4.0) * invSize, rectMinUv, rectMaxUv);
        vec4 c1 = sampleCov(centerUv + vec2(-4.0,  4.0) * invSize, rectMinUv, rectMaxUv);
        vec4 c2 = sampleCov(centerUv + vec2( 4.0, -4.0) * invSize, rectMinUv, rectMaxUv);
        vec4 c3 = sampleCov(centerUv + vec2(-4.0, -4.0) * invSize, rectMinUv, rectMaxUv);
        if (max(max(c0.a, c1.a), max(c2.a, c3.a)) <= 0.004) {
            float f0 = sampleCov(centerUv + vec2( 8.0,  0.0) * invSize, rectMinUv, rectMaxUv).a;
            float f1 = sampleCov(centerUv + vec2(-8.0,  0.0) * invSize, rectMinUv, rectMaxUv).a;
            float f2 = sampleCov(centerUv + vec2( 0.0,  8.0) * invSize, rectMinUv, rectMaxUv).a;
            float f3 = sampleCov(centerUv + vec2( 0.0, -8.0) * invSize, rectMinUv, rectMaxUv).a;
            if (max(max(f0, f1), max(f2, f3)) <= 0.004) {
                discard;
            }
        }
    }

    // 多频呼吸与不规则电弧裂丝噪声（打破均宽塑料描边，在局部产生强弱呼吸与向外撕扯的紫洋红电弧丝）
    vec2 screenP = gl_FragCoord.xy * (1.8 / max(float(texSize.y), 1.0));
    float flowWave    = texture(NebulaSampler, screenP * 1.40 + vec2( SkyTime * 0.14, -SkyTime * 0.11)).r;
    float sharpArc    = texture(NebulaSampler, screenP * 3.60 - vec2( SkyTime * 0.28,  SkyTime * 0.21)).a;
    float fineCrackle = texture(NebulaSampler, screenP * 6.80 + vec2(-SkyTime * 0.40,  SkyTime * 0.30)).a;
    float crackle = clamp(sharpArc * 0.62 + fineCrackle * 0.46, 0.0, 1.0);
    // 局部能量跃动门控：约 35~45% 边缘段激起不规则紫洋红撕裂电弧丝，其余中段收束为极细冷冽刀线
    float localArcMask = smoothstep(0.38, 0.82, flowWave * 0.55 + crackle * 0.58);
    float edgeBreath = 0.72 + 0.28 * sin(SkyTime * 4.2 + flowWave * 6.28318);
    vec2 warpVec = vec2(sharpArc - 0.5, fineCrackle - 0.5) * 2.6;

    if (inside) {
        // --------------------------------------------------------------
        // 2A. 合并并集内部：3 圈 8 向二值轮廓探测（零交叉内缝）+ 3~7px 玻璃断层内凹暗影 + 极细冷冽刀线/尖端锐芒
        // --------------------------------------------------------------
        float cov1 = 0.0;
        float cov3 = 0.0;
        float cov6 = 0.0;
        for (int i = 0; i < 8; i++) {
            vec2 d = DIR8[i];
            cov1 += step(0.004, sampleCov(centerUv + d * 1.05 * invSize, rectMinUv, rectMaxUv).a);
            cov3 += step(0.004, sampleCov(centerUv + d * 3.20 * invSize, rectMinUv, rectMaxUv).a);
            cov6 += step(0.004, sampleCov(centerUv + d * 6.50 * invSize, rectMinUv, rectMaxUv).a);
        }
        float edge1 = clamp(1.0 - cov1 * 0.125, 0.0, 1.0); // ~0.8..1.3px 刀锋极细内沿
        float edge3 = clamp(1.0 - cov3 * 0.125, 0.0, 1.0); // ~2..3.8px 空间玻璃切面斜坡
        float edge6 = clamp(1.0 - cov6 * 0.125, 0.0, 1.0); // ~3..7px 深邃内凹暗影带

        // 用 cov.rgb / max(cov.a, 0.001) 还原未预乘染色与尖端/初斩热点
        vec3 unpremul = cov.rgb / max(cov.a, 0.001);
        float hotPeak = max(unpremul.r, max(unpremul.g, unpremul.b));
        float hotFactor = smoothstep(0.46, 0.92, hotPeak);

        // 同源深空宇宙（真实接入 StarDensity / NebulaStrength / PlanetStrength 粒子参数）
        vec2 pixelStep = 2.0 / vec2(max(texSize, ivec2(1)));
        vec2 ndc = gl_FragCoord.xy * pixelStep - 1.0;
        vec4 farPt = InvViewProj * vec4(ndc, 1.0, 1.0);
        vec3 ray = farPt.xyz * (farPt.w < 0.0 ? -1.0 : 1.0) / max(abs(farPt.w), 0.000001);
        vec3 direction = normalize(ray);
        vec3 dx = InvViewProj[0].xyz * pixelStep.x;
        vec3 dy = InvViewProj[1].xyz * pixelStep.y;
        float pixelAngle = max((length(cross(direction, dx)) + length(cross(direction, dy)))
                             / max(length(ray), 0.000001), 0.0001);

        vec3 cosmos = starlessCosmos(direction, pixelAngle, max(SkyTime, 0.0), Seed,
                StarDensity, NebulaStrength, PlanetStrength) * max(Intensity, 0.0);

        vec3 edgeBase = hotPeak > 0.04 ? (unpremul / hotPeak) : CLEAVE_PURPLE;
        vec3 auraPurple  = mix(CLEAVE_PURPLE, edgeBase, 0.28);
        vec3 auraMagenta = mix(CLEAVE_MAGENTA, mix(edgeBase, vec3(1.0, 0.28, 0.94), 0.5), 0.26);

        // (1) 3~7px 深邃暗紫/洋红玻璃断层内凹暗影过渡：压暗紧贴切壁的星海，营造现实被劈开后的深不见底纵深
        float innerRecess = smoothstep(0.06, 0.84, edge6) * (1.0 - hotFactor * 0.58);
        cosmos = mix(cosmos, CLEAVE_ABYSS * 1.15, innerRecess * 0.62);
        // 1.5~4px 玻璃折面暗紫/洋红微光过渡带（随噪声呼吸起伏，质感如劈裂的黑曜紫晶断层）
        float bevelBand = smoothstep(0.06, 0.72, edge3) * (1.0 - smoothstep(0.35, 0.92, edge1));
        vec3 bevelCol = mix(CLEAVE_DEEP_PURP, auraMagenta * 0.78, smoothstep(0.35, 0.85, flowWave * 0.7 + hotFactor * 0.45));
        cosmos += bevelCol * bevelBand * (0.34 + 0.36 * flowWave + 0.35 * hotFactor);

        // (2) 强弱呼吸 + 极细 ~0.8px 冷冽刀线 + 尖端/初斩 0.16s 冷白锐芒汇聚
        float razorHairline = pow(edge1, 1.65) * (0.38 + 0.52 * flowWave * edgeBreath);
        float surgeEdge = smoothstep(0.08, 0.65, edge1) * max(hotFactor * 0.95, localArcMask * 0.82);
        vec3 hairlineCol = mix(auraPurple, auraMagenta, clamp(0.44 + flowWave * 0.45 + hotFactor * 0.35, 0.0, 1.0));
        hairlineCol = mix(hairlineCol, CLEAVE_WHITE, clamp(0.32 * pow(edge1, 2.0) + hotFactor * 0.74 + smoothstep(0.62, 0.94, localArcMask * crackle) * 0.62, 0.0, 0.95));

        // 尖端收束与初斩 0.16s 瞬闪沿刀锋汇聚出凌厉冷白核心
        vec3 tipFlash = mix(auraMagenta, CLEAVE_WHITE, 0.78) * pow(hotFactor, 2.0) * (0.42 + 0.82 * edge1);
        vec3 col = (cosmos + hairlineCol * (razorHairline * 0.95 + surgeEdge * (0.78 + 0.65 * hotFactor)) + tipFlash) * opacity;

        float peak = max(col.r, max(col.g, col.b));
        if (peak > 1.0) col *= (1.0 - exp(-peak * 1.45)) / peak;
        fragColor = vec4(col, opacity);
        return;
    }

    // ------------------------------------------------------------------
    // 2B. 合并并集外缘（深度严格遮挡）：紧贴棱边的极细暗紫断影 + 局部向外撕扯的不规则紫洋红电弧裂丝 + 尖端冷白锐芒
    // ------------------------------------------------------------------
    float sceneDepth = texelFetch(VisibilityDepthSampler, clamp(p, ivec2(0), lastPixel), 0).r;
    float wTight = 0.0;
    float wMid = 0.0;
    float wArc = 0.0;
    vec3 tintAccum = vec3(0.0);
    float maxHot = 0.0;
    float tintWeight = 0.0;

    for (int i = 0; i < 8; i++) {
        vec2 d = DIR8[i];
        vec2 off1 = d * 1.10;
        vec4 s1 = sampleCov(centerUv + off1 * invSize, rectMinUv, rectMaxUv);
        if (s1.a > 0.004) {
            float z1 = texelFetch(VisibilityDepthSampler, clamp(p + ivec2(round(off1)), ivec2(0), lastPixel), 0).r;
            if (z1 <= sceneDepth + 0.00001) {
                wTight += s1.a;
                tintAccum += s1.rgb;
                float u1 = max(s1.r, max(s1.g, s1.b)) / max(s1.a, 0.001);
                maxHot = max(maxHot, u1 * smoothstep(0.06, 0.35, s1.a));
                tintWeight += s1.a;
            }
        }
        vec2 off2 = d * 2.85 + warpVec * 0.45;
        vec4 s2 = sampleCov(centerUv + off2 * invSize, rectMinUv, rectMaxUv);
        if (s2.a > 0.004) {
            float z2 = texelFetch(VisibilityDepthSampler, clamp(p + ivec2(round(off2)), ivec2(0), lastPixel), 0).r;
            if (z2 <= sceneDepth + 0.00001) {
                wMid += s2.a;
                tintAccum += s2.rgb * 0.45;
                float u2 = max(s2.r, max(s2.g, s2.b)) / max(s2.a, 0.001);
                maxHot = max(maxHot, u2 * smoothstep(0.06, 0.35, s2.a) * 0.85);
                tintWeight += s2.a * 0.45;
            }
        }
        vec2 off3 = d * 5.80 + warpVec * 1.15;
        vec4 s3 = sampleCov(centerUv + off3 * invSize, rectMinUv, rectMaxUv);
        if (s3.a > 0.004) {
            float z3 = texelFetch(VisibilityDepthSampler, clamp(p + ivec2(round(off3)), ivec2(0), lastPixel), 0).r;
            if (z3 <= sceneDepth + 0.00001) {
                wArc += s3.a;
                tintAccum += s3.rgb * 0.20;
                float u3 = max(s3.r, max(s3.g, s3.b)) / max(s3.a, 0.001);
                maxHot = max(maxHot, u3 * smoothstep(0.06, 0.35, s3.a) * 0.72);
                tintWeight += s3.a * 0.20;
            }
        }
    }

    float tight = clamp(wTight * 0.32, 0.0, 1.0);
    float mid   = clamp(wMid * 0.24, 0.0, 1.0);
    // 防止极细针尖在 6px 外出现孤立回声点：外撕电弧丝须由近/中圈连续支撑
    float arcReach = clamp(wArc * 0.26, 0.0, 1.0) * smoothstep(0.04, 0.34, tight + mid);
    if (max(tight, max(mid, arcReach)) <= 0.004 || tintWeight <= 0.0001) {
        discard;
    }

    float hotFactor = smoothstep(0.46, 0.92, maxHot);
    vec3 avgTint = tintAccum / tintWeight;
    float tintPeak = max(avgTint.r, max(avgTint.g, avgTint.b));
    vec3 edgeBase = tintPeak > 0.04 ? (avgTint / tintPeak) : CLEAVE_PURPLE;
    vec3 auraPurple  = mix(CLEAVE_PURPLE, edgeBase, 0.28);
    vec3 auraMagenta = mix(CLEAVE_MAGENTA, mix(edgeBase, vec3(1.0, 0.28, 0.94), 0.5), 0.26);

    // 紧贴外缘的极细深渊折射暗影（增强白昼石砖背景下的空间切口锐度，严禁做成粗黑框）
    float darkFringe = clamp(tight * (0.48 - 0.16 * hotFactor) + mid * 0.14, 0.0, 0.54);

    // 1) 中段克制的冷冽紫边微光（保持直棱利落，绝不画等宽粉白粗框）
    float calmEdge = pow(tight, 1.35) * (0.28 + 0.26 * flowWave * edgeBreath) + mid * 0.14;
    // 2) 局部边缘向外撕扯出的不规则纤细紫洋红电弧裂丝（仅在高频裂丝噪声峰值处跃出）
    float filamentSharp = pow(smoothstep(0.36, 0.86, sharpArc), 1.35) * localArcMask;
    float arcFilament = filamentSharp * (tight * 1.10 + mid * 1.20 + arcReach * 1.15);
    // 3) 锐角针尖与初斩 0.16s 的紧密冷白锐芒（高次幂紧收，告别肥钝白袜套）
    float tipFlare = hotFactor * (pow(tight, 1.35) * 1.35 + pow(mid, 1.65) * 0.38);

    vec3 glowRgb = mix(CLEAVE_DEEP_PURP, auraPurple, 0.58) * calmEdge * 0.92
                 + mix(auraPurple, auraMagenta, 0.72) * arcFilament * 1.55
                 + mix(auraMagenta, CLEAVE_WHITE, 0.78) * tipFlare;

    vec3 outRgb = CLEAVE_ABYSS * darkFringe + glowRgb;
    float peak = max(outRgb.r, max(outRgb.g, outRgb.b));
    if (peak > 1.0) outRgb *= (1.0 - exp(-peak * 1.45)) / peak;

    if (max(darkFringe, max(outRgb.r, max(outRgb.g, outRgb.b))) < 0.002) {
        discard;
    }
    fragColor = vec4(outRgb, darkFringe);
}
