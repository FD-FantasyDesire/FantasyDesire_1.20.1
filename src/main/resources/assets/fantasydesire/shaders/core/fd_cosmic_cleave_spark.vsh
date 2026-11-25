#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
out vec4 sparkColor;
out vec2 localUV;
flat out float tailLength;
flat out vec2 depthEnds;
void main() {
    gl_Position=vec4(Position,1.0);
    sparkColor=Color;
    int corner=gl_VertexID%4;
    localUV=vec2(corner==0||corner==3?-4.5:4.5+UV0.x,corner<2?-4.5:4.5);
    tailLength=UV0.x;
    depthEnds=vec2(Position.z,UV0.y)*0.5+0.5;
}
