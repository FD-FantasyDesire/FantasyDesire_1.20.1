#version 150
#moj_import <fantasydesire:fd_smartpistol_common.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraPosition;
uniform vec3 Origin;
uniform float BodyYaw;
uniform float HeightScale;
uniform int SubMode;       // 0=全息HUD, 1=三维制退枪口焰, 2=贴臂供能总线, 3=赛博全息协议脉冲扫描场, 4=节肢平面电磁吸附接触环
uniform int VertsPerCopy;  // muzzle=186, beam=12, anchor_pad=6
uniform float TimeSeconds;
uniform float DeployProgress;
uniform float OverclockHeat;
uniform float SurgeProgress;
uniform int SurgeMode;       // 0=部署展翼波, 1=过载猩红爆环, 2=解除向心收束
uniform float FirstPersonMask;
uniform vec4 SlotModes;
uniform vec4 SlotAmmo;
uniform vec4 SlotMuzzle;
uniform vec4 SlotMorph;
uniform vec3 GunDir0;
uniform vec3 GunDir1;
uniform vec3 GunDir2;
uniform vec3 GunDir3;
uniform vec4 LimbFoot0;
uniform vec4 LimbFoot1;
uniform vec4 LimbFoot2;
uniform vec4 LimbFoot3;
uniform vec4 LimbFoot4;
uniform vec4 LimbFoot5;
uniform vec3 LimbNorm0;
uniform vec3 LimbNorm1;
uniform vec3 LimbNorm2;
uniform vec3 LimbNorm3;
uniform vec3 LimbNorm4;
uniform vec3 LimbNorm5;

out vec2 vUV;
out vec4 vColor;
flat out int vSubMode;
flat out int vSlot;
flat out float vAge;
flat out float vGain;

void collapseVertex() {
    vUV = vec2(0.0);
    vColor = vec4(0.0);
    vSubMode = SubMode;
    vSlot = 0;
    vAge = 0.0;
    vGain = 0.0;
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}

vec3 fetchGunDir(int slot) {
    if (slot == 0) return GunDir0;
    if (slot == 1) return GunDir1;
    if (slot == 2) return GunDir2;
    return GunDir3;
}

vec4 fetchLimbFoot(int idx) {
    if (idx == 0) return LimbFoot0;
    if (idx == 1) return LimbFoot1;
    if (idx == 2) return LimbFoot2;
    if (idx == 3) return LimbFoot3;
    if (idx == 4) return LimbFoot4;
    return LimbFoot5;
}

vec3 fetchLimbNorm(int idx) {
    if (idx == 0) return LimbNorm0;
    if (idx == 1) return LimbNorm1;
    if (idx == 2) return LimbNorm2;
    if (idx == 3) return LimbNorm3;
    if (idx == 4) return LimbNorm4;
    return LimbNorm5;
}

void main() {
    vUV = UV0;
    vColor = Color;
    vSubMode = SubMode;
    vSlot = 0;
    vAge = 0.0;
    vGain = 1.0;

    float dH = (max(0.4, HeightScale) - 1.0) * 1.80;

    // =========================================================================
    // SubMode 0: 战术全息 HUD（第一人称保留四枪侧 HUD，仅隐藏贴后脑正中的背核圆盘）
    // =========================================================================
    if (SubMode == 0) {
        if (DeployProgress <= 0.15) {
            collapseVertex();
            return;
        }
        bool isCoreHud = Color.r < 0.25;
        if (FirstPersonMask > 0.5 && isCoreHud) {
            collapseVertex();
            return;
        }

        vec3 p = Position;
        int slot = -1;
        float appear = 1.0;

        if (isCoreHud) {
            slot = -1;
            p.y += dH * 0.75;
            appear = smoothstep(0.18, 0.52, DeployProgress);
            vec3 ctr = vec3(0.0, 1.25 + dH * 0.75, p.z);
            vec3 rel = p - ctr;
            float spinDir = Color.g > 0.5 ? -1.0 : 1.0;
            float spinSpeed = (0.45 + OverclockHeat * 1.35) * spinDir;
            rel = spRotZ(rel, TimeSeconds * spinSpeed);
            float sc = mix(0.25, 1.0, spElasticDeploy(appear)) * (1.0 + OverclockHeat * 0.14);
            p = ctr + rel * sc;
        } else {
            float scode = Color.b;
            slot = scode < 0.18 ? 0 : (scode < 0.50 ? 1 : (scode < 0.82 ? 2 : 3));
            appear = smoothstep(slot < 2 ? 0.52 : 0.64, slot < 2 ? 0.88 : 0.98, DeployProgress);
            if (appear <= 0.01) {
                collapseVertex();
                return;
            }
            p.y += (slot < 2 ? dH * 0.75 : dH);
            p.y += sin(TimeSeconds * (slot < 2 ? 2.4 : 3.0) + float(slot) * 1.6) * 0.010;
            // 与 bake_assets.py 中靠内侧座舱沉浸 HUD 坐标严格对齐
            vec3 hudCtr = (slot == 0) ? vec3(0.60, 1.40 + dH * 0.75, 0.22)
                        : (slot == 1) ? vec3(-0.60, 1.40 + dH * 0.75, 0.22)
                        : (slot == 2) ? vec3(0.42, 2.02 + dH, 0.18)
                        : vec3(-0.42, 2.02 + dH, 0.18);
            float lockScale = mix(1.38, 1.0, smoothstep(0.0, 1.0, appear));
            p = hudCtr + (p - hudCtr) * lockScale;
        }

        vSlot = slot;
        vec3 worldPos = Origin + spBodyToWorld(p, BodyYaw);
        float fpFade = FirstPersonMask > 0.5
            ? smoothstep(0.32, 0.58, length(worldPos - CameraPosition)) * 0.82
            : 1.0;
        vGain = appear * fpFade;
        gl_Position = ProjMat * ModelViewMat * vec4(worldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 1: 三维制退器枪口爆焰 + 马赫推进环（copies = 4，保持原版造型）
    // =========================================================================
    if (SubMode == 1) {
        int vpc = max(VertsPerCopy, 1);
        int slot = clamp(gl_VertexID / vpc, 0, 3);
        float age = (slot == 0) ? SlotMuzzle.x : (slot == 1 ? SlotMuzzle.y : (slot == 2 ? SlotMuzzle.z : SlotMuzzle.w));
        if (age <= 0.001 || age >= 0.999) {
            collapseVertex();
            return;
        }
        vSlot = slot;
        vAge = age;

        vec3 anchorLocal = spSlotAnchorLocal(slot, HeightScale);
        float side = (slot == 0 || slot == 2) ? 1.0 : -1.0;
        if (slot < 2) {
            float morph = slot == 0 ? SlotMorph.x : SlotMorph.y;
            anchorLocal.x += side * sin(clamp(morph, 0.0, 1.0) * SP_PI) * 0.095;
            anchorLocal.y += sin(TimeSeconds * 2.4 + float(slot) * 1.6) * 0.012;
        } else {
            anchorLocal.y += sin(TimeSeconds * 3.0 + float(slot) * 2.1) * 0.010;
        }
        vec3 anchorWorld = Origin + spBodyToWorld(anchorLocal, BodyYaw);

        vec3 right, up, fwd;
        spBuildBasis(fetchGunDir(slot), right, up, fwd);

        vec3 muzzlePos = anchorWorld + fwd * 0.58 + up * 0.015;
        vec3 localP = Position;
        float part = Color.r;
        float scaleBase = slot < 2 ? 1.08 : (0.78 + OverclockHeat * 0.28);

        if (part < 0.25) {
            float lenMul = mix(0.45, 1.32, smoothstep(0.0, 0.26, age)) * mix(1.0, 0.72, smoothstep(0.55, 1.0, age));
            float widMul = mix(1.18, 0.18, smoothstep(0.18, 1.0, age));
            localP.xy *= widMul * scaleBase;
            localP.z *= lenMul * scaleBase;
        } else if (part < 0.75) {
            float ventScale = mix(0.35, 1.25, smoothstep(0.0, 0.22, age)) * (1.0 - smoothstep(0.45, 0.95, age) * 0.45);
            localP *= ventScale * scaleBase;
        } else {
            float ringExpand = mix(0.60, 2.35, pow(age, 0.65));
            localP.xy *= ringExpand * scaleBase;
            localP.z = (localP.z + age * 0.42) * scaleBase;
        }

        float roll = fract(sin(float(slot) * 17.3 + floor(TimeSeconds * 16.0) * 3.1) * 43758.5) * 0.45;
        localP = spRotZ(localP, roll);

        vec3 worldPos = muzzlePos + right * localP.x + up * localP.y + fwd * localP.z;
        vGain = (1.0 - smoothstep(0.25, 1.0, age));
        gl_Position = ProjMat * ModelViewMat * vec4(worldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 2: 4 条贴臂供能总线（copies = 4；不画冗余激光弹道，弹道交由实体射弹表现）
    // =========================================================================
    if (SubMode == 2) {
        if (DeployProgress <= 0.65) {
            collapseVertex();
            return;
        }
        int vpc = max(VertsPerCopy, 1);
        int idx = clamp(gl_VertexID / vpc, 0, 3);
        vSlot = idx;
        float side = (idx == 0 || idx == 2) ? 1.0 : -1.0;
        vec3 startLocal = (idx < 2)
            ? vec3(side * 0.605, 1.13 + dH * 0.75, -0.395)
            : vec3(side * 0.515, 1.79 + dH * 0.88, -0.345);
        vec3 endLocal = (idx < 2)
            ? vec3(side * 0.850, 1.28 + dH * 0.75, -0.245)
            : vec3(side * 0.650, 2.02 + dH, -0.220);
        vec3 pStart = Origin + spBodyToWorld(startLocal, BodyYaw);
        vec3 pEnd   = Origin + spBodyToWorld(endLocal, BodyYaw);

        vec3 diff = pEnd - pStart;
        float len = length(diff);
        if (len < 1e-4) { collapseVertex(); return; }
        vec3 right, up, fwd;
        spBuildBasis(diff, right, up, fwd);

        float pulseM = (idx == 0) ? SlotMuzzle.x : (idx == 1 ? SlotMuzzle.y : (idx == 2 ? SlotMuzzle.z : SlotMuzzle.w));
        float activePulse = (pulseM > 0.001 && pulseM < 0.999) ? (1.0 - pulseM) : 0.0;
        float morphPulse = (idx < 2) ? sin(clamp(idx == 0 ? SlotMorph.x : SlotMorph.y, 0.0, 1.0) * SP_PI) : 0.0;
        float camDist = length(CameraPosition - pStart);
        float radius = 0.015 + clamp(camDist * 0.001, 0.0, 0.008) + 0.019 * max(activePulse, morphPulse) + (idx >= 2 ? OverclockHeat * 0.011 : 0.0);

        vec3 worldPos = pStart + fwd * (Position.z * len) + (right * Position.x + up * Position.y) * radius;
        float fpSafe = FirstPersonMask > 0.5 ? smoothstep(0.26, 0.48, length(worldPos - CameraPosition)) : 1.0;
        vAge = max(activePulse, morphPulse);
        vGain = smoothstep(0.65, 0.92, DeployProgress) * (0.34 + 0.92 * max(activePulse, morphPulse) + (idx >= 2 ? OverclockHeat * 0.58 : 0.0)) * fpSafe;
        gl_Position = ProjMat * ModelViewMat * vec4(worldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 3: 精密赛博战术全息脉冲扫描场（展开青绿 / 过载猩红电弧 / 解除收束）
    // 第一人称下自动隐藏立面背核环与放射光针，仅保留脚底地面扩散波，100% 保护中央准星！
    // =========================================================================
    if (SubMode == 3) {
        if (SurgeProgress <= 0.001 || SurgeProgress >= 0.999) {
            collapseVertex();
            return;
        }

        float s = clamp(SurgeProgress, 0.0, 1.0);
        float part = Color.r;

        // 第一人称近裁面与视野安全防护：隐藏立面冲环与放射光针，避免近距穿模糊脸！
        if (FirstPersonMask > 0.5 && part >= 0.25) {
            collapseVertex();
            return;
        }

        vec3 p = Position;

        if (SurgeMode == 2) {
            float contract = mix(1.52, 0.10, pow(s, 0.70));
            if (part < 0.25) {
                p.xz *= contract;
                p = spRotY(p, -s * 0.90);
                p.y += 0.04;
            } else {
                p *= contract * 0.88;
                p = spRotZ(p, -s * 1.10);
                p.y += 1.25 + dH * 0.75;
                p.z -= 0.34;
            }
        } else {
            float pinch = (SurgeMode == 0) ? mix(0.46, 0.34, smoothstep(0.0, 0.14, s)) : 0.38;
            float burst = smoothstep(SurgeMode == 0 ? 0.14 : 0.0, 1.0, s);
            float maxRadGround = SurgeMode == 1 ? 2.38 : 1.98;
            float maxRadBack   = SurgeMode == 1 ? 2.02 : 1.68;
            float radGround = mix(pinch, maxRadGround, pow(burst, 0.54));
            float radBack   = mix(pinch * 0.92, maxRadBack, pow(burst, 0.56));

            if (part < 0.25) {
                // 地面水平精密全息扫描波盘（缓慢微旋增加战术仪器动态）
                p.xz *= radGround;
                p = spRotY(p, burst * (SurgeMode == 1 ? -0.32 : 0.24));
                p.y += 0.035;
            } else if (part < 0.75) {
                // 竖直背核高精度全息脉冲环（紧凑通透不遮挡主体）
                p.xy *= radBack;
                p = spRotZ(p, burst * (SurgeMode == 1 ? -0.28 : 0.22));
                p.z -= 0.36 + burst * 0.18;
                p.y += 1.25 + dH * 0.75;
            } else {
                // 12 枚纤细锐利立体全息游标光针：随脉冲波前精准外射
                float pinRad = mix(0.32, maxRadBack * 1.06, pow(burst, 0.60));
                p.xy *= pinRad;
                p = spRotZ(p, burst * (SurgeMode == 1 ? 0.16 : -0.14));
                p.z -= 0.37 + burst * 0.12;
                p.y += 1.25 + dH * 0.75;
            }
        }

        vSlot = SurgeMode;
        vAge = s;
        vec3 worldPos = Origin + spBodyToWorld(p, BodyYaw);
        float fpScale = FirstPersonMask > 0.5
            ? 0.62 * smoothstep(0.42, 0.88, length(worldPos - CameraPosition))
            : 1.0;
        vGain = ((SurgeMode == 2)
            ? smoothstep(0.0, 0.16, s) * (1.0 - smoothstep(0.66, 1.0, s))
            : smoothstep(0.0, 0.10, s) * (1.0 - smoothstep(0.42, 1.0, s))) * fpScale;
        gl_Position = ProjMat * ModelViewMat * vec4(worldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 4: 6 枚全后置动力节肢平面电磁吸附接触环（copies = 6，紧贴地面/墙面/柱面法线！）
    // 配合距离自适应法线微抬升 + Java 端 PolygonOffset，100% 根除中远距斜视角 Z-fighting！
    // =========================================================================
    int vpc = max(VertsPerCopy, 1);
    int idx = clamp(gl_VertexID / vpc, 0, 5);
    vec4 footData = fetchLimbFoot(idx);
    float dStart = idx < 2 ? 0.14 : (idx < 4 ? 0.22 : 0.30);
    float dEnd   = idx < 2 ? 0.64 : (idx < 4 ? 0.74 : 0.82);
    float localDeploy = smoothstep(dStart, dEnd, DeployProgress);
    float anchorStrength = clamp(footData.w, 0.0, 1.0) * smoothstep(0.75, 1.0, localDeploy);

    if (anchorStrength <= 0.02) {
        collapseVertex();
        return;
    }

    vec3 surfN = spSafeNormalize(fetchLimbNorm(idx), vec3(0.0, 1.0, 0.0));
    vec3 hipW = Origin + spBodyToWorld(spLimbHipLocal(idx, HeightScale), BodyYaw);
    vec3 refFwd = spSafeNormalize(footData.xyz - hipW, vec3(0.0, 0.0, 1.0));
    vec3 sRight, sUp, sFwd;
    spBuildSurfaceBasis(surfN, refFwd, sRight, sUp, sFwd);

    // 缓慢战术旋转 + 过载微扩张 + 相机距离自适应法线防 Z-fighting 抬升
    float spin = TimeSeconds * (0.9 + OverclockHeat * 2.2) * ((idx % 2 == 0) ? 1.0 : -1.0);
    float sc = mix(0.65, 1.0 + OverclockHeat * 0.22, anchorStrength);
    vec3 lp = spRotY(Position * vec3(sc, 1.0, sc), spin);
    float camDist = length(footData.xyz - CameraPosition);
    float distBias = clamp(camDist * 0.0018, 0.0, 0.045);

    vec3 worldPos = footData.xyz + surfN * distBias + sRight * lp.x + sUp * lp.y + sFwd * lp.z;
    vSlot = idx;
    vAge = anchorStrength;
    vGain = anchorStrength;
    gl_Position = ProjMat * ModelViewMat * vec4(worldPos, 1.0);
}
