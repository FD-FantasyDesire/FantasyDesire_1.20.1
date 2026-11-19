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
uniform sampler2D S1;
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
    vec4 n0 = particleColor; // VertexColorNode 189990b5:0
    vec2 n1 = rotateUV(uv,vec2(0.5,0.5),radians(90.0)); // RotateNode 7df8ad95:3
    float n2 = (vec4(vec2(4.0,4.0),0.0,0.0)).x; // SplitNode a98f5982:1
    float n3 = (vec4(vec2(4.0,4.0),0.0,0.0)).y; // SplitNode a98f5982:2
    vec4 n4 = customData; // UVNode f24fd0f1:0
    float n5 = (n4).x; // SplitNode 97691043:1
    float n6 = n5; // Vector1Node c67b78c9:0
    float n7 = (1.0*4.0); // MultiplyNode 3af1f50c:2
    float n8 = (n6+n7); // AddNode 4df95ee0:2
    float n9 = n8; // Vector1Node 990cb2d6:0
    vec2 n10 = flipbook(n1,n2,n3,n9); // FlipbookNode b4d16b49:4
    float n11 = (sampleSource(S0,n10)).r; // SampleTexture2DNode 35c0aaf6:4
    float n12 = (sampleLinear(S1,n1)).r; // SampleTexture2DNode baa4244b:4
    vec4 n13 = customData; // UVNode f187291e:0
    float n14 = (n13).y; // SplitNode 8cf45dd1:2
    float n15 = n14; // Vector1Node 26373fc7:0
    float n16 = dissolve(n12,n15,0.01); // SubGraphNode 8e965f5d:1
    float n17 = (n11*n16); // MultiplyNode 93931c9f:2
    vec4 n18 = (n0*vec4(n17)); // MultiplyNode 463cba72:2
    vec4 n19 = (vec4(2.0)*n18); // MultiplyNode 2b0c8158:2
    vec4 n20 = particleColor; // VertexColorNode 109b2bc4:0
    float n21 = (n20).w; // SplitNode e56c4836:4
    float n22 = (n17*n21); // MultiplyNode 850ce782:2
    float n23 = (1.0*n22); // MultiplyNode 6245691d:2
    float n24 = clamp(n23,0.0,1.0); // SaturateNode 75b6615a:1
    fragColor=vec4((n19).xyz,clamp(n24,0.0,1.0));
}
