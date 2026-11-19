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
    float n0 = 1000.0; // CameraNode 40d83975:4
    float n1 = (-viewPosition.z+groundDepthGap)/1000.0; // SceneDepthNode 1d09d780:1
    float n2 = (n0*n1); // MultiplyNode 39ee7b8b:2
    vec4 n3 = vec4(0.0,0.0,0.0,-viewPosition.z); // ScreenPositionNode f34e2ad3:0
    float n4 = (n3).w; // SplitNode f77cd0d2:4
    float n5 = (n2-n4); // SubtractNode 99d505c9:2
    float n6 = (1.0*n5); // MultiplyNode 0457f956:2
    float n7 = clamp(n6,0.0,1.0); // SaturateNode 02750f5a:1
    vec2 n8 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 65ba7fd1:3
    float n9 = LayerAge; // TimeNode adad0a5f:0
    vec2 n10 = (vec2(0.0,0.0)*vec2(n9)); // MultiplyNode bfc49848:2
    vec2 n11 = (n8*vec2(1.0,1.0)+n10); // TilingAndOffsetNode e09573d7:3
    vec2 n12 = (vec2(0.0)+vec2(0.0,0.0)); // AddNode 9943fd29:2
    vec2 n13 = (n11*vec2(1.0,1.0)+n12); // TilingAndOffsetNode 482a042b:3
    vec4 n14 = sampleSource(S0,n13); // SampleTexture2DNode 4a331739:0
    vec2 n15 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode af4ff53c:3
    float n16 = LayerAge; // TimeNode 74e99e27:0
    vec2 n17 = (vec2(0.0,0.0)*vec2(n16)); // MultiplyNode 7a78fa88:2
    vec2 n18 = (n15*vec2(1.0,1.0)+n17); // TilingAndOffsetNode 6c7dbd2c:3
    vec2 n19 = (vec2(0.0,0.0)+vec2(0.0)); // AddNode 326197ca:2
    vec2 n20 = (n18*vec2(1.0,1.0)+n19); // TilingAndOffsetNode 808fc8c5:3
    vec4 n21 = sampleSource(S1,n20); // SampleTexture2DNode ba022e0a:0
    vec4 n22 = (n14*n21); // MultiplyNode 89406af2:2
    vec4 n23 = clamp(n22,0.0,1.0); // SaturateNode b2345a38:1
    float n24 = (0.0+1.0); // AddNode b1fd6c51:2
    vec4 n25 = pow(abs(n23),vec4(n24)); // PowerNode deac029f:2
    vec4 n26 = clamp(n25,0.0,1.0); // SaturateNode 18c8b26c:1
    float n27 = LayerAge; // TimeNode b8d526c9:0
    vec2 n28 = (vec2(0.0,0.0)*vec2(n27)); // MultiplyNode 1a62fe64:2
    vec2 n29 = (uv*vec2(1.0,1.0)+n28); // TilingAndOffsetNode d799c401:3
    vec2 n30 = rotateUV(n29,vec2(0.5,0.5),radians(0.0)); // RotateNode afd1afcf:3
    vec2 n31 = (n30*vec2(1.0,1.0)+vec2(0.0,0.0)); // TilingAndOffsetNode d443bd6c:3
    vec4 n32 = sampleSource(S2,n31); // SampleTexture2DNode de02d40a:0
    vec4 n33 = (n26*n32); // MultiplyNode 17de46a8:2
    vec4 n34 = clamp(n33,0.0,1.0); // SaturateNode 4c777443:1
    vec2 n35 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode ba199004:3
    float n36 = LayerAge; // TimeNode 78a98603:0
    vec2 n37 = (vec2(n36)*vec2(0.0,0.0)); // MultiplyNode 9584e02a:2
    vec2 n38 = (n35*vec2(1.0,1.0)+n37); // TilingAndOffsetNode 5e2d0207:3
    vec4 n39 = sampleSource(S3,n38); // SampleTexture2DNode a306e2df:0
    vec4 n40 = (vec4(1.0)*n39); // MultiplyNode 55661405:2
    vec4 n41 = ((vec2(0.200000003,0.899999976)).x+(n40-(vec2(0.0,1.0)).x)*((vec2(0.200000003,0.899999976)).y-(vec2(0.200000003,0.899999976)).x)/max(0.00001,(vec2(0.0,1.0)).y-(vec2(0.0,1.0)).x)); // RemapNode 232b15fb:3
    vec4 n42 = particleColor; // VertexColorNode 7dea8f88:0
    float n43 = (n42).w; // SplitNode b3c01ec7:4
    float n44 = (1.0-n43); // OneMinusNode d2fe4268:1
    float n45 = dissolve((n41).x,n44,0.3); // SubGraphNode 34deb7f8:1
    vec4 n46 = (n34*vec4(n45)); // MultiplyNode ded57302:2
    vec4 n47 = (vec4(n7)*n46); // MultiplyNode 87537d44:2
    vec4 n48 = (n47*vec4(1.0)); // MultiplyNode a136e79a:2
    vec4 n49 = clamp(n48,0.0,1.0); // SaturateNode 1f3f3e11:1
    vec4 n50 = (n42*n34); // MultiplyNode 11ba66f6:2
    float n51 = (0.0+1.0); // AddNode 657009aa:2
    vec4 n52 = (n50*vec4(n51)); // MultiplyNode f315a0d4:2
    vec4 n53 = (n41-vec4(0.0)); // SubtractNode f03cad6d:2
    vec4 n54 = clamp(n53,0.0,1.0); // SaturateNode 730a8651:1
    float n55 = dissolve((n54).x,n44,0.3); // SubGraphNode f2e25459:1
    vec4 n56 = (n52*vec4(n55)); // MultiplyNode b81e7810:2
    float n57 = (n45-n55); // SubtractNode cde39ace:2
    vec4 n58 = (vec4(n57)*vec4(8.437219,8.437219,8.437219,0.0)); // MultiplyNode c9fb8d40:2
    vec4 n59 = (n56+n58); // AddNode d1a4a928:2
    fragColor=vec4((n59).xyz,clamp((n49).x,0.0,1.0));
}
