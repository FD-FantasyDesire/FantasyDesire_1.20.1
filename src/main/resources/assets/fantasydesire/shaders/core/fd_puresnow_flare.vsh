#version 150
#moj_import <fantasydesire:fd_puresnow_common.glsl>

in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraPosition;
uniform float Time;
uniform float BeamIgnite;
uniform float ShutterClose;
uniform float FlareBoost;
uniform float Focus;
uniform float OrbitSim;
uniform float Seed;
uniform vec3 OrbitCenter;
uniform float RainbowActive;
uniform vec3 RainbowSource;
uniform vec3 RainbowTarget;
uniform vec3 Source0, Source1, Source2, Source3, Source4, Source5, Source6;
uniform vec4 Meeting0, Meeting1, Meeting2, Meeting3, Meeting4, Meeting5, Meeting6;
uniform vec4 Target0, Target1, Target2, Target3, Target4, Target5, Target6;

out vec2 vUV;
out vec3 vTint;
flat out int vKind;      // 0=紧凑卡通缺口激波小环, 1=二次元内凹四角星闪, 2=受击点迸射小四角星屑, 3=中心彩虹 Siri 液态折射光球
flat out float vGain;
flat out float vRainbow;

vec3 getSource(int i) {
    if (OrbitSim > 0.5) return OrbitCenter + puresnowSimNormal(i, Time, Seed) * PS_ORBIT_RADIUS;
    if (i == 0) return Source0; if (i == 1) return Source1; if (i == 2) return Source2;
    if (i == 3) return Source3; if (i == 4) return Source4; if (i == 5) return Source5;
    return Source6;
}

vec4 getMeeting(int i) {
    if (i == 0) return Meeting0; if (i == 1) return Meeting1; if (i == 2) return Meeting2;
    if (i == 3) return Meeting3; if (i == 4) return Meeting4; if (i == 5) return Meeting5;
    return Meeting6;
}

vec4 getTarget(int i) {
    if (i == 0) return Target0; if (i == 1) return Target1; if (i == 2) return Target2;
    if (i == 3) return Target3; if (i == 4) return Target4; if (i == 5) return Target5;
    return Target6;
}

void discardVert() {
    vUV = vec2(0.0); vTint = vec3(0.0); vKind = 0; vGain = 0.0; vRainbow = 0.0;
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}

vec3 billboardPoint(vec3 center, vec2 quad, float sizeX, float sizeY, float roll) {
    vec3 toCam = normalize(CameraPosition - center + vec3(1e-5));
    vec3 right = normalize(cross(vec3(0.0, 1.0, 0.0), toCam) + vec3(1e-4, 0.0, 0.0));
    vec3 up = normalize(cross(toCam, right));
    float cs = cos(roll), sn = sin(roll);
    vec3 rR = right * cs + up * sn;
    vec3 rU = -right * sn + up * cs;
    return center + rR * (quad.x * sizeX) + rU * (quad.y * sizeY);
}

void main() {
    int copyId = gl_VertexID / 6;
    if (copyId >= 64 || ShutterClose >= 0.998) {
        discardVert();
        return;
    }

    vec2 quad = (UV0 - 0.5) * 2.0;
    float irisShrink = 1.0 - smoothstep(0.15, 0.95, ShutterClose);
    float beatPulse = exp(-fract(max(Time - 0.50, 0.0) * 2.0) * 6.0);

    // -------------------------------------------------------------------------
    // 1. copyId = 0..10 : 紧凑利落的卡通缺口汇流小环（4.5m 合束焦点 & 0.5s 沿束节拍小环）
    //    彻底移除大半径地面 AOE 阵盘与大圆筒，仅在光束交点保留精致卡通冲击环！
    // -------------------------------------------------------------------------
    if (copyId < 11) {
        if (copyId < 2) {
            float rb = clamp(RainbowActive, 0.0, 1.0) * BeamIgnite * irisShrink;
            if (rb <= 0.01) { discardVert(); return; }
            vec3 axis = normalize(RainbowTarget - RainbowSource + vec3(0.0, -0.001, 0.001));
            vec3 side, up;
            puresnowBasis(axis, side, up);

            float a = Time * (copyId == 0 ? 1.8 : -2.4) + float(copyId) * 1.2;
            vec3 uAxis = side * cos(a) + up * sin(a);
            vec3 vAxis = -side * sin(a) + up * cos(a);
            float r = (copyId == 0 ? 0.92 : 0.62) * rb * (1.0 + 0.15 * beatPulse);
            vec3 wp = RainbowSource + axis * (float(copyId) * 0.22) + (uAxis * quad.x + vAxis * quad.y) * r;

            vUV = UV0;
            vTint = (copyId == 0) ? puresnowCelSpectrum(-Time * 0.25) : LENS_CHAMPAGNE_GOLD;
            vKind = 0;
            vGain = rb;
            vRainbow = 1.0;
            gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
            return;
        }

        if (copyId < 9) {
            int slot = copyId - 2;
            vec4 meet = getMeeting(slot);
            int mask = int(meet.w + 0.5);
            if (getTarget(slot).w < 0.05 || mask == 0 || mask == 127 || (mask & ((1 << slot) - 1)) != 0) {
                discardVert();
                return;
            }
            float cnt;
            vec3 mixed = puresnowMixedColor(mask, cnt);
            vec3 axis = normalize(getTarget(slot).xyz - meet.xyz + vec3(0.0, -0.001, 0.001));
            vec3 side, up;
            puresnowBasis(axis, side, up);
            float a = Time * 1.6 + float(slot);
            vec3 uAxis = side * cos(a) + up * sin(a);
            vec3 vAxis = -side * sin(a) + up * cos(a);
            float r = (0.48 + 0.12 * sqrt(cnt)) * BeamIgnite * irisShrink;
            vec3 wp = meet.xyz + (uAxis * quad.x + vAxis * quad.y) * r;

            vUV = UV0;
            vTint = mixed;
            vKind = 0;
            vGain = BeamIgnite * irisShrink;
            vRainbow = 0.0;
            gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
            return;
        }

        // copyId = 9..10 : 2 道小巧紧凑的卡通节拍小激波环沿虹光束高速冲刺
        float rb = clamp(RainbowActive, 0.0, 1.0) * BeamIgnite * irisShrink;
        if (rb <= 0.01) { discardVert(); return; }
        int ringIdx = copyId - 9;
        float cycle = fract(max(Time - 0.50, 0.0) * 1.0 + float(ringIdx) * 0.5);
        float travel = pow(cycle, 0.85);
        float life = smoothstep(0.0, 0.06, cycle) * (1.0 - smoothstep(0.75, 1.0, cycle));
        if (life <= 0.004) { discardVert(); return; }

        vec3 delta = RainbowTarget - RainbowSource;
        if (length(delta) < 0.08) { discardVert(); return; }
        vec3 axis = normalize(delta);
        vec3 side, up;
        puresnowBasis(axis, side, up);
        float r = (0.46 + 0.24 * sin(travel * PS_PI)) * irisShrink;
        float a = -Time * 3.0 + float(ringIdx) * 1.5;
        vec3 uAxis = side * cos(a) + up * sin(a);
        vec3 vAxis = -side * sin(a) + up * cos(a);
        vec3 wp = RainbowSource + delta * travel + (uAxis * quad.x + vAxis * quad.y) * r;

        vUV = UV0;
        vTint = puresnowCelSpectrum(travel - Time * 0.20);
        vKind = 0;
        vGain = rb * life;
        vRainbow = 1.0;
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    // -------------------------------------------------------------------------
    // 2. copyId = 11..26 : 二次元硬边四角星闪（棱镜尖、星冕心、汇流焦点与受击点精准命中星闪！）
    //    受击点星闪半径严格控制在 0.45~0.85 格，干净利落绝不产生误导性范围 AOE 视觉！
    // -------------------------------------------------------------------------
    if (copyId < 27) {
        int id = copyId - 11;
        vec3 pos;
        vec3 tint;
        float sx, sy, roll, gain;
        float rb = 0.0;

        if (id < 7) {
            pos = getSource(id);
            tint = puresnowWavelength(id);
            float lockBoost = clamp(FlareBoost, 0.0, 1.6);
            float s = (0.38 + 0.45 * lockBoost + 0.12 * beatPulse * BeamIgnite) * irisShrink;
            sx = s * (1.0 + 0.6 * lockBoost);
            sy = s;
            roll = 0.0;
            gain = (0.35 * smoothstep(0.05, 0.35, Time) + 0.70 * BeamIgnite + lockBoost * 1.15) * irisShrink;
        } else if (id < 14) {
            int slot = id - 7;
            if (BeamIgnite <= 0.01 || getTarget(slot).w < 0.05) { discardVert(); return; }
            int mask = int(getMeeting(slot).w + 0.5);
            if (mask != 0 && (mask & ((1 << slot) - 1)) != 0) { discardVert(); return; }
            if (OrbitSim > 0.5 && RainbowActive > 0.02 && mask == 0 && Focus > 0.85 && slot != 3) { discardVert(); return; }

            pos = OrbitSim > 0.5 && RainbowActive > 0.02 && mask == 0
                ? mix(getTarget(slot).xyz, RainbowTarget, clamp(Focus, 0.0, 1.0))
                : getTarget(slot).xyz;
            bool isFullRb = (mask == 127) || (OrbitSim > 0.5 && slot == 3 && RainbowActive > 0.35);
            float cnt;
            tint = isFullRb ? puresnowCelSpectrum(-Time * 0.35) : (mask != 0 ? puresnowMixedColor(mask, cnt) : puresnowWavelength(slot));
            float s = (isFullRb ? 0.82 : 0.46) * (0.82 + 0.36 * beatPulse) * irisShrink;
            sx = s;
            sy = s;
            roll = Time * 0.8 + float(slot) * 0.5;
            gain = BeamIgnite * irisShrink * (isFullRb ? 1.20 : 0.92);
            rb = isFullRb ? 1.0 : 0.0;
        } else if (id == 14) {
            // 棱镜环正中心：无外球壳版全光谱彩虹 Siri 灵动变形星核光点 (msVBzw 内核公式, vKind = 3)
            pos = OrbitCenter;
            float openScale = smoothstep(0.01, 0.26, Time);
            float s = (1.30 + 0.20 * clamp(FlareBoost, 0.0, 1.5) + 0.12 * clamp(Focus, 0.0, 1.0)) * openScale * irisShrink;
            gain = smoothstep(0.02, 0.28, Time) * irisShrink;
            if (gain <= 0.005 || s <= 0.005) { discardVert(); return; }
            vec3 wp = billboardPoint(pos, quad, s, s, 0.0);
            vUV = UV0;
            vTint = PURESNOW_WHITE;
            vKind = 3;
            vGain = gain;
            vRainbow = clamp(Focus, 0.0, 1.0);
            gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
            return;
        } else {
            // id == 15 : 4.5m 合束焦点卡通十字主星闪
            float rbAct = clamp(RainbowActive, 0.0, 1.0) * BeamIgnite * irisShrink;
            if (rbAct <= 0.01) { discardVert(); return; }
            pos = RainbowSource;
            tint = puresnowCelSpectrum(-Time * 0.30);
            sx = (1.15 + 0.35 * beatPulse) * rbAct;
            sy = (0.85 + 0.25 * beatPulse) * rbAct;
            roll = 0.0;
            gain = rbAct * 1.15;
            rb = 1.0;
        }

        if (gain <= 0.005) { discardVert(); return; }
        vec3 wp = billboardPoint(pos, quad, sx, sy, roll);
        vUV = UV0;
        vTint = tint;
        vKind = 1;
        vGain = gain;
        vRainbow = rb;
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
        return;
    }

    // -------------------------------------------------------------------------
    // 3. copyId = 27..63 : 37 枚沿射穿方向向前高速迸射的四角卡通喷流火花（贯穿飞溅感！）
    // -------------------------------------------------------------------------
    if (BeamIgnite <= 0.01) { discardVert(); return; }
    int sid = copyId - 27;
    int slot = sid % 7;
    if (getTarget(slot).w < 0.05) { discardVert(); return; }

    float r1 = puresnowHash01(Seed + float(sid) * 3.1);
    float r2 = puresnowHash01(Seed + float(sid) * 7.7);
    float r3 = puresnowHash01(Seed + float(sid) * 13.3);

    bool useRb = RainbowActive > 0.35 && (OrbitSim > 0.5 || int(getMeeting(0).w + 0.5) == 127);
    vec3 hitBase = useRb ? RainbowTarget : getTarget(slot).xyz;
    vec3 rayOrigin = useRb ? RainbowSource : getSource(slot);
    vec3 jetFwd = normalize(hitBase - rayOrigin + vec3(0.0, -0.001, 0.001));
    vec3 jSide, jUp;
    puresnowBasis(jetFwd, jSide, jUp);

    float period = 0.36 + r1 * 0.28;
    float localT = mod(max(Time - 0.50, 0.0) + r2 * period, period);
    float prog = localT / period;
    float popDist = (1.0 - pow(1.0 - prog, 2.2)) * (0.65 + 1.55 * r3) * (useRb ? 1.25 : 0.85);

    // 75% 动量顺着射穿方向向前喷溅，25% 向四周锥形张开，强化「射穿目标喷出火花」的冲击力！
    float coneAng = r1 * PS_TAU;
    float coneSpread = 0.18 + 0.42 * r2;
    vec3 sprayDir = normalize(jetFwd + (jSide * cos(coneAng) + jUp * sin(coneAng)) * coneSpread);
    vec3 pos = hitBase + sprayDir * popDist;

    float sz = (0.09 + 0.08 * r3) * (1.0 - smoothstep(0.45, 1.0, prog)) * irisShrink;
    if (sz <= 0.004) { discardVert(); return; }

    vec3 wp = billboardPoint(pos, quad, sz, sz, r3 * PS_PI);
    vUV = UV0;
    vTint = RainbowActive > 0.35 ? puresnowCelSpectrum(r1 + r2) : puresnowWavelength(slot);
    vKind = 2;
    vGain = BeamIgnite * irisShrink * (1.0 - smoothstep(0.55, 1.0, prog));
    vRainbow = clamp(RainbowActive, 0.0, 1.0);
    gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
}
