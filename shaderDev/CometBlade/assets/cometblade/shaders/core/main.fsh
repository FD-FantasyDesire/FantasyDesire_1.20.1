#version 150

uniform sampler2D Sampler0;
in vec2 texCoord;
in vec4 bladeColor;
out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord) * bladeColor;
    if (color.a < 0.1) discard;
    // 对齐 SlashBlade entity_translucent_emissive：自发光，不施加方向光或预览辉光。
    fragColor = color;
}
