#version 150
in vec2 uv;
uniform sampler2D MainTex;
out vec4 fragColor;
void main() {
    fragColor = vec4(vec3(0.14), 1.0);
}
