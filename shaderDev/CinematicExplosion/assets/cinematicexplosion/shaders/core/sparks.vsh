#version 150
in vec3 Position;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Time;
uniform float Seed;
out vec2 uv;
flat out float visibility;
flat out float randomValue;
float hash(float n) { return fract(sin(n*127.1+Seed*13.7)*43758.5453); }
void main() {
    float id = float(gl_VertexID/6);
    float r = hash(id+1.0);
    float t = Time-hash(id+47.0)*0.085;
    float a = max(t,0.0);
    float angle = hash(id+9.0)*6.283185;
    float lift = 0.16+hash(id+5.0)*0.84;
    vec3 direction = vec3(cos(angle)*sqrt(1.0-lift*lift),lift,sin(angle)*sqrt(1.0-lift*lift));
    vec3 velocity = direction*(3.0+r*7.5);
    float drag = (1.0-exp(-a*1.7))/1.7;
    vec3 position = vec3(0.0,-0.94,0.0)+velocity*drag-vec3(0.0,2.8*a*a,0.0);
    vec3 v = velocity*exp(-a*1.7)-vec3(0.0,5.6*a,0.0);
    float lifetime = 0.65+r*1.55;
    visibility = (t>0.0 && position.y>-1.38) ? (1.0-smoothstep(lifetime*.55,lifetime,t)) : 0.0;
    vec4 p = ModelViewMat*vec4(position,1.0);
    vec2 motion = (mat3(ModelViewMat)*v).xy;
    vec2 axis = normalize(motion+vec2(0.0001));
    vec2 side = vec2(-axis.y,axis.x);
    uv = UV0;
    p.xy += axis*(UV0.x-0.5)*(0.035+length(v)*0.022)+side*(UV0.y-0.5)*(0.013+r*0.013);
    gl_Position = ProjMat*p;
    randomValue = r;
}
