#version 150

in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraPosition;
uniform float Age;
uniform float PropagationTime;
uniform int Seed;
uniform int Mode; // 0=16m地面, 1=8m冰环, 2=16m空中
uniform float TerrainHeights[99];
uniform vec3 CenterPoint;
uniform vec3 Direction;

out vec2 particleUV;
out vec3 worldPos;
out vec3 normalRight;
out vec3 normalUp;
flat out int kind; // 0=受光极寒冰雾翻书(36簇), 1=弹道飞溅钻石冰渣(96枚)
flat out float pAge;
flat out float pLife;
flat out float pRand;
flat out float floorHeight;

const int FOG_COUNT = 48;
const int SHARD_COUNT = 128;
const float WAVE_LENGTH = 32.0;
const float PI = 3.14159265;

uint hashBits(uint value) {
    value ^= value >> 16;
    value *= 0x7feb352du;
    value ^= value >> 15;
    value *= 0x846ca68bu;
    value ^= value >> 16;
    return value;
}

float rnd(int index, int channel) {
    uint value = uint(Seed) ^ (uint(index + 1) * 0x9e3779b9u) ^ (uint(channel + 71) * 0x85ebca6bu);
    return float(hashBits(value) & 0x00ffffffu) / 16777216.0;
}

float groundAt(float along, float lane) {
    if (Mode != 0) return 0.0;
    int row = clamp(int(floor(along * 32.0 + 0.5)), 0, 32);
    int col = clamp(int(floor(lane + 1.5)), 0, 2);
    return TerrainHeights[row * 3 + col];
}

void main() {
    int copyId = gl_VertexID / 6;
    particleUV = UV0;
    normalRight = vec3(1.0, 0.0, 0.0);
    normalUp = vec3(0.0, 1.0, 0.0);

    vec3 axis = Mode == 1 ? vec3(1.0, 0.0, 0.0) : normalize(Direction);
    vec3 ref = abs(axis.y) > 0.98 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
    vec3 side = normalize(cross(axis, ref));
    vec3 up = normalize(cross(side, axis));

    if (copyId < FOG_COUNT) {
        kind = 0;
        int id = copyId;
        float r1 = rnd(id, 1);
        float r2 = rnd(id, 2);
        float r3 = rnd(id, 3);
        pRand = r1;
        floorHeight = -1000.0;

        vec3 baseCenter;
        float delay;
        if (Mode == 1) {
            float radFrac = sqrt((float(id) + 0.5) / float(FOG_COUNT));
            float ang = float(id) * 2.3999632 + r2 * 0.45;
            float dist = radFrac * 6.8;
            floorHeight = CenterPoint.y;
            baseCenter = CenterPoint + vec3(cos(ang) * dist, 0.34 + r3 * 0.26, sin(ang) * dist);
            delay = radFrac * PropagationTime * 0.9;
        } else if (Mode == 2) {
            float along = (float(id) + 0.35) / float(FOG_COUNT);
            float ang = float(id) * 2.3999632;
            float coneR = (0.4 + along * 6.5) * (0.25 + 0.65 * r2);
            baseCenter = CenterPoint + axis * (0.6 + along * 28.5)
                       + (side * cos(ang) + up * sin(ang)) * coneR;
            delay = 0.08 + along * PropagationTime;
        } else {
            float along = (float(id) + 0.35) / float(FOG_COUNT);
            float lane = (r2 * 2.0 - 1.0) * 0.85;
            float gh = groundAt(along, lane);
            if (gh < -1000.0) {
                pAge = -1.0; pLife = 1.0; worldPos = CenterPoint;
                gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                return;
            }
            floorHeight = CenterPoint.y + gh;
            float hw = 0.65 + 4.85 * along;
            baseCenter = CenterPoint + axis * (along * 31.2) + side * (lane * hw) + vec3(0.0, gh + 0.35 + along * 0.45, 0.0);
            delay = 0.06 + along * PropagationTime;
        }

        pAge = Age - delay;
        pLife = 2.85 + r3 * 1.05;
        float a = max(pAge, 0.0);
        vec3 drift = up * (a * (0.16 + 0.14 * r1)) + axis * ((1.0 - exp(-a * 2.0)) * 0.30 * (Mode == 1 ? 0.0 : 1.0));
        vec3 center = baseCenter + drift;

        vec3 toCam = normalize(CameraPosition - center + vec3(1e-5));
        vec3 bRight = normalize(cross(vec3(0.0, 1.0, 0.0), toCam) + side * 1e-4);
        vec3 bUp = normalize(cross(toCam, bRight));

        float spin = r2 * 6.2831853 + a * (r1 - 0.5) * 0.25;
        float co = cos(spin), si = sin(spin);
        normalRight = bRight * co + bUp * si;
        normalUp = -bRight * si + bUp * co;

        float radius = (0.48 + (1.0 - exp(-a * 4.5)) * (0.62 + 0.42 * r3) + a * 0.08) * (Mode == 0 ? mix(0.72, 1.32, float(id) / float(FOG_COUNT)) : 0.92);
        vec2 corner = vec2(UV0.x - 0.5, 0.5 - UV0.y) * 2.0;
        worldPos = center + (normalRight * corner.x + normalUp * corner.y) * radius;
        gl_Position = ProjMat * (ModelViewMat * vec4(worldPos, 1.0));
        return;
    }

    if (copyId < FOG_COUNT + SHARD_COUNT) {
        kind = 1;
        int id = copyId - FOG_COUNT;
        float r1 = rnd(id, 11);
        float r2 = rnd(id, 12);
        float r3 = rnd(id, 13);
        float r4 = rnd(id, 14);
        pRand = r1;

        vec3 p0;
        vec3 v0;
        float delay;
        float floorY = CenterPoint.y + 0.02;

        if (Mode == 1) {
            float radFrac = sqrt(r2);
            float ang = r3 * 2.0 * PI;
            vec3 radDir = vec3(cos(ang), 0.0, sin(ang));
            p0 = CenterPoint + radDir * (radFrac * 6.4) + vec3(0.0, 0.22 + r4 * 0.35, 0.0);
            float lift = 0.32 + r4 * 0.62;
            v0 = normalize(radDir * sqrt(1.0 - lift * lift) + vec3(0.0, lift, 0.0)) * (3.6 + r1 * 6.8);
            delay = radFrac * PropagationTime + r4 * 0.06;
        } else {
            float along = pow((float(id) + 0.5) / float(SHARD_COUNT), 0.80);
            float lane = (r2 * 2.0 - 1.0) * 0.88;
            float gh = groundAt(along, lane);
            if (Mode == 0 && gh < -1000.0) {
                pAge = -1.0; pLife = 1.0; worldPos = CenterPoint;
                gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                return;
            }
            floorY = CenterPoint.y + gh + 0.02;
            if (Mode == 2) {
                float ang = r3 * 2.0 * PI;
                p0 = CenterPoint + axis * (0.6 + along * 28.0) + (side * cos(ang) + up * sin(ang)) * (along * 4.6 * r2);
                v0 = normalize(axis * 0.68 + (side * cos(ang) + up * sin(ang)) * (0.45 + 0.55 * r4)) * (3.8 + r1 * 7.2);
            } else {
                float hw = 0.65 + 4.85 * along;
                p0 = CenterPoint + axis * (along * 31.0) + side * (lane * hw) + vec3(0.0, gh + 0.25 + r4 * 0.4, 0.0);
                v0 = normalize(axis * (0.45 + 0.35 * r3) + side * ((r2 - 0.5) * 1.1) + vec3(0.0, 0.55 + 0.45 * r4, 0.0)) * (4.2 + r1 * 7.6);
            }
            delay = 0.08 + along * PropagationTime + r4 * 0.05;
        }

        pAge = Age - delay;
        pLife = 0.72 + r1 * 1.35;
        float a = max(pAge, 0.0);
        float drag = 1.5;
        float g = Mode == 2 ? 2.2 : 8.8;
        float k = (1.0 - exp(-a * drag)) / drag;
        vec3 pos = p0 + v0 * k + vec3(0.0, -0.5 * g * a * a, 0.0);
        vec3 vel = v0 * exp(-a * drag) + vec3(0.0, -g * a, 0.0);

        if (Mode != 2 && pos.y < floorY && vel.y < 0.0) {
            pos.y = floorY + abs(pos.y - floorY) * 0.32;
            vel.y = abs(vel.y) * 0.38;
        }

        worldPos = pos;
        float alive = (pAge > 0.0 && pAge < pLife) ? 1.0 : 0.0;
        vec4 viewP = ModelViewMat * vec4(pos, 1.0);
        vec2 motion = (mat3(ModelViewMat) * vel).xy;
        float mLen = length(motion);
        vec2 mAxis = mLen > 1e-4 ? motion / mLen : vec2(0.0, 1.0);
        vec2 mSide = vec2(-mAxis.y, mAxis.x);

        float lenS = (0.085 + min(mLen * 0.042, 0.58)) * (0.75 + 0.65 * r3) * alive;
        float widS = (0.032 + 0.036 * r2) * alive;
        floorHeight = -1000.0;
        viewP.xy += mAxis * (UV0.x - 0.5) * lenS + mSide * (UV0.y - 0.5) * widS;
        gl_Position = ProjMat * viewP;
        return;
    }

    floorHeight = -1000.0;
    pAge = -1.0;
    pLife = 1.0;
    worldPos = CenterPoint;
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}
