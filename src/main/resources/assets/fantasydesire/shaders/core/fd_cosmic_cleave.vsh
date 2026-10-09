#version 150
in vec3 Position;
in vec2 UV0;
out vec2 screenUV;
void main() {
    screenUV=Position.xy*0.5+0.5;
    gl_Position=vec4(Position.xy,0,1);
}
