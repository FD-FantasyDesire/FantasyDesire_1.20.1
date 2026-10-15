#version 150

in vec4 vertexColor;
in vec2 effectUV;
out vec4 fragColor;

// Mode：0 蓄能核、1 持续相向能流、2 交锋、3 爆发、4 交锋时的相向脉冲。
uniform int Mode;
uniform float TimeSeconds; // 24000 tick 周期内的游戏秒，仅用于持续流动。
uniform float AgeTicks;    // 网络事件发生后的 tick，生命周期不随 TimeSeconds 回绕。
uniform float Charge;     // [0,1] 服务端蓄能进度。
uniform float Strength;
uniform float RollRadians;
uniform float Radius;      // 世界格，爆发实际伤害半径。
uniform vec2 Extent;       // 承载面半宽、半高，世界格；UV 域为 [-1,1]。

const float TAU = 6.2831853;
const vec3 CYAN = vec3(0.13, 0.72, 1.0);
const vec3 VIOLET = vec3(0.61, 0.19, 1.0);
const vec3 PEARL = vec3(0.83, 0.94, 1.0);

float hash(float n) { return fract(sin(n * 127.1 + 31.7) * 43758.5453); }
float noise(vec2 p) {
    vec2 cell=floor(p), f=fract(p);
    f=f*f*(3.0-2.0*f);
    float n=cell.x+cell.y*57.0;
    return mix(mix(hash(n),hash(n+1.0),f.x),mix(hash(n+57.0),hash(n+58.0),f.x),f.y);
}
float angle(vec2 p) { return dot(p,p) < 1e-10 ? 0.0 : atan(p.y,p.x); }
float softLine(float d, float width) {
    float w = max(width, max(fwidth(d) * 0.7, 0.0005));
    return exp(-min(80.0, d*d/(w*w)));
}
float softLineAA(float d,float width,float aa) {
    float w=max(width,max(aa,0.0005));
    return exp(-min(80.0,d*d/(w*w)));
}
mat2 rotation(float a) { return mat2(cos(a), -sin(a), sin(a), cos(a)); }

// 不绘制固定圆环：两股反向弯曲的能量丝包裹光核，随着蓄能逐渐收紧、变亮。
vec3 chargeCore(vec2 p) {
    float r = length(p), a = angle(p), t = TimeSeconds;
    float scale = 0.46 + Charge * 0.34;
    float curl = sin(a * 3.0 + t * 2.1) * 0.065 + sin(a * 5.0 - t * 1.7) * 0.032;
    float orbit = scale + curl;
    float crescent = pow(0.5 + 0.5 * sin(a * 2.0 - t * 3.0), 3.0);
    float filaments = softLine(r - orbit, 0.018) * crescent;
    float halo = softLine(r - orbit, 0.11) * crescent;
    float inner = softLine(r - scale * 0.66 - 0.06 * sin(a * 2.0 + t * 3.0), 0.013)
            * pow(0.5 + 0.5 * cos(a * 2.0 + t * 2.0), 4.0);
    float turbulent = noise(p*6.0+vec2(t*0.5,-t*0.35));
    float cloud = exp(-r*r/(scale*scale*0.85))
            * (0.35 + 0.65*turbulent) * (0.65+0.35*sin(a*3.0+r*14.0-t*2.6));
    float core = exp(-r*r/(0.014 + Charge*0.035));
    vec3 energy = mix(CYAN, VIOLET, 0.5 + 0.5*sin(a + t*0.6));
    return energy * (halo*0.18 + cloud*0.22 + filaments*0.58 + inner*0.36)
            * (0.32 + Charge*0.9) + PEARL * core * (0.3 + Charge*0.9);
}

vec3 flow(vec2 uv, bool impulse) {
    float u = uv.x * 0.5 + 0.5, y = uv.y * Extent.y;
    float envelope = smoothstep(0.0,0.12,u) * (1.0-smoothstep(0.9,1.0,u));
    float time = TimeSeconds;
    float ripple = sin(u*9.0-time*5.2)*0.055*sin(u*3.1415926);
    float fork = sin(u*5.0+time*3.7)*0.11*sin(u*3.1415926);
    float filament = softLine(y-ripple, 0.012) + softLine(y+fork,0.009)*0.55;
    float glow = softLine(y-ripple,0.075)*0.19 + softLine(y+fork,0.055)*0.08;
    float packet = softLineAA(fract(u*2.0-time*1.7)-0.72,0.15,fwidth(u)*1.4);
    float gain = 0.16 + Charge*0.32 + packet*(0.15+Charge*0.3);
    if (impulse) {
        float head = clamp(AgeTicks/2.0,0.0,1.0);
        gain = softLine(u-head,0.22) * max(0.0,1.0-AgeTicks/8.0)*1.1;
    }
    return (vertexColor.rgb*(filament*0.48+glow) + PEARL*filament*0.15) * envelope * gain;
}

// 弧形双刃相向掠过，共用本体滚转在屏幕上的投影角；亮芯和余辉分开控制。
vec3 clash(vec2 point) {
    float age = AgeTicks;
    if (age < 0.0 || age >= 8.0) return vec3(0.0);
    float life = pow(1.0-age/8.0,1.6);
    vec2 p = rotation(RollRadians) * point;
    float travel = 0.28*(1.0-clamp(age/2.0,0.0,1.0));
    float taper = pow(max(0.0,1.0-p.x*p.x/4.0),1.5);
    float curve = 0.32*(p.x*p.x-0.7);
    float d1 = p.y-curve-travel, d2 = p.y+curve+travel;
    float blade1 = softLine(d1,0.027)*taper, blade2 = softLine(d2,0.027)*taper;
    vec3 cuts = CYAN*(blade1*0.65+softLine(d1,0.16)*taper*0.2)
            + VIOLET*(blade2*0.65+softLine(d2,0.16)*taper*0.2);
    float flash = exp(-dot(p,p)/(0.12+age*0.04)) * exp(-age*0.75);
    float rays = softLine(p.y,0.024)*exp(-abs(p.x)*1.1)*exp(-age*0.7);
    return (cuts + PEARL*((blade1+blade2)*0.55+flash*1.6+rays*0.4))*life;
}

// 扩散波由扭曲薄壳、放射裂光与有限数量的碎光组成；不在承载面边缘残留。
vec3 burst(vec2 world) {
    float age = AgeTicks;
    if (age < 0.0 || age >= 24.0) return vec3(0.0);
    float life = pow(1.0-age/24.0,1.7);
    float progress = clamp(age/18.0,0.0,1.0);
    float wave = 0.04 + 0.92*(1.0-pow(1.0-progress,3.0));
    vec2 p = world/max(Radius,0.1);
    float r = length(p), a = angle(p);
    float warp = (sin(a*7.0-age*0.12)*0.009 + sin(a*13.0+age*0.18)*0.006)
            * min(1.0,age/3.0);
    float d = r-wave-warp;
    float lobes = 0.6+0.4*sin(a*5.0-age*0.16);
    float shell = softLine(d,0.008+0.02*(1.0-progress))*lobes;
    float wake = softLine(d+0.03,0.045)*(0.35+0.65*lobes);
    float flames = pow(0.5+0.5*sin(a*17.0+sin(a*5.0)*2.0),8.0)
            * softLine(r-wave*0.74,0.15)*smoothstep(0.0,3.0,age);
    float plasma = noise(p*12.0-vec2(age*0.035,age*0.06));
    float veil = softLine(d+0.12,0.14)*pow(plasma,2.0)*0.22;
    vec3 hue = mix(CYAN,VIOLET,0.5+0.5*sin(a*2.0+0.6));
    vec3 light = hue*(shell*0.5+wake*0.18+flames*0.22+veil) + PEARL*shell*0.3;
    // 18 个稳定碎光槽位，只检查当前扇区及两个邻居。
    // 角向支持域 <=0.25 rad，小于槽距 0.349 rad；考虑最大 0.18 rad 偏移后仍只需三个候选。
    float sector=floor(mod(a,TAU)*18.0/TAU);
    // 不能对含 floor/hash 的候选距离求导，否则槽位切换会把抗锯齿宽度拉成整片虚线。
    float radialAA=fwidth(r)*0.7;
    float angularAA=min(0.025,max(length(dFdx(p)),length(dFdy(p)))/max(r,0.05)*0.7);
    for (int offset=-1; offset<=1; offset++) {
        float seed=mod(sector+float(offset),18.0), direction=seed*TAU/18.0+hash(seed)*0.18;
        float reach = wave*(0.65+hash(seed+3.0)*0.35);
        float across=mod(a-direction+TAU*0.5,TAU)-TAU*0.5, along=r-reach;
        float angularMask=1.0-smoothstep(0.16,0.25,abs(across));
        float spark=softLineAA(across,0.008,angularAA)*softLineAA(along,0.028+progress*0.055,radialAA)*angularMask;
        float glow=softLineAA(across,0.035,angularAA)*softLineAA(along,0.055+progress*0.06,radialAA)*angularMask;
        light += mix(CYAN,VIOLET,hash(seed+8.0))*(spark*0.62+glow*0.065);
    }
    float flash = exp(-r*r/(0.012+0.045*exp(-age*0.25)))*exp(-age*0.6);
    float cross = softLine(p.y,0.002)*exp(-abs(p.x)*5.0)*exp(-age*0.65)
            + softLine(p.x,0.002)*exp(-abs(p.y)*7.0)*exp(-age*0.65);
    light += PEARL*(flash*1.7+cross*0.28);
    return light*life*Strength;
}

void main() {
    vec2 p = effectUV*Extent;
    vec3 emission;
    if (Mode==0) emission=chargeCore(p);
    else if (Mode==1 || Mode==4) emission=flow(effectUV,Mode==4);
    else if (Mode==2) emission=clash(p);
    else if (Mode==3) emission=burst(p);
    else emission=vec3(0.0);
    float border=1.0-smoothstep(0.9,0.995,max(abs(effectUV.x),abs(effectUV.y)));
    emission *= border*vertexColor.a;
    if (Mode!=1 && Mode!=4) emission*=vertexColor.rgb;
    // 已预乘的发光颜色；JSON 与 Java 均使用 ONE/ONE，不二次乘 alpha。
    float alpha=clamp(max(emission.r,max(emission.g,emission.b)),0.0,1.0);
    fragColor=vec4(emission,alpha);
}
