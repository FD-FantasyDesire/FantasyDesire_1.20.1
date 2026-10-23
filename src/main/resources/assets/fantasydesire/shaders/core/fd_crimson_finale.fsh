#version 150
uniform sampler2D SceneSampler; // AFTER_LEVEL 独立颜色快照，不读取当前输出附件。
uniform float FinaleAge; // 游戏 tick；0—40，仅正常终幕。
uniform float Strength; // 距离衰减，0—1；多网络只选择最强一次。
uniform vec2 Focus; // 中心花屏幕 UV，左下为零。
uniform vec2 ScreenSize;
uniform float ShockRadius; // 冻结伤害域投影到屏幕的半径，以屏幕高度为单位。
uniform float DistortionStrength; // 冲击波折射强度，默认 1。
out vec4 fragColor;
float luminance(vec3 c) {return dot(c,vec3(.2126,.7152,.0722));}
void main() {
    vec2 uv=gl_FragCoord.xy/max(ScreenSize,vec2(1));
    vec2 pixel=1.0/max(ScreenSize,vec2(1));
    vec4 original=texture(SceneSampler,uv);
    vec4 scene=original;
    if(FinaleAge<0.0||FinaleAge>=40.0||Strength<=0.0){fragColor=scene;return;}
    vec2 aspect=vec2(ScreenSize.x/max(1.0,ScreenSize.y),1.0);
    vec2 p=(uv-Focus)*aspect;
    float distanceTo=length(p);
    if(FinaleAge>=20.0) {
        float tick=FinaleAge-20.0;
        float travel=smoothstep(0.0,16.0,tick);
        float front=mix(.015,max(.08,ShockRadius)*1.25,travel);
        float width=max(.035,ShockRadius*.17);
        float band=(distanceTo-front)/width;
        // 只折射已有场景，不绘制圆环；正负位移使波前两侧产生压缩和舒张。
        float wave=-band*exp(-band*band*2.2);
        float life=smoothstep(0.0,1.3,tick)*(1.0-smoothstep(10.0,20.0,tick));
        float shift=wave*width*.30*life*Strength*DistortionStrength;
        vec2 direction=p/max(distanceTo,.0001);
        uv=clamp(uv-direction/aspect*shift,pixel,vec2(1.0)-pixel);
        scene=texture(SceneSampler,uv);
    }
    float l=luminance(scene.rgb);
    float gathering=FinaleAge<20.0?smoothstep(0.0,19.5,FinaleAge):0.0;
    // 对实际场景去色、染红并压暗边缘，保留地形明暗和花心焦点。
    vec3 redScene=vec3(l*.90,l*.025,l*.065);
    redScene*=1.0-gathering*.26*smoothstep(.10,.85,length(p));
    vec3 color=mix(scene.rgb,redScene,gathering*.78*Strength);
    if(FinaleAge>=20.0) {
        float age=(FinaleAge-20.0)/20.0; // 爆发经过的游戏秒。
        float edge=abs(l-luminance(texture(SceneSampler,uv+vec2(pixel.x,0)).rgb))
                  +abs(l-luminance(texture(SceneSampler,uv+vec2(0,pixel.y)).rgb));
        // 保留无星之夜的阈值和边缘保护，延长黑红正负片及红色余闪至 0.75 秒。
        float ink=step(.28,l)*(1.0-smoothstep(.05,.22,edge));
        float polarity=age<.125?ink:age<.25?1.0-ink:ink;
        float life=1.0-smoothstep(.38,.75,age);
        vec3 flash=mix(vec3(.001,0,.002),vec3(.92,.004,.025),polarity);
        color=mix(scene.rgb,flash,life*.90*Strength);
    }
    fragColor=vec4(color,scene.a);
}
