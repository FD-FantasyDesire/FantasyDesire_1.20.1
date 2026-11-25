#version 150
in vec3 Position;
in vec4 Color;
uniform mat4 ViewProj;
out vec4 riftColor;
void main() {
    riftColor=Color;
    gl_Position=ViewProj*vec4(Position,1.0);
}
