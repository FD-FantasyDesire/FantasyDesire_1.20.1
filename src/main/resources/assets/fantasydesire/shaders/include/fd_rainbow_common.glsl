// 位置单位为格，端点、相机与逆矩阵须处于同一坐标系；游戏内统一减去有效相机原点。
// SkillAge 为生命周期包络的原型秒；AnimationTime 为独立动画秒，不随最长六秒寿命拉伸。
uniform float SkillAge;
uniform float AnimationTime;
uniform int RepeatPreview;
uniform vec3 Source;
uniform vec3 Target;
uniform float EffectScale;
uniform float Intensity;
uniform float Seed;
// 棱镜完整合束使用持续照射时钟；0 保留旧轰击的一次性包络，1 使用循环轰击。
uniform int ContinuousBeam;

const float PI = 3.14159265359;
const float TAU = 6.28318530718;
const float HIT_TIME = 1.48;
const float END_TIME = 6.4;

float sat(float x) { return clamp(x, 0.0, 1.0); }
float angle2(vec2 p) { return dot(p,p) > 1e-12 ? atan(p.y,p.x) : 0.0; }
float gauss(float d, float w) { float q = d / max(w, 0.0001); return exp(-q * q); }
float hash11(float p) { return fract(sin(p * 127.1 + Seed * 31.7) * 43758.5453); }
float hash13(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}
float noise3(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash13(i), hash13(i + vec3(1,0,0)), f.x),
                   mix(hash13(i + vec3(0,1,0)), hash13(i + vec3(1,1,0)), f.x), f.y),
               mix(mix(hash13(i + vec3(0,0,1)), hash13(i + vec3(1,0,1)), f.x),
                   mix(hash13(i + vec3(0,1,1)), hash13(i + vec3(1,1,1)), f.x), f.y), f.z);
}
vec3 spectrum(float h) {
    vec3 c = 0.5 + 0.5 * cos(TAU * (h + vec3(0.0, 0.666667, 0.333333)));
    return pow(c, vec3(1.65)) * 0.995 + 0.005;
}
float effectTime() { return ContinuousBeam != 0 ? max(SkillAge, 0.0) : RepeatPreview != 0 ? mod(max(SkillAge, 0.0), 7.2) : SkillAge; }
// 负值保留原型单时钟预览；正式宿主显式上传连续动画时钟。
float animationTime(float t) { return AnimationTime < 0.0 ? t : AnimationTime; }
float alive(float t) { return ContinuousBeam != 0 ? smoothstep(0.0,.12,t) : smoothstep(0.0, 0.10, t) * (1.0 - smoothstep(5.65, END_TIME, t)); }
float chargeAt(float t) { return ContinuousBeam != 0 ? smoothstep(0.0,.06,t)*exp(-t*7.0)*.35 : smoothstep(0.0, 1.20, t) * (1.0 - smoothstep(1.25, 1.62, t)); }
float firingAt(float t) { return ContinuousBeam != 0 ? alive(t) : smoothstep(1.25, 1.32, t) * (1.0 - smoothstep(3.92, 4.35, t)); }
float hitAt(float t) { return ContinuousBeam != 0 ? alive(t) : smoothstep(HIT_TIME, HIT_TIME + 0.055, t) * (1.0 - smoothstep(4.25, 5.5, t)); }
float travelAt(float t) { return ContinuousBeam != 0 ? 1.0 : sat((t - 1.25) / (HIT_TIME - 1.25)); }
float safeScale() { return clamp(EffectScale, 0.25, 3.0); }
void beamBasis(out vec3 axis, out vec3 side, out vec3 up, out float beamLength) {
    vec3 delta = Target - Source;
    beamLength = max(length(delta), 0.001);
    axis = length(delta) > 0.001 ? delta / beamLength : vec3(0,-1,0);
    // 连续正交基：下落束扫过倾角时不再跨 0.95 阈值突然切换参考轴。
    float signY = axis.y < 0.0 ? -1.0 : 1.0;
    float a = -1.0 / (signY + axis.y);
    float b = axis.x * axis.z * a;
    side = vec3(1.0 + signY * axis.x * axis.x * a, -signY * axis.x, signY * b);
    up = cross(side, axis);
}
// 每次冲击环均有独立出生时间，未出生及结束的环严格为零。
float waveAge(float t, int wave) {
    float age = animationTime(t) - HIT_TIME - float(wave) * .63;
    return ContinuousBeam != 0 && age >= 0.0 ? mod(age,2.52) : age;
}
float waveLife(float age) {
    return smoothstep(0.0, 0.09, age) * (1.0 - smoothstep(1.0, 2.25, age));
}
float waveRadius(float age) { return (0.85 + 4.1 * pow(max(age, 0.0), 0.68)) * safeScale(); }
