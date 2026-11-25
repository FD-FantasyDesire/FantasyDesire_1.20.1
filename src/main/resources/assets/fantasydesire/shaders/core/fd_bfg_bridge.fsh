#version 150

in vec4 vertexColor;
in vec2 texCoord0;
uniform float Time;     // 秒
uniform float Phase;    // 由束槽和目标共同决定
uniform float Distance; // 格
uniform vec4 FlowColor;
out vec4 fragColor;

float profile(float offset, float width) {
    float aa = clamp(fwidth(offset) * 0.62, 0.018, 0.24);
    return 1.0 - smoothstep(max(0.0, width - aa), width + aa, abs(offset));
}

float knot(float n) {
    return fract(sin(n * 127.1 + Phase * 13.7) * 43758.5453);
}

float zigzag(float x) {
    float i = floor(x);
    return mix(knot(i), knot(i + 1.0), fract(x)) * 2.0 - 1.0;
}

void main() {
    float u = texCoord0.x;
    float layer = floor(texCoord0.y * 0.5);
    float across = (texCoord0.y - layer * 2.0) * 2.0 - 1.0;
    float travel = u * Distance;
    float envelope = 1.0 - smoothstep(0.73, 1.0, abs(across));
    float pulse = pow(0.5 + 0.5 * sin(travel * 2.4 - Time * 22.0 + Phase), 5.0);
    vec3 tint = FlowColor.rgb;
    vec3 energy;
    if (layer < 0.5) {
        // 连续的实体电浆，弯曲来自几何；只让内部亮度向目标输运。
        float tip = smoothstep(0.92, 1.0, u);
        float body = profile(across, 0.29 + tip * 0.13);
        float halo = 1.0 - smoothstep(0.0, 0.89, abs(across));
        float white = profile(across, 0.102 + 0.07 * tip);
        energy = tint * (body * (1.08 + 0.28 * pulse) + halo * 0.48)
                + mix(tint, vec3(1.0), 0.44) * white * (0.31 + 0.54 * pulse + 0.39 * tip);
    } else {
        // 保留旧桥的折线和流动脉冲，但两条细弧现在沿同一根主束的绕线几何前进。
        float track = travel * (0.68 + 0.12 * layer) - Time * (4.3 + 0.9 * layer) + Phase;
        float packet = fract(track);
        float gate = smoothstep(0.05, 0.21, packet) * (1.0 - smoothstep(0.56, 0.98, packet));
        gate *= mix(0.55, 1.0, knot(floor(track) + 31.0 * layer));
        float kink = zigzag(travel * 3.8 - Time * 10.0 + layer * 17.0) * 0.34 * sin(u * 3.14159265);
        float line = profile(across - kink, 0.168);
        float halo = profile(across - kink, 0.51);
        float coreFlash = (1.0 - smoothstep(0.0, 0.16, u)) * (0.25 + pulse * 0.35);
        energy = (mix(tint, vec3(1.0), 0.86) * line * 1.62 + tint * halo * 0.37)
                * (gate * (0.91 + 0.26 * pulse) + coreFlash);
    }
    float brightness = max(max(energy.r, energy.g), energy.b);
    if (brightness * envelope < 0.006) discard;
    fragColor = vec4((energy / brightness) * vertexColor.rgb,
                     (1.0 - exp(-brightness)) * envelope * FlowColor.a * vertexColor.a);
}
