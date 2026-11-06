#version 150
#moj_import <fantasydesire:fd_rainbow_common.glsl>

in vec3 Position;
in vec2 UV0;
uniform mat4 InverseViewProjection;
uniform vec3 CameraPosition;
uniform vec2 ScreenSize;
uniform int InstanceCount;
out vec2 stripUV;
out vec3 glowColor;
out float glowLife;

// 气旋线带使用固定 20 格母形；束轴只负责方向剪切，实际端点负责裁切。
// 因此远近目标不会把螺旋间距按整段光路拉伸或压缩。
const float FILAMENT_SHAPE_LENGTH = 20.0;

vec3 filamentPoint(vec3 source, vec3 target, vec3 axis, vec3 radial, float distance, float extent) {
    float clipped = min(distance, extent);
    float radialFade = 1.0 - smoothstep(extent - 0.08, extent + 0.08, distance);
    vec3 center = source + axis * clipped;
    center = mix(center, target, step(extent, distance));
    return center + radial * radialFade;
}

float filamentClip(float distance, float extent) {
    return 1.0 - smoothstep(extent - 0.08, extent + 0.08, distance);
}

vec3 ringPoint(vec3 center, vec3 side, vec3 up, float radius, float a) {
    return center + (side*cos(a)+up*sin(a))*radius;
}
// 每个槽只生成一条有限线段；不活动的槽移出裁剪域且输出零强度。
void segmentAt(int id, float f, float t, vec3 axis, vec3 side, vec3 up, float extent,
               out vec3 p, out vec3 color, out float width, out float opacity) {
    float sc = safeScale(), fire = firingAt(t), charge = chargeAt(t), hit = hitAt(t);
    color = vec3(0); width = 0.02*sc; opacity = 0.0; p = Target;
    if (id < 384) {
        int strand = id / 64;
        float u = (float(id % 64)+f)/64.0;
        float phase = u*TAU*2.8 - animationTime(t)*6.4 + float(strand)*TAU/6.0;
        float radius = (0.74+0.13*sin(u*19.0-animationTime(t)*11.0+float(strand)))*sc;
        float distance = u * FILAMENT_SHAPE_LENGTH * travelAt(t);
        p = filamentPoint(Source,Target,axis,(side*cos(phase)+up*sin(phase))*radius,distance,extent);
        color = spectrum(float(strand)/6.0+u*0.16-animationTime(t)*0.05)*2.8;
        width = 0.027*sc;
        opacity = fire*smoothstep(0.0,0.035,u)*(1.0-smoothstep(0.97,1.0,u))*filamentClip(distance,extent);
    } else if (id < 672) {
        int ring = (id-384)/96;
        float a = (float((id-384)%96)+f)*TAU/96.0;
        float size = (1.25+float(ring)*0.47)*sc*(0.75+charge*0.25);
        vec3 center = Source+axis*(float(ring)-1.0)*0.37*sc;
        p = ringPoint(center,side,up,size,a);
        color = spectrum(a/TAU+float(ring)*0.15-animationTime(t)*0.08)*2.0;
        opacity = (charge*1.4+fire*0.8)*(0.40+0.60*pow(max(sin(a*6.0-animationTime(t)*3.0+float(ring)),0.0),0.35));
        width = (ring==1 ? 0.035 : 0.018)*sc;
    } else if (id < 1056) {
        int wave = (id-672)/96;
        float a = (float((id-672)%96)+f)*TAU/96.0;
        float age = waveAge(t,wave), radius = waveRadius(age);
        p = Target+vec3(cos(a)*radius,0.10*sc,sin(a)*radius);
        color = spectrum(a/TAU+float(wave)*0.18-animationTime(t)*0.08)*3.3;
        opacity = waveLife(age);
        width = (0.040+max(age,0.0)*0.017)*sc;
    } else if (id < 1184) {
        float k = float(id-1056), group = floor(k/32.0);
        float birth = HIT_TIME + group*0.55 + hash11(k+70.0)*0.24;
        float age = animationTime(t)-birth;
        if(ContinuousBeam != 0 && age >= 0.0) age=mod(age,2.52);
        float a = hash11(k+3.0)*TAU;
        float speed = 2.2+hash11(k+19.0)*4.8;
        vec3 velocity = vec3(cos(a)*speed,2.4+hash11(k+53.0)*5.5,sin(a)*speed)*sc;
        float tail = mix(max(0.0,age-0.075),max(age,0.0),f);
        p = Target+velocity*tail+vec3(0,(0.2-3.3*tail*tail)*sc,0);
        color = spectrum(hash11(k+13.0))*3.0 + vec3(0.35);
        width = mix(0.010,0.025,hash11(k+41.0))*sc;
        opacity = smoothstep(0.0,0.03,age)*(1.0-smoothstep(0.6,1.7,age))*smoothstep(0.02,0.15,p.y-Target.y);
    } else if (id < 1440) {
        int orbit = (id-1184)/64;
        float a = (float((id-1184)%64)+f)*TAU/64.0+animationTime(t)*(0.5+float(orbit)*0.23);
        // 蓄力环只在光束横截面内旋转；混入axis会使环面法线偏离照射方向。
        vec3 u = normalize(side*cos(float(orbit)*1.7)+up*sin(float(orbit)*1.7));
        vec3 v = cross(u,axis);
        float radius = (1.0+float(orbit)*0.27)*sc*(0.25+0.75*charge);
        p = ringPoint(Source+axis*(float(orbit)-1.5)*.28*sc,u,v,radius,a);
        color = spectrum(float(orbit)*0.24+a*0.08)*2.6;
        opacity = charge*(0.3+0.7*pow(max(sin(a*3.0-animationTime(t)*4.0),0.0),0.5));
        width = 0.024*sc;
    } else if (id < 1632) {
        int branch = (id-1440)/8;
        float u = (float((id-1440)%8)+f)/8.0;
        float a = float(branch)*TAU/24.0;
        float r = (0.75+u*(2.0+hash11(float(branch)+42.0)*1.9))*sc;
        a += sin(u*16.0+float(branch)*3.7)*u*0.065;
        p = Target+vec3(cos(a)*r,0.055*sc,sin(a)*r);
        color = spectrum(float(branch)/24.0+animationTime(t)*0.08)*2.0;
        opacity = hit*(1.0-u)*0.8;
        width = 0.015*sc;
    } else if (id < 1824) {
        int collar = (id-1632)/64;
        float a = (float((id-1632)%64)+f)*TAU/64.0;
        float travel = fract(animationTime(t)*1.25+float(collar)/3.0);
        float distance = FILAMENT_SHAPE_LENGTH*travel*travelAt(t);
        vec3 center = filamentPoint(Source,Target,axis,vec3(0),distance,extent);
        float radius = (0.78+0.25*sin(travel*PI))*sc;
        p = ringPoint(center,side,up,radius,a);
        color = spectrum(a/TAU+travel*0.5-animationTime(t)*0.1)*1.7;
        opacity = fire*sin(travel*PI)*0.6*filamentClip(distance,extent);
        width = 0.018*sc;
    } else if (id < 2016) {
        int petal = (id-1824)/8;
        float u = (float((id-1824)%8)+f)/8.0;
        float a = float(petal)*TAU/24.0+animationTime(t)*0.14;
        float spread = 1.8+hash11(float(petal)+18.0)*1.8;
        float r = (0.20+u*spread)*sc;
        a += sin(u*37.0+float(petal)*11.2)*sin(u*PI)*0.085;
        float y = sin(u*PI)*(1.1+hash11(float(petal)+63.0)*2.2)*sc;
        y *= 0.86+0.14*sin(u*52.0+float(petal)*3.1-animationTime(t)*4.0);
        p = Target+vec3(cos(a)*r,y+0.10*sc,sin(a)*r);
        color = spectrum(float(petal)/24.0+u*0.23-animationTime(t)*0.1)*2.6;
        opacity = hit*(1.0-u)*(0.6+0.4*sin(u*23.0-animationTime(t)*20.0+float(petal)));
        width = 0.022*sc;
    } else {
        float k = float(id-2016), a = k*TAU/32.0+animationTime(t)*0.25;
        float r = (3.4-2.7*sat(t/1.25))*sc;
        vec3 direction = normalize(side*cos(a)+up*sin(a)+axis*sin(k*2.4)*0.45);
        p = Source+direction*(r+mix(0.0,0.35,f)*sc);
        color = spectrum(k/32.0-animationTime(t)*0.1)*3.0;
        opacity = charge;
        width = 0.015*sc;
    }
}
void main() {
    int id = gl_VertexID/6;
    float along = UV0.x, across = UV0.y*2.0-1.0;
    float t = effectTime();
    vec3 axis, side, up;
    float extent;
    beamBasis(axis,side,up,extent);
    vec3 a,b,ca,cb;
    float wa,wb,oa,ob;
    segmentAt(id,0.0,t,axis,side,up,extent,a,ca,wa,oa);
    segmentAt(id,1.0,t,axis,side,up,extent,b,cb,wb,ob);
    vec3 middle = (a+b)*0.5;
    vec3 tangent = b-a;
    vec3 eyeDirection = middle-CameraPosition;
    vec3 perpendicular = cross(tangent,eyeDirection);
    perpendicular /= max(length(perpendicular),0.00001);
    float pixelWidth = length(eyeDirection)*1.1/max(ScreenSize.y,1.0);
    float width = max(mix(wa,wb,along),pixelWidth);
    // 片元承担亮芯/光晕，载体两侧保留四倍宽度供自然衰减。
    vec3 world = mix(a,b,along)+perpendicular*across*width*4.0;
    gl_Position = inverse(InverseViewProjection)*vec4(world,1.0);
    stripUV = vec2(along,across);
    glowColor = mix(ca,cb,along);
    glowLife = mix(oa,ob,along)*alive(t)*clamp(Intensity,0.0,3.0);
    if (InstanceCount < 1 || t <= 0.0 || (ContinuousBeam == 0 && t >= END_TIME) || Intensity <= 0.0 || extent < 0.01 || glowLife <= 0.0001) {
        gl_Position = vec4(2,2,2,1); glowLife = 0.0;
    }
}
