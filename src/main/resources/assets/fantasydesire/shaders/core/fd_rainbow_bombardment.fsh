#version 150
#moj_import <fantasydesire:fd_rainbow_common.glsl>
#moj_import <fantasydesire:fd_rainbow_beam.glsl>
#moj_import <fantasydesire:fd_rainbow_impact.glsl>

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D GeometrySampler;
uniform mat4 InverseViewProjection;
uniform vec3 CameraPosition;
uniform vec2 ScreenSize;
uniform int PreviewComposite;

uniform int InstanceCount;
in vec2 texCoord;


out vec4 fragColor;

vec3 unproject(vec2 uv, float depth) {
    vec4 p = InverseViewProjection * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return p.xyz / (abs(p.w) < 1e-7 ? 1e-7 : p.w);
}
// 生命周期仍由轰击控制，束体材质与棱镜共享。
vec3 beamLight(vec3 ro, vec3 rd, float limit, float t, vec3 axis, vec3 side, vec3 up, float extent) {
    float fire = firingAt(t);
    if (fire <= 0.0) return vec3(0);
    return fdRainbowBeam(ro, rd, limit, Source, Source + axis * extent,
            safeScale(), animationTime(t), vec3(1), 1.0, RaySteps) * fire;
}

// 预览只读独立工具附件；游戏内为零，光束与流束累加到同一个独立 HDR 目标。
void main() {
    vec2 uv = gl_FragCoord.xy / max(ScreenSize,vec2(1));
    float t = effectTime();
    vec3 light = vec3(0);
    if (t > 0.0 && t < END_TIME && Intensity > 0.0 && InstanceCount > 0 && length(Target-Source) >= 0.01) {
        vec3 ro = CameraPosition, rd = normalize(unproject(uv,0.9999)-ro);
        float depth = texture(DepthSampler,uv).r;
        vec3 surface = unproject(uv,depth);
        float limit = depth < 0.999999 ? max(dot(surface-ro,rd)-0.008,0.0) : 180.0;
        vec3 axis, side, up;
        float extent;
        beamBasis(axis,side,up,extent);
        float charge = chargeAt(t), fire = firingAt(t), hit = hitAt(t);
        light = beamLight(ro,rd,limit,t,axis,side,up,extent*travelAt(t));
        float aa = max(length(dFdx(surface)),length(dFdy(surface)))/safeScale();
        light += fdRainbowImpact(ro,rd,limit,t,surface,depth,aa);
        light *= clamp(Intensity,0.0,3.0);
    }
    if (PreviewComposite != 0) {
        vec4 scene = texture(SceneSampler,uv);
        light += texture(GeometrySampler,uv).rgb;
        vec2 pixel = 1.0/max(ScreenSize,vec2(1));
        for (int i=0;i<12;++i) {
            float angle=float(i)*2.39996323, radius=sqrt((float(i)+0.5)/12.0);
            vec2 d=vec2(cos(angle),sin(angle))*radius*pixel;
            light += texture(GeometrySampler,clamp(uv+d*7.0,vec2(0),vec2(1))).rgb*0.040;
            light += texture(GeometrySampler,clamp(uv+d*28.0,vec2(0),vec2(1))).rgb*0.018;
        }
        vec3 mapped=1.0-exp(-max(light,vec3(0))*1.15);
        // JSON 为加法混合，工具已绘制场景；这里只输出新增光，零强度时精确返回基线。
        fragColor=vec4(mapped*(1.0-scene.rgb),0);
    } else fragColor=vec4(light,0);
}
