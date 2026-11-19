#version 150
in vec3 Position;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float LayerAge;
uniform float Seed;
out vec2 uv;
flat out float visibility;
flat out float randomValue;

float hash(float n) {
    return fract(sin(n * 127.1 + Seed * 31.7) * 43758.5453);
}

void main() {
    float id = float(gl_VertexID / 6);
    float random = hash(id + 1.0);
    float delay = hash(id + 11.0) * 0.09;
    float age = LayerAge - delay;
    float t = max(age, 0.0);
    float angle = hash(id + 5.0) * 6.2831853;
    float lift = 0.28 + hash(id + 17.0) * 0.82;
    vec3 direction = normalize(vec3(cos(angle), lift, sin(angle)));
    float speed = 3.2 + random * 4.0;
    vec3 velocity = direction * speed;
    vec3 position = vec3(0.0, -1.48, 0.0) + velocity * t - vec3(0.0, 3.7 * t * t, 0.0);
    vec3 motion3 = velocity - vec3(0.0, 7.4 * t, 0.0);
    float lifetime = 0.55 + random * 0.43;
    visibility = age > 0.0 ? 1.0 - smoothstep(lifetime * 0.55, lifetime, t) : 0.0;
    vec4 p = ModelViewMat * vec4(position, 1.0);
    vec2 motion = (mat3(ModelViewMat) * motion3).xy;
    vec2 axis = normalize(motion + vec2(0.0001));
    vec2 side = vec2(-axis.y, axis.x);
    float length = 0.055 + speed * 0.017 + random * 0.035;
    float width = 0.018 + random * 0.018;
    p.xy += axis * (UV0.x - 0.5) * length;
    p.xy += side * (UV0.y - 0.5) * width;
    uv = UV0;
    gl_Position = ProjMat * p;
    randomValue = random;
}
