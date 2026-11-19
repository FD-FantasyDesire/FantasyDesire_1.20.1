#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Age; // 秒；当前效果的独立年龄。
uniform float PropagationTime; // 秒；固定的向外传播阶段长度。
uniform float GrowthTime; // 秒；固定的缩放射出阶段长度。
uniform float DisappearanceStart; // 秒；整体消散阶段开始时间。
uniform float DisappearanceDuration; // 秒；固定消散阶段长度。
uniform int Seed;
uniform int Mode; // 0 贴地带、1 初始冰环、2 空中独立径向晶体结晶花。
uniform float TerrainHeights[99]; // 相对中心的地面高度，33 行 × 3 横向列；-1024 表示无地面。
uniform vec3 CenterPoint;
uniform vec3 Direction;
uniform vec3 CameraPosition;
out vec3 worldPosition;
out vec2 detailUV;
out float localAge;
out float waveAge;

flat out int material;
flat out float crystalSeed;

const int RIBBON_SEGMENTS = 32;
const int CRYSTAL_FACE_COUNT = 12;
const int CRYSTAL_COUNT = 96;
const int RADIAL_CRYSTAL_COUNT = 96;
const int MIST_COUNT = 24;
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
    uint value = uint(Seed) ^ (uint(index + 1) * 0x9e3779b9u)
            ^ (uint(channel + 1) * 0x85ebca6bu);
    return float(hashBits(value) & 0x00ffffffu) / 16777216.0;
}

float halfWidth(float along) { return 0.65 + 3.85 * along; }
void frameAt(vec3 axis, int index, out vec3 side, out vec3 up) {
    vec3 reference = abs(axis.y) > 0.98 ? vec3(1,0,0) : vec3(0,1,0);
    vec3 baseSide = normalize(cross(axis, reference));
    vec3 baseUp = normalize(cross(baseSide, axis));
    // 每枚晶体独立绕视线轴随机转角；不随年龄或路径连续扭转。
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
        // 晶体根部沿轴向外稀疏展开，余量留给尖端；完整晶体包络收在 16 格锥内。
        float axial = 0.5 + along * 11.5;
        return CenterPoint + axis * axial + up * (lane + 1.0) * 0.10 * (axial * 0.46875);
    }
    return CenterPoint + axis * (along * 16.0) + side * lane * halfWidth(along)
            + vec3(0.0, groundHeight(along, lane), 0.0);
}

void main() {
    int copyId = gl_VertexID / 6;
    int corner = gl_VertexID % 6;
    vec3 p;
    material = 0;
    crystalSeed = 0.0;
    localAge = Age;
    waveAge = Age;
    detailUV = UV0;

    if (Mode == 1) {
        int crystalCopies = CRYSTAL_FACE_COUNT * RADIAL_CRYSTAL_COUNT;
        if (copyId < crystalCopies) {
            int shard = copyId / CRYSTAL_FACE_COUNT;
            int face = copyId % CRYSTAL_FACE_COUNT;
            crystalSeed = randomValue(shard, 0);
            float radialFraction = sqrt(randomValue(shard, 1));
            float radiusFromCenter = radialFraction * 6.9;
            float angle = randomValue(shard, 2) * 2.0 * PI;
            vec3 radial = vec3(cos(angle), 0.0, sin(angle));
            vec3 root = CenterPoint + radial * radiusFromCenter + vec3(0.0, -0.12, 0.0);

            float sizeScale = mix(1.85, 0.62, radialFraction);
            float height = mix(1.10, 1.55, randomValue(shard, 3)) * sizeScale;
            float radius = mix(0.19, 0.31, randomValue(shard, 4)) * sizeScale;
            float shoulderHeight = height * mix(0.50, 0.67, randomValue(shard, 5));
            float shoulderScale = mix(0.58, 0.82, randomValue(shard, 6));
            float angleOffset = randomValue(shard, 7) * 0.42;
            float flare = (randomValue(shard, 8) - 0.5) * 0.30;
            vec3 growAxis = normalize(radial * (0.64 + flare) + vec3(0.0, 0.78, 0.0));
            vec3 basisA = normalize(cross(growAxis, radial));
            vec3 basisB = normalize(cross(growAxis, basisA));
            vec3 lowerRing[6];
            vec3 shoulderRing[6];
            for (int i = 0; i < 6; i++) {
                float ringAngle = 2.0 * PI * (float(i) / 6.0) + angleOffset;
                float cornerScale = mix(0.76, 1.18, randomValue(shard * 6 + i, 9));
                vec3 ringDirection = basisA * cos(ringAngle) + basisB * sin(ringAngle);
                lowerRing[i] = root + ringDirection * radius * cornerScale;
                lowerRing[i].y = root.y;
                shoulderRing[i] = root + growAxis * shoulderHeight
                        + ringDirection * radius * shoulderScale * cornerScale;
            }
            vec3 tip = root + growAxis * height;
            int selected = corner == 3 ? 2 : (corner == 4 ? 3 : (corner == 5 ? 0 : corner));
            vec3 finalPoint;
            if (face < 6) {
                int nextFace = (face + 1) % 6;
                finalPoint = selected == 0 ? lowerRing[face]
                        : (selected == 1 ? lowerRing[nextFace]
                        : (selected == 2 ? shoulderRing[nextFace] : shoulderRing[face]));
            } else {
                int sideFace = face - 6;
                int nextFace = (sideFace + 1) % 6;
                int triangleCorner = corner % 3;
                finalPoint = triangleCorner == 0 ? shoulderRing[sideFace]
                        : (triangleCorner == 1 ? shoulderRing[nextFace] : tip);
            }

            float birthDelay = radialFraction * PropagationTime
                    + (randomValue(shard, 10) - 0.5) * 0.08;
            localAge = Age - max(birthDelay, 0.0);
            float growth = smoothstep(0.0, max(GrowthTime, 0.001), localAge);
            float scale = mix(0.06, 1.0, growth);
            float launchDistance = (1.0 - growth) * (height * 0.58 + 0.48);
            p = root - growAxis * launchDistance + (finalPoint - root) * scale;
            detailUV = vec2(float(face), crystalSeed);
        } else if (copyId < crystalCopies + MIST_COUNT) {
            int mist = copyId - crystalCopies;
            float seed = randomValue(mist, 20);
            float radiusFromCenter = sqrt(randomValue(mist, 21)) * 6.7;
            float angle = randomValue(mist, 22) * 2.0 * PI;
            vec3 radial = vec3(cos(angle), 0.0, sin(angle));
            vec3 center = CenterPoint + radial * radiusFromCenter + vec3(0.0, 0.15, 0.0);
            localAge = Age - radiusFromCenter / 6.7 * PropagationTime;
            vec3 toCamera = normalize(CameraPosition - center);
            vec3 billboardSide = cross(vec3(0.0, 1.0, 0.0), toCamera);
            if (dot(billboardSide, billboardSide) < 0.0001) billboardSide = vec3(1.0, 0.0, 0.0);
            billboardSide = normalize(billboardSide);
            float puffWidth = mix(0.62, 1.15, seed);
            float puffHeight = mix(0.24, 0.42, randomValue(mist, 23));
            p = center + billboardSide * (Position.x / 6.0) * puffWidth
                    + vec3(0.0, Position.y / 2.0 * puffHeight, 0.0);
            detailUV = Position.xy / vec2(6.0, 2.0);
            crystalSeed = seed;
            material = 2;
        } else {
            p = CenterPoint;
            localAge = -1.0;
        }
    } else {
        vec3 axis = normalize(Direction);
        vec3 side, up;
        int crystalStart = RIBBON_SEGMENTS;
        int mistStart = crystalStart + CRYSTAL_FACE_COUNT * CRYSTAL_COUNT;
        if (copyId < RIBBON_SEGMENTS) {
            material = 1;
            float s0 = float(copyId) / float(RIBBON_SEGMENTS);
            float s1 = float(copyId + 1) / float(RIBBON_SEGMENTS);
            int quadCorner = corner == 3 ? 2 : (corner == 4 ? 3 : (corner == 5 ? 0 : corner));
            float along = (quadCorner == 0 || quadCorner == 1) ? s0 : s1;
            float across = (quadCorner == 0 || quadCorner == 3) ? -1.0 : 1.0;
            p = pathPoint(axis, along, across, 0);
            if (groundHeight(s0, -1.0) < -1000.0 || groundHeight(s0, 1.0) < -1000.0
                    || groundHeight(s1, -1.0) < -1000.0 || groundHeight(s1, 1.0) < -1000.0) {
                p = CenterPoint;
                localAge = -1.0;
            }
            localAge = Age - (0.08 + along * PropagationTime);
            if (Mode == 2 || groundHeight(s0, -1.0) < -1000.0 || groundHeight(s0, 1.0) < -1000.0
                    || groundHeight(s1, -1.0) < -1000.0 || groundHeight(s1, 1.0) < -1000.0) localAge = -1.0;
            detailUV = vec2(along * 12.0, across);
        } else if (copyId < mistStart) {
            int shard = (copyId - crystalStart) / CRYSTAL_FACE_COUNT;
            int face = (copyId - crystalStart) % CRYSTAL_FACE_COUNT;
            crystalSeed = randomValue(shard, 30);
            // 分布指数由 0.5 调至 0.75，保留远端增密，但减缓堆积。
            float along = pow((float(shard) + 0.12 + randomValue(shard, 31) * 0.76) / float(CRYSTAL_COUNT), 0.75);
            frameAt(axis, shard, side, up);
            float distanceProgress = pow(clamp(along, 0.0, 1.0), 1.12);
            float sizeScale = mix(0.60, 3.25, distanceProgress);
            float lane = (randomValue(shard, 32) * 2.0 - 1.0) * 0.92;
            vec3 root = pathPoint(axis, along, lane, shard) - up * (Mode == 2 ? 0.0 : 0.12);
            float flare = (randomValue(shard, 33) - 0.5) * 1.05;
            vec3 growAxis = normalize(axis * (0.35 + randomValue(shard, 34) * 0.5)
                    + up * 0.82 + side * flare);
            vec3 basisA = normalize(cross(growAxis, side));
            vec3 basisB = normalize(cross(growAxis, basisA));
            float height = mix(0.62, 1.42, randomValue(shard, 35)) * sizeScale;
            float radius = mix(0.15, 0.31, randomValue(shard, 36)) * sizeScale;
            if (Mode == 2) {
                float z = dot(root - CenterPoint, axis);
                float radial = length(root - CenterPoint - axis * z);
                // 以包围球距锥侧/端盖的余量统一缩放，宽高同比例，完整保留底部。
                float allowance = min(16.0 - z, (z * 0.46875 - radial) / sqrt(1.0 + 0.46875 * 0.46875));
                float fit = min(1.0, max(allowance, 0.0) / (height + radius * 1.2));
                height *= fit;
                radius *= fit;
            }
            float shoulderHeight = height * mix(0.48, 0.66, randomValue(shard, 37));
            float shoulderScale = mix(0.58, 0.82, randomValue(shard, 38));
            float angleOffset = randomValue(shard, 39) * 0.42;
            vec3 lowerRing[6];
            vec3 shoulderRing[6];
            for (int i = 0; i < 6; i++) {
                float ringAngle = 2.0 * PI * (float(i) / 6.0) + angleOffset;
                float cornerScale = mix(0.76, 1.18, randomValue(shard * 6 + i, 40));
                vec3 ringDirection = basisA * cos(ringAngle) + basisB * sin(ringAngle);
                lowerRing[i] = root + ringDirection * radius * cornerScale;
                lowerRing[i] -= up * dot(lowerRing[i] - root, up);
                shoulderRing[i] = root + growAxis * shoulderHeight
                        + ringDirection * radius * shoulderScale * cornerScale;
            }
            vec3 tip = root + growAxis * height;
            int localFace = face < 6 ? face : face - 6;
            int selected = corner == 3 ? 2 : (corner == 4 ? 3 : (corner == 5 ? 0 : corner));
            vec3 finalPoint;
            if (face < 6) {
                int nextFace = (localFace + 1) % 6;
                finalPoint = selected == 0 ? lowerRing[localFace]
                        : (selected == 1 ? lowerRing[nextFace]
                        : (selected == 2 ? shoulderRing[nextFace] : shoulderRing[localFace]));
            } else {
                int nextFace = (localFace + 1) % 6;
                int triangleCorner = corner % 3;
                finalPoint = triangleCorner == 0 ? shoulderRing[localFace]
                        : (triangleCorner == 1 ? shoulderRing[nextFace] : tip);
            }
            float birthDelay = 0.12 + along * PropagationTime + (crystalSeed - 0.5) * 0.08;
            localAge = Age - birthDelay;
            if (groundHeight(along, lane) < -1000.0) localAge = -1.0;
            float growth = smoothstep(0.0, max(GrowthTime, 0.001), localAge);
            float scale = mix(0.06, 1.0, growth);
            float launchDistance = (1.0 - growth) * (height * 0.58 + 0.48);
            p = root - growAxis * launchDistance + (finalPoint - root) * scale;
            detailUV = vec2(float(face), crystalSeed);
        } else if (copyId < mistStart + MIST_COUNT) {
            int mist = copyId - mistStart;
            float seed = randomValue(mist, 41);
            float along = (float(mist) + 0.5 + (seed - 0.5) * 0.5) / float(MIST_COUNT);
            float lane = (randomValue(mist, 42) * 2.0 - 1.0) * 0.8;
            frameAt(axis, mist, side, up);
            vec3 center = pathPoint(axis, along, lane, mist) + up * 0.16;
            localAge = Age - (0.10 + along * PropagationTime);
            if (groundHeight(along, lane) < -1000.0) localAge = -1.0;
            vec3 toCamera = normalize(CameraPosition - center);
            vec3 billboardSide = cross(up, toCamera);
            if (dot(billboardSide, billboardSide) < 0.0001) billboardSide = side;
            billboardSide = normalize(billboardSide);
            float puffWidth = mix(0.72, 1.45, seed);
            float puffHeight = mix(0.28, 0.48, randomValue(mist, 43));
            p = center + billboardSide * (Position.x / 6.0) * puffWidth
                    + up * (Position.y / 2.0 * puffHeight);
            detailUV = Position.xy / vec2(6.0, 2.0);
            crystalSeed = seed;
            material = 2;
        } else {
            p = CenterPoint;
            localAge = -1.0;
        }
    }

    worldPosition = p;
    gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
}
