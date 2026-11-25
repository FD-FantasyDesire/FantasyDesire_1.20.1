#version 150

in vec3 viewNear;
in vec3 viewMid;
in vec4 vertexColor;
flat in vec3 viewCenter;
flat in mat3 viewToLocal;
uniform mat4 ProjMat;
uniform float Radius; // 格
uniform float Time;   // 秒
uniform float Phase;  // 实体固定相位
uniform int ConnectedMask; // 位 i 由同一实体的第 i 条连锁束占用
uniform vec4 PlasmaColor;
out vec4 fragColor;

const int FILAMENTS = 13;
const int MAX_STEPS = 96;

// 在径向场上连续扭曲电浆丝。中心收束，离开中心后才开始蛇行。
vec2 filamentBend(float r, float phase, float time) {
    vec2 slow = sin(vec2(8.3, 10.1) * r + vec2(-2.7, 3.1) * time + phase);
    vec2 ripple = sin(vec2(19.7, 16.8) * r + vec2(4.0, -3.7) * time - phase * 1.7);
    return smoothstep(0.05, 0.4, r) * (slow * 0.074 + ripple * 0.023);
}

float arcCell(float n) {
    return fract(sin(n * 127.1) * 43758.5453);
}

vec3 integrateFilament(vec3 origin, vec3 ray, vec2 limits, float phase, float reach, float time) {
    // 先裁掉不可能触到变形管的射线；真正的密度用下面的连续场求值。
    if (abs(ray.z) > 0.0001) {
        vec2 z = (vec2(-0.074, reach + 0.124) - origin.z) / ray.z;
        limits = vec2(max(limits.x, min(z.x, z.y)), min(limits.y, max(z.x, z.y)));
    } else if (origin.z < -0.074 || origin.z > reach + 0.124) return vec3(0.0);
    const float support = 0.30;
    float a = dot(ray.xy, ray.xy);
    if (a > 1e-7) {
        float b = dot(origin.xy, ray.xy);
        float h = b * b - a * (dot(origin.xy, origin.xy) - support * support);
        if (h <= 0.0) return vec3(0.0);
        vec2 radial = (vec2(-1.0, 1.0) * sqrt(h) - b) / a;
        limits = vec2(max(limits.x, radial.x), min(limits.y, radial.y));
    } else if (dot(origin.xy, origin.xy) >= support * support) return vec3(0.0);
    if (limits.x >= limits.y) return vec3(0.0);

    float t = limits.x;
    vec3 energy = vec3(0.0);
    float arcSeed = arcCell(phase) * 7.0;
    float arcSpeed = 0.78 + 0.70 * arcCell(phase + 8.2);
    float coreFlash = smoothstep(0.22, 0.89, 0.5 + 0.5 * sin(time * 20.0 + phase * 3.1));
    for (int s = 0; s < MAX_STEPS; ++s) {
        vec3 p = origin + ray * t;
        float z = clamp(p.z, 0.0, reach);
        float r = length(p);
        float u = z / reach;
        // 末端的发光不是外壳反射，而是电浆丝自身变粗、聚光后散掉。
        float terminal = 1.0 - smoothstep(0.0, 0.108, abs(p.z - reach + 0.012));
        float root = 1.0 - smoothstep(0.0, 0.23, z);
        float current = 0.80 + 0.20 * sin(phase * 2.9 + time * 7.0 - u * 13.2);
        float width = 0.011 + 0.042 * root * root + 0.057 * terminal * terminal;
        vec2 transverse = p.xy - filamentBend(min(r, reach), phase, time);
        float d = length(vec3(transverse, p.z - z));
        float halo = 1.0 - smoothstep(width * 0.36, width * 2.85, d);
        float body = 1.0 - smoothstep(width * 0.18, width * 1.12, d);
        float fade = 1.0 - smoothstep(0.949, 1.0, r);
        // 每束用独立的确定性节奏。短弧在流束的横截面绕转，同时沿主束向外行进。
        float arc = 0.0;
        float clearance = d - width * 1.55;
        if (d < 0.15) {
            float track = u * 1.85 - time * arcSpeed + arcSeed;
            float packet = fract(track);
            float arcGate = smoothstep(0.06, 0.19, packet) * (1.0 - smoothstep(0.41, 0.66, packet));
            float slot = floor(track);
            arcGate *= smoothstep(0.14, 0.71, arcCell(slot + arcSeed * 9.0));
            float coreGate = coreFlash * (1.0 - smoothstep(0.025, 0.21, z));
            float gate = max(arcGate * smoothstep(0.05, 0.20, u), coreGate);
            float turns = u * 2.4 - time * (2.2 + arcSeed * 0.07);
            float knot = floor(z * 29.0);
            float jitter = mix(arcCell(knot + phase), arcCell(knot + 1.0 + phase), fract(z * 29.0)) - 0.5;
            float angle = turns * 6.2831853 + jitter * 1.55 + phase;
            float orbitRadius = (0.036 + 0.028 * smoothstep(0.03, 0.54, u)) * (1.0 - 0.38 * terminal);
            vec2 orbit = vec2(cos(angle), sin(angle)) * (orbitRadius + 0.019 * jitter);
            float arcDist = length(vec3(transverse - orbit, p.z - z));
            arc = (1.0 - smoothstep(0.003, 0.021, arcDist)) * gate;
            if (gate > 0.015) clearance = min(clearance, arcDist - 0.023);
        }
        float dt = min(limits.y - t, clamp(clearance * 0.43, 0.011, 0.085));
        energy += vec3(body * (0.91 + 1.6 * terminal), halo * halo * (0.71 + 0.65 * terminal), arc)
                * (dt * fade * current);
        t += dt;
        if (t >= limits.y) break;
    }
    return energy;
}

void main() {
    vec3 viewDir = normalize(viewMid - viewNear);
    float centerT = dot(viewCenter - viewNear, viewDir);
    vec3 ray = viewToLocal * viewDir;
    vec3 origin = viewToLocal * ((viewNear + viewDir * centerT - viewCenter) / Radius);
    float centerDistSq = dot(origin, origin);
    if (centerDistSq >= 1.0) discard;
    float halfChord = sqrt(1.0 - centerDistSq);
    vec2 limits = vec2(max(-halfChord, -centerT / Radius), halfChord);
    if (limits.x >= limits.y) discard;

    float time = Time * 1.1;
    float pulse = 0.5 + 0.5 * sin(time * 7.2 + Phase);
    float coreSize = 0.162 + pulse * 0.028;
    float stepSize = (limits.y - limits.x) / 16.0;
    vec2 core = vec2(0.0);
    for (int i = 0; i < 16; ++i) {
        float t = limits.x + (float(i) + 0.5) * stepSize;
        float r2 = centerDistSq + t * t;
        core += vec2(exp(-r2 / (coreSize * coreSize)), exp(-r2 * 18.0));
    }
    core *= stepSize;

    vec3 arcs = vec3(0.0);
    float orbit = Phase + time * 0.43;
    for (int i = 0; i < FILAMENTS; ++i) {
        if ((ConnectedMask & (1 << i)) != 0) continue;
        float j = float(i);
        float phase = Phase + j * 4.53;
        // 与 FDBFGRender.idleDirection 一致，用于把最顺向的游离束选为连锁束。
        float height = 1.0 - 2.0 * (j + 0.5) / float(FILAMENTS);
        height += (1.0 - abs(height)) * 0.32 * sin(time * 1.37 + phase);
        float ring = sqrt(1.0 - height * height);
        float azimuth = j * 2.3999632 + orbit + 0.41 * sin(time * (0.91 + 0.27 * cos(phase)) + phase);
        vec3 axis = vec3(cos(azimuth) * ring, height, sin(azimuth) * ring);
        vec3 side = vec3(-sin(azimuth), 0.0, cos(azimuth));
        vec3 other = cross(axis, side);
        mat3 toStrand = transpose(mat3(side, other, axis));
        float reach = 0.851 + 0.054 * sin(phase * 3.7 + time * 1.33);
        arcs = max(arcs, integrateFilament(toStrand * origin, toStrand * ray, limits, phase, reach, time));
    }

    vec3 tint = PlasmaColor.rgb;
    float heat = core.x * (7.7 + 1.7 * pulse);
    float hotFilament = arcs.x * 78.0;
    vec3 energy = mix(tint, vec3(1.0), 0.83) * heat
                + mix(tint, vec3(1.0), smoothstep(1.2, 5.7, hotFilament) * 0.75) * hotFilament
                + tint * (core.y * 0.82 + arcs.y * 17.5)
                + mix(tint, vec3(1.0), 0.66) * arcs.z * 34.0;
    float brightness = max(max(energy.r, energy.g), energy.b);
    if (brightness < 0.008) discard;
    // 对场景采用 src-alpha / one，亮度只乘一次。
    fragColor = vec4((energy / brightness) * vertexColor.rgb,
                     (1.0 - exp(-brightness)) * PlasmaColor.a * vertexColor.a);
    vec4 entryClip = ProjMat * vec4(viewNear + viewDir * (centerT + limits.x * Radius), 1.0);
    gl_FragDepth = clamp(0.5 * (entryClip.z / entryClip.w + 1.0), 0.0, 1.0);
}
