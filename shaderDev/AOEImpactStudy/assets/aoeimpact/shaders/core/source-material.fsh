#version 150
in vec2 uv;
in vec3 normalView;
in vec3 viewPosition;
in vec3 tint;
flat in float age;
flat in float progress;
flat in float visible;
uniform sampler2D MainTex;
uniform sampler2D DissolveTex;
uniform float Mode;
uniform float Kind;
uniform float LayerAge;
out vec4 fragColor;

void main() {
    if (visible <= 0.0) discard;
    vec2 coord = uv;
    float sampleValue;
    if (Kind > 0.5 && Kind < 1.5) {
        coord = vec2(1.0 - uv.y, uv.x) * vec2(2.0, 2.0) + LayerAge * vec2(0.0, 2.0);
        sampleValue = 1.0 - texture(MainTex, coord).r;
    } else {
        coord = uv * vec2(3.0, 2.0) + vec2(0.0, LayerAge * 0.63);
        sampleValue = texture(DissolveTex, coord).r;
    }
    float threshold = mix(-0.12, 1.0, 1.0 - visible);
    float body = smoothstep(threshold, threshold + 0.12, sampleValue);
    float edge = body - smoothstep(threshold + 0.08, threshold + 0.2, sampleValue);
    float seam = smoothstep(0.0, 0.08, uv.y) * (1.0 - smoothstep(0.88, 1.0, uv.y));
    vec3 color = tint * (0.6 + body * 0.3) + vec3(edge) * 0.8;
    if (Kind > 1.5) {
        float mask = texture(MainTex, uv * vec2(3.0, 1.0)).r;
        body *= mask;
    }
    float alpha = body * visible * seam * 0.78;
    if (Kind > 0.5 && Kind < 1.5) {
        // 原半球的 UV 只占 V≈0.31–0.96；按实际 UV 域淡化开口。
        float sleeveMask = smoothstep(0.31, 0.55, uv.y) * (1.0 - smoothstep(0.73, 0.96, uv.y));
        float streaks = smoothstep(0.32, 0.85, sampleValue);
        fragColor = vec4(tint * 1.2, sleeveMask * streaks * streaks * visible * 0.28);
        return;
    }
    if (Kind < 0.5 && Mode < 3.5) {
        fragColor = vec4(color, alpha * 0.65);
        return;
    }
    fragColor = vec4(color * alpha, 0.0);
}
