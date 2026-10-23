#version 150
uniform sampler2D LightSampler;
uniform vec2 ScreenSize;
in vec2 texCoord;
out vec4 fragColor;
void main() {
    vec2 uv=gl_FragCoord.xy/max(ScreenSize,vec2(1));
    vec2 pixel=1.0/max(ScreenSize,vec2(1));
    vec3 light=texture(LightSampler,uv).rgb;
    // 所有激光共用一次双尺度光晕，避免对每束重复全屏采样。
    for (int i=0;i<12;++i) {
        float angle=float(i)*2.39996323, radius=sqrt((float(i)+0.5)/12.0);
        vec2 d=vec2(cos(angle),sin(angle))*radius*pixel;
        light+=texture(LightSampler,clamp(uv+d*7.0,vec2(0),vec2(1))).rgb*0.040;
        light+=texture(LightSampler,clamp(uv+d*28.0,vec2(0),vec2(1))).rgb*0.018;
    }
    fragColor=vec4(1.0-exp(-max(light,vec3(0))*1.15),0);
}