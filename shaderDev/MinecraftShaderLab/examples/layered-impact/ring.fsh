#version 150
in vec2 uv;
uniform float Radius;
uniform float Gain;
uniform vec3 Tint;
out vec4 fragColor;
// 双边缘响应保留环内负空间；不把整张卡片作为发光面。
void main(){
    vec2 p=(uv-0.5)*2.0; float r=length(p); float a=atan(p.y,p.x);
    float edge=abs(r-Radius); float aa=max(fwidth(r),0.002);
    float fine=1.0-smoothstep(0.006,0.006+aa*1.5,edge);
    float halo=exp(-edge*edge/0.0018);
    float breakup=0.62+0.38*sin(a*9.0+Radius*12.0)*sin(a*5.0-Radius*7.0);
    float mask=(fine*0.75+halo*0.2)*breakup*(1.0-smoothstep(0.88,0.98,r));
    fragColor=vec4(Tint*mask*Gain,0.0);
}
