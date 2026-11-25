#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Age;
uniform float PropagationTime;
uniform int Mode; // 0=16m地面引导高速冰锥, 1=8m王冠激波, 2=16m空中引导高速冰锥
uniform float TerrainHeights[99];
uniform vec3 CenterPoint;
uniform vec3 Direction;

out vec2 waveUV;
out vec4 vColor;
out vec3 worldPos;
out vec3 worldNormal;
flat out float shockLife;
flat out int vMode;

float interpCenterGround(float along) {
    float rowF = clamp(along, 0.0, 1.0) * 32.0;
    int r0 = int(floor(rowF));
    int r1 = min(r0 + 1, 32);
    float h0 = TerrainHeights[r0 * 3 + 1];
    float h1 = TerrainHeights[r1 * 3 + 1];
    if (h0 < -1000.0 || h1 < -1000.0) return -1024.0;
    return mix(h0, h1, rowF - float(r0));
}

void main() {
    vMode = Mode;
    waveUV = UV0;
    vColor = Color;

    if (Mode == 1) {
        float dur = 1.25;
        float t = clamp(Age / dur, 0.0, 1.0);
        shockLife = (Age >= 0.0 && Age < dur) ? 1.0 : 0.0;
        bool isCrown = Color.r > 0.5;
        float ease = 1.0 - pow(1.0 - t, 3.4);
        float rad = isCrown ? mix(0.65, 7.35, ease) : mix(0.75, 8.65, 1.0 - pow(1.0 - t, 3.8));
        float hScale = isCrown ? mix(0.55, 2.35, 1.0 - pow(1.0 - t, 2.6)) : 1.0;

        worldPos = CenterPoint + vec3(Position.x * rad, Position.y * hScale, Position.z * rad);
        worldNormal = normalize(Normal);
        gl_Position = ProjMat * (ModelViewMat * vec4(worldPos, 1.0));
        return;
    }

    // Mode 0 / Mode 2：高速破空引导冰锥（局部 +Z 严格对齐飞行正方向 Direction，贯穿 32m！）
    float shatterDur = 0.28;
    float dur = PropagationTime + shatterDur;
    if (Age < 0.0 || Age >= dur) {
        shockLife = 0.0;
        worldPos = CenterPoint;
        worldNormal = vec3(0.0, 1.0, 0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }
    shockLife = 1.0;

    float travelT = clamp(Age / max(PropagationTime, 0.05), 0.0, 1.0);
    float postT = max(0.0, (Age - PropagationTime) / shatterDur);
    float dist = 0.85 + travelT * 31.15 + (1.0 - pow(1.0 - postT, 2.0)) * 1.55;

    vec3 axis = normalize(Direction);
    vec3 ref = abs(axis.y) > 0.98 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
    vec3 baseSide = normalize(cross(axis, ref));
    vec3 baseUp = normalize(cross(baseSide, axis));

    float yOff = 0.0;
    vec3 flightAxis = axis;
    if (Mode == 0) {
        float gh = interpCenterGround(travelT);
        if (gh < -1000.0) {
            shockLife = 0.0;
            worldPos = CenterPoint;
            worldNormal = vec3(0.0, 1.0, 0.0);
            gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
            return;
        }
        float ghAhead = interpCenterGround(min(1.0, travelT + 0.04));
        if (ghAhead > -1000.0) {
            float slope = clamp((ghAhead - gh) / (0.04 * 32.0), -0.65, 0.65);
            flightAxis = normalize(axis + vec3(0.0, slope, 0.0));
        }
        yOff = gh + 0.98;
    }

    vec3 side = normalize(cross(flightAxis, ref));
    vec3 up = normalize(cross(side, flightAxis));

    // 核心六棱冰锥高速钻旋，外部马赫风锥反向旋流并随崩解略微张开
    bool isLanceCore = Color.g > 0.75;
    float spin = isLanceCore ? Age * 18.0 : -Age * 11.0;
    float cs = cos(spin), sn = sin(spin);
    vec3 rSide = side * cs + up * sn;
    vec3 rUp   = -side * sn + up * cs;

    float emerge = smoothstep(0.0, 0.055, Age);
    float burstExpand = isLanceCore ? (1.0 + postT * 0.25) : (1.0 + postT * 0.85);
    float scaleXY = mix(0.35, 0.92, emerge) * burstExpand;
    float scaleZ  = mix(0.45, 1.12, emerge) * (isLanceCore ? (1.0 - postT * 0.15) : (1.0 + postT * 0.30));

    vec3 origin = CenterPoint + axis * dist + vec3(0.0, yOff, 0.0);
    worldPos = origin + rSide * (Position.x * scaleXY) + rUp * (Position.y * scaleXY) + flightAxis * (Position.z * scaleZ);
    worldNormal = normalize(rSide * Normal.x + rUp * Normal.y + flightAxis * Normal.z);
    gl_Position = ProjMat * (ModelViewMat * vec4(worldPos, 1.0));
}
