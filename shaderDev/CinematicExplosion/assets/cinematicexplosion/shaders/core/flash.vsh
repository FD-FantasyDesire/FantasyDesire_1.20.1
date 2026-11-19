#version 150
in vec3 Position;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Radius;
out vec2 uv;
void main() {
    uv = UV0*2.0-1.0;
    vec4 center = ModelViewMat*vec4(0.0,-0.7,0.0,1.0);
    center.xy += vec2(uv.x,-uv.y)*Radius;
    gl_Position = ProjMat*center;
}
