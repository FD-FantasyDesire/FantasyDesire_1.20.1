#version 150
in vec2 uv;
uniform float Gain;
uniform float LayerProgress;
uniform vec3 Tint;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    float core = exp(-r * r * 11.0);
    float rim = exp(-pow((r - 0.7) * 13.0, 2.0));
    float spokes = 0.68 + 0.32 * sin(atan(p.y, p.x) * 11.0 + r * 9.0);
    float mask = 1.0 - smoothstep(0.86, 1.0, r);
    float fade = 1.0 - smoothstep(0.45, 1.0, LayerProgress);
    vec3 energy = vec3(0.78, 0.98, 1.0) * core + Tint * rim * spokes * 0.6;
    fragColor = vec4(energy * mask * Gain * fade, 0.0);
}
