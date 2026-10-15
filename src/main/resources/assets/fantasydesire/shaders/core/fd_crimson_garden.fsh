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
uniform float BranchRadius;
uniform float BandWidth; // 完整带宽，格。
uniform float HalfHeight;
uniform float NodeCount;
uniform float NodeX[25];
uniform float NodeY[25];
uniform float NodeZ[25];
uniform float NodeParents[25];
uniform float Reveal;
uniform float Opacity;
uniform float Charge; // 冻结或实时伤害池比例，0—1。
uniform float FinaleAge; // 游戏 tick，-1 为捕猎。
uniform float Cancelled;
uniform float GrowthAge; // 上次吞噬经过的游戏 tick。
uniform float PulseSeconds;
out vec4 fragColor;
vec3 node(int i){return vec3(NodeX[i],NodeY[i],NodeZ[i]);}
float boundary(vec3 p) {
    float result=1000.0;
    for(int i=0;i<25;i++) {
        if(float(i)>=NodeCount)break;
        vec3 a=node(i);
        if(abs(p.y-a.y)<=HalfHeight+.04)result=min(result,length(p.xz-a.xz)-(i==0?Radius:BranchRadius));
        int parent=int(NodeParents[i]+.5);
        if(i>0&&parent>=0&&parent<i) {
            vec3 b=node(parent),d=b-a;
            float t=clamp(dot(p.xz-a.xz,d.xz)/max(dot(d.xz,d.xz),.00001),0.0,1.0);
            vec3 q=mix(a,b,t);
            if(abs(p.y-q.y)<=HalfHeight+.04)result=min(result,length(p.xz-q.xz)-BandWidth*.5);
        }
    }
    return result;
}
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
        float edge=boundary(fieldPosition);
        if(edge>0.0)discard;
        float soft=smoothstep(0.0,.55,-edge);
        float reveal=smoothstep(length(fieldPosition.xz)/max(Radius,1.0)*.7,
                               length(fieldPosition.xz)/max(Radius,1.0)*.7+.25,Reveal);
        // 新分支不会被中心径向展开截断。
        if(length(fieldPosition.xz)>Radius)reveal=1.0;
        coverage*=soft*reveal;
        alpha=.17+.12*Charge;
        float veins=pow(.5+.5*sin(fieldPosition.x*2.7+sin(fieldPosition.z*3.1)+t*1.4),22.0);
        emission=vec3(.12,.0006,.006)*(.3+.8*Charge+veins*.7+pulse*.3+growth*.4);
        dark=vec3(.035,.0007,.006);
    } else if(material==7) {
        int parent=clamp(int(NodeParents[nodeId]+.5),0,24);
        vec3 a=node(nodeId),b=node(parent);
        float along=length(fieldPosition-a)/max(length(b-a),.001);
        float speed=FinaleAge>=0.0?-FinaleAge*.4:t*3.0;
        float stream=pow(.5+.5*cos(along*18.0+speed),12.0);
        alpha=.65;emission=vec3(.65,.004,.028)*(.5+stream+Charge);
    } else if(material==3) {
        alpha=.84;emission*=.7+.8*rim+flow*.4+growth;
        dark=vec3(.04,.0004,.005);
    } else if(material==4) {
        alpha=.65;emission=vec3(.9,.012,.055)*(1.0+.5*Charge+.12*stage+rim*.4+growth);
    } else if(material==2) {
        alpha=.72;emission*=.4+flow*.4+rim*.4;
    } else if(material==8) {
        float r=length(fieldPosition-vec3(0,2,0));
        float age=max(0.0,FinaleAge-20.0);
        float ring=exp(-pow((r-(2.5+age*.35))/.45,2.0));
        alpha=.97*exp(-age*.65);
        dark=vec3(.001,0,.001);
        emission=vec3(1.6,.008,.04)*ring*exp(-age*.5);
    } else if(material==9) {
        alpha=.15;emission=vec3(.9,.006,.034)*(1.0-smoothstep(20.0,40.0,FinaleAge));
    } else if(material==5||material==10) {
        alpha=.25;emission=vec3(1.0,.04,.1)*(1.0+Charge);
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