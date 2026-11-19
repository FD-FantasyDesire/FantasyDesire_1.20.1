#version 150
in vec2 uv;
uniform float Gain;
uniform float LayerAge;
uniform float LayerProgress;
uniform vec3 Tint;
out vec4 fragColor;

void main() {
    float band = uv.x;
    float angle = uv.y * 6.2831853;
    float body = 1.0 - smoothstep(0.08, 0.34, abs(band - 0.5));
    float lip = exp(-pow((band - 0.82) * 17.0, 2.0));
    float arcs = smoothstep(-0.32, 0.18, sin(angle * 7.0 + LayerAge * 5.0)) * 0.64 + 0.36;
    float pulse = 0.78 + 0.22 * sin(angle * 3.0 - LayerAge * 8.0);
    float fade = 1.0 - smoothstep(0.72, 1.0, LayerProgress);
    vec3 energy = Tint * (body * 0.42 + lip * 0.78) * arcs * pulse;
    energy += vec3(0.68, 0.96, 1.0) * lip * arcs * 0.34;
    fragColor = vec4(energy * Gain * fade, 0.0);
}
