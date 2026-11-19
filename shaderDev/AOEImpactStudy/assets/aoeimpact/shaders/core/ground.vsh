#version 150
in vec3 Position;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Radius;
out vec2 uv;
void main() {
    vec3 p = Position;
    p.xz *= Radius;
    uv = UV0;
    gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
}
