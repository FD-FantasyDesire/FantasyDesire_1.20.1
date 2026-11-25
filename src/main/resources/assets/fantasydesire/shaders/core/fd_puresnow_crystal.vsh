#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Age;
uniform float Time;
uniform float ShutterClose;
uniform float Focus;
uniform float PrismScale;
uniform float OrbitSim;
uniform float Seed;
uniform int VertsPerCopy;
uniform vec3 OrbitCenter;
uniform vec4 NexusPoint;
uniform vec3 Source0, Source1, Source2, Source3, Source4, Source5, Source6;
uniform vec3 Normal0, Normal1, Normal2, Normal3, Normal4, Normal5, Normal6;
uniform vec4 Target0, Target1, Target2, Target3, Target4, Target5, Target6;

out vec2 vUV;
out vec4 vColor;
out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec3 vLocalPos;
flat out int vSlot;
flat out float vSlitFlash;

vec3 uploadedSource(int i) {
    if (i == 0) return Source0; if (i == 1) return Source1; if (i == 2) return Source2;
    if (i == 3) return Source3; if (i == 4) return Source4; if (i == 5) return Source5;
    return Source6;
}

vec3 uploadedNormal(int i) {
    if (i == 0) return Normal0; if (i == 1) return Normal1; if (i == 2) return Normal2;
    if (i == 3) return Normal3; if (i == 4) return Normal4; if (i == 5) return Normal5;
    return Normal6;
}

vec4 uploadedTarget(int i) {
    if (i == 0) return Target0; if (i == 1) return Target1; if (i == 2) return Target2;
    if (i == 3) return Target3; if (i == 4) return Target4; if (i == 5) return Target5;
    return Target6;
}

void main() {
    int copyId = gl_VertexID / max(VertsPerCopy, 1);
    vUV = UV0;
    vColor = Color;
    vLocalPos = Position;
    vSlot = copyId;

    if (copyId >= 7 || Age <= 0.0 || ShutterClose >= 0.998) {
        vSlitFlash = 0.0;
        vWorldPos = OrbitCenter;
        vWorldNormal = vec3(0.0, 1.0, 0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    // 光学狭缝显形与折叠：入场从纤细白光狭缝张开，退场折叠回垂直光缝熄灭
    float slotDelay = float(copyId) * 0.038;
    float openT = smoothstep(slotDelay, slotDelay + 0.28, Age);
    if (openT <= 0.001) {
        vSlitFlash = 0.0;
        vWorldPos = OrbitCenter;
        vWorldNormal = vec3(0.0, 1.0, 0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }
    float openEase = 1.0 - pow(1.0 - openT, 3.0);
    float closeSlot = clamp((ShutterClose - float(copyId) * 0.025) / 0.80, 0.0, 1.0);
    if (closeSlot >= 0.998) {
        vSlitFlash = 0.0;
        vWorldPos = OrbitCenter;
        vWorldNormal = vec3(0.0, 1.0, 0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }
    float closeKeep = 1.0 - smoothstep(0.0, 1.0, closeSlot);
    vSlitFlash = exp(-openT * 4.5) * 0.85 + smoothstep(0.45, 0.92, closeSlot) * 1.35;

    vec3 orbNorm = OrbitSim > 0.5
        ? puresnowSimNormal(copyId, Time, Seed)
        : normalize(length(uploadedNormal(copyId)) < 0.001 ? vec3(0.0, 1.0, 0.0) : uploadedNormal(copyId));
    vec3 centerPos = OrbitSim > 0.5
        ? (OrbitCenter + orbNorm * PS_ORBIT_RADIUS)
        : uploadedSource(copyId);

    // 保持三棱柱优雅直立并向锁定方向轻微俯仰准直（最大倾角 ~25°，避免倒伏横躺显得杂乱！）
    vec4 tgt = uploadedTarget(copyId);
    vec3 aimPoint = mix(tgt.xyz, NexusPoint.xyz, clamp(Focus * NexusPoint.w, 0.0, 1.0));
    vec3 toAim = aimPoint - centerPos;
    vec3 aimHoriz = length(toAim.xz) > 0.05 ? normalize(vec3(toAim.x, 0.0, toAim.z)) : normalize(vec3(orbNorm.x, 0.0, orbNorm.z + 1e-4));
    vec3 standAxis = normalize(vec3(0.0, 1.0, 0.0) + orbNorm * 0.22);
    vec3 aimedAxis = normalize(vec3(0.0, 0.90, 0.0) - aimHoriz * 0.36);
    vec3 prismAxis = normalize(mix(standAxis, aimedAxis, clamp(tgt.w, 0.0, 1.0) * closeKeep * 0.75));

    vec3 side, up;
    puresnowBasis(prismAxis, side, up);

    // 棱镜缓慢绕自身长轴自旋，外层准直子午环反向轻旋
    bool isOuterGimbal = Color.a < 0.35;
    float baseFaceYaw = atan(aimHoriz.z, aimHoriz.x);
    float spin = isOuterGimbal
        ? (-Time * 1.75 - float(copyId) * 0.9)
        : (baseFaceYaw + Time * 0.55 + float(copyId) * 0.45);
    float cs = cos(spin), sn = sin(spin);
    vec3 rSide = side * cs + up * sn;
    vec3 rUp   = -side * sn + up * cs;

    float baseSc = clamp(PrismScale, 0.35, 3.0) * 0.76;
    float scaleXZ = baseSc * mix(0.025, 1.0, openEase) * mix(0.02, 1.0, closeKeep);
    float scaleY  = baseSc * mix(1.38, 1.0, openEase) * mix(1.40, 1.0, closeKeep);

    vWorldPos = centerPos + rSide * (Position.x * scaleXZ) + prismAxis * (Position.y * scaleY) + rUp * (Position.z * scaleXZ);
    vWorldNormal = normalize(rSide * Normal.x + prismAxis * Normal.y + rUp * Normal.z);
    gl_Position = ProjMat * (ModelViewMat * vec4(vWorldPos, 1.0));
}
