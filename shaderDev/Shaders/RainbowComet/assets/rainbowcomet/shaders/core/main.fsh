#version 150

uniform sampler2D DepthSampler;
uniform mat4 InvProjMat;
uniform float BeamTime;       // 秒；彩虹喷流呼吸周期为 3.6 秒。
uniform float BeamIntensity;
uniform float PlumeSeed;
uniform int RaySteps;
in vec3 localPosition;
in vec3 viewPosition;
flat in mat4 viewToLocal;
out vec4 fragColor;

const float TAU = 6.28318530718;

vec3 rainbow(float phase) {
    return 0.56 + 0.44 * cos(TAU * (phase + vec3(0.00, 0.33, 0.67)));
}

float gaussian(float distance, float width) {
    float q = distance / max(width, 0.0001);
    return exp(-q * q);
}

// p 使用体积局部坐标 [-1,1]^3；y=1 是喷口，y=-1 是远端尾焰。
vec3 plumeSample(vec3 p, float time, out float density, out float spectralPhase) {
    float along = clamp((p.y + 1.0) * 0.5, 0.0, 1.0);
    float angle = atan(p.z, p.x);
    float tailFade = smoothstep(0.0, 0.10, along);
    float nozzleFade = 1.0 - smoothstep(0.94, 1.0, along);
    float envelope = tailFade * nozzleFade;

    // 中心线随距离向尾部摆动，形成喷射器尾焰的湍动火舌。
    vec2 drift = vec2(
        sin(along * 13.0 - time * 6.5 + PlumeSeed * 8.0),
        cos(along * 10.0 + time * 5.1 + PlumeSeed * 5.0)) * (0.025 + along * 0.105);
    vec2 radial = p.xz - drift;
    float radius = mix(0.88, 0.105, along);
    radius *= 0.92 + 0.10 * sin(along * 29.0 - time * 17.0 + angle * 4.0);
    float radialDistance = length(radial);
    float shell = 1.0 - smoothstep(radius * 0.60, radius, radialDistance);
    float coreWidth = mix(0.16, 0.038, along);
    float core = gaussian(radialDistance, coreWidth);

    float tongues = 0.72 + 0.28 * sin(along * 39.0 - time * 21.0 + sin(angle * 3.0) * 2.2);
    float striation = 0.80 + 0.20 * sin(along * 78.0 + radialDistance * 18.0 - time * 29.0);
    float body = shell * (0.24 + core * 0.76) * tongues * striation * envelope;

    // 壳层略微超出实体半径，产生三维外部彩色雾而不是平面边缘。
    float haloRadius = radius + mix(0.22, 0.065, along);
    float halo = (1.0 - smoothstep(radius * 0.72, haloRadius, radialDistance)) * envelope;
    density = body * 1.30 + halo * 0.19;

    spectralPhase = fract(0.08 + along * 0.86 + angle * 0.075 + time * 0.075 + PlumeSeed * 0.17);
    vec3 spectral = rainbow(spectralPhase);
    float pulse = 0.86 + 0.14 * sin(time * TAU * 1.7 + along * 8.0);
    vec3 emission = spectral * (body * (0.78 + pulse * 0.26) + halo * 0.70);
    emission += vec3(0.96, 0.985, 1.0) * core * (0.72 + (1.0 - along) * 0.58) * envelope;

    // 喷口处保留一圈白热收束，强化“喷射器”起点。
    float nozzleRing = gaussian(abs(radialDistance - 0.115), 0.035)
                     * smoothstep(0.82, 0.98, along);
    emission += vec3(1.0, 0.96, 0.88) * nozzleRing * 1.35;
    return emission;
}

void main() {
    vec2 uv = gl_FragCoord.xy / max(vec2(textureSize(DepthSampler, 0)), vec2(1.0));
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 nearView = InvProjMat * vec4(ndc, -1.0, 1.0);
    vec3 localCamera = (viewToLocal * (nearView / nearView.w)).xyz;
    vec3 ray = localPosition - localCamera;
    float surfaceDistance = length(ray);
    vec3 direction = ray / max(surfaceDistance, 0.00001);
    vec3 invRay = mix(vec3(-1.0), vec3(1.0), step(vec3(0.0), direction))
                / max(abs(direction), vec3(0.00001));
    vec3 a = (-vec3(1.0) - localCamera) * invRay;
    vec3 b = ( vec3(1.0) - localCamera) * invRay;
    vec3 nearPlane = min(a, b);
    vec3 farPlane = max(a, b);
    float start = max(max(nearPlane.x, nearPlane.y), max(nearPlane.z, 0.0));
    float end = min(farPlane.x, min(farPlane.y, farPlane.z));

    float sceneDepth = texture(DepthSampler, uv).r;
    vec4 sceneView = InvProjMat * vec4(ndc, sceneDepth * 2.0 - 1.0, 1.0);
    vec3 sceneLocal = (viewToLocal * (sceneView / sceneView.w)).xyz;
    end = min(end, dot(sceneLocal - localCamera, direction));
    if (end <= start) discard;

    int steps = clamp(RaySteps, 24, 72);
    float stride = (end - start) / float(steps);
    float time = mod(max(BeamTime, 0.0), 3.6);
    vec3 color = vec3(0.0);
    float transmission = 1.0;
    for (int i = 0; i < 72; i++) {
        if (i >= steps) break;
        vec3 p = localCamera + direction * (start + (float(i) + 0.5) * stride);
        float density, spectralPhase;
        vec3 emission = plumeSample(p, time, density, spectralPhase);
        float opacity = 1.0 - exp(-density * stride * 3.7);
        color += transmission * opacity * emission;
        transmission *= 1.0 - opacity;
    }

    float intensity = clamp(BeamIntensity, 0.0, 4.0);
    float mask = 1.0 - transmission;
    if (mask * intensity < 0.001) discard;
    fragColor = vec4(color * intensity, mask * intensity);
}
