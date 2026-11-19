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
    vec4 n0 = particleColor; // VertexColorNode 7dea8f88:0
    float n1 = (n0).w; // SplitNode b3c01ec7:4
    vec2 n2 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 65ba7fd1:3
    float n3 = LayerAge; // TimeNode adad0a5f:0
    vec2 n4 = (vec2(0.0,0.0)*vec2(n3)); // MultiplyNode bfc49848:2
    vec2 n5 = (n2*vec2(1.0,1.0)+n4); // TilingAndOffsetNode e09573d7:3
    vec2 n6 = (vec2(0.0)+vec2(0.0,0.0)); // AddNode 9943fd29:2
    vec2 n7 = (n5*vec2(1.0,1.0)+n6); // TilingAndOffsetNode 482a042b:3
    vec4 n8 = sampleSource(S0,n7); // SampleTexture2DNode 4a331739:0
    vec2 n9 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode af4ff53c:3
    float n10 = LayerAge; // TimeNode 74e99e27:0
    vec2 n11 = (vec2(0.0,0.0)*vec2(n10)); // MultiplyNode 7a78fa88:2
    vec2 n12 = (n9*vec2(1.0,1.0)+n11); // TilingAndOffsetNode 6c7dbd2c:3
    vec2 n13 = (vec2(0.0,0.0)+vec2(0.0)); // AddNode 326197ca:2
    vec2 n14 = (n12*vec2(1.0,1.0)+n13); // TilingAndOffsetNode 808fc8c5:3
    vec4 n15 = sampleSource(S1,n14); // SampleTexture2DNode ba022e0a:0
    vec4 n16 = (n8*n15); // MultiplyNode 89406af2:2
    vec4 n17 = clamp(n16,0.0,1.0); // SaturateNode b2345a38:1
    float n18 = (0.0+1.0); // AddNode b1fd6c51:2
    vec4 n19 = pow(abs(n17),vec4(n18)); // PowerNode deac029f:2
    vec4 n20 = clamp(n19,0.0,1.0); // SaturateNode 18c8b26c:1
    float n21 = LayerAge; // TimeNode b8d526c9:0
    vec2 n22 = (vec2(-1.0,0.0)*vec2(n21)); // MultiplyNode 1a62fe64:2
    vec2 n23 = (uv*vec2(1.0,1.0)+n22); // TilingAndOffsetNode d799c401:3
    vec2 n24 = rotateUV(n23,vec2(0.5,0.5),radians(0.0)); // RotateNode afd1afcf:3
    vec2 n25 = (n24*vec2(1.0,1.0)+vec2(0.0,0.0)); // TilingAndOffsetNode d443bd6c:3
    vec4 n26 = sampleSource(S2,n25); // SampleTexture2DNode de02d40a:0
    vec4 n27 = (n20*n26); // MultiplyNode 17de46a8:2
    vec4 n28 = clamp(n27,0.0,1.0); // SaturateNode 4c777443:1
    vec4 n29 = (vec4(n1)*n28); // MultiplyNode 4c662b04:2
    vec2 n30 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode ba199004:3
    float n31 = LayerAge; // TimeNode 78a98603:0
    vec2 n32 = (vec2(n31)*vec2(-0.55,0.0)); // MultiplyNode 9584e02a:2
    vec2 n33 = (n30*vec2(1.0,1.0)+n32); // TilingAndOffsetNode 5e2d0207:3
    vec4 n34 = sampleLinear(S3,n33); // SampleTexture2DNode a306e2df:0
    vec4 n35 = (vec4(1.0)*n34); // MultiplyNode 55661405:2
    vec4 n36 = ((vec2(0.200000003,0.899999976)).x+(n35-(vec2(0.0,1.0)).x)*((vec2(0.200000003,0.899999976)).y-(vec2(0.200000003,0.899999976)).x)/max(0.00001,(vec2(0.0,1.0)).y-(vec2(0.0,1.0)).x)); // RemapNode 232b15fb:3
    float n37 = (1.0-n1); // OneMinusNode d2fe4268:1
    float n38 = dissolve((n36).x,n37,0.15); // SubGraphNode 34deb7f8:1
    vec4 n39 = (n28*vec4(n38)); // MultiplyNode ded57302:2
    vec4 n40 = (n29*n39); // MultiplyNode a09abe68:2
    vec4 n41 = (n40*vec4(1.0)); // MultiplyNode a136e79a:2
    vec4 n42 = clamp(n41,0.0,1.0); // SaturateNode 1f3f3e11:1
    vec4 n43 = (n0*n28); // MultiplyNode 11ba66f6:2
    float n44 = (1.0+1.0); // AddNode 657009aa:2
    vec4 n45 = (n43*vec4(n44)); // MultiplyNode f315a0d4:2
    vec4 n46 = (n36-vec4(0.0)); // SubtractNode f03cad6d:2
    vec4 n47 = clamp(n46,0.0,1.0); // SaturateNode 730a8651:1
    float n48 = dissolve((n47).x,n37,0.15); // SubGraphNode f2e25459:1
    vec4 n49 = (n45*vec4(n48)); // MultiplyNode b81e7810:2
    float n50 = (n38-n48); // SubtractNode cde39ace:2
    vec4 n51 = (vec4(n50)*vec4(1.0,1.0,1.0,0.0)); // MultiplyNode c9fb8d40:2
    vec4 n52 = (n49+n51); // AddNode d1a4a928:2
    fragColor=vec4((n52).xyz,clamp((n42).x,0.0,1.0));
}
