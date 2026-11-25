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

// 源预制件使用单色发光。把中性亮度与有色强度分开，统一使用传入的 RRGGBB。
vec3 tintArcane(vec3 source, vec3 tintLinear) {
    float white = min(min(source.r, source.g), source.b);
    float chroma = max(max(source.r, source.g), source.b) - white;
    return vec3(white) + tintLinear * chroma;
}

vec3 arcaneDisplay(vec3 linearRgb) {
    vec3 x = max(linearRgb, vec3(0.0));
    return toSrgb(clamp(x * (2.51*x + 0.03) / (x * (2.43*x + 0.59) + 0.14), 0.0, 1.0));
}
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
    vec2 n22 = (vec2(0.0,0.0)*vec2(n21)); // MultiplyNode 1a62fe64:2
    vec2 n23 = (uv*vec2(1.0,1.0)+n22); // TilingAndOffsetNode d799c401:3
    vec2 n24 = rotateUV(n23,vec2(0.5,0.5),radians(0.0)); // RotateNode afd1afcf:3
    vec2 n25 = (n24*vec2(1.0,1.0)+vec2(0.0,0.0)); // TilingAndOffsetNode d443bd6c:3
    vec4 n26 = sampleSource(S2,n25); // SampleTexture2DNode de02d40a:0
    vec4 n27 = (n20*n26); // MultiplyNode 17de46a8:2
    vec4 n28 = clamp(n27,0.0,1.0); // SaturateNode 4c777443:1
    vec4 n29 = (vec4(n1)*n28); // MultiplyNode 4c662b04:2
    vec4 n30 = (n29*vec4(1.0)); // MultiplyNode a136e79a:2
    vec4 n31 = clamp(n30,0.0,1.0); // SaturateNode 1f3f3e11:1
    vec4 n32 = (n0*n28); // MultiplyNode 11ba66f6:2
    float n33 = (0.0+1.0); // AddNode 657009aa:2
    vec4 n34 = (n32*vec4(n33)); // MultiplyNode f315a0d4:2
    vec4 n35 = (n34*vec4(1.0)); // MultiplyNode b81e7810:2
    vec4 n36 = (n35+vec4(0.0)); // AddNode d1a4a928:2
    vec4 sourceColor=vec4((n36).xyz,clamp((n31).x,0.0,1.0));
    vec3 tintLinear = toLinear(Tint.rgb);
    vec3 color = arcaneDisplay(tintArcane(sourceColor.rgb, tintLinear));
    float alpha = sourceColor.a * Tint.a;
    float facing = abs(dot(normalize(normalView), normalize(viewPosition + vec3(0.0, 0.0, 1e-6))));
    alpha *= 0.72 * smoothstep(0.0, 0.12, facing);
    fragColor = vec4(color * alpha, alpha);
}
