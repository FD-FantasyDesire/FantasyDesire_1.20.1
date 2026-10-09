#version 150
#moj_import <fantasydesire:fd_cosmic_cleave_common.glsl>
out vec4 fragColor;
uniform int InstanceOffset;
uniform int DataRows;

// 每页 99 列 RGBA32F：20 个星屑槽、七列几何/时钟/颜色、32 列公共景观方向与变体。
// 按真实游戏秒数解析每 tick 出生的星屑，只保留最近 20 个候选，不创建额外粒子对象。
void main() {
    int globalIndex=(int(gl_FragCoord.x)/99)*max(DataRows,32)+int(gl_FragCoord.y);
    int i=globalIndex-InstanceOffset,column=int(gl_FragCoord.x)%99,k=column/3;
    fragColor=vec4(0);
    if(i<0 || i>=clamp(InstanceCount,0,32))return;
    if(column>=67) {
        int landmark=(column-67)/2;
        fragColor=vec4(column%2==1?sceneryDirection(landmark):hash23(vec2(float(landmark)*19.7,Seed*2.13)),1);
        return;
    }
    float time=RepeatPreview!=0?mod(max(EffectTime,0.0),3.8):EffectTime;
    initializeRift(i,time);
    if(column==60){fragColor=vec4(center,age);return;}
    if(column>=61 && column<=63){fragColor=vec4(basis[column-61],0);return;}
    if(column==64){fragColor=size;return;}
    if(column==65){fragColor=vec4(opening,cutHead,distanceScale,lifeFade);return;}
    if(column==66){fragColor=vec4(edgeColor,1);return;}
    if(LeakStrength<=0.0 || realAge<0.0 || realAge>=duration)return;
    float emissionEnd=duration-min(duration*(0.55/2.9),1.0);
    float lastTick=min(floor(realAge*20.0),ceil(emissionEnd*20.0)-1.0);
    float birthTick=lastTick-mod(lastTick-float(k)+20.0,20.0);
    if(birthTick<0.0)return;
    float birth=birthTick*0.05;
    vec3 h=hash23(vec2(birthTick*13.7,size.w*3.1));
    float elapsed=realAge-birth,life=0.68+h.z*0.32;
    if(elapsed<=0.0 || elapsed>=life)return;
    vec3 p=leakPosition(i,k,birth,elapsed,h);
    if(column%3==0)fragColor=vec4(p,0.018+h.z*0.023);
    else if(column%3==1) {
        vec3 along=p-leakPosition(i,k,birth,max(elapsed-0.09,0.0),h);
        float fade=smoothstep(0.0,0.06,elapsed)*(1.0-smoothstep(life*0.40,life,elapsed));
        fragColor=vec4(along,fade);
    } else fragColor=vec4(mix(vec3(0.34,0.72,1.0),vec3(0.80,0.45,1.0),h.y),1);
}
