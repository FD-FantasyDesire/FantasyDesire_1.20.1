#version 150
uniform sampler2D DepthSampler;
uniform sampler2D BlockDepthSampler;
uniform mat4 InvViewProj;
uniform vec3 FieldCenter; // 中心相对摄像机的位置，格。
uniform vec2 DepthUvScale;
uniform float TimeSeconds;
uniform float Radius;
uniform float GrowthStep;
uniform float CaptureScale;
uniform float NodeCount;
uniform float NodeX[25];
uniform float NodeY[25];
uniform float NodeZ[25];
uniform float NodeParents[25];
uniform float NodeStages[25];
uniform float NodeAges[25];
uniform float PulseSeconds;
uniform float Reveal;
uniform float Opacity;
uniform float Charge;
uniform float FinaleAge; // 游戏 tick，-1 为捕猎。
uniform float Cancelled;
uniform float GrowthAge;
in vec2 texCoord0;
out vec4 fragColor;
#moj_import <fantasydesire:fd_crimson_field.glsl>
vec3 reconstruct(vec2 uv,float depth) {
    vec4 p=InvViewProj*vec4(uv*2.0-1.0,depth*2.0-1.0,1.0);
    return p.xyz/(abs(p.w)<.000001?.000001:p.w);
}
void main() {
    vec2 uv=texCoord0*DepthUvScale;
    float depth=texture(DepthSampler,uv).r,blockDepth=texture(BlockDepthSampler,uv).r;
    vec3 block=reconstruct(texCoord0,blockDepth),scene=reconstruct(texCoord0,depth);
    if(Opacity<=.001||FinaleAge>=40.0)discard;
    if(blockDepth>=.99999||length(block)>length(scene)+.025)discard;
    vec3 p=block-FieldCenter;
    int owner;float mask=fieldCoverage(p,owner);
    if(mask<=.0001)discard;
    float coverage=Opacity*mask;
    float radial=length(p-node(owner))/max(captureRadius(owner),1.0)*.7;
    coverage*=smoothstep(radial,radial+.25,owner==0?Reveal:smoothstep(0.0,12.0,NodeAges[owner]));
    if(FinaleAge>=0.0&&Cancelled<.5)coverage*=1.0-smoothstep(20.0,40.0,FinaleAge);
    // 高度参与连续纹理坐标，台阶、坡面和墙面自然延续；不染实体或天空。
    vec2 energy=fluid(p,TimeSeconds,owner);
    float alpha=(.97+.015*Charge)*coverage;
    vec3 emission=vec3(.22,.0008,.012)*(.012+energy.x*.14)+vec3(.46,.0015,.023)*energy.y*(.65+.35*Charge);
    emission+=vec3(.024,.0002,.002)*energy.x*exp(-max(0.0,GrowthAge)*.15);
    emission*=.96+.04*cos(6.283185*TimeSeconds/max(PulseSeconds,.25));
    fragColor=vec4(vec3(.0022,.00015,.0008)*alpha+emission*coverage,alpha);
}
