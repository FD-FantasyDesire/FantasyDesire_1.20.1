#version 150
in vec2 uv;
uniform float LayerProgress;
uniform float Gain;
uniform vec3 Tint;
out vec4 fragColor;
// 固定种子、解析运动；反向拖动时不依赖前帧，也不重新随机。
float hash(float n){return fract(sin(n*127.1+31.7)*43758.5453);}
void main(){
    vec2 p=(uv-0.5)*2.0; float energy=0.0;
    for(int i=0;i<18;i++){
        float seed=float(i); float angle=6.2831853*(seed+hash(seed)*0.6)/18.0;
        vec2 axis=vec2(cos(angle),sin(angle)); vec2 side=vec2(-axis.y,axis.x);
        float travel=mix(0.12,0.83,1.0-pow(1.0-LayerProgress,2.0))*(0.7+0.3*hash(seed+5.0));
        vec2 q=vec2(dot(p,axis)-travel,dot(p,side));
        float lengthUV=mix(0.14,0.045,LayerProgress)*(0.65+hash(seed+9.0)*0.6);
        float widthUV=0.0025+hash(seed+2.0)*0.002;
        float tail=1.0-smoothstep(lengthUV*0.3,lengthUV,abs(q.x));
        float line=exp(-q.y*q.y/(widthUV*widthUV))*tail;
        energy+=line;
    }
    fragColor=vec4(Tint*energy*Gain,0.0);
}
