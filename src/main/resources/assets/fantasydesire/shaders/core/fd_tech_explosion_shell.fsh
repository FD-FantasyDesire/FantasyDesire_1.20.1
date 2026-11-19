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
    vec2 n0 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 65ba7fd1:3
    float n1 = LayerAge; // TimeNode adad0a5f:0
    vec2 n2 = (vec2(0.0,0.0)*vec2(n1)); // MultiplyNode bfc49848:2
    vec2 n3 = (n0*vec2(1.0,1.0)+n2); // TilingAndOffsetNode e09573d7:3
    vec2 n4 = (vec2(0.0)+vec2(0.0,0.0)); // AddNode 9943fd29:2
    vec2 n5 = (n3*vec2(1.0,1.0)+n4); // TilingAndOffsetNode 482a042b:3
    vec4 n6 = sampleSource(S0,n5); // SampleTexture2DNode 4a331739:0
    vec2 n7 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode af4ff53c:3
    float n8 = LayerAge; // TimeNode 74e99e27:0
    vec2 n9 = (vec2(0.0,0.0)*vec2(n8)); // MultiplyNode 7a78fa88:2
    vec2 n10 = (n7*vec2(1.0,1.0)+n9); // TilingAndOffsetNode 6c7dbd2c:3
    vec2 n11 = (vec2(0.0,0.0)+vec2(0.0)); // AddNode 326197ca:2
    vec2 n12 = (n10*vec2(1.0,1.0)+n11); // TilingAndOffsetNode 808fc8c5:3
    vec4 n13 = sampleSource(S1,n12); // SampleTexture2DNode ba022e0a:0
    vec4 n14 = (n6*n13); // MultiplyNode 89406af2:2
    vec4 n15 = clamp(n14,0.0,1.0); // SaturateNode b2345a38:1
    float n16 = (0.0+1.0); // AddNode b1fd6c51:2
    vec4 n17 = pow(abs(n15),vec4(n16)); // PowerNode deac029f:2
    vec4 n18 = clamp(n17,0.0,1.0); // SaturateNode 18c8b26c:1
    float n19 = LayerAge; // TimeNode b8d526c9:0
    vec2 n20 = (vec2(0.0,1.57)*vec2(n19)); // MultiplyNode 1a62fe64:2
    vec2 n21 = (uv*vec2(1.0,1.0)+n20); // TilingAndOffsetNode d799c401:3
    vec2 n22 = rotateUV(n21,vec2(0.5,0.5),radians(0.0)); // RotateNode afd1afcf:3
    vec2 n23 = (n22*vec2(2.0,4.0)+vec2(0.0,0.0)); // TilingAndOffsetNode d443bd6c:3
    vec4 n24 = sampleLinear(S2,n23); // SampleTexture2DNode de02d40a:0
    vec4 n25 = (n18*n24); // MultiplyNode 17de46a8:2
    vec4 n26 = clamp(n25,0.0,1.0); // SaturateNode 4c777443:1
    vec2 n27 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode ba199004:3
    float n28 = LayerAge; // TimeNode 78a98603:0
    vec2 n29 = (vec2(n28)*vec2(0.0,1.43)); // MultiplyNode 9584e02a:2
    vec2 n30 = (n27*vec2(2.0,3.0)+n29); // TilingAndOffsetNode 5e2d0207:3
    vec4 n31 = sampleLinear(S3,n30); // SampleTexture2DNode a306e2df:0
    vec4 n32 = (vec4(1.0)*n31); // MultiplyNode 55661405:2
    vec4 n33 = ((vec2(0.200000003,0.899999976)).x+(n32-(vec2(0.0,1.0)).x)*((vec2(0.200000003,0.899999976)).y-(vec2(0.200000003,0.899999976)).x)/max(0.00001,(vec2(0.0,1.0)).y-(vec2(0.0,1.0)).x)); // RemapNode 232b15fb:3
    vec4 n34 = particleColor; // VertexColorNode 7dea8f88:0
    float n35 = (n34).w; // SplitNode b3c01ec7:4
    float n36 = (1.0-n35); // OneMinusNode d2fe4268:1
    float n37 = dissolve((n33).x,n36,0.0); // SubGraphNode 34deb7f8:1
    vec4 n38 = (n26*vec4(n37)); // MultiplyNode ded57302:2
    vec4 n39 = (n38*vec4(1.0)); // MultiplyNode a136e79a:2
    vec4 n40 = clamp(n39,0.0,1.0); // SaturateNode 1f3f3e11:1
    vec4 n41 = (n34*n26); // MultiplyNode 11ba66f6:2
    float n42 = (2.0+1.0); // AddNode 657009aa:2
    vec4 n43 = (n41*vec4(n42)); // MultiplyNode f315a0d4:2
    vec4 n44 = (n33-vec4(0.05)); // SubtractNode f03cad6d:2
    vec4 n45 = clamp(n44,0.0,1.0); // SaturateNode 730a8651:1
    float n46 = dissolve((n45).x,n36,0.0); // SubGraphNode f2e25459:1
    vec4 n47 = (n43*vec4(n46)); // MultiplyNode b81e7810:2
    float n48 = (n37-n46); // SubtractNode cde39ace:2
    vec4 n49 = (vec4(n48)*vec4(5.5908804,5.5908804,5.5908804,0.0)); // MultiplyNode c9fb8d40:2
    vec4 n50 = (n47+n49); // AddNode d1a4a928:2
    vec4 sourceColor=vec4((n50).xyz,clamp((n40).x,0.0,1.0));
    float strength=max(max(sourceColor.r,sourceColor.g),sourceColor.b);
    float opacity=sourceColor.a*Tint.a;
    opacity*=smoothstep(0.0,0.025,strength); // 零发光区域透明，不形成黑球。
    vec3 linearColor=toLinear(Tint.rgb)*strength;
    vec3 mapped=clamp((linearColor*(2.51*linearColor+0.03))/(linearColor*(2.43*linearColor+0.59)+0.14),0.0,1.0);
    fragColor=vec4(toSrgb(mapped),clamp(opacity,0.0,1.0));
}
