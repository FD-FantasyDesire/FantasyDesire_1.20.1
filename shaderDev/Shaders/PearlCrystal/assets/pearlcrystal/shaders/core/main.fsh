#version 150

uniform sampler2D DepthSampler;
uniform sampler2D AuraSampler;
uniform vec2 RenderSize;
uniform int ResolvePass;
uniform mat4 InvProjMat;
uniform mat4 ProjMat;
uniform float EffectTime;       // 秒；珠光流动周期为 8 秒。
uniform float CrystalIntensity;
uniform float CrystalSeed;
uniform int RaySteps;
in vec3 localPosition;
in vec3 viewPosition;
flat in mat4 viewToLocal;
out vec4 fragColor;

const float TAU = 6.28318530718;

vec3 rainbow(float phase) {
    // 连续色带避免 RGB 三段跳变，偏移由晶体位置和种子共同决定。
    return 0.55 + 0.45 * cos(TAU * (phase + vec3(0.00, 0.33, 0.67)));
}

float hexRadius(float angle) {
    float sector = TAU / 6.0;
    float local = abs(mod(angle + sector * 0.5, sector) - sector * 0.5);
    return 0.62 / max(cos(local), 0.001);
}

float crystalMask(vec3 p, out float facet, out float edge, out float aura) {
    float ay = abs(p.y);
    float taper = 1.0 - smoothstep(0.62, 1.0, ay);
    float radial = length(p.xz);
    float angle = atan(p.z, p.x);
    float limit = hexRadius(angle) * mix(1.0, 0.08, smoothstep(0.72, 1.0, ay));
    float side = 1.0 - smoothstep(limit - 0.035, limit + 0.01, radial);
    float cap = 1.0 - smoothstep(0.96, 1.0, ay);
    float body = side * taper * cap;
    // 扩大后的六边形壳层位于实体外侧，给水晶轮廓留下可见的外发光空间。
    float sideDistance = max(radial - limit, 0.0);
    float sideAura = 1.0 - smoothstep(0.015, 0.27, sideDistance);
    sideAura *= 1.0 - smoothstep(0.72, 0.98, ay);
    float capDistance = max(ay - 0.86, 0.0);
    float capAura = (1.0 - smoothstep(0.0, 0.18, capDistance))
                  * smoothstep(0.50, 0.82, ay)
                  * (1.0 - smoothstep(limit * 0.72, limit + 0.16, radial));
    aura = max(sideAura, capAura) * (1.0 - body * 0.55);
    // 色相使用连续的圆周角和高度，不按六个晶面离散分段，避免颜色硬切块。
    facet = fract((angle + 3.14159265) / TAU + p.y * 0.12 + CrystalSeed);
    edge = 1.0 - smoothstep(0.03, 0.18, min(limit - radial, 1.0 - ay));
    return body;
}

vec3 surfaceNormal(vec3 p) {
    float angle = atan(p.z, p.x);
    vec2 radial = vec2(cos(angle), sin(angle));
    float cap = smoothstep(0.56, 0.94, abs(p.y));
    return normalize(vec3(radial.x * (1.0 - cap), sign(p.y) * cap * 1.5, radial.y * (1.0 - cap)));
}

void main() {
    vec2 uv = gl_FragCoord.xy / max(RenderSize, vec2(1.0));
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 nearView = InvProjMat * vec4(ndc, -1.0, 1.0);
    vec3 localCamera = (viewToLocal * (nearView / nearView.w)).xyz;
    vec3 ray = localPosition - localCamera;
    float rayLength = length(ray);
    vec3 direction = ray / max(rayLength, 0.00001);
    vec3 inverseRay = mix(vec3(-1.0), vec3(1.0), step(vec3(0.0), direction)) / max(abs(direction), vec3(0.00001));
    vec3 a = (-vec3(1.0) - localCamera) * inverseRay;
    vec3 b = ( vec3(1.0) - localCamera) * inverseRay;
    vec3 entry = min(a, b);
    vec3 exitPoint = max(a, b);
    float start = max(max(entry.x, max(entry.y, entry.z)), 0.0);
    float end = min(exitPoint.x, min(exitPoint.y, exitPoint.z));

    float sceneDepth = texture(DepthSampler, uv).r;
    vec4 sceneView = InvProjMat * vec4(ndc, sceneDepth * 2.0 - 1.0, 1.0);
    vec3 sceneLocal = (viewToLocal * (sceneView / sceneView.w)).xyz;
    end = min(end, dot(sceneLocal - localCamera, direction));
    if (end <= start) discard;

    if (ResolvePass == 1) {
        ivec2 size = textureSize(AuraSampler, 0);
        ivec2 coord = clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1);
        fragColor = texelFetch(AuraSampler, coord, 0);
        return;
    }

    int steps = clamp(RaySteps, 24, 72);
    float stride = (end - start) / float(steps);
    float time = mod(EffectTime, 8.0) / 8.0;
    vec3 color = vec3(0.0);
    float transmission = 1.0;
    for (int i = 0; i < 72; i++) {
        if (i >= steps) break;
        float distanceAlong = start + (float(i) + 0.5) * stride;
        vec3 p = localCamera + direction * distanceAlong;
        float facet, edge, aura;
        float body = crystalMask(p, facet, edge, aura);
        if (body <= 0.001 && aura <= 0.001) continue;

        vec3 normal = surfaceNormal(p);
        float facing = clamp(dot(normal, -direction), 0.0, 1.0);
        float pearl = pow(1.0 - facing, 2.2) * 0.72 + pow(facing, 7.0) * 0.45;
        float bands = 0.5 + 0.5 * sin((p.y * 8.0 + atan(p.z, p.x) * 3.0) + time * TAU);
        float glint = pow(max(0.0, sin(p.y * 17.0 + p.x * 9.0 - time * TAU * 2.0)), 18.0);
        vec3 spectral = rainbow(fract(facet + p.y * 0.17 + time * 0.12 + bands * 0.08));
        vec3 emission = spectral * (0.36 + pearl * 0.88 + glint * 1.7);
        emission += vec3(0.92, 0.98, 1.0) * edge * (0.35 + glint * 0.9);
        float opacity = 1.0 - exp(-body * (1.25 + pearl * 1.25) * stride * 4.0);
        // 外壳采用更宽、更柔和的密度，避免只在表面看到一圈硬边。
        float breathing = 0.72 + 0.28 * sin(time * TAU + p.y * 3.0);
        vec3 auraColor = rainbow(fract(facet + p.y * 0.11 + time * 0.16 + 0.18));
        auraColor = mix(auraColor, vec3(0.86, 0.96, 1.0), 0.12);
        float auraOpacity = 1.0 - exp(-aura * breathing * stride * 1.05);
        color += transmission * auraOpacity * auraColor * (0.92 + edge * 0.62);
        transmission *= 1.0 - auraOpacity;
        color += transmission * opacity * emission;
        transmission *= 1.0 - opacity;
    }

    float mask = 1.0 - transmission;
    float intensity = clamp(CrystalIntensity, 0.0, 4.0);
    if (mask * intensity < 0.001) discard;
    fragColor = vec4(color * intensity, mask * intensity);
}
