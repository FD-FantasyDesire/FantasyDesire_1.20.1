#version 150
uniform sampler2D FieldSampler;
uniform sampler2D NormalSampler;
uniform sampler2D DepthSampler;
uniform mat4 InvViewProj;
uniform mat3 IViewRotMat;
uniform vec3 Eye;
uniform vec2 ScreenSize;
uniform float Mode;
uniform float Opacity;
uniform float Emission;
uniform float LightGain;
uniform float Softness;
uniform vec3 SunDirection;
in vec2 particleUV;
in vec3 worldPosition;
in vec3 normalRight;
in vec3 normalUp;
flat in float particleAge;
flat in float particleLife;
flat in float particleRandom;
out vec4 fragColor;

vec2 atlasUV(float frame) {
    vec2 tile = vec2(mod(frame,8.0),floor(frame/8.0));
    // 一格 128 像素；两像素内缩和固定 mip0 防止时序相邻格串色。
    return (tile+mix(vec2(2.0/128.0),vec2(126.0/128.0),particleUV))/8.0;
}
vec4 frameSample(sampler2D source, float frame, float blendFrame) {
    return mix(textureLod(source,atlasUV(floor(frame)),0.0),
               textureLod(source,atlasUV(min(floor(frame)+1.0,63.0)),0.0),blendFrame);
}
void main() {
    if (particleAge<=0.0 || particleAge>=particleLife) discard;
    float progress = clamp(particleAge/particleLife,0.0,1.0);
    float frame = clamp(progress*63.0,0.0,63.0);
    vec4 field = frameSample(FieldSampler,frame,fract(frame));
    float lifeFade = smoothstep(0.0,0.075,particleAge)*(1.0-smoothstep(0.66,1.0,progress));
    float alpha = field.a*Opacity*lifeFade;
    if (alpha<0.002) discard;
    vec2 screenUV = gl_FragCoord.xy/ScreenSize;
    float depth = texture(DepthSampler,screenUV).r;
    if (depth<0.99999) {
        vec4 h = InvViewProj*vec4(screenUV*2.0-1.0,depth*2.0-1.0,1.0);
        vec3 scenePosition = h.xyz/h.w;
        float gap = dot(scenePosition-worldPosition,normalize(worldPosition-Eye));
        alpha *= clamp(gap/max(Softness,0.01),0.0,1.0);
    }
    vec3 mapNormal = normalize(frameSample(NormalSampler,frame,fract(frame)).xyz*2.0-1.0);
    vec3 normal = normalize(normalRight*mapNormal.x+normalUp*mapNormal.y+IViewRotMat[2]*mapNormal.z);
    float sun = max(dot(normal,normalize(SunDirection)),0.0);
    vec3 smokeTint = Mode>0.5 ? vec3(0.26,0.21,0.16) : vec3(0.105,0.12,0.14);
    vec3 smoke = smokeTint*(0.55+sun*0.9)*(0.72+field.b*0.4);
    vec3 toCore = vec3(0.0,0.75,0.0)-worldPosition;
    float warmth = LightGain*exp(-dot(toCore,toCore)*0.30);
    smoke += vec3(0.8,0.155,0.015)*warmth*(0.3+max(dot(normal,normalize(toCore+vec3(0.0001))),0.0));
    float heat = clamp(field.r*(0.92+particleRandom*0.18),0.0,1.0);
    float fireMask = smoothstep(0.34,0.70,heat)*Emission;
    vec3 fire = mix(vec3(0.58,0.025,0.001),vec3(3.0,0.68,0.035),smoothstep(0.28,0.83,heat));
    fire = mix(fire,vec3(4.2,2.5,0.75),smoothstep(0.80,1.0,heat));
    fragColor = vec4((smoke+fire*fireMask)*alpha,alpha);
}
