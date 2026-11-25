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
    vec2 n2 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 2b8faefb:3
    float n3 = LayerAge; // TimeNode 7cecb0c6:0
    vec2 n4 = (vec2(0.0,0.0)*vec2(n3)); // MultiplyNode 13feaedb:2
    vec2 n5 = (n2*vec2(1.0,1.0)+n4); // TilingAndOffsetNode 3f84cda2:3
    vec2 n6 = (vec2(0.0,0.0)+vec2(0.0)); // AddNode e4b60725:2
    vec2 n7 = (n5*vec2(1.0,1.0)+n6); // TilingAndOffsetNode 265ae84c:3
    vec4 n8 = sampleSource(S0,n7); // SampleTexture2DNode 207435e6:0
    vec2 n9 = rotateUV(uv,vec2(0.5,0.5),radians(0.0)); // RotateNode 77aa10fe:3
    vec2 n10 = (vec2(0.0,0.0)*vec2(n3)); // MultiplyNode bf17d075:2
    vec2 n11 = (n9*vec2(1.0,1.0)+n10); // TilingAndOffsetNode 3e9313c8:3
    vec2 n12 = (vec2(0.0)+vec2(0.0,0.0)); // AddNode a4835f79:2
    vec2 n13 = (n11*vec2(1.0,1.0)+n12); // TilingAndOffsetNode e81eeeb6:3
    vec4 n14 = sampleSource(S1,n13); // SampleTexture2DNode 06a2d44b:0
    vec4 n15 = (n8*n14); // MultiplyNode 71f65f3d:2
    vec4 n16 = clamp(n15,0.0,1.0); // SaturateNode 0609b274:1
    float n17 = (0.0+1.0); // AddNode f129aa99:2
    vec4 n18 = pow(abs(n16),vec4(n17)); // PowerNode 2f256f59:2
    vec4 n19 = clamp(n18,0.0,1.0); // SaturateNode d273e5e2:1
    float n20 = LayerAge; // TimeNode a5e15a54:0
    vec2 n21 = (vec2(0.0,0.0)*vec2(n20)); // MultiplyNode 3aee45fd:2
    vec2 n22 = (uv*vec2(1.0,1.0)+n21); // TilingAndOffsetNode 87768494:3
    vec2 n23 = rotateUV(n22,vec2(0.5,0.5),radians(0.0)); // RotateNode 848ba629:3
    vec2 n24 = (n23*vec2(1.0,1.0)+vec2(0.0,0.0)); // TilingAndOffsetNode 3b4334fd:3
    vec4 n25 = sampleSource(S2,n24); // SampleTexture2DNode de02d40a:0
    vec4 n26 = (n19*n25); // MultiplyNode bbf68378:2
    vec4 n27 = (vec4(n1)*n26); // MultiplyNode 4c662b04:2
    vec4 n28 = (vec4(1.0)*n27); // MultiplyNode 4676bda9:2
    vec4 n29 = clamp(n28,0.0,1.0); // SaturateNode 1f3f3e11:1
    vec4 n30 = (n26*n0); // MultiplyNode 11ba66f6:2
    float n31 = (1.0+1.0); // AddNode 657009aa:2
    vec4 n32 = (n30*vec4(n31)); // MultiplyNode f315a0d4:2
    vec4 n33 = (vec4(1.0)*n32); // MultiplyNode 1fd90acc:2
    vec4 n34 = (n33+vec4(0.0)); // AddNode 4a7485f4:2
    vec4 sourceColor=vec4((n34).xyz,clamp((n29).x,0.0,1.0));
    vec3 tintLinear = toLinear(Tint.rgb);
    vec3 color = arcaneDisplay(tintArcane(sourceColor.rgb, tintLinear));
    float alpha = sourceColor.a * Tint.a;
    float halo = exp(-dot(uv - 0.5, uv - 0.5) * 32.0);
    halo *= (1.0 - smoothstep(0.38, 0.5, length(uv - 0.5))) * particleColor.a * Tint.a;
    fragColor = vec4(color * alpha * 0.81 + arcaneDisplay(tintLinear) * halo * 0.20, alpha);
}
