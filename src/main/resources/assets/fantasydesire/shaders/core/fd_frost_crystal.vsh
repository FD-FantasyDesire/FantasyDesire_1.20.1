#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ViewProj;
uniform vec3 FieldCenter;

out vec3 worldPosition;
out vec3 fieldPosition;
out vec3 facetNormal;
out vec2 facetUV;
out vec4 vColor;

void main() {
    worldPosition = Position;
    fieldPosition = Position - FieldCenter;
    facetNormal = normalize(Normal);
    facetUV = UV0;
    vColor = Color;
    gl_Position = ViewProj * vec4(Position, 1.0);
}
