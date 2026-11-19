#version 150
in vec2 uv;
uniform float Radius;
uniform float Gain;
uniform vec3 Tint;
out vec4 fragColor;
// 有限支撑的辉光与尖核；Radius 使用 UV 半径，Gain 为无量纲强度。
void main(){
    vec2 p=uv-0.5; float r=length(p)/max(Radius,0.001);
    float halo=exp(-r*r*4.0)*(1.0-smoothstep(1.2,1.8,r));
    float core=exp(-r*r*65.0);
    float cross=exp(-abs(p.x)*90.0)*exp(-abs(p.y)*16.0)+exp(-abs(p.y)*95.0)*exp(-abs(p.x)*18.0);
    vec3 energy=(Tint*halo*0.6+vec3(1.0,0.9,0.68)*core+Tint*cross*0.13)*Gain;
    fragColor=vec4(energy,0.0);
}
