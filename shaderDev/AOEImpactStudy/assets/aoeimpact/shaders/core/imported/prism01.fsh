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
uniform sampler2D S2;
uniform sampler2D S3;
uniform sampler2D S4;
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
    float n0 = 1000.0; // CameraNode 9514e190:4
    float n1 = (-viewPosition.z+groundDepthGap)/1000.0; // SceneDepthNode f35caacd:1
    float n2 = (n0*n1); // MultiplyNode 1752c5a8:2
    vec4 n3 = vec4(0.0,0.0,0.0,-viewPosition.z); // ScreenPositionNode 471fd335:0
    float n4 = (n3).w; // SplitNode 46eaed34:4
    float n5 = (n2-n4); // SubtractNode a9d93c0b:2
    float n6 = (1.0*n5); // MultiplyNode e7fb143b:2
    float n7 = clamp(n6,0.0,1.0); // SaturateNode ddb8cabd:1
    vec2 n8 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 2b8faefb:3
    float n9 = LayerAge; // TimeNode 7cecb0c6:0
    vec2 n10 = (vec2(0.0,0.0)*vec2(n9)); // MultiplyNode 13feaedb:2
    vec2 n11 = (n8*vec2(1.0,1.0)+n10); // TilingAndOffsetNode 3f84cda2:3
    vec2 n12 = (vec2(0.0,0.0)+vec2(0.0)); // AddNode e4b60725:2
    vec2 n13 = (n11*vec2(1.0,1.0)+n12); // TilingAndOffsetNode 265ae84c:3
    vec4 n14 = sampleSource(S0,n13); // SampleTexture2DNode 207435e6:0
    vec2 n15 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 77aa10fe:3
    vec2 n16 = (vec2(0.0,0.0)*vec2(n9)); // MultiplyNode bf17d075:2
    vec2 n17 = (n15*vec2(1.0,1.0)+n16); // TilingAndOffsetNode 3e9313c8:3
    vec2 n18 = (vec2(0.0)+vec2(0.0,0.0)); // AddNode a4835f79:2
    vec2 n19 = (n17*vec2(1.0,1.0)+n18); // TilingAndOffsetNode e81eeeb6:3
    vec4 n20 = sampleSource(S1,n19); // SampleTexture2DNode 06a2d44b:0
    vec4 n21 = (n14*n20); // MultiplyNode 71f65f3d:2
    vec4 n22 = clamp(n21,0.0,1.0); // SaturateNode 0609b274:1
    float n23 = (0.0+1.0); // AddNode f129aa99:2
    vec4 n24 = pow(abs(n22),vec4(n23)); // PowerNode 2f256f59:2
    vec4 n25 = clamp(n24,0.0,1.0); // SaturateNode d273e5e2:1
    float n26 = LayerAge; // TimeNode a5e15a54:0
    vec2 n27 = (vec2(0.0,0.63)*vec2(n26)); // MultiplyNode 3aee45fd:2
    vec2 n28 = (uv*vec2(1.0,1.0)+n27); // TilingAndOffsetNode 87768494:3
    vec2 n29 = rotateUV(n28,vec2(0.5,0.5),radians(0.0)); // RotateNode 848ba629:3
    vec2 n30 = (n29*vec2(3.0,2.0)+vec2(0.0,0.0)); // TilingAndOffsetNode 3b4334fd:3
    vec4 n31 = sampleSource(S2,n30); // SampleTexture2DNode de02d40a:0
    vec4 n32 = (n25*n31); // MultiplyNode bbf68378:2
    vec2 n33 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 66473fdb:3
    float n34 = LayerAge; // TimeNode 78a98603:0
    vec2 n35 = (vec2(n34)*vec2(0.0,0.0)); // MultiplyNode 9584e02a:2
    vec2 n36 = (n33*vec2(3.0,2.0)+n35); // TilingAndOffsetNode 5e2d0207:3
    vec4 n37 = sampleLinear(S3,n36); // SampleTexture2DNode a306e2df:0
    vec4 n38 = (n37*vec4(1.0)); // MultiplyNode f36363bd:2
    vec2 n39 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 656412fa:3
    vec2 n40 = (n39*vec2(1.0,1.0)+vec2(0.0,0.0)); // TilingAndOffsetNode 9517110c:3
    vec4 n41 = sampleLinear(S4,n40); // SampleTexture2DNode 8af4df53:0
    vec4 n42 = (1.0-n41); // OneMinusNode 761f7f3d:1
    float n43 = (0.0+1.0); // AddNode c5b31555:2
    vec4 n44 = pow(abs(n42),vec4(n43)); // PowerNode 33f631d1:2
    vec4 n45 = (n38*n44); // MultiplyNode a3fb41d2:2
    vec4 n46 = ((vec2(0.200000003,0.899999976)).x+(n45-(vec2(0.0,1.0)).x)*((vec2(0.200000003,0.899999976)).y-(vec2(0.200000003,0.899999976)).x)/max(0.00001,(vec2(0.0,1.0)).y-(vec2(0.0,1.0)).x)); // RemapNode 41e3c5f4:3
    vec4 n47 = particleColor; // VertexColorNode 7dea8f88:0
    float n48 = (n47).w; // SplitNode b3c01ec7:4
    float n49 = (1.0-n48); // OneMinusNode d2fe4268:1
    float n50 = dissolve((n46).x,n49,0.01); // SubGraphNode 34deb7f8:1
    vec4 n51 = (n32*vec4(n50)); // MultiplyNode ded57302:2
    vec4 n52 = (vec4(n7)*n51); // MultiplyNode 825969c3:2
    vec4 n53 = (vec4(1.0)*n52); // MultiplyNode 4676bda9:2
    vec4 n54 = clamp(n53,0.0,1.0); // SaturateNode 1f3f3e11:1
    vec4 n55 = (n46-vec4(0.0)); // SubtractNode 85df5d7b:2
    vec4 n56 = clamp(n55,0.0,1.0); // SaturateNode 73d76699:1
    float n57 = dissolve((n56).x,n49,0.01); // SubGraphNode 640a442b:1
    vec4 n58 = (n32*n47); // MultiplyNode 11ba66f6:2
    float n59 = (1.0+1.0); // AddNode 657009aa:2
    vec4 n60 = (n58*vec4(n59)); // MultiplyNode f315a0d4:2
    vec4 n61 = (vec4(n57)*n60); // MultiplyNode 1fd90acc:2
    float n62 = (n50-n57); // SubtractNode 3dc7a764:2
    vec4 n63 = (vec4(n62)*vec4(11.582299,11.582299,11.582299,0.0)); // MultiplyNode b55c829c:2
    vec4 n64 = (n61+n63); // AddNode 4a7485f4:2
    fragColor=vec4((n64).xyz,clamp((n54).x,0.0,1.0));
}
