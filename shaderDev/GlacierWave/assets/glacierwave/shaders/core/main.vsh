#version 150

in vec3 Position;
in vec3 Normal;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Age; // 秒；当前冰浪的独立年龄。
uniform float TravelTime;
uniform float WaveWidth;
uniform vec3 StartPoint;
uniform vec3 EndPoint;
uniform vec3 CameraPosition;
out vec3 worldPosition;
out vec3 faceNormal;
out vec3 barycentric;
out vec2 detailUV;
out float localAge;
flat out int material;
flat out float crystalSeed;

const int RIBBON_SEGMENTS = 32;
const int CRYSTAL_FACE_COUNT = 12;
const int CRYSTAL_COUNT = 48;
const int MIST_COUNT = 24;
float hash(float p) { return fract(sin(p * 127.1 + 311.7) * 43758.5453); }

vec3 pathPoint(float s) {
    vec3 p = mix(StartPoint, EndPoint, s);
    p.y += sin(s * 3.14159265) * 0.32;
    return p;
}

void main() {
    int copyId = gl_VertexID / 6;
    int corner = gl_VertexID % 6;
    vec3 axis = normalize(EndPoint - StartPoint);
    vec3 side = normalize(vec3(-axis.z, 0.0, axis.x));
    vec3 p;
    material = 0;
    crystalSeed = 0.0;
    detailUV = UV0;

    if (copyId < RIBBON_SEGMENTS) {
        material = 1;
        float s0 = float(copyId) / float(RIBBON_SEGMENTS);
        float s1 = float(copyId + 1) / float(RIBBON_SEGMENTS);
        int quadCorner = corner == 3 ? 2 : (corner == 4 ? 3 : (corner == 5 ? 0 : corner));
        float s = (quadCorner == 0 || quadCorner == 1) ? s0 : s1;
        float across = (quadCorner == 0 || quadCorner == 3) ? -1.0 : 1.0;
        p = pathPoint(s) + side * across * WaveWidth * 0.5;
        localAge = Age - (0.08 + s * max(TravelTime, 0.1));
        detailUV = vec2(s * 12.0, across);
    } else if (copyId < RIBBON_SEGMENTS + CRYSTAL_FACE_COUNT * CRYSTAL_COUNT) {
        int shard = (copyId - RIBBON_SEGMENTS) / CRYSTAL_FACE_COUNT;
        int face = (copyId - RIBBON_SEGMENTS) % CRYSTAL_FACE_COUNT;
        crystalSeed = hash(float(shard) * 17.31 + 4.7);
        float along = (float(shard) + 0.12 + hash(float(shard) * 11.73 + 9.1) * 0.76) / float(CRYSTAL_COUNT);
        float distanceProgress = pow(clamp(along, 0.0, 1.0), 1.12);
        float heightScale = mix(0.62, 2.15, distanceProgress);
        float widthScale = mix(0.74, 1.52, distanceProgress);
        float spread = (hash(float(shard) * 5.13 + 2.1) - 0.5) * WaveWidth * (0.30 + along * 0.58);
        vec3 root = pathPoint(along) + side * spread + vec3(0.0, -0.24, 0.0);
        vec3 tangent = normalize(EndPoint - StartPoint);
        float flare = (hash(float(shard) * 9.7 + 1.8) - 0.5) * 1.05;
        vec3 growAxis = normalize(tangent * (0.35 + hash(float(shard) * 3.7) * 0.5)
                                + vec3(0.0, 0.82, 0.0) + side * flare);
        vec3 basisA = normalize(cross(growAxis, side));
        vec3 basisB = normalize(cross(growAxis, basisA));
        float height = mix(0.62, 1.42, hash(float(shard) * 13.1 + 5.0)) * heightScale;
        float radius = mix(0.15, 0.31, hash(float(shard) * 7.9 + 8.0)) * widthScale;
        float shoulderHeight = height * mix(0.48, 0.66, hash(float(shard) * 6.19 + 3.6));
        float shoulderScale = mix(0.58, 0.82, hash(float(shard) * 4.31 + 2.7));
        float angularOffset = hash(float(shard) * 8.17 + 1.3) * 0.42;
        vec3 lowerRing[6];
        vec3 shoulderRing[6];
        for (int i = 0; i < 6; i++) {
            float angle = 6.2831853 * (float(i) / 6.0) + angularOffset;
            float cornerScale = mix(0.76, 1.18, hash(float(shard) * 2.91 + float(i) * 7.13));
            vec3 radial = basisA * cos(angle) + basisB * sin(angle);
            lowerRing[i] = root + radial * radius * cornerScale;
            lowerRing[i].y = root.y;
            shoulderRing[i] = root + growAxis * shoulderHeight
                            + radial * radius * shoulderScale * cornerScale;
        }
        vec3 tip = root + growAxis * height;
        int selected = corner == 3 ? 2 : (corner == 4 ? 3 : (corner == 5 ? 0 : corner));
        vec3 crystalPoint;
        if (face < 6) {
            int sideFace = face;
            int nextFace = (sideFace + 1) % 6;
            crystalPoint = selected == 0 ? lowerRing[sideFace]
                        : (selected == 1 ? lowerRing[nextFace]
                        : (selected == 2 ? shoulderRing[nextFace] : shoulderRing[sideFace]));
        } else {
            int sideFace = face - 6;
            int nextFace = (sideFace + 1) % 6;
            int triangleCorner = corner % 3;
            crystalPoint = triangleCorner == 0 ? shoulderRing[sideFace]
                        : (triangleCorner == 1 ? shoulderRing[nextFace] : tip);
            if (corner >= 3) crystalPoint = tip;
        }
        float seed = crystalSeed;
        float birth = 0.12 + along * max(TravelTime, 0.1) + (seed - 0.5) * 0.24;
        localAge = Age - birth;
        float growthDuration = mix(0.20, 0.52, hash(float(shard) * 19.37 + 1.4));
        vec3 localCrystal = crystalPoint - root;
        float axialFraction = clamp(dot(localCrystal, growAxis) / max(height, 0.001), 0.0, 1.0);
        float growthFront = localAge / growthDuration;
        float vertexGrowth = smoothstep(axialFraction - 0.12, axialFraction + 0.08, growthFront);
        float bend = sin(axialFraction * 2.4 + seed * 6.2831853) * axialFraction * height * 0.055;
        vec3 buriedPoint = crystalPoint - growAxis * (height * 0.34 + 0.28);
        p = mix(buriedPoint, crystalPoint, vertexGrowth) + (basisA * bend + side * bend * 0.45) * vertexGrowth;
        detailUV = vec2(float(face), crystalSeed);
    } else {
        int mist = copyId - RIBBON_SEGMENTS - CRYSTAL_FACE_COUNT * CRYSTAL_COUNT;
        float seed = hash(float(mist) * 23.17 + 6.4);
        float along = (float(mist) + 0.5 + (seed - 0.5) * 0.5) / float(MIST_COUNT);
        float lane = (hash(float(mist) * 7.31 + 3.2) - 0.5) * WaveWidth * 0.72;
        vec3 center = pathPoint(along) + side * lane + vec3(0.0, 0.16, 0.0);
        localAge = Age - (0.10 + along * max(TravelTime, 0.1));
        vec3 toCamera = normalize(CameraPosition - center);
        vec3 billboardSide = normalize(cross(vec3(0.0, 1.0, 0.0), toCamera));
        float puffWidth = mix(0.72, 1.45, seed);
        float puffHeight = mix(0.28, 0.48, hash(float(mist) * 4.77 + 9.1));
        p = center + billboardSide * (Position.x / 6.0) * puffWidth
                   + vec3(0.0, Position.y / 2.0 * puffHeight, 0.0);
        detailUV = Position.xy / vec2(6.0, 2.0);
        material = 2;
        crystalSeed = seed;
    }

    worldPosition = p;
    faceNormal = Normal;
    int baryCorner = gl_VertexID % 3;
    barycentric = baryCorner == 0 ? vec3(1,0,0) : (baryCorner == 1 ? vec3(0,1,0) : vec3(0,0,1));
    gl_Position = ProjMat * ModelViewMat * vec4(p - vec3(0.0, 1.5, 0.0), 1.0);
}
