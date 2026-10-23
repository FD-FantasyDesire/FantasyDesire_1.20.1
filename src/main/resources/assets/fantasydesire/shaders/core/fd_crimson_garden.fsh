#version 150
in vec3 viewPosition;
in vec3 viewNormal;
in vec3 fieldPosition;
in float emergence;
in float stage;
flat in int material;
flat in int nodeId;
uniform float TimeSeconds; // 游戏秒。
uniform float Radius;
uniform float GrowthStep;
uniform float CaptureScale;
uniform float CenterRangeScale;
uniform float NodeCount;
uniform float NodeX[25];
uniform float NodeY[25];
uniform float NodeZ[25];
uniform float NodeParents[25];
uniform float NodeStages[25];
uniform float NodeAges[25]; // 游戏 tick。
uniform float NodeSeeds[25]; // 与花体共用的固定形态种子。
uniform float Reveal;
uniform float Opacity;
uniform float Charge; // 冻结或实时伤害池比例，0—1。
uniform float FinaleAge; // 游戏 tick，-1 为捕猎。
uniform float Cancelled;
uniform float GrowthAge; // 上次吞噬经过的游戏 tick。
uniform float PulseSeconds;
out vec4 fragColor;
#moj_import <fantasydesire:fd_crimson_field.glsl>
void main() {
    float coverage=Opacity*smoothstep(0.0,.04,emergence);
    if(coverage<.001)discard;
    vec3 n=normalize(viewNormal),v=normalize(-viewPosition);
    float rim=pow(1.0-abs(dot(n,v)),1.6);
    float t=TimeSeconds;
    float flow=pow(.5+.5*sin(fieldPosition.y*8.0-length(fieldPosition.xz)*2.5+t*5.0),8.0);
    float growth=exp(-max(0.0,GrowthAge)*.15);
    float pulse=pow(.5+.5*cos(6.283185*t/max(PulseSeconds,.25)-length(fieldPosition.xz)*.6),12.0);
    float alpha=.62;
    vec3 dark=vec3(.024,.0005,.003);
    vec3 emission=vec3(.4,.002,.016)*(.7+.1*stage+.5*Charge);
    if(material==6) {
        float mask=fieldCoverage(fieldPosition);
        if(mask<.0001)discard;
        if(FinaleAge>=0.0&&Cancelled<.5)coverage*=1.0-smoothstep(20.0,40.0,FinaleAge);
        fragColor=crimsonSurface(fieldPosition,t,coverage*mask);
        return;
    } else if(material==7) {
        int parent=clamp(int(NodeParents[nodeId]+.5),0,24);
        vec3 a=node(nodeId),b=node(parent);
        float along=length(fieldPosition-a)/max(length(b-a),.001);
        float speed=FinaleAge>=0.0?-FinaleAge*.4:t*3.0;
        float stream=pow(.5+.5*cos(along*18.0+speed),12.0);
        alpha=.65;emission=vec3(.65,.004,.028)*(.5+stream+Charge);
    } else if(material==3) {
        alpha=.84;emission*=.7+.8*rim+flow*.4+growth+pulse*.08;
        dark=vec3(.04,.0004,.005);
    } else if(material==4) {
        alpha=.65;emission=vec3(.9,.012,.055)*(1.0+.5*Charge+.12*stage+rim*.4+growth);
    } else if(material==2) {
        alpha=.72;emission*=.4+flow*.4+rim*.4;
    } else if(material==8||material==11) {
        float age=max(0.0,FinaleAge-20.0);
        float fade=1.0-smoothstep(10.0,20.0,age);
        vec3 p=fieldPosition*1.8;
        float turbulence=.5+.25*sin(p.x*2.1+sin(p.z*2.4)+t*7.0)+.25*sin(p.y*3.0-p.z+t*4.0);
        float veins=pow(clamp(turbulence,0.0,1.0),3.0);
        alpha=(material==8?.90:.24)*fade;
        dark=vec3(.001,0,.001);
        emission=vec3(.75,.006,.032)*fade*(material==8?.04+.32*rim: .12+veins*.60+rim*.40);
    } else if(material==5) {
        alpha=.10;emission=vec3(1.5,.16,.25)*(1.1+.4*Charge);
    } else if(material==10) {
        alpha=.025;emission=vec3(.42,.008,.035);
    } else if(material==12) {
        alpha=.015;emission=vec3(.22,.005,.025);
    } else if(material==13) {
        alpha=.18;emission=vec3(1.0,.80,.84)*1.8;
    } else {
        alpha=.65;emission=vec3(.7,.003,.03)*(.6+flow+growth);
    }
    if(FinaleAge>=0.0&&Cancelled<.5) {
        if(material==6||material==7)coverage*=1.0-smoothstep(20.0,40.0,FinaleAge);
        if(nodeId==0&&material>=2&&material<=4)emission*=1.0+pow(clamp(FinaleAge/20.0,0.0,1.0),3.0)*3.0;
    }
    float a=clamp(alpha*coverage,0.0,1.0);
    // 预乘暗部覆盖 + 独立红色发光；ONE / ONE_MINUS_SRC_ALPHA，保留目标 alpha。
    fragColor=vec4(dark*a+emission*coverage,a);
}
