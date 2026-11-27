#version 150
#moj_import <fantasydesire:fd_smartpistol_common.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraPosition;
uniform vec3 Center;
uniform int SubMode;      // 0=切角聚能冲击壳, 1=双层八角战术超压波盘, 2=24枚高速金属弹片棱锥, 3=18簇受光深炭战术硝烟
uniform int VertsPerCopy; // shrapnel=36, smoke=6
uniform float Radius;
uniform float AgeSeconds;
uniform float Duration;
uniform float Seed;
uniform vec4 TintColor;

out vec2 vUV;
out vec4 vColor;
out vec3 vWorldPos;
out vec3 vWorldNormal;
flat out int vSubMode;
flat out float vProgress;
flat out float vFade;
flat out float vInstanceId;

void collapseVertex() {
    vUV = vec2(0.0);
    vColor = vec4(0.0);
    vWorldPos = Center;
    vWorldNormal = vec3(0.0, 1.0, 0.0);
    vSubMode = SubMode;
    vProgress = 0.0;
    vFade = 0.0;
    vInstanceId = 0.0;
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}

float msHash(float n) {
    return fract(sin(n * 127.1 + 311.7) * 43758.5453);
}

vec3 msFibDir(int i, int total, float seed) {
    float fi = float(i);
    float y = 1.0 - 2.0 * (fi + 0.5) / max(float(total), 1.0);
    float r = sqrt(max(0.0, 1.0 - y * y));
    float theta = fi * 2.3999632 + seed * 6.2831853;
    return vec3(cos(theta) * r, y, sin(theta) * r);
}

void main() {
    vUV = UV0;
    vColor = Color;
    vSubMode = SubMode;
    vInstanceId = 0.0;

    float safeDur = max(Duration, 0.05);
    float life = clamp(AgeSeconds / safeDur, 0.0, 1.0);
    vProgress = life;

    if (Radius <= 0.001 || AgeSeconds < 0.0 || life >= 0.995 || TintColor.a <= 0.002) {
        collapseVertex();
        return;
    }

    // 0.00..0.065 (约 1 帧): 聚能压缩顿帧！0.065..1.0: 军工定向聚能释放！
    float pinchEnd = 0.065;
    float burst = clamp((life - pinchEnd) / (1.0 - pinchEnd), 0.0, 1.0);

    // =========================================================================
    // SubMode 0: 二十面体硬朗切角双层聚能冲击壳 (0.00..0.52)
    // =========================================================================
    if (SubMode == 0) {
        if (life > 0.56) { collapseVertex(); return; }
        float part = Color.r; // 0.10 内炽热聚能芯, 0.80 外切角六角蜂窝冲击罩
        vec3 p = Position;
        vec3 n = spSafeNormalize(Normal, vec3(0.0, 1.0, 0.0));

        float sc;
        if (part < 0.40) {
            float coreT = clamp(life / 0.34, 0.0, 1.0);
            if (coreT >= 0.995) { collapseVertex(); return; }
            sc = life < pinchEnd
                ? mix(0.45, 0.16, life / pinchEnd)
                : mix(0.24, 0.92, pow(coreT, 0.45)) * (1.0 - smoothstep(0.42, 1.0, coreT));
            vFade = 1.0 - smoothstep(0.45, 1.0, coreT);
            vProgress = coreT;
        } else {
            // 外切角六角蜂窝冲击罩：紧凑为 0.68 * Radius 并在 0.02..0.40 快速胀裂，让八角超压盘破壳冲出！
            float shellT = clamp((life - 0.02) / 0.40, 0.0, 1.0);
            if (shellT <= 0.001 || shellT >= 0.995) { collapseVertex(); return; }
            sc = mix(0.18, 0.68, 1.0 - pow(1.0 - shellT, 3.2));
            p = spRotY(p, Seed * 2.1 + shellT * 0.55);
            n = spRotY(n, Seed * 2.1 + shellT * 0.55);
            vFade = smoothstep(0.0, 0.08, shellT) * (1.0 - smoothstep(0.55, 1.0, shellT));
            vProgress = shellT;
        }

        vWorldPos = Center + p * (Radius * sc);
        vWorldNormal = n;
        gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 1: 双层三维八边形切角战术超压激波盘 (0.04..0.68，与伤害半径 1:1 匹配！)
    // =========================================================================
    if (SubMode == 1) {
        float discT = clamp((life - 0.04) / 0.64, 0.0, 1.0);
        if (discT <= 0.001 || discT >= 0.995) { collapseVertex(); return; }
        vProgress = discT;

        float isSub = Color.r; // 0.0 水平主盘, 0.5 34° 斜切副盘
        float expand = mix(0.18, isSub > 0.25 ? 1.04 : 1.18, pow(discT, 0.44));
        vec3 p = Position;
        p = spRotY(p, Seed * 3.7 + discT * (isSub > 0.25 ? -0.9 : 0.65));
        p.xz *= expand;
        p.y *= mix(0.65, 1.45, discT);

        vFade = smoothstep(0.0, 0.07, discT) * (1.0 - smoothstep(0.38, 1.0, discT));
        vWorldPos = Center + p * Radius;
        vWorldNormal = vec3(0.0, 1.0, 0.0);
        gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 2: 24 枚三维高速棱锥金属弹片 + 交叉炽热离子拖尾 (copies = 24)
    // =========================================================================
    if (SubMode == 2) {
        float shT = clamp((life - 0.03) / 0.82, 0.0, 1.0);
        if (shT <= 0.001 || shT >= 0.995) { collapseVertex(); return; }
        vProgress = shT;

        int vpc = max(VertsPerCopy, 1);
        int idx = clamp(gl_VertexID / vpc, 0, 23);
        vInstanceId = float(idx);

        vec3 baseDir = msFibDir(idx, 24, Seed * 0.53);
        // 偏向水平与上半球爆射，更有战术空爆破片冲击感
        baseDir.y = baseDir.y * 0.78 + 0.18;
        baseDir = spSafeNormalize(baseDir, vec3(0.0, 1.0, 0.0));

        float spd = (0.85 + 0.65 * msHash(float(idx) * 11.7 + Seed)) * Radius * 1.45;
        float dragT = 1.0 - pow(1.0 - shT, 2.2);
        vec3 gravity = vec3(0.0, -Radius * 0.72 * shT * shT, 0.0);
        vec3 posNow = Center + baseDir * (spd * dragT) + gravity;

        // 沿瞬时运动切线对齐弹片朝向与拖尾长度
        vec3 instVel = baseDir * (spd * 2.2 * pow(1.0 - shT, 1.2)) + vec3(0.0, -Radius * 1.44 * shT, 0.0);
        vec3 right, up, fwd;
        spBuildBasis(instVel, right, up, fwd);

        float shardScale = clamp(Radius * 0.50, 0.65, 2.25) * (0.76 + 0.48 * msHash(float(idx) * 19.3 + Seed));
        vec3 lp = Position;
        if (Color.r > 0.5) {
            lp.z *= mix(1.85, 0.45, shT);
        }
        lp *= shardScale;

        vFade = smoothstep(0.0, 0.05, shT) * (1.0 - smoothstep(0.55, 1.0, shT));
        vWorldPos = posNow + right * lp.x + up * lp.y + fwd * lp.z;
        vWorldNormal = spSafeNormalize(right * Normal.x + up * Normal.y + fwd * Normal.z, up);
        gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 3: 18 簇受光深炭战术硝烟团 (copies = 18，建立强明暗对比锚点！)
    // =========================================================================
    int vpc = max(VertsPerCopy, 1);
    int idx = clamp(gl_VertexID / vpc, 0, 17);
    vInstanceId = float(idx);

    float delay = 0.06 + msHash(float(idx) * 7.3 + Seed) * 0.12;
    float smT = clamp((life - delay) / max(1.0 - delay, 0.2), 0.0, 1.0);
    if (smT <= 0.001 || smT >= 0.995) { collapseVertex(); return; }
    vProgress = smT;

    vec3 dir = msFibDir(idx, 18, Seed * 0.71);
    dir.y = dir.y * 0.68 + 0.22;
    dir = spSafeNormalize(dir, vec3(0.0, 1.0, 0.0));

    float rnd = 0.75 + 0.55 * msHash(float(idx) * 13.9 + Seed);
    float dist = Radius * (0.15 + 0.68 * rnd * (1.0 - pow(1.0 - smT, 2.5)));
    float rise = Radius * 0.28 * smT * smT;
    vec3 puffCenter = Center + dir * dist + vec3(0.0, rise, 0.0);
    float puffSize = Radius * (0.36 + 0.44 * pow(smT, 0.55)) * rnd;

    vec3 toCam = spSafeNormalize(CameraPosition - puffCenter, vec3(0.0, 0.0, 1.0));
    vec3 camR, camU, camF;
    spBuildBasis(toCam, camR, camU, camF);
    float spin = msHash(float(idx) * 29.1 + Seed) * 6.2831853 + smT * (idx % 2 == 0 ? 0.9 : -0.9);
    vec2 rp = vec2(
        Position.x * cos(spin) - Position.y * sin(spin),
        Position.x * sin(spin) + Position.y * cos(spin)
    ) * puffSize;

    vFade = smoothstep(0.0, 0.10, smT) * (1.0 - smoothstep(0.65, 1.0, smT));
    vWorldPos = puffCenter + camR * rp.x + camU * rp.y;
    vWorldNormal = dir;
    gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
}
