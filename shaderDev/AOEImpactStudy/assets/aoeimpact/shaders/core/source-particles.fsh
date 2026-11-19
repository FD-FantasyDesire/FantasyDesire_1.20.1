#version 150
in vec2 uv;
in vec3 tint;
flat in float age;
flat in float life;
flat in float visible;
uniform sampler2D MainTex;
uniform sampler2D DissolveTex;
uniform float Mode;
uniform float Kind;
out vec4 fragColor;

float dissolve(float sampleValue, float amount, float falloff) {
    float edge = mix(-falloff, 1.0, amount);
    return smoothstep(edge, edge + max(falloff, 0.0001), sampleValue);
}
void main() {
    if (visible <= 0.0) discard;
    vec2 coord = uv;
    if (Kind > 3.5 && Mode < 0.5) {
        // SH_Sequence: UV1.x / CustomData 的帧号改由局部年龄驱动。
        float frame = min(15.0, floor(clamp(age / 0.4, 0.0, 1.0) * 16.0));
        coord = (uv + vec2(mod(frame, 4.0), floor(frame / 4.0))) / 4.0;
    } else if (Mode > 3.5) {
        float tiles = Kind < 0.5 ? 4.0 : 2.0;
        if (Kind < 0.5 || Kind > 3.5) {
            float frame = min(tiles * tiles - 1.0, floor(clamp(age / max(life, 0.01), 0.0, 1.0) * tiles * tiles));
            coord = (uv + vec2(mod(frame, tiles), floor(frame / tiles))) / tiles;
        }
    }
    vec4 texel = texture(MainTex, coord);
    float mask = texel.r;
    float erode = dissolve(texture(DissolveTex, uv).r, clamp(age / max(life, 0.01), 0.0, 1.0), 0.12);
    vec3 color = tint;
    if (Kind > 3.5 && Mode > 3.5) color = max(texel.rgb, tint * 0.4);
    float edge = min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y));
    mask *= smoothstep(0.0, 0.015, edge);
    if (Kind < 0.5) color = mix(tint, vec3(1.0), pow(mask, 2.0) * 0.85);
    if (Kind > 0.5 && Kind < 1.5) mask *= pow(1.0 - uv.y, 0.6);
    if (Kind > 1.5) mask *= erode;
    fragColor = vec4(color * mask * visible * (Kind < 0.5 ? 1.4 : 0.8), 0.0);
}
