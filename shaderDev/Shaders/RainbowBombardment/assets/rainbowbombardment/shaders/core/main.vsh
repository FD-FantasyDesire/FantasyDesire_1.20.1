#version 150
in vec3 Position;
in vec2 UV0;
uniform mat4 InverseViewProjection;
uniform vec3 Source;
uniform vec3 Target;
uniform float EffectScale;
out vec2 texCoord;
flat out vec4 emitterProjection;
flat out vec4 impactProjection;
void main() {
    texCoord = UV0;
    mat4 vp = inverse(InverseViewProjection);
    emitterProjection = vp * vec4(Source,1.0);
    impactProjection = vp * vec4(Target+vec3(0,0.65*clamp(EffectScale,0.25,3.0),0),1.0);
    gl_Position = vec4(Position.xy, 0.0, 1.0);
}
