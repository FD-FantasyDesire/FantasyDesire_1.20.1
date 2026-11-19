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
uniform vec4 Tint;
out vec4 fragColor;
uniform sampler2D S0;
uniform sampler2D S1;
uniform sampler2D S2;
uniform sampler2D S3;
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
    vec2 n0 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 2b8faefb:3
    float n1 = LayerAge; // TimeNode 7cecb0c6:0
    vec2 n2 = (vec2(0.0,0.0)*vec2(n1)); // MultiplyNode 13feaedb:2
    vec2 n3 = (n0*vec2(1.0,1.0)+n2); // TilingAndOffsetNode 3f84cda2:3
    vec2 n4 = (vec2(0.0,0.0)+vec2(0.0)); // AddNode e4b60725:2
    vec2 n5 = (n3*vec2(1.0,1.0)+n4); // TilingAndOffsetNode 265ae84c:3
    vec4 n6 = sampleSource(S0,n5); // SampleTexture2DNode 207435e6:0
    vec2 n7 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 77aa10fe:3
    vec2 n8 = (vec2(0.0,0.0)*vec2(n1)); // MultiplyNode bf17d075:2
    vec2 n9 = (n7*vec2(1.0,1.0)+n8); // TilingAndOffsetNode 3e9313c8:3
    vec2 n10 = (vec2(0.0)+vec2(0.0,0.0)); // AddNode a4835f79:2
    vec2 n11 = (n9*vec2(1.0,1.0)+n10); // TilingAndOffsetNode e81eeeb6:3
    vec4 n12 = sampleSource(S1,n11); // SampleTexture2DNode 06a2d44b:0
    vec4 n13 = (n6*n12); // MultiplyNode 71f65f3d:2
    vec4 n14 = clamp(n13,0.0,1.0); // SaturateNode 0609b274:1
    float n15 = (0.0+1.0); // AddNode f129aa99:2
    vec4 n16 = pow(abs(n14),vec4(n15)); // PowerNode 2f256f59:2
    vec4 n17 = clamp(n16,0.0,1.0); // SaturateNode d273e5e2:1
    float n18 = LayerAge; // TimeNode a5e15a54:0
    vec2 n19 = (vec2(0.0,0.0)*vec2(n18)); // MultiplyNode 3aee45fd:2
    vec2 n20 = (uv*vec2(1.0,1.0)+n19); // TilingAndOffsetNode 87768494:3
    vec2 n21 = rotateUV(n20,vec2(0.5,0.5),radians(0.0)); // RotateNode 848ba629:3
    vec2 n22 = (n21*vec2(5.0,1.0)+vec2(0.0,0.0)); // TilingAndOffsetNode 3b4334fd:3
    vec4 n23 = sampleSource(S2,n22); // SampleTexture2DNode de02d40a:0
    vec4 n24 = (n17*n23); // MultiplyNode bbf68378:2
    vec2 n25 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 66473fdb:3
    float n26 = LayerAge; // TimeNode 78a98603:0
    vec2 n27 = (vec2(n26)*vec2(0.0,0.0)); // MultiplyNode 9584e02a:2
    vec2 n28 = (n25*vec2(10.0,1.0)+n27); // TilingAndOffsetNode 5e2d0207:3
    vec4 n29 = sampleLinear(S3,n28); // SampleTexture2DNode a306e2df:0
    vec4 n30 = (n29*vec4(1.0)); // MultiplyNode f36363bd:2
    vec4 n31 = ((vec2(0.200000003,0.899999976)).x+(n30-(vec2(0.0,1.0)).x)*((vec2(0.200000003,0.899999976)).y-(vec2(0.200000003,0.899999976)).x)/max(0.00001,(vec2(0.0,1.0)).y-(vec2(0.0,1.0)).x)); // RemapNode 41e3c5f4:3
    vec4 n32 = particleColor; // VertexColorNode 7dea8f88:0
    float n33 = (n32).w; // SplitNode b3c01ec7:4
    float n34 = (1.0-n33); // OneMinusNode d2fe4268:1
    float n35 = dissolve((n31).x,n34,0.2); // SubGraphNode 34deb7f8:1
    vec4 n36 = (n24*vec4(n35)); // MultiplyNode ded57302:2
    vec4 n37 = (vec4(1.0)*n36); // MultiplyNode 4676bda9:2
    vec4 n38 = clamp(n37,0.0,1.0); // SaturateNode 1f3f3e11:1
    vec4 n39 = (n31-vec4(0.0)); // SubtractNode 85df5d7b:2
    vec4 n40 = clamp(n39,0.0,1.0); // SaturateNode 73d76699:1
    float n41 = dissolve((n40).x,n34,0.2); // SubGraphNode 640a442b:1
    vec4 n42 = (n24*n32); // MultiplyNode 11ba66f6:2
    float n43 = (1.0+1.0); // AddNode 657009aa:2
    vec4 n44 = (n42*vec4(n43)); // MultiplyNode f315a0d4:2
    vec4 n45 = (vec4(n41)*n44); // MultiplyNode 1fd90acc:2
    float n46 = (n35-n41); // SubtractNode 3dc7a764:2
    vec4 n47 = (vec4(n46)*vec4(1.0,1.0,1.0,0.0)); // MultiplyNode b55c829c:2
    vec4 n48 = (n45+n47); // AddNode 4a7485f4:2
    vec4 sourceColor=vec4((n48).xyz,clamp((n38).x,0.0,1.0));
    float strength=max(max(sourceColor.r,sourceColor.g),sourceColor.b);
    float opacity=sourceColor.a*Tint.a;
    opacity*=smoothstep(0.0,0.025,strength); // 零发光区域透明，不形成黑球。
    vec3 linearColor=toLinear(Tint.rgb)*strength;
    vec3 mapped=clamp((linearColor*(2.51*linearColor+0.03))/(linearColor*(2.43*linearColor+0.59)+0.14),0.0,1.0);
    fragColor=vec4(toSrgb(mapped),clamp(opacity,0.0,1.0));
}
