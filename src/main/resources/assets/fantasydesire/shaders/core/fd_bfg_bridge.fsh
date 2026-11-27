#version 150
#moj_import <fantasydesire:fd_bfg_common.glsl>

uniform sampler2D TendrilSampler; // bfg_tendril_atlas.png

in vec4 vertexColor;
in vec2 texCoord0;
uniform float Time;     // 秒
uniform float Phase;    // 由束槽和目标共同决定
uniform float Distance; // 格
uniform vec4 FlowColor;
out vec4 fragColor;

void main() {
    float u = texCoord0.x;
    float layer = floor(texCoord0.y * 0.5); // 0=主干亚金电浆触须, 1/2=双股伴随分叉高压电弧
    float localV = clamp(texCoord0.y - layer * 2.0, 0.0, 1.0);
    float across = localV * 2.0 - 1.0;

    vec3 tint = bfgDoomTint(FlowColor.rgb);
    vec3 darkCol = bfgDarkAnchor(tint);
    vec3 midCol = bfgMidPlasma(tint);
    vec3 hotCol = bfgHotCore(tint);

    float travel = u * max(Distance, 0.5);
    // 每 0.055s 跳帧切换 4 条烘焙高频锯齿闪电带，完美还原 DOOM 2016/Eternal 抽打触须张力！
    float snap = floor(Time * (16.0 + layer * 5.0) + Phase * 3.1);
    float band = mod(floor(bfgHash(snap + layer * 19.0) * 4.0) + layer, 4.0);
    float texV = (band + mix(0.04, 0.96, localV)) * 0.25;
    float scrollU = travel * (0.24 + 0.08 * layer) - Time * (2.8 + 1.1 * layer) + Phase * 0.37;

    vec4 td = texture(TendrilSampler, vec2(scrollU, texV));
    float bolt = td.r;
    float forks = td.g;
    float halo = td.b;
    float darkEdge = td.a;

    // 沿主干奔向目标的高压电流脉冲包 + 球核出口/敌人受击端双高爆闪点！
    float pulse = pow(0.5 + 0.5 * sin(travel * 2.1 - Time * 26.0 + Phase), 4.0);
    float rootBoost = 1.0 - smoothstep(0.0, 0.16, u);
    float tipBoost = smoothstep(0.84, 1.0, u);
    float edgeEnv = 1.0 - smoothstep(0.80, 1.0, abs(across));

    if (layer < 0.5) {
        // 主干高压亚金触须：深墨绿预乘暗缘 + 极炽白核心闪电 + 分叉放电毛刺！
        float coreCenter = exp(-across * across * 14.0) * (0.45 + 0.55 * pulse + 0.85 * tipBoost + 0.55 * rootBoost);
        float aDark = darkEdge * 0.52 * edgeEnv * FlowColor.a * vertexColor.a;
        vec3 col = darkCol * aDark
                 + midCol * (halo * 1.15 + forks * 1.55 + bolt * 1.45 + coreCenter * 0.85) * (0.85 + 0.45 * pulse)
                 + hotCol * (bolt * 1.95 + coreCenter * 1.25 + forks * 0.75);
        col *= edgeEnv * vertexColor.rgb * FlowColor.a;
        if (max(max(col.r, col.g), col.b) < 0.008 && aDark < 0.008) discard;
        fragColor = vec4(bfgRollOff(col), clamp(aDark, 0.0, 0.62));
    } else {
        // 伴随主干缠绕的双股分叉高压细弧：高速脉冲门控抽打，绝不呆板！
        float track = travel * (0.55 + 0.14 * layer) - Time * (5.2 + 1.2 * layer) + Phase;
        float pkt = fract(track);
        float gate = smoothstep(0.04, 0.18, pkt) * (1.0 - smoothstep(0.58, 0.96, pkt));
        gate = max(gate, (rootBoost + tipBoost) * 0.65);

        float aDark = darkEdge * 0.34 * gate * edgeEnv * FlowColor.a * vertexColor.a;
        vec3 col = darkCol * aDark
                 + (midCol * (halo * 0.95 + forks * 1.50 + bolt * 1.25) + hotCol * (bolt * 1.90 + forks * 0.85))
                   * gate * (0.85 + 0.35 * pulse);
        col *= edgeEnv * vertexColor.rgb * FlowColor.a;
        if (max(max(col.r, col.g), col.b) < 0.008 && aDark < 0.008) discard;
        fragColor = vec4(bfgRollOff(col), clamp(aDark, 0.0, 0.42));
    }
}
