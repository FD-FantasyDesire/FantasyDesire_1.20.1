#version 150
uniform sampler2D VisibilityDepthSampler;
in vec4 sparkColor;
in vec2 localUV;
flat in float tailLength;
flat in vec2 depthEnds;
out vec4 fragColor;
void main() {
    vec2 delta=vec2(localUV.x-clamp(localUV.x,0.0,tailLength),localUV.y);
    float d2=dot(delta,delta);
    // 在承载四边形内先把尾光径向收死，不向外围写近黑色片元。
    if(d2>=20.25)discard;
    float t=clamp(localUV.x/max(tailLength,0.0001),0.0,1.0);
    if(mix(depthEnds.x,depthEnds.y,t)>=texelFetch(VisibilityDepthSampler,ivec2(gl_FragCoord.xy),0).r)discard;
    float glow=(exp(-d2)*0.90+exp(-d2/6.0)*0.16)*(1.0-t*0.70)*(1.0-smoothstep(10.0,20.25,d2));
    fragColor=vec4(sparkColor.rgb*sparkColor.a*glow,0.0);
}
