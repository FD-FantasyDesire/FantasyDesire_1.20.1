#version 150
uniform sampler2D SceneSampler; // AFTER_LEVEL 独立颜色快照，不读取当前输出附件。
uniform float FinaleAge; // 游戏 tick；0—40，仅正常终幕。
uniform float Strength; // 距离衰减，0—1；多网络只选择最强一次。
uniform vec2 Focus; // 中心花屏幕 UV，左下为零。
uniform vec2 ScreenSize;
out vec4 fragColor;
float luminance(vec3 c) {return dot(c,vec3(.2126,.7152,.0722));}
void main() {
    vec2 uv=gl_FragCoord.xy/max(ScreenSize,vec2(1));
    vec2 pixel=1.0/max(ScreenSize,vec2(1));
    vec4 scene=texture(SceneSampler,uv);
    if(FinaleAge<0.0||FinaleAge>=40.0||Strength<=0.0){fragColor=scene;return;}
    float l=luminance(scene.rgb);
    float gathering=FinaleAge<20.0?smoothstep(0.0,19.5,FinaleAge):0.0;
    vec2 p=uv-Focus;p.x*=ScreenSize.x/max(1.0,ScreenSize.y);
    // 对实际场景去色、染红并压暗边缘，保留地形明暗和花心焦点。
    vec3 redScene=vec3(l*.90,l*.025,l*.065);
    redScene*=1.0-gathering*.26*smoothstep(.10,.85,length(p));
    vec3 color=mix(scene.rgb,redScene,gathering*.78*Strength);
    if(FinaleAge>=20.0) {
        float age=(FinaleAge-20.0)/20.0; // 与无星之夜 FlashAge 一样使用游戏秒。
        float edge=abs(l-luminance(texture(SceneSampler,uv+vec2(pixel.x,0)).rgb))
                  +abs(l-luminance(texture(SceneSampler,uv+vec2(0,pixel.y)).rgb));
        // 沿用无星之夜的阈值、边缘保护、正负片切换与 0.3 秒退场节奏。
        float ink=step(.28,l)*(1.0-smoothstep(.05,.22,edge));
        float polarity=age<.075?ink:1.0-ink;
        float life=1.0-smoothstep(.15,.30,age);
        vec3 flash=mix(vec3(.001,0,.002),vec3(.92,.004,.025),polarity);
        color=mix(scene.rgb,flash,life*.94*Strength);
    }
    fragColor=vec4(color,scene.a);
}
