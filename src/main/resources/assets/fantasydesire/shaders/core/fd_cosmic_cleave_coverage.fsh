#version 150
in vec4 riftColor;
out vec4 fragColor;
void main() {
    fragColor = vec4(riftColor.rgb * riftColor.a, riftColor.a);
}
