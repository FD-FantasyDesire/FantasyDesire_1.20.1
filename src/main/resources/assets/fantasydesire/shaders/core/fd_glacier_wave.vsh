#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Age;
uniform float PropagationTime;
uniform float GrowthTime;
uniform float DisappearanceStart;
uniform float DisappearanceDuration;
uniform int Seed;
uniform int Mode; // 0=16m贴地带, 1=8m初始冰环, 2=空中径向结晶花
uniform float TerrainHeights[99];
uniform vec3 CenterPoint;
uniform vec3 Direction;
uniform vec3 CameraPosition;

out vec3 worldPosition;
out vec3 facetNormal;
out vec2 facetUV;
out float localAge;
out float waveAge;
flat out float crystalSeed;

// 6 下段柱面 + 6 上段尖锥面 + 6 底部封口基锥面 = 18 面全封闭晶体，彻底消除底部镂空！
const int CRYSTAL_FACE_COUNT = 18;
const int SLASH_CRYSTAL_COUNT = 144;
const int RADIAL_CRYSTAL_COUNT = 96;
const float WAVE_LENGTH = 32.0;
const float CONE_SLOPE = 9.0 / 32.0;
const float PI = 3.14159265;

uint hashBits(uint value) {
    value ^= value >> 16;
    value *= 0x7feb352du;
    value ^= value >> 15;
    value *= 0x846ca68bu;
    value ^= value >> 16;
    return value;
}

float randomValue(int index, int channel) {
    uint value = uint(Seed) ^ (uint(index + 1) * 0x9e3779b9u) ^ (uint(channel + 1) * 0x85ebca6bu);
    return float(hashBits(value) & 0x00ffffffu) / 16777216.0;
}

float halfWidth(float along) {
    return 0.65 + 4.85 * along;
}

void frameAt(vec3 axis, int index, out vec3 side, out vec3 up) {
    vec3 reference = abs(axis.y) > 0.98 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
    vec3 baseSide = normalize(cross(axis, reference));
    vec3 baseUp = normalize(cross(baseSide, axis));
    float roll = Mode == 2 ? randomValue(index, 50) * PI * 2.0 : 0.0;
    side = baseSide * cos(roll) + baseUp * sin(roll);
    up = baseUp * cos(roll) - baseSide * sin(roll);
}

float groundHeight(float along, float lane) {
    if (Mode != 0) return 0.0;
    int row = clamp(int(floor(along * 32.0 + 0.5)), 0, 32);
    int column = clamp(int(floor(lane + 1.5)), 0, 2);
    return TerrainHeights[row * 3 + column];
}

vec3 pathPoint(vec3 axis, float along, float lane, int index) {
    vec3 side, up;
    frameAt(axis, index, side, up);
    if (Mode == 2) {
        float axial = 0.5 + along * (WAVE_LENGTH - 4.5);
        return CenterPoint + axis * axial + up * (lane + 1.0) * 0.10 * (axial * CONE_SLOPE);
    }
    return CenterPoint + axis * (along * WAVE_LENGTH) + side * lane * halfWidth(along)
            + vec3(0.0, groundHeight(along, lane), 0.0);
}

void emitCrystalFace(int face, int corner, vec3 root, vec3 growAxis, float height, float baseDepth,
        vec3 lowerRing[6], vec3 shoulderRing[6], float shoulderRatio,
        out vec3 finalPoint, out vec3 normalOut, out vec2 uvOut) {
    vec3 tip = root + growAxis * height;
    vec3 baseApex = root - growAxis * baseDepth;
    int localFace = face % 6;
    int nextFace = (localFace + 1) % 6;
    int selected = corner == 3 ? 2 : (corner == 4 ? 3 : (corner == 5 ? 0 : corner));

    if (face < 6) {
        vec3 a = lowerRing[localFace];
        vec3 b = lowerRing[nextFace];
        vec3 c = shoulderRing[nextFace];
        vec3 d = shoulderRing[localFace];
        normalOut = normalize(cross(b - a, d - a));
        if (selected == 0)      { finalPoint = a; uvOut = vec2(0.0, 0.0); }
        else if (selected == 1) { finalPoint = b; uvOut = vec2(1.0, 0.0); }
        else if (selected == 2) { finalPoint = c; uvOut = vec2(1.0, shoulderRatio); }
        else                    { finalPoint = d; uvOut = vec2(0.0, shoulderRatio); }
    } else if (face < 12) {
        vec3 a = shoulderRing[localFace];
        vec3 b = shoulderRing[nextFace];
        normalOut = normalize(cross(b - a, tip - a));
        int triCorner = corner % 3;
        if (triCorner == 0)      { finalPoint = a;   uvOut = vec2(0.0, shoulderRatio); }
        else if (triCorner == 1) { finalPoint = b;   uvOut = vec2(1.0, shoulderRatio); }
        else                     { finalPoint = tip; uvOut = vec2(0.5, 1.0); }
    } else {
        // 底部六棱双端锥面封口：朝外（向根部下方）绕序，空中与悬崖仰视均呈完整立体晶锥底座！
        vec3 a = lowerRing[nextFace];
        vec3 b = lowerRing[localFace];
        normalOut = normalize(cross(b - a, baseApex - a));
        int triCorner = corner % 3;
        if (triCorner == 0)      { finalPoint = a;        uvOut = vec2(1.0, 0.0); }
        else if (triCorner == 1) { finalPoint = b;        uvOut = vec2(0.0, 0.0); }
        else                     { finalPoint = baseApex; uvOut = vec2(0.5, 0.0); }
    }
}

void main() {
    int copyId = gl_VertexID / 6;
    int corner = gl_VertexID % 6;
    waveAge = Age;
    localAge = -1.0;
    crystalSeed = 0.0;
    facetNormal = vec3(0.0, 1.0, 0.0);
    facetUV = vec2(0.0);

    int maxCrystals = Mode == 1 ? RADIAL_CRYSTAL_COUNT : SLASH_CRYSTAL_COUNT;
    if (copyId >= CRYSTAL_FACE_COUNT * maxCrystals) {
        worldPosition = CenterPoint;
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    int shard = copyId / CRYSTAL_FACE_COUNT;
    int face = copyId % CRYSTAL_FACE_COUNT;

    if (Mode == 1) {
        crystalSeed = randomValue(shard, 0);
        float radialFraction = sqrt(randomValue(shard, 1));
        float radiusFromCenter = radialFraction * 6.9;
        float angle = randomValue(shard, 2) * 2.0 * PI;
        vec3 radial = vec3(cos(angle), 0.0, sin(angle));
        vec3 root = CenterPoint + radial * radiusFromCenter + vec3(0.0, -0.14, 0.0);

        float sizeScale = mix(1.95, 0.65, radialFraction);
        float height = mix(1.15, 1.65, randomValue(shard, 3)) * sizeScale;
        float radius = mix(0.18, 0.30, randomValue(shard, 4)) * sizeScale;
        float shoulderRatio = mix(0.50, 0.68, randomValue(shard, 5));
        float shoulderHeight = height * shoulderRatio;
        float shoulderScale = mix(0.56, 0.80, randomValue(shard, 6));
        float angleOffset = randomValue(shard, 7) * 0.42;
        float flare = (randomValue(shard, 8) - 0.5) * 0.30;
        vec3 growAxis = normalize(radial * (0.64 + flare) + vec3(0.0, 0.78, 0.0));
        vec3 basisA = normalize(cross(growAxis, radial));
        vec3 basisB = normalize(cross(growAxis, basisA));

        vec3 lowerRing[6];
        vec3 shoulderRing[6];
        for (int i = 0; i < 6; i++) {
            float ringAngle = 2.0 * PI * (float(i) / 6.0) + angleOffset;
            float cornerScale = mix(0.74, 1.20, randomValue(shard * 6 + i, 9));
            vec3 ringDirection = basisA * cos(ringAngle) + basisB * sin(ringAngle);
            lowerRing[i] = root + ringDirection * radius * cornerScale;
            lowerRing[i].y = root.y;
            shoulderRing[i] = root + growAxis * shoulderHeight + ringDirection * radius * shoulderScale * cornerScale;
        }

        vec3 finalPoint;
        emitCrystalFace(face, corner, root, growAxis, height, radius * 0.55,
                lowerRing, shoulderRing, shoulderRatio, finalPoint, facetNormal, facetUV);

        float birthDelay = radialFraction * PropagationTime + (randomValue(shard, 10) - 0.5) * 0.08;
        localAge = Age - max(birthDelay, 0.0);
        float growth = smoothstep(0.0, max(GrowthTime, 0.001), localAge);
        float burst = 1.0 - pow(1.0 - growth, 3.0);
        float scale = mix(0.06, 1.0, burst);
        float launchDistance = (1.0 - burst) * (height * 0.58 + 0.48);
        worldPosition = root - growAxis * launchDistance + (finalPoint - root) * scale;
        gl_Position = ProjMat * (ModelViewMat * vec4(worldPosition, 1.0));
        return;
    }

    vec3 axis = normalize(Direction);
    vec3 side, up;
    crystalSeed = randomValue(shard, 30);
    float along = pow((float(shard) + 0.12 + randomValue(shard, 31) * 0.76) / float(SLASH_CRYSTAL_COUNT), 0.75);
    frameAt(axis, shard, side, up);
    float distanceProgress = pow(clamp(along, 0.0, 1.0), 1.12);
    float sizeScale = mix(0.60, 3.45, distanceProgress);
    float lane = (randomValue(shard, 32) * 2.0 - 1.0) * 0.92;
    vec3 root = pathPoint(axis, along, lane, shard) - up * (Mode == 2 ? 0.0 : 0.16);
    float flare = (randomValue(shard, 33) - 0.5) * 1.05;
    vec3 growAxis = normalize(axis * (0.35 + randomValue(shard, 34) * 0.5) + up * 0.82 + side * flare);
    vec3 basisA = normalize(cross(growAxis, side));
    vec3 basisB = normalize(cross(growAxis, basisA));

    float height = mix(0.62, 1.42, randomValue(shard, 35)) * sizeScale;
    float radius = mix(0.15, 0.31, randomValue(shard, 36)) * sizeScale;
    if (Mode == 2) {
        float z = dot(root - CenterPoint, axis);
        float radial = length(root - CenterPoint - axis * z);
        float allowance = min(WAVE_LENGTH - z, (z * CONE_SLOPE - radial) / sqrt(1.0 + CONE_SLOPE * CONE_SLOPE));
        float fit = min(1.0, max(allowance, 0.0) / (height + radius * 1.2));
        height *= fit;
        radius *= fit;
    }
    float shoulderRatio = mix(0.48, 0.66, randomValue(shard, 37));
    float shoulderHeight = height * shoulderRatio;
    float shoulderScale = mix(0.56, 0.80, randomValue(shard, 38));
    float angleOffset = randomValue(shard, 39) * 0.42;

    vec3 lowerRing[6];
    vec3 shoulderRing[6];
    for (int i = 0; i < 6; i++) {
        float ringAngle = 2.0 * PI * (float(i) / 6.0) + angleOffset;
        float cornerScale = mix(0.74, 1.20, randomValue(shard * 6 + i, 40));
        vec3 ringDirection = basisA * cos(ringAngle) + basisB * sin(ringAngle);
        lowerRing[i] = root + ringDirection * radius * cornerScale;
        lowerRing[i] -= up * dot(lowerRing[i] - root, up);
        shoulderRing[i] = root + growAxis * shoulderHeight + ringDirection * radius * shoulderScale * cornerScale;
    }

    // 空中模式底部收出凌厉双端晶锥尾尖(0.95*r)，地面模式向下封底并深入地表(0.65*r)杜绝悬空漏底
    float baseDepth = Mode == 2 ? radius * 0.95 : radius * 0.65;
    vec3 finalPoint;
    emitCrystalFace(face, corner, root, growAxis, height, baseDepth,
            lowerRing, shoulderRing, shoulderRatio, finalPoint, facetNormal, facetUV);

    float birthDelay = 0.12 + along * PropagationTime + (crystalSeed - 0.5) * 0.08;
    localAge = Age - birthDelay;
    if (groundHeight(along, lane) < -1000.0) localAge = -1.0;

    float growth = smoothstep(0.0, max(GrowthTime, 0.001), localAge);
    float scale = mix(0.06, 1.0, growth);
    float launchDistance = (1.0 - growth) * (height * 0.58 + 0.48);
    worldPosition = root - growAxis * launchDistance + (finalPoint - root) * scale;
    gl_Position = ProjMat * (ModelViewMat * vec4(worldPosition, 1.0));
}
