#version 150
in vec3 Position;
in vec2 UV0;

out vec2 texCoord0;

void main() {
    texCoord0 = UV0;
    gl_Position = vec4(Position, 1.0);
}
