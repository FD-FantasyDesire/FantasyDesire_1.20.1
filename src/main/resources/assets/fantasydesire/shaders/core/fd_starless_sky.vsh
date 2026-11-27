#version 150

in vec3 Position;

out vec2 texCoord0;

void main() {
    texCoord0 = Position.xy * 0.5 + 0.5;
    gl_Position = vec4(Position.xy, 0.0, 1.0);
}
