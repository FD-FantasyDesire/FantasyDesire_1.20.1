#version 150
uniform sampler2D GeometrySampler;
uniform vec2 ScreenSize;
uniform float Exposure;
out vec4 fragColor;
void main() {
    vec4 c = texture(GeometrySampler, gl_FragCoord.xy / ScreenSize);
    float a = clamp(c.a, 0.0, 1.0);
    vec3 straight = max(c.rgb, vec3(0.0)) / max(a, 0.0001);
    fragColor = vec4((1.0-exp(-straight*Exposure))*a, a);
}
