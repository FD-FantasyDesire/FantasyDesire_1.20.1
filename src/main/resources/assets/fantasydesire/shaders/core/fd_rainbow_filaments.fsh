#version 150
uniform sampler2D DepthSampler;
uniform vec2 ScreenSize;
in vec2 stripUV;
in vec3 glowColor;
in float glowLife;
out vec4 fragColor;
void main() {
    vec2 uv = gl_FragCoord.xy/max(ScreenSize,vec2(1));
    if (gl_FragCoord.z > texture(DepthSampler,uv).r + 0.000001 || glowLife <= 0.0001) discard;
    float q = stripUV.y*4.0;
    float core = exp(-q*q*4.0), halo = exp(-q*q*0.6)*0.20;
    vec3 color = glowColor*(core+halo)+vec3(0.12)*core;
    fragColor = vec4(color*glowLife,0.0);
}
