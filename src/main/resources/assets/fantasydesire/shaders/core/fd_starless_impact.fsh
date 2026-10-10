#version 150
uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform mat4 InvViewProj;
uniform mat3 IViewRotMat;
uniform vec2 ScreenSize;
uniform float FlashAge; // 黑白爆闪后的游戏秒数；99 表示本帧只执行压力波折射。
uniform vec4 Wave0;
uniform vec4 Wave1;
uniform vec4 Wave2;
uniform vec4 Wave3;
uniform vec4 Wave4;
uniform vec4 Wave5;
uniform vec4 Wave6;
uniform vec4 Wave7; // xyz 为相机相对爆心，w 为爆炸半径（格），0 表示空槽。
uniform float WaveAge0;
uniform float WaveAge1;
uniform float WaveAge2;
uniform float WaveAge3;
uniform float WaveAge4;
uniform float WaveAge5;
uniform float WaveAge6;
uniform float WaveAge7; // 各压力波爆发后的游戏秒数。
out vec4 fragColor;
float luminance(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
vec3 rayAt(vec2 uv) {
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, 1, 1);
    return normalize(p.xyz / (abs(p.w) < 0.000001 ? 0.000001 : p.w));
}
float sceneDistance(vec2 uv, vec3 ray) {
    float depth = texture(DepthSampler, uv).r;
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1);
    return depth >= 0.999999 || abs(p.w) < 0.000001 ? 100000.0 : max(0.0, dot(p.xyz / p.w, ray));
}
vec2 pressure(vec4 wave, float age, vec3 ray, float sceneT) {
    if (wave.w <= 0.0 || age < 0.02 || age >= 1.17) return vec2(0);
    vec3 center = wave.xyz;
    float along = dot(center, ray);
    float perpendicular = length(center - ray * along);
    float scale = wave.w / 3.6;
    vec2 offset = vec2(0);
    for (int j = 0; j < 2; j++) {
        float a = age - float(j) * 0.12;
        if (a <= 0.02 || a >= 1.05) continue;
        float radius = (0.2 + 2.82 * (1.0 - exp(-a * 4.8)) + a * 0.22) * scale;
        float h = radius * radius - perpendicular * perpendicular;
        if (h <= 0.0) continue;
        float front = max(0.0, along - sqrt(h));
        if (along + sqrt(h) <= 0.0 || front >= sceneT) continue;
        float band = (radius - perpendicular) / max(scale * 0.14, 0.001);
        if (band > 3.0) continue;
        float life = smoothstep(0.02, 0.09, a) * (1.0 - smoothstep(0.45, 1.05, a));
        float ripple = sin(band * 3.14159265) * exp(-band * 1.4) * life;
        vec3 outward = ray * along - center;
        vec2 direction = vec2(dot(outward, IViewRotMat[0]), dot(outward, IViewRotMat[1]));
        direction /= max(length(direction), 0.0001);
        offset += direction * ripple * (j == 0 ? 4.0 : 1.8);
    }
    return offset;
}
void main() {
    vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1));
    vec2 pixel = 1.0 / max(ScreenSize, vec2(1));
    vec3 ray = rayAt(uv);
    float sceneT = sceneDistance(uv, ray);
    vec4 waves[8] = vec4[8](Wave0, Wave1, Wave2, Wave3, Wave4, Wave5, Wave6, Wave7);
    float ages[8] = float[8](WaveAge0, WaveAge1, WaveAge2, WaveAge3, WaveAge4, WaveAge5, WaveAge6, WaveAge7);
    vec2 displacement = vec2(0);
    for (int i = 0; i < 8; i++) displacement += pressure(waves[i], ages[i], ray, sceneT);
    // 多爆炸共用一次场景快照，位移总量最多六像素，不无界叠加。
    displacement *= min(1.0, 6.0 / max(length(displacement), 0.0001));
    vec2 shifted = clamp(uv + displacement * pixel, pixel * 0.5, 1.0 - pixel * 0.5);
    float shiftedDepth = sceneDistance(shifted, rayAt(shifted));
    // 深度边界不把前景方块/实体拖到波前后方，保持遮挡轮廓。
    if (abs(shiftedDepth - sceneT) > max(0.35, sceneT * 0.025)) shifted = uv;
    vec4 scene = texture(SceneSampler, shifted);
    float l = luminance(scene.rgb);
    float edge = abs(l - luminance(texture(SceneSampler, shifted + vec2(pixel.x, 0)).rgb))
               + abs(l - luminance(texture(SceneSampler, shifted + vec2(0, pixel.y)).rgb));
    float ink = step(0.28, l) * (1.0 - smoothstep(0.05, 0.22, edge));
    float polarity = FlashAge < 0.075 ? ink : 1.0 - ink;
    float life = 1.0 - smoothstep(0.15, 0.3, FlashAge);
    fragColor = vec4(mix(scene.rgb, vec3(polarity), life * 0.94), scene.a);
}