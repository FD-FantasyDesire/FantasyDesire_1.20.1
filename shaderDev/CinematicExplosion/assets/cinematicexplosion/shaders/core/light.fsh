#version 150
uniform sampler2D DepthSampler;
uniform sampler2D SceneSampler;
uniform mat4 InvViewProj;
uniform vec2 ScreenSize;
uniform float Gain;
uniform float Radius;
out vec4 fragColor;
void main() {
    vec2 uv = gl_FragCoord.xy/ScreenSize;
    float depth = texture(DepthSampler,uv).r;
    if (depth>0.99999) discard;
    vec4 h = InvViewProj*vec4(uv*2.0-1.0,depth*2.0-1.0,1.0);
    vec3 world = h.xyz/h.w;
    vec3 normal = normalize(cross(dFdx(world),dFdy(world)));
    vec3 light = vec3(0.0,0.85,0.0)-world;
    float distanceToCore = length(light);
    float falloff = pow(max(1.0-distanceToCore/max(Radius,0.1),0.0),2.0);
    float diffuse = max(dot(normal,normalize(light+vec3(0.0001))),0.0);
    vec3 albedo = texture(SceneSampler,uv).rgb;
    fragColor = vec4(albedo*vec3(1.0,0.30,0.035)*falloff*(0.2+diffuse)*Gain,0.0);
}
