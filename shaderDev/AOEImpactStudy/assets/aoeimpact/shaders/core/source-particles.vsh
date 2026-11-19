#version 150
#moj_import <aoeimpact:events.glsl>
in vec3 Position;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float LayerAge;
uniform float Mode;
uniform float Kind;
out vec2 uv;
out vec3 tint;
flat out float age;
flat out float life;
flat out float visible;

void main() {
    float slot = float(gl_VertexID / 6);
    float perEvent = Kind > 1.5 ? (Kind > 3.5 ? (Mode > 3.5 ? 6.0 : 8.0) : 10.0) : 1.0;
    float id = floor(slot / perEvent);
    float part = mod(slot, perEvent);
    float t = LayerAge - birth(id);
    vec3 v = velocity(id);
    vec3 p = origin(id) + v * max(t, 0.0);
    float w = 0.3, h = 0.3;
    age = t;
    life = flight(id);
    visible = step(0.0, t) * (1.0 - step(life, t));
    tint = palette(Mode, id);
    vec2 axis = vec2(0.0, 1.0);
    if (Kind > 0.5 && Kind < 1.5) {
        // 有限长度的速度拖尾，源包的 TrailModule 以解析带近似。
        h = min(max(t, 0.0) * length(v), 3.2);
        w = 0.13;
        p -= normalize(v) * h * 0.5;
        axis = normalize((mat3(ModelViewMat) * -v).xy + vec2(0.00001));
    } else if (Kind > 1.5) {
        age = t - flight(id) - (Kind > 3.5 && Kind < 4.5 ? 0.1 : 0.0);
        float rnd = hash(slot + 131.0);
        float a = hash(slot + 87.0) * 6.2831853;
        vec3 dir = normalize(vec3(cos(a), 0.18 + hash(slot + 93.0) * 1.2, sin(a)));
        float speed = mix(4.0, 10.0, rnd);
        if (Kind > 3.5) speed = mix(1.0, 3.0, rnd);
        float travel = (1.0 - exp(-max(age, 0.0) * 2.6)) / 2.6;
        p = contact(id) + dir * speed * travel;
        p.y += 0.12;
        life = mix(0.7, 1.3, rnd);
        w = mix(0.1, 0.2, rnd);
        h = w * (Mode > 2.5 && Mode < 3.5 ? 1.0 : 2.4);
        if (Kind > 3.5) {
            w = mix(0.8, 1.6, rnd) * (0.6 + max(age, 0.0));
            h = w;
            life = Mode < 0.5 ? (Kind > 4.5 ? 1.13 : 0.4) : 0.6;
            if (Mode > 3.5) { w *= 0.55; h = w; }
            p.y += max(age, 0.0) * 0.6;
        } else {
            p.y -= 1.2 * max(age, 0.0) * max(age, 0.0);
            axis = normalize((mat3(ModelViewMat) * dir).xy + vec2(0.00001));
        }
        visible = step(0.0, age) * (1.0 - smoothstep(life * 0.55, life, age)) * step(0.02, p.y);
    }
    p.y -= 1.5; // 对齐 ShaderLab quad 宿主的 (0,1.5,0) 平移。
    vec4 view = ModelViewMat * vec4(p, 1.0);
    vec2 side = vec2(axis.y, -axis.x);
    view.xy += side * (UV0.x - 0.5) * w + axis * (0.5 - UV0.y) * h;
    uv = UV0;
    gl_Position = ProjMat * view;
}
