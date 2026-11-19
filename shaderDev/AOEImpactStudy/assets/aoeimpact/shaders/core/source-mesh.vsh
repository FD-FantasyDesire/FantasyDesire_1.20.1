#version 150
#moj_import <aoeimpact:events.glsl>
in vec3 Position;
in vec2 UV0;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float LayerAge;
uniform float Mode;
uniform float Kind;
uniform float VerticesPerCopy;
out vec2 uv;
out vec3 normalView;
out vec3 viewPosition;
out vec3 tint;
flat out float age;
flat out float progress;
flat out float visible;

void main() {
    float id = floor(float(gl_VertexID) / VerticesPerCopy);
    float t = LayerAge - birth(id);
    age = t - flight(id);
    float impactLife = Mode < 1.5 ? 0.4 : (Mode > 3.5 ? 0.32 : 1.0);
    progress = clamp(age / impactLife, 0.0, 1.0);
    vec3 center = contact(id);
    vec3 p = Position;
    tint = palette(Mode, id);
    visible = step(0.0, age) * (1.0 - smoothstep(0.3, 1.0, progress));
    if (Kind < 0.5) {
        // impact01 的 SizeModule：0 -> 0.7086 @ 0.1697 -> 1。
        float size = progress < 0.1697 ? mix(0.0, 0.7086, smoothstep(0.0, 0.1697, progress)) : mix(0.7086, 1.0, clamp((progress - 0.1697) / 0.8303, 0.0, 1.0));
        float diameter = Mode < 1.5 ? 3.08 : (Mode > 3.5 ? 1.6 : 2.64);
        p *= diameter * size;
        // sphere 的中心贴地；Unity 的碰撞点不额外改变地形。
        center.y = 0.05;
    } else if (Kind < 1.5) {
        // 源包 projectile_hemisphere 的窄壳随落下的粒子运动。
        center = origin(id) + velocity(id) * max(t, 0.0);
        p *= vec3(0.35, min(2.48, max(t, 0.0) * length(velocity(id))), 0.35);
        visible = step(0.0, t) * (1.0 - step(flight(id), t));
        progress = clamp(t / flight(id), 0.0, 1.0);
        age = t;
    } else {
        float radius = mix(0.15, 1.5, smoothstep(0.0, 0.5, age));
        p *= vec3(radius, 0.18, radius);
        center.y = 0.1;
        visible *= 1.0 - smoothstep(0.15, 0.65, age);
    }
    vec3 local = p + center - vec3(0.0, 1.5, 0.0);
    vec4 vp = ModelViewMat * vec4(local, 1.0);
    uv = UV0;
    normalView = normalize(mat3(ModelViewMat) * Normal);
    viewPosition = vp.xyz;
    gl_Position = ProjMat * vp;
}
