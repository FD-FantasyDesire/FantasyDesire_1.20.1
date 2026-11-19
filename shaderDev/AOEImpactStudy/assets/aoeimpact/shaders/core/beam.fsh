#version 150
in vec2 uv;
uniform float Gain;
uniform float Spread;
uniform float LayerAge;
uniform float LayerProgress;
uniform vec3 Tint;
out vec4 fragColor;

void main() {
    float x = abs((uv.x - 0.5) * 2.0);
    float y = uv.y;
    float phase = clamp(LayerProgress, 0.0, 1.0);
    float width = mix(0.16, 0.76, clamp(Spread, 0.0, 1.0));
    width *= 0.8 + 0.2 * sin(y * 17.0 - LayerAge * 11.0);
    float edge = max(fwidth(x) * 1.6, 0.003);
    float shell = 1.0 - smoothstep(width - edge, width + edge, x);
    float core = exp(-pow(x / max(width * 0.2, 0.02), 2.0));
    float strands = 0.72 + 0.28 * sin(y * 48.0 - LayerAge * 31.0 + sin(x * 18.0) * 1.8);
    float taper = smoothstep(0.0, 0.09, y) * (1.0 - 0.78 * smoothstep(0.8, 1.0, y));
    float rise = smoothstep(0.0, 0.08, phase);
    vec3 energy = Tint * shell * strands * taper;
    energy += vec3(0.68, 0.95, 1.0) * core * taper * 0.85;
    fragColor = vec4(energy * Gain * rise, 0.0);
}
