#version 150
in vec2 uv;
flat in float visibility;
flat in float randomValue;
uniform float Gain;
uniform vec3 Tint;
out vec4 fragColor;

void main() {
    float x = abs(uv.x - 0.5) * 2.0;
    float y = abs(uv.y - 0.5) * 2.0;
    float width = 0.7 - x * 0.38;
    float mask = 1.0 - smoothstep(width - 0.08, width + 0.08, y);
    mask *= 1.0 - smoothstep(0.88, 1.0, x);
    vec3 color = mix(Tint, vec3(0.82, 1.0, 1.0), smoothstep(0.58, 0.95, randomValue));
    fragColor = vec4(color * mask * visibility * Gain, 0.0);
}
