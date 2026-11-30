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
uniform int SubMode;          // 0 = exo_chassis 背甲与四枪支架, 1 = phantom_gun 四枪本体, 2 = exo_limb 4 条可吸附动力节肢
uniform int VertsPerGun;      // 6870
uniform int VertsPerLimb;     // 1980
uniform float TimeSeconds;
uniform float DeployProgress; // 0..1 机械展开进度
uniform float DissolveProgress;
uniform float OverclockHeat;  // 0..1 过载加压热炽度
uniform float FirstPersonMask;
uniform vec4 SlotModes;       // x=slot0(0=A,1=B), y=slot1(0=A,1=B)
uniform vec4 SlotAmmo;        // 0..1 归一化弹药
uniform vec4 SlotRecoil;      // 0..1 后坐力瞬时脉冲
uniform vec4 SlotMorph;       // x,y=合击换形进度(0..1), z,w=合击装填进度(0..1)
uniform vec3 GunDir0;
uniform vec3 GunDir1;
uniform vec3 GunDir2;
uniform vec3 GunDir3;
uniform vec4 LimbFoot0;       // xyz=吸附/目标足端相对坐标, w=吸附锁紧度 (0空中 / 1平面吸附)
uniform vec4 LimbFoot1;
uniform vec4 LimbFoot2;
uniform vec4 LimbFoot3;
uniform vec4 LimbFoot4;
uniform vec4 LimbFoot5;
uniform vec3 LimbNorm0;       // 吸附平面外法线
uniform vec3 LimbNorm1;
uniform vec3 LimbNorm2;
uniform vec3 LimbNorm3;
uniform vec3 LimbNorm4;
uniform vec3 LimbNorm5;

out vec2 vUV;
out vec4 vColor;
out vec3 vWorldPos;
out vec3 vWorldNormal;
flat out int vSubMode;
flat out int vSlot;
flat out float vLocalDeploy;
flat out float vHideMask;
flat out float vAnchorState;

void collapseVertex() {
    vUV = vec2(0.0);
    vColor = vec4(0.0);
    vWorldPos = Origin;
    vWorldNormal = vec3(0.0, 1.0, 0.0);
    vSubMode = SubMode;
    vSlot = 0;
    vLocalDeploy = 0.0;
    vHideMask = 1.0;
    vAnchorState = 0.0;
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
    vHideMask = 0.0;
    vAnchorState = 0.0;

    if (DissolveProgress <= 0.005 || DeployProgress <= 0.001) {
        collapseVertex();
        return;
    }

    float dH = (max(0.4, HeightScale) - 1.0) * 1.80;

    // =========================================================================
    // SubMode 0: 写深度实心外骨骼支架（背甲动力脊柱 + 球窝基座 + 双协同臂 + 双哨兵架）
    // 第一人称下保留全部四枪支架显示，仅隐藏可能贴在眼眶正后极近处的脊柱上顶块防穿模！
    // =========================================================================
    if (SubMode == 0) {
        float modId = Color.r;
        float along = Color.g;
        float kinW = Color.a;

        vec3 p = Position;
        vec3 n = Normal;

        // 身高/潜行精确对齐
        if (modId >= 0.68) {
            p.y += mix(dH * 0.75, dH, smoothstep(0.0, 0.90, along));
        } else {
            p.y += dH * 0.75;
        }

        float localDeploy = 1.0;
        int slot = -1;

        if (modId < 0.35) {
            // 第一人称下整块隐藏背部脊柱与球窝基座，杜绝单顶点 collapse 扯裂三角与贴眼穿模；
            // 完整保留左右协同机械臂、头顶双哨兵高置炮架、四枪与 6 条动力节肢可见！
            if (FirstPersonMask > 0.5) {
                collapseVertex();
                return;
            }
            // 背部主脊柱、反应核与六组动力节肢球窝基座：率先锁紧就位 (0.00..0.34)
            localDeploy = spElasticDeploy(smoothstep(0.0, 0.34, DeployProgress));
            vec3 pivot = vec3(0.0, 1.24 + dH * 0.75, -0.26);
            p = pivot + (p - pivot) * mix(0.65, 1.0, localDeploy);
            p.z += (1.0 - localDeploy) * 0.08;
        } else if (modId < 0.68) {
            // 左右双段协同机械臂 (0.22..0.76 先于哨兵展开)
            slot = modId < 0.50 ? 0 : 1;
            float side = slot == 0 ? 1.0 : -1.0;
            localDeploy = spElasticDeploy(smoothstep(0.22, 0.76, DeployProgress));
            vec3 pivot = vec3(side * 0.205, 1.21 + dH * 0.75, -0.280);
            vec3 rel = p - pivot;

            float fold = 1.0 - localDeploy;
            rel.x *= mix(1.0, 0.32, fold * kinW);
            rel.z -= fold * 0.14 * kinW;
            rel.y -= fold * 0.12 * kinW;

            float breath = sin(TimeSeconds * 2.4 + float(slot) * 1.6) * 0.012 * kinW;
            rel.y += breath;

            float recoil = slot == 0 ? SlotRecoil.x : SlotRecoil.y;
            float morph = slot == 0 ? SlotMorph.x : SlotMorph.y;
            float morphOpen = sin(clamp(morph, 0.0, 1.0) * SP_PI) * 0.095;
            rel.z -= recoil * 0.055 * kinW;
            rel.x += side * morphOpen * kinW;

            p = pivot + rel;
        } else {
            // 头顶双哨兵高置炮架 (0.36..0.92 错峰延后升起)
            slot = modId < 0.86 ? 2 : 3;
            float side = slot == 2 ? 1.0 : -1.0;
            localDeploy = spElasticDeploy(smoothstep(0.36, 0.92, DeployProgress));
            vec3 pivot = vec3(side * 0.210, 1.48 + dH * 0.75, -0.272);
            vec3 rel = p - pivot;

            float fold = 1.0 - localDeploy;
            rel.y *= mix(1.0, 0.22, fold * kinW);
            rel.x *= mix(1.0, 0.42, fold * kinW);
            rel.z -= fold * 0.12 * kinW;

            float breath = sin(TimeSeconds * 3.0 + float(slot) * 2.1) * 0.010 * kinW;
            float recoil = slot == 2 ? SlotRecoil.z : SlotRecoil.w;
            rel.y += breath - recoil * 0.022 * kinW;
            rel.z -= recoil * 0.028 * kinW;

            p = pivot + rel;
        }

        vec3 worldRel = spBodyToWorld(p, BodyYaw);
        vWorldPos = Origin + worldRel;

        vSlot = slot;
        vLocalDeploy = localDeploy;
        vWorldNormal = spSafeNormalize(spBodyToWorld(n, BodyYaw), vec3(0.0, 1.0, 0.0));
        gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 1: 四把高精度实体 SmartPistol（copies = 4，第一人称完整保留可见！）
    // =========================================================================
    if (SubMode == 1) {
        int vpg = max(VertsPerGun, 1);
        int slot = clamp(gl_VertexID / vpg, 0, 3);
        vSlot = slot;

        float deployStart = slot < 2 ? 0.34 : 0.48;
        float deployEnd   = slot < 2 ? 0.84 : 0.98;
        float localDeploy = spElasticDeploy(smoothstep(deployStart, deployEnd, DeployProgress));
        vLocalDeploy = localDeploy;

        if (localDeploy <= 0.01) {
            collapseVertex();
            return;
        }

        vec3 anchorLocal = spSlotAnchorLocal(slot, HeightScale);
        float side = (slot == 0 || slot == 2) ? 1.0 : -1.0;

        float fold = 1.0 - localDeploy;
        if (slot < 2) {
            anchorLocal.x = mix(anchorLocal.x, side * 0.42, fold);
            anchorLocal.z -= fold * 0.14;
            float morph = slot == 0 ? SlotMorph.x : SlotMorph.y;
            anchorLocal.x += side * sin(clamp(morph, 0.0, 1.0) * SP_PI) * 0.095;
            anchorLocal.y += sin(TimeSeconds * 2.4 + float(slot) * 1.6) * 0.012;
        } else {
            anchorLocal.y = mix(anchorLocal.y, 1.62 + dH * 0.75, fold);
            anchorLocal.x = mix(anchorLocal.x, side * 0.38, fold);
            anchorLocal.y += sin(TimeSeconds * 3.0 + float(slot) * 2.1) * 0.010;
        }

        vec3 anchorWorld = Origin + spBodyToWorld(anchorLocal, BodyYaw);

        float recoil = (slot == 0) ? SlotRecoil.x : (slot == 1 ? SlotRecoil.y : (slot == 2 ? SlotRecoil.z : SlotRecoil.w));
        float ammo   = (slot == 0) ? SlotAmmo.x   : (slot == 1 ? SlotAmmo.y   : (slot == 2 ? SlotAmmo.z   : SlotAmmo.w));
        float morph  = (slot == 0) ? SlotMorph.x  : (slot == 1 ? SlotMorph.y  : 0.0);
        float reload = (slot == 0) ? SlotMorph.z  : (slot == 1 ? SlotMorph.w  : 0.0);

        vec3 gPos = Position;
        vec3 gNorm = Normal;

        // SA 连携 360° 极性翻转
        if (morph > 0.001 && morph < 0.999) {
            float spinEase = smoothstep(0.0, 1.0, morph);
            float rollAngle = side * spinEase * 2.0 * SP_PI;
            gPos = spRotZ(gPos, rollAngle);
            gNorm = spRotZ(gNorm, rollAngle);
        }

        // 物理后坐力上跳 & 装填/空匣低垂
        float kickPitch = -recoil * (slot < 2 ? 0.115 : 0.085);
        float droopPitch = 0.0;
        if (slot < 2 && reload > 0.001) {
            droopPitch = 0.27 * sin(clamp(reload, 0.0, 1.0) * SP_PI);
        } else if (slot >= 2 && ammo <= 0.001) {
            droopPitch = 0.42;
        }

        float totalPitch = kickPitch + droopPitch;
        gPos = spRotX(gPos, totalPitch);
        gNorm = spRotX(gNorm, totalPitch);
        gPos.z -= recoil * (slot < 2 ? 0.115 : 0.065);

        vec3 right, up, fwd;
        spBuildBasis(fetchGunDir(slot), right, up, fwd);

        vec3 worldOffset = right * gPos.x + up * gPos.y + fwd * gPos.z;
        vec3 worldN = spSafeNormalize(right * gNorm.x + up * gNorm.y + fwd * gNorm.z, vec3(0.0, 1.0, 0.0));

        vWorldPos = anchorWorld + worldOffset;
        vWorldNormal = worldN;
        gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 2: 6 条全后置压低姿态多关节动力节肢（copies = 6，GPU 解析 2-Bone IK！）
    //   0/1=左右外侧低姿对, 2/3=左右中侧支撑对, 4/5=左右后尾斜撑对
    // =========================================================================
    int vpl = max(VertsPerLimb, 1);
    int idx = clamp(gl_VertexID / vpl, 0, 5);
    vSlot = idx;

    // 错峰三段扇形展开：外低对 (0.14..0.64) -> 中对 (0.22..0.74) -> 后尾对 (0.30..0.82)
    float dStart = idx < 2 ? 0.14 : (idx < 4 ? 0.22 : 0.30);
    float dEnd   = idx < 2 ? 0.64 : (idx < 4 ? 0.74 : 0.82);
    float localDeploy = spElasticDeploy(smoothstep(dStart, dEnd, DeployProgress));
    vLocalDeploy = localDeploy;

    if (localDeploy <= 0.01) {
        collapseVertex();
        return;
    }

    vec3 hipW = Origin + spBodyToWorld(spLimbHipLocal(idx, HeightScale), BodyYaw);
    vec3 foldedFootW = Origin + spBodyToWorld(spLimbFoldedFootLocal(idx, HeightScale), BodyYaw);
    vec4 footData = fetchLimbFoot(idx);
    vec3 targetFootW = mix(foldedFootW, footData.xyz, clamp(localDeploy, 0.0, 1.0));
    float anchored = clamp(footData.w, 0.0, 1.0) * smoothstep(0.65, 0.98, localDeploy);
    vAnchorState = anchored;

    // 压低姿态极向量（全后置三层紧凑阶梯后掠，绝不冲天高耸、绝不遮挡前视或四枪！）
    float side = (idx == 0 || idx == 2 || idx == 4) ? 1.0 : -1.0;
    vec3 poleLocal = (idx < 2)
        ? vec3(side * 0.95, 0.34 + OverclockHeat * 0.10, -0.22)
        : (idx < 4)
            ? vec3(side * 0.88, 0.54 + OverclockHeat * 0.12, -0.48)
            : vec3(side * 0.62, 0.62 + OverclockHeat * 0.14, -0.78);
    vec3 poleW = spSafeNormalize(spBodyToWorld(poleLocal, BodyYaw), vec3(0.0, 1.0, 0.0));

    // 稍改短刚体长度压低重心（总伸展 2.20 / 2.54 / 2.64 格：紧凑有力且站立不按 Shift 100% 稳吸地面与近墙！）
    float L1 = idx < 2 ? 0.96 : (idx < 4 ? 1.12 : 1.16);
    float L2 = idx < 2 ? 1.24 : (idx < 4 ? 1.42 : 1.48);
    vec3 kneeW, clampedFootW, bendDir;
    spSolveLimbIK(hipW, targetFootW, poleW, L1, L2, kneeW, clampedFootW, bendDir);

    if (OverclockHeat > 0.01) {
        float vib = sin(TimeSeconds * 34.0 + float(idx) * 1.9) * 0.012 * OverclockHeat;
        kneeW += bendDir * (0.045 * OverclockHeat + vib);
    }

    float seg = Color.r; // 0.15=股节 Femur, 0.55=胫节 Tibia, 0.90=三爪电磁吸附足
    vec3 worldPos;
    vec3 worldN;

    if (seg < 0.35) {
        // 上股节刚体基（+Z 沿 hipW -> kneeW，+Y 沿 bendDir 外拱面）
        vec3 fFwd = spSafeNormalize(kneeW - hipW, vec3(0.0, 0.0, -1.0));
        vec3 fUp = spSafeNormalize(bendDir - fFwd * dot(bendDir, fFwd), vec3(0.0, 1.0, 0.0));
        vec3 fRight = spSafeNormalize(cross(fUp, fFwd), vec3(1.0, 0.0, 0.0));
        fUp = cross(fFwd, fRight);

        float segLen = length(kneeW - hipW);
        worldPos = hipW + fRight * Position.x + fUp * Position.y + fFwd * (Position.z * segLen);
        worldN = spSafeNormalize(fRight * Normal.x + fUp * Normal.y + fFwd * Normal.z, fUp);
    } else if (seg < 0.75) {
        // 下胫节刚体基（+Z 沿 kneeW -> clampedFootW，+Y 沿 bendDir 外拱面）
        vec3 tFwd = spSafeNormalize(clampedFootW - kneeW, vec3(0.0, -1.0, 0.0));
        vec3 tUp = spSafeNormalize(bendDir - tFwd * dot(bendDir, tFwd), vec3(0.0, 1.0, 0.0));
        vec3 tRight = spSafeNormalize(cross(tUp, tFwd), vec3(1.0, 0.0, 0.0));
        tUp = cross(tFwd, tRight);

        float segLen = length(clampedFootW - kneeW);
        worldPos = kneeW + tRight * Position.x + tUp * Position.y + tFwd * (Position.z * segLen);
        worldN = spSafeNormalize(tRight * Normal.x + tUp * Normal.y + tFwd * Normal.z, tUp);
    } else {
        // 三爪电磁吸附足：吸附时 +Y 严格贴合平面外法线，空中时 +Y 沿 -tibiaFwd 警戒收拢！
        vec3 tibiaDir = spSafeNormalize(clampedFootW - kneeW, vec3(0.0, -1.0, 0.0));
        vec3 surfN = spSafeNormalize(fetchLimbNorm(idx), vec3(0.0, 1.0, 0.0));
        vec3 clawUp = spSafeNormalize(mix(-tibiaDir, surfN, anchored), vec3(0.0, 1.0, 0.0));
        vec3 cRight, cUp, cFwd;
        spBuildSurfaceBasis(clawUp, tibiaDir, cRight, cUp, cFwd);

        // 吸附时三趾略向外展紧抠平面，空中微收拢
        vec3 lp = Position;
        lp.xz *= mix(0.80, 1.08 + OverclockHeat * 0.08, anchored);

        worldPos = clampedFootW + cRight * lp.x + cUp * lp.y + cFwd * lp.z;
        worldN = spSafeNormalize(cRight * Normal.x + cUp * Normal.y + cFwd * Normal.z, cUp);
    }

    vWorldPos = worldPos;
    vWorldNormal = worldN;
    gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
}
