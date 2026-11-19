#version 150
// 由源 ShaderGraph 连接生成，静态分支按对应 Material 折叠。
in vec2 uv;
in vec3 normalView;
in vec3 viewPosition;
in vec3 worldPosition;
in vec4 particleColor;
in vec4 customData;
flat in float alive;
uniform float LayerAge;
out vec4 fragColor;
uniform sampler2D S0;
vec3 toLinear(vec3 c){return mix(c/12.92,pow((c+0.055)/1.055,vec3(2.4)),step(vec3(0.04045),c));}
vec3 toSrgb(vec3 c){return mix(c*12.92,1.055*pow(max(c,vec3(0.0)),vec3(1.0/2.4))-0.055,step(vec3(0.0031308),c));}
vec2 rotateUV(vec2 p,vec2 c,float a){p-=c;float s=sin(a),k=cos(a);return mat2(k,-s,s,k)*p+c;}
vec2 flipbook(vec2 p,float w,float h,float frame){float f=mod(floor(frame),w*h);return (p+vec2(mod(f,w),h-1.0-floor(f/w)))/vec2(w,h);}
float safeSmooth(float a,float b,float x){return smoothstep(a,max(a+0.00001,b),x);}
vec2 safeSmooth(vec2 a,vec2 b,vec2 x){return smoothstep(a,max(a+0.00001,b),x);}
vec3 safeSmooth(vec3 a,vec3 b,vec3 x){return smoothstep(a,max(a+0.00001,b),x);}
vec4 safeSmooth(vec4 a,vec4 b,vec4 x){return smoothstep(a,max(a+0.00001,b),x);}
float dissolve(float x,float amount,float falloff){float edge=mix(-falloff,1.0,amount);return safeSmooth(edge,edge+falloff,x);}
vec4 sampleSource(sampler2D s,vec2 p){vec4 c=texture(s,vec2(p.x,1.0-p.y));return vec4(toLinear(c.rgb),c.a);}
vec4 sampleLinear(sampler2D s,vec2 p){return texture(s,vec2(p.x,1.0-p.y));}
void main(){
    if(alive<0.5)discard;
    float groundDepthGap=max(worldPosition.y,0.0);
    vec4 n0 = particleColor; // VertexColorNode de8f5052:0
    float n1 = (0.479999989+0.239999995); // AddNode adc2d75c:2
    float n2 = LayerAge; // TimeNode 1fb037d1:0
    vec2 n3 = (vec2(n2)*vec2(2.0,-3.0)); // MultiplyNode 6d5653c4:2
    vec2 n4 = (uv*vec2(2.0,4.0)+n3); // TilingAndOffsetNode f539e418:3
    float n5 = (sampleSource(S0,n4)).r; // SampleTexture2DNode ad591def:4
    vec3 n6 = normalize(normalView); // NormalVectorNode f27c36e8:0
    vec3 n7 = normalize(-viewPosition); // ViewDirectionNode 32f2d9d4:0
    float n8 = dot(n6,n7); // DotProductNode daf0532c:2
    float n9 = abs(n8); // AbsoluteNode 7348e684:1
    float n10 = pow(abs(n9),2.0); // PowerNode 11312fd1:2
    float n11 = (1.0-n10); // OneMinusNode 308e43b6:1
    float n12 = safeSmooth(0.0,1.15999997,n11); // SmoothstepNode d0f68c54:3
    float n13 = (1.0-n12); // OneMinusNode 001533da:1
    float n14 = (n5*n13); // MultiplyNode 75072e68:2
    float n15 = (n14+n12); // AddNode eea67dcf:2
    float n16 = safeSmooth(0.479999989,n1,n15); // SmoothstepNode 0d26f106:3
    float n17 = (1.0-n16); // OneMinusNode 2e798b7a:1
    vec4 n18 = (vec4(0.121840514,0.6981132,0.5444405,0.0)*vec4(n17)); // MultiplyNode 5b574216:2
    vec4 n19 = (vec4(n16)+n18); // AddNode 4208c986:2
    float n20 = pow(abs(n10),6.36000013); // PowerNode 11d82891:2
    float n21 = (n20*1.0); // MultiplyNode c4205ff2:2
    vec4 n22 = (vec4(0.121840514,0.6981132,0.5444405,0.0)*vec4(n21)); // MultiplyNode 53a6f28f:2
    vec4 n23 = (n19+n22); // AddNode 817a1c86:2
    vec4 n24 = (n0*n23); // MultiplyNode 174d0ea7:2
    vec4 n25 = (vec4(1.0)*n24); // MultiplyNode 719d98c6:2
    float n26 = (n0).w; // SplitNode 88e1c25d:4
    float n27 = (1.0-n26); // OneMinusNode d2975f8c:1
    float n28 = dissolve(n5,n27,0.209999993); // SubGraphNode bd85ecc1:1
    float n29 = safeSmooth(0.0,0.360000014,n10); // SmoothstepNode adac17de:3
    float n30 = (n16+n17); // AddNode 056784c4:2
    float n31 = (n29*n30); // MultiplyNode 99f0b1c7:2
    float n32 = (n28*n31); // MultiplyNode 20897538:2
    float n33 = clamp(n32,0.0,1.0); // SaturateNode dfb138bc:1
    fragColor=vec4((n25).xyz,clamp(n33,0.0,1.0));
}
