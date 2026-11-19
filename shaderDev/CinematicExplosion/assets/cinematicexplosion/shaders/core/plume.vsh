#version 150
in vec3 Position;
in vec2 UV0;
uniform mat4 ViewProj;
uniform mat3 IViewRotMat;
uniform vec3 Eye;
uniform int InstanceCount;
uniform float Time;
uniform float Mode;
uniform float Spread;
uniform float Size;
uniform float Seed;
out vec2 particleUV;
out vec3 worldPosition;
out vec3 normalRight;
out vec3 normalUp;
flat out float particleAge;
flat out float particleLife;
flat out float particleRandom;

float hash(float n) { return fract(sin(n*127.1+Seed*13.7)*43758.5453); }
vec4 placement(int i) {
    float id = float(i);
    float r = hash(id+1.0);
    float t = max(Time-hash(id+27.0)*0.11, 0.0);
    float angle = id*2.399963+hash(id+17.0)*0.5;
    if (Mode>0.5) {
        float reach = Spread*(0.16+(1.0-exp(-t*2.1))*(2.3+r*0.9));
        return vec4(cos(angle)*reach, 0.12+t*0.19, sin(angle)*reach,
                    Size*(0.2+(1.0-exp(-t*5.0))*(0.42+r*0.21)));
    }
    float lift = 0.22+r*0.77;
    float horizontal = sqrt(max(1.0-lift*lift,0.05));
    vec3 velocity = vec3(cos(angle)*horizontal, lift, sin(angle)*horizontal);
    float travel = Spread*(1.0-exp(-t*2.2))*(1.05+hash(id+9.0)*0.75);
    vec3 center = velocity*travel + vec3(0.0,0.42+t*(0.33+r*0.17),0.0);
    float radius = Size*(0.12+(1.0-exp(-t*7.0))*(0.49+r*0.23)+t*0.12);
    return vec4(center,radius);
}

void main() {
    int slot = gl_VertexID/6;
    int selected = 0;
    // 单批次稳定后向前排序；精确的中心深度，不能消除互穿卡片的交叉。
    for (int i=0; i<18; ++i) {
        if (i>=InstanceCount) break;
        float zi = dot(placement(i).xyz-Eye, IViewRotMat[2]);
        int rank = 0;
        for (int j=0; j<18; ++j) {
            if (j>=InstanceCount) break;
            float zj = dot(placement(j).xyz-Eye, IViewRotMat[2]);
            if (zj<zi || (zj==zi && j<i)) rank++;
        }
        if (rank==slot) { selected=i; break; }
    }
    float id = float(selected);
    float r = hash(id+1.0);
    float birth = hash(id+27.0)*0.11;
    particleAge = Time-birth;
    particleLife = Mode>0.5 ? 1.30+r*0.45 : 3.05+r*0.95;
    particleRandom = r;
    vec4 p = placement(selected);
    float angle = hash(id+39.0)*6.283185 + max(particleAge,0.0)*(r-0.5)*0.18;
    float co = cos(angle), si = sin(angle);
    normalRight = IViewRotMat[0]*co + IViewRotMat[1]*si;
    normalUp = -IViewRotMat[0]*si + IViewRotMat[1]*co;
    vec2 corner = vec2(UV0.x-0.5,0.5-UV0.y)*2.0;
    if (Mode>0.5) {
        normalRight = IViewRotMat[0];
        normalUp = IViewRotMat[1];
        corner.y *= 0.46;
    }
    worldPosition = p.xyz+(normalRight*corner.x+normalUp*corner.y)*p.w;
    particleUV = UV0;
    gl_Position = ViewProj*vec4(worldPosition,1.0);
}
