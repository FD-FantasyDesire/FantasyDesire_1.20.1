#version 150
in vec2 uv;
in vec3 tint;
flat in float age;
flat in float life;
flat in float visible;
uniform sampler2D MainTex;
uniform sampler2D DissolveTex;
out vec4 fragColor;
void main() {
    if (visible <= 0.0) discard;
    vec4 texel = texture(MainTex, uv);
    float erode = texture(DissolveTex, uv).r;
    float threshold = mix(-0.3, 1.0, clamp(age / life, 0.0, 1.0));
    float alpha = texel.r * texel.a * smoothstep(threshold, threshold + 0.3, erode) * visible * 0.55;
    vec3 color = mix(vec3(0.085, 0.072, 0.067), vec3(0.35, 0.31, 0.28), texel.r);
    fragColor = vec4(color, alpha);
}
