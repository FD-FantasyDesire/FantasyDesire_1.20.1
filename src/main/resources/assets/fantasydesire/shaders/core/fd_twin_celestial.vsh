#version 150
#moj_import <fantasydesire:fd_twin_celestial_common.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraPosition;
uniform vec3 CenterPoint;
uniform vec3 DuelAxis;
uniform int SubMode; // 0=astrolabe, 1=clash_crescents, 2=burst_celestial, 3=finale_celestial
uniform float TimeSeconds;
uniform float AgeTicks;
uniform float Charge;
uniform float Strength;
uniform float RollRadians;
uniform float Radius;
uniform float Seed;

out vec2 vUV;
out vec4 vColor;
out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec3 vLocalDir;
flat out int vSubMode;
flat out float vPhaseData;
flat out float vCamOutside;
flat out float vShellRadius;

void collapseVertex() {
    vPhaseData = -2.0;
    vCamOutside = 1.0;
    vShellRadius = 0.0;
    vWorldPos = CenterPoint;
    vWorldNormal = vec3(0.0, 1.0, 0.0);
    vLocalDir = vec3(0.0, 1.0, 0.0);
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}

void main() {
    vUV = UV0;
    vColor = Color;
    vSubMode = SubMode;
    vPhaseData = 1.0;
    vCamOutside = 1.0;
    vShellRadius = 0.0;
    vLocalDir = Position;

    if (Strength <= 0.001) {
        collapseVertex();
        return;
    }

    float camDist = length(CameraPosition - CenterPoint);

    // -------------------------------------------------------------------------
    // SubMode 0: 决斗中心三维双星共轨星仪 + 双生对转伴星 + 4 枚众星节点（单批次合成）
    // -------------------------------------------------------------------------
    if (SubMode == 0) {
        float role = Color.r;
        vec3 localPos = Position;
        vec3 localNrm = Normal;

        if (role < 0.16) {
            // 中心猎户视界吸光暗核球
            float coreScale = 1.0 + 0.06 * sin(TimeSeconds * 4.0) - 0.08 * Charge;
            localPos = Position * coreScale;
            vCamOutside = camDist;
            vShellRadius = 0.25 * coreScale;
            vPhaseData = Charge;
        } else if (role < 0.44) {
            // 双生对转伴星核（0.24 天狼亮青 / 0.36 猎户电品红）
            bool isOrionTwin = role > 0.30;
            float twinSpeed = 3.2 + 2.2 * Charge;
            float orbitAng = TimeSeconds * twinSpeed + (isOrionTwin ? TWIN_PI : 0.0);
            float orbitR = 0.42 - 0.06 * Charge;
            vec3 orbitOffset = vec3(
                cos(orbitAng) * orbitR,
                (isOrionTwin ? -1.0 : 1.0) * 0.10 * sin(orbitAng * 2.0),
                sin(orbitAng) * orbitR
            );
            mat3 spin = twinAxisRot(vec3(0.28, 0.92, 0.27), TimeSeconds * 4.2);
            mat3 precess = twinAxisRot(vec3(0.0, 1.0, 0.0), TimeSeconds * 0.32);
            localPos = precess * (orbitOffset + spin * (Position * (0.90 + 0.30 * Charge)));
            localNrm = precess * (spin * Normal);
            vPhaseData = Charge;
        } else if (role < 0.75) {
            // ±32° 三维双星共轨旋臂环带
            mat3 precess = twinAxisRot(vec3(0.0, 1.0, 0.0), TimeSeconds * 0.32);
            localPos = precess * (Position * (1.02 + 0.14 * Charge));
            localNrm = precess * Normal;
            vPhaseData = Charge;
        } else if (role < 0.90) {
            // 6 枚环绕中心的立体八面众星星钻节点（天狼青白 × 猎户电品红各 3 颗）
            int slot = clamp(int(floor(Color.g * 6.0)), 0, 5);
            float lit = twinStarActivation(slot, Charge);
            vPhaseData = lit;
            vec3 starCenter = twinConstellationStarOffset(slot, TimeSeconds, Charge);
            float starScale = mix(0.38, 1.04, lit * (1.0 + 0.08 * sin(TimeSeconds * 6.2 + float(slot) * 1.047)));
            // 恒定自转速度，避免 Charge 跳变导致自转角瞬移
            mat3 selfSpin = twinAxisRot(vec3(0.24, 0.94, 0.23), TimeSeconds * 2.4 + float(slot));
            localPos = starCenter + selfSpin * (Position * starScale);
            localNrm = selfSpin * Normal;
        } else {
            // 6 枚众星点亮时的正交夫琅禾费衍射星针翼（尺寸凝练紧致，6 颗全亮时颗颗分明绝不糊成棉球）
            int slot = clamp(int(floor(Color.g * 6.0)), 0, 5);
            float lit = twinStarActivation(slot, Charge);
            if (lit <= 0.02) {
                collapseVertex();
                return;
            }
            vPhaseData = lit;
            vec3 starCenter = twinConstellationStarOffset(slot, TimeSeconds, Charge);
            float wingScale = (0.58 + 0.44 * lit) * (1.0 + 0.08 * sin(TimeSeconds * 6.8 + float(slot) * 1.047));
            mat3 spin = twinAxisRot(vec3(0.0, 1.0, 0.0), TimeSeconds * 0.75 + float(slot) * 0.5236);
            localPos = starCenter + spin * (Position * wingScale);
            localNrm = spin * Normal;
        }

        vLocalDir = localPos;
        vWorldPos = CenterPoint + localPos;
        vWorldNormal = twinSafeNormalize(localNrm, vec3(0.0, 1.0, 0.0));
        gl_Position = ProjMat * (ModelViewMat * vec4(vWorldPos, 1.0));
        return;
    }

    // -------------------------------------------------------------------------
    // SubMode 1: CLASH 对冲交锋 —— 两束三维立体新月型剑气沿挥砍平面相向飞掠碰撞！
    // -------------------------------------------------------------------------
    if (SubMode == 1) {
        if (AgeTicks < 0.0 || AgeTicks >= 9.0) {
            collapseVertex();
            return;
        }
        vec3 sx, sy, sz;
        twinBuildSlashBasis(DuelAxis, RollRadians, sx, sy, sz);

        vec3 pLocal = Position;
        vec3 nLocal = Normal;

        if (Color.r < 0.88) {
            bool isOrion = Color.r > 0.5;
            float dirSign = isOrion ? -1.0 : 1.0; // 天狼从 Y<0 朝 +Y 冲，猎户从 Y>0 朝 -Y 迎撞！

            // 0~1.8 tick: 两弯三维新月剑气高速相向破空迎撞 -> 1.8~3.2 tick: 弓背正面相抵激荡 -> 3.2~9.0 tick: 微交错拉丝消散
            float rushIn = 1.0 - pow(1.0 - clamp(AgeTicks / 1.8, 0.0, 1.0), 3.0);
            float passThrough = pow(clamp((AgeTicks - 2.2) / 6.8, 0.0, 1.0), 1.35);

            // 初始相距 ±0.92m，对撞时刻在 y=0 弓背相切咬合，随后交错推进 +0.26m
            float yTravel = dirSign * (-0.92 * (1.0 - rushIn) + 0.26 * passThrough);
            // 对撞受压时横向弦展舒张、纵向尾翼随消散收薄
            float xStretch = mix(0.86, 1.16, rushIn) + 0.14 * passThrough;
            float yThin = mix(1.05, 0.72, passThrough);
            float zVolume = mix(1.12, 0.78, passThrough);

            pLocal = vec3(Position.x * xStretch, Position.y * yThin + yTravel, Position.z * zVolume);
            vPhaseData = AgeTicks;
        } else {
            // 两弯新月弓背碰撞切线处的精锐激波光缝（沿 X 切线舒展，克制干净不糊白）
            float seamEnv = smoothstep(0.5, 1.7, AgeTicks) * (1.0 - smoothstep(2.0, 5.8, AgeTicks));
            if (seamEnv <= 0.005) {
                collapseVertex();
                return;
            }
            pLocal = vec3(Position.x * (0.72 + 0.65 * seamEnv), Position.y * (0.45 + 0.45 * seamEnv), Position.z * (0.45 + 0.45 * seamEnv));
            vPhaseData = seamEnv;
        }

        // 真实三维挥砍平面：sx 为斩击弦展方向(受 RollRadians 控制横/斜/竖斩)，sz 为玩家->镜像的决斗对冲轴 DuelAxis，sy 为挥砍平面法向厚度！
        // 天狼新月剑气从玩家侧(-sz)沿 +sz 飞向中心，猎户新月剑气从镜像侧(+sz)沿 -sz 迎面相撞！
        vec3 worldOffset = sx * pLocal.x + sz * pLocal.y + sy * pLocal.z;
        vec3 worldNrm = sx * nLocal.x + sz * nLocal.y + sy * nLocal.z;
        vLocalDir = pLocal;
        vWorldPos = CenterPoint + worldOffset;
        vWorldNormal = twinSafeNormalize(worldNrm, vec3(0.0, 1.0, 0.0));
        gl_Position = ProjMat * (ModelViewMat * vec4(vWorldPos, 1.0));
        return;
    }

    // -------------------------------------------------------------------------
    // SubMode 2 (BURST 常规天体星爆, 26 tick) & SubMode 3 (FINALE 终幕双巨新月超新星, 36 tick)
    // -------------------------------------------------------------------------
    bool isFinale = (SubMode == 3);
    float maxLife = isFinale ? 36.0 : 26.0;
    if (AgeTicks < 0.0 || AgeTicks >= maxLife) {
        collapseVertex();
        return;
    }

    float role = Color.r;
    if (!isFinale && role >= 0.90) {
        collapseVertex();
        return;
    }

    float pinchEnd = isFinale ? 4.0 : 3.0;
    float detonateStart = isFinale ? 4.4 : 3.4;
    float detonateSpan = maxLife - detonateStart;
    float R = max(Radius, 1.0);

    float yawOrient = atan(DuelAxis.x, DuelAxis.z) + Seed * 0.73;
    mat3 baseOrient = twinAxisRot(vec3(0.0, 1.0, 0.0), yawOrient);

    vec3 scaledLocal = Position;
    vec3 rotatedNrm = Normal;

    if (AgeTicks < detonateStart) {
        // 向心引力坍缩（Event Horizon Pinch）
        float pinchT = clamp(AgeTicks / pinchEnd, 0.0, 1.0);
        float pinchCurve = pow(pinchT, 1.85);
        float pinchScale = mix(0.50, 0.055, pinchCurve) * R;
        if (role >= 0.90) {
            // 终幕双巨新月在坍缩期从两侧向奇点收拢蓄势
            pinchScale = mix(0.68, 0.16, pinchCurve) * R;
        }
        if (role < 0.30) {
            vCamOutside = camDist;
            vShellRadius = pinchScale;
        }
        mat3 swirlIn = twinAxisRot(vec3(0.0, 1.0, 0.0), pinchCurve * 1.25 * (role > 0.52 ? -1.0 : 1.0));
        scaledLocal = swirlIn * (Position * pinchScale);
        rotatedNrm = swirlIn * Normal;
        vPhaseData = -1.0 + pinchT;
    } else {
        float expProgress = clamp((AgeTicks - detonateStart) / detonateSpan, 0.0, 1.0);
        vPhaseData = expProgress;

        if (role < 0.30) {
            // 三维星冕撕裂流场球壳（传递真实 camDist 与 shellR 供片元执行零硬切内外平滑穿壳！）
            float shellEase = 1.0 - pow(1.0 - clamp(expProgress * 1.35, 0.0, 1.0), 3.4);
            float shellR = mix(0.08, 0.98, shellEase) * R;
            vCamOutside = camDist;
            vShellRadius = shellR;
            scaledLocal = Position * shellR;
        } else if (role < 0.52) {
            // +19° 三维倾斜赤道日冕冲击盘
            float discEase = 1.0 - pow(1.0 - clamp(expProgress * 1.25, 0.0, 1.0), 3.6);
            float discR = mix(0.08, 1.06, discEase) * R;
            mat3 spin = twinAxisRot(normalize(vec3(0.18, 0.96, 0.20)), expProgress * 1.65);
            scaledLocal = spin * (Position * discR);
            rotatedNrm = spin * Normal;
        } else if (role < 0.70) {
            // -26° 副交叉猎户引力激波环
            float delayedP = clamp((expProgress - 0.035) / 0.965, 0.0, 1.0);
            float crossEase = 1.0 - pow(1.0 - clamp(delayedP * 1.28, 0.0, 1.0), 3.3);
            float crossR = mix(0.06, 1.02, crossEase) * R;
            mat3 spin = twinAxisRot(normalize(vec3(-0.25, 0.92, -0.28)), -expProgress * 1.95);
            scaledLocal = spin * (Position * crossR);
            rotatedNrm = spin * Normal;
        } else if (role < 0.90) {
            // 12 束三维凌厉放射状恒星日珥流光长矛（刺破赤道盘外沿制造高速破空张力！）
            float raySeed = fract(Color.g * 13.7 + Seed * 0.29);
            float rayP = clamp((expProgress - raySeed * 0.045) * (1.38 + 0.30 * raySeed), 0.0, 1.0);
            float rayEase = 1.0 - pow(1.0 - rayP, 3.8);
            scaledLocal = Position * (mix(0.12, 1.16 + 0.20 * raySeed, rayEase) * R);
        } else {
            // FINALE 终幕专属：两道交叉斜切向外猛烈破空扩散的巨型三维新月剑气波！
            float waveEase = 1.0 - pow(1.0 - clamp(expProgress * 1.32, 0.0, 1.0), 3.4);
            float waveR = mix(0.16, 1.14, waveEase) * R;
            scaledLocal = Position * waveR;
        }
    }

    vec3 worldOffset = baseOrient * scaledLocal;
    vec3 worldNrm = baseOrient * rotatedNrm;
    // 对赤道激波盘与副交叉环传入精确平面坐标供片元解析真圆形极坐标，100% 根除 40 边形梯田折角；
    // 对球壳与其余部件传入以真实决斗轴对齐的双极极性方向
    if (AgeTicks >= detonateStart && role >= 0.30 && role < 0.70) {
        vec3 flatDisk;
        if (role < 0.52) {
            flatDisk = twinAxisRot(vec3(1.0, 0.0, 0.0), radians(-19.0))
                     * (twinAxisRot(vec3(0.0, 0.0, 1.0), radians(11.0)) * Position);
        } else {
            flatDisk = twinAxisRot(vec3(1.0, 0.0, 0.0), radians(26.0))
                     * (twinAxisRot(vec3(0.0, 0.0, 1.0), radians(-21.0)) * Position);
        }
        vLocalDir = vec3(flatDisk.x, flatDisk.z, 1.0);
    } else {
        vec3 dAxis = twinSafeNormalize(DuelAxis, vec3(0.0, 0.0, 1.0));
        vec3 dRight = twinSafeNormalize(cross(vec3(0.0, 1.0, 0.0), dAxis), vec3(1.0, 0.0, 0.0));
        vLocalDir = vec3(-dot(worldOffset, dAxis), worldOffset.y, dot(worldOffset, dRight));
    }
    vWorldPos = CenterPoint + worldOffset;
    vWorldNormal = twinSafeNormalize(worldNrm, vec3(0.0, 1.0, 0.0));
    gl_Position = ProjMat * (ModelViewMat * vec4(vWorldPos, 1.0));
}
