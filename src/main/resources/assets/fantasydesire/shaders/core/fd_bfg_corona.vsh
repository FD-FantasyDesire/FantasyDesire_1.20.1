#version 150
#moj_import <fantasydesire:fd_bfg_common.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraPosition;
uniform vec3 Center;
uniform vec3 ForwardDir;
uniform int SubMode;       // 0=电浆球核, 1=球周16条电弧触须, 2=电浆喷流尾迹, 3=终极撞击核爆穹/波/闪电柱, 4=64帧受光暗绿核爆云+火星
uniform int VertsPerCopy;  // SubMode 4: 6
uniform float Radius;
uniform float TimeSeconds;
uniform float AgeSeconds;
uniform float Duration;
uniform float Seed;
uniform float Chaining;
uniform vec4 TintColor;

out vec2 vUV;
out vec4 vColor;
out vec3 vWorldPos;
out vec3 vWorldNormal;
flat out int vSubMode;
flat out float vProgress;
flat out float vInstanceId;
flat out float vFade;

void collapseVertex() {
    vUV = vec2(0.0);
    vColor = vec4(0.0);
    vWorldPos = Center;
    vWorldNormal = vec3(0.0, 1.0, 0.0);
    vSubMode = SubMode;
    vProgress = 0.0;
    vInstanceId = 0.0;
    vFade = 0.0;
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}

void main() {
    vUV = UV0;
    vColor = Color;
    vSubMode = SubMode;
    vInstanceId = 0.0;
    vFade = 1.0;

    float safeDur = max(Duration, 0.05);
    float life = clamp(AgeSeconds / safeDur, 0.0, 1.0);
    vProgress = life;

    if (Radius <= 0.001 || TintColor.a <= 0.002) {
        collapseVertex();
        return;
    }

    // =========================================================================
    // SubMode 0: DOOM 2016/Eternal 三层沸腾亚金电浆球核（无实时 raymarch！）
    // =========================================================================
    if (SubMode == 0) {
        float layer = Color.r; // 0.05 内核, 0.50 沸腾电浆主壳, 0.95 外层电离晕膜
        vec3 p = Position;
        vec3 n = bfgSafeNorm(Normal, vec3(0.0, 1.0, 0.0));

        // 逆旋自转 + 沸腾脉冲呼吸（Chaining 开启时更加狂暴高频！）
        float spinDir = (layer > 0.25 && layer < 0.75) ? -1.0 : 1.0;
        float speed = (1.6 + Chaining * 0.9) * spinDir;
        p = bfgRotY(p, TimeSeconds * speed + Seed);
        p = bfgRotX(p, TimeSeconds * speed * 0.63 + Seed * 1.7);
        n = bfgRotY(n, TimeSeconds * speed + Seed);
        n = bfgRotX(n, TimeSeconds * speed * 0.63 + Seed * 1.7);

        // 表面高频沸腾顶起位移（模拟翻滚地狱电浆液球！）
        float boil = sin(p.x * 7.5 + TimeSeconds * 11.0 + Seed)
                   * cos(p.y * 8.2 - TimeSeconds * 9.5)
                   * sin(p.z * 7.8 + TimeSeconds * 10.2);
        float pulse = 1.0 + 0.065 * sin(TimeSeconds * 14.0 + Seed * 3.0 + layer * 4.0);
        float disp = (layer > 0.25 && layer < 0.75) ? (1.0 + boil * (0.095 + Chaining * 0.035)) : 1.0;

        vWorldPos = Center + p * (Radius * pulse * disp);
        vWorldNormal = bfgSafeNorm(n, vec3(0.0, 1.0, 0.0));
        gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 1: 球周 16 条狂暴扭曲三维电弧环与外甩游离触须（Argent Tendrils）
    // =========================================================================
    if (SubMode == 1) {
        float arcIdx = Color.r * 15.0;
        float along = Color.g;
        float isWhip = Color.b; // 0 = 绕球紧抱电弧环, 1 = 外甩放射触须

        vec3 p = Position;
        // 每条电弧独立高速三维翻转与抖动抽打（每 0.05s 跳变相位，模拟真实高压电弧闪烁！）
        float snapT = floor(TimeSeconds * (16.0 + Chaining * 6.0) + arcIdx * 2.7);
        float rx = bfgHash(snapT + arcIdx * 13.1 + Seed) * BFG_TAU;
        float ry = TimeSeconds * (2.2 + mod(arcIdx, 3.0) * 0.7) * (mod(arcIdx, 2.0) < 0.5 ? 1.0 : -1.0) + Seed;
        float rz = bfgHash(snapT * 1.7 + arcIdx * 7.3) * BFG_TAU * 0.35;

        // 外甩触须随 Chaining 暴涨伸长并剧烈摆动！
        float whipExtend = isWhip > 0.5 ? mix(0.68, 1.22, Chaining) : 1.0;
        p *= whipExtend;
        p = bfgRotZ(bfgRotX(bfgRotY(p, ry), rx * 0.22), rz);

        // 触须周期性炸闪开合（不是 16 条全亮死板静止，而是此起彼伏剧烈噼啪抽打！）
        float gate = smoothstep(0.18, 0.45, bfgHash(snapT + arcIdx * 5.9 + Seed * 3.0));
        vFade = mix(0.22, 1.0, gate) * mix(0.75, 1.15, Chaining);
        vInstanceId = arcIdx;

        vWorldPos = Center + p * Radius;
        vWorldNormal = bfgSafeNorm(Normal, vec3(0.0, 1.0, 0.0));
        gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 2: 飞行球体后方三维交叉电浆喷流尾迹与螺旋尾弧
    // =========================================================================
    if (SubMode == 2) {
        vec3 right, up, fwd;
        bfgBuildBasis(ForwardDir, right, up, fwd);

        vec3 p = Position;
        float isHelix = Color.r; // 0=中心电浆喷流翼, 1=外绕螺旋电弧
        if (isHelix > 0.5) {
            p = bfgRotZ(p, -TimeSeconds * 9.0 + Seed);
        } else {
            p = bfgRotZ(p, TimeSeconds * 2.5 + Seed);
        }

        vec3 worldOff = (right * p.x + up * p.y + fwd * p.z) * Radius;
        vWorldPos = Center + worldOff;
        vWorldNormal = bfgSafeNorm(right * Normal.x + up * Normal.y + fwd * Normal.z, up);
        gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 3: DOOM BFG-9000 终极撞击核爆（临界坍缩顿帧 -> 核爆穹球 + 双超压盘 + 14 闪电柱）
    // =========================================================================
    if (SubMode == 3) {
        if (AgeSeconds < 0.0 || life >= 0.995) {
            collapseVertex();
            return;
        }
        float part = Color.r; // 0.10 内核球, 0.35 核爆沸腾穹球, 0.65 双超压冲击盘, 0.95 14 道放射闪电柱
        vec3 p = Position;
        vec3 n = bfgSafeNorm(Normal, vec3(0.0, 1.0, 0.0));

        // 0.00..0.065 (约 1-2 帧): 临界内爆顿帧压紧！0.065..1.0: 轰然释放！
        float pinchEnd = 0.065;
        float burstT = clamp((life - pinchEnd) / (1.0 - pinchEnd), 0.0, 1.0);

        if (part < 0.20) {
            // 极炽白亚金核芯：先压紧闪爆，随后 0.35 内急速收缩熄灭
            float sc = life < pinchEnd
                ? mix(0.45, 0.16, smoothstep(0.0, pinchEnd, life))
                : mix(0.25, 1.15, pow(smoothstep(0.0, 0.22, burstT), 0.55)) * (1.0 - smoothstep(0.18, 0.45, burstT));
            if (sc <= 0.01) { collapseVertex(); return; }
            p *= sc;
            vFade = 1.0 - smoothstep(0.18, 0.44, burstT);
        } else if (part < 0.50) {
            // 主沸腾亚金核爆穹球：0.065..0.58 急速炸胀并沸腾空腔破碎消散（绝不后期滞留成花瓶绿罩！）
            if (life < pinchEnd) {
                p *= mix(0.32, 0.16, life / pinchEnd);
                vFade = 0.85;
            } else {
                float domeT = clamp(burstT / 0.58, 0.0, 1.0);
                if (domeT >= 0.995) { collapseVertex(); return; }
                float grow = mix(0.20, 0.88, 1.0 - pow(1.0 - domeT, 3.0));
                p = bfgRotY(p, domeT * 1.4 + Seed);
                n = bfgRotY(n, domeT * 1.4 + Seed);
                // 保持球面紧实沸腾起伏，不拉伸失真
                float boil = sin(n.x * 7.0 + TimeSeconds * 11.0) * cos(n.y * 7.5 - TimeSeconds * 9.0) * 0.045;
                p *= grow * (1.0 + boil);
                vProgress = domeT;
                vFade = 1.0 - smoothstep(0.55, 1.0, domeT);
            }
        } else if (part < 0.80) {
            // 双层三维超压翠绿冲击波锥盘：0.065 后以超音速横扫至 1.38 * Radius！
            if (life < pinchEnd) { collapseVertex(); return; }
            float discT = smoothstep(0.0, 0.62, burstT);
            if (discT >= 0.995) { collapseVertex(); return; }
            float expand = mix(0.18, 1.38, pow(discT, 0.52));
            p = bfgRotY(p, Seed * 2.0 + burstT * 1.2 * (Color.b > 0.5 ? -1.0 : 1.0));
            p.xz *= expand;
            p.y *= mix(0.6, 1.5, discT);
            vFade = smoothstep(0.0, 0.08, discT) * (1.0 - smoothstep(0.38, 1.0, discT));
        } else {
            // 14 道放射状高压核爆闪电柱：0.065..0.48 撕裂空间并高频闪烁消隐！
            if (life < pinchEnd || burstT > 0.52) { collapseVertex(); return; }
            float boltT = burstT / 0.52;
            float snap = floor(TimeSeconds * 22.0 + Color.b * 13.0);
            float flick = smoothstep(0.12, 0.42, bfgHash(snap + Seed * 5.0));
            float reach = mix(0.25, 1.35, pow(boltT, 0.45));
            p = bfgRotY(p, Seed * 3.1);
            p *= reach;
            vFade = flick * smoothstep(0.0, 0.10, boltT) * (1.0 - smoothstep(0.45, 1.0, boltT));
            vInstanceId = Color.b * 13.0;
        }

        vWorldPos = Center + p * Radius;
        vWorldNormal = n;
        gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
        return;
    }

    // =========================================================================
    // SubMode 4: BFG 核爆 64 帧法线受光暗墨绿烟云 (0..23) + 飞溅毒绿余烬火花 (24..35)
    // =========================================================================
    if (AgeSeconds < 0.0 || life >= 0.995) {
        collapseVertex();
        return;
    }
    int vpc = max(VertsPerCopy, 1);
    int idx = gl_VertexID / vpc;
    vInstanceId = float(idx);

    float delay = (idx < 24) ? (0.06 + bfgHash(float(idx) * 3.7 + Seed) * 0.14) : (0.05 + bfgHash(float(idx) * 5.1 + Seed) * 0.08);
    float localLife = (life - delay) / max(1.0 - delay, 0.15);
    if (localLife <= 0.001 || localLife >= 0.995) {
        collapseVertex();
        return;
    }
    vProgress = localLife;

    vec3 dir = bfgFibonacciDir(idx, 36, Seed * 0.37);
    // 稍微压低底部防止钻入地下太多，整体呈核爆蘑菇/穹云翻腾分布
    dir.y = dir.y * 0.72 + 0.24;
    dir = bfgSafeNorm(dir, vec3(0.0, 1.0, 0.0));

    float rndSize = 0.75 + 0.55 * bfgHash(float(idx) * 11.3 + Seed);
    float rndSpeed = 0.72 + 0.58 * bfgHash(float(idx) * 17.9 + Seed);

    vec3 puffPos;
    float quadSize;
    if (idx < 24) {
        // 受光放射性核爆烟云团：先快后慢阻力膨胀 + 缓慢热浮力上升！
        float dist = Radius * (0.18 + 0.78 * rndSpeed * (1.0 - pow(1.0 - localLife, 2.3)));
        float rise = Radius * 0.32 * localLife * localLife;
        puffPos = Center + dir * dist + vec3(0.0, rise, 0.0);
        quadSize = Radius * (0.42 + 0.54 * pow(localLife, 0.55)) * rndSize;
        vFade = smoothstep(0.0, 0.10, localLife) * (1.0 - smoothstep(0.84, 1.0, localLife));
    } else {
        // 飞溅毒绿余烬火花群：高速向外爆射 + 重力抛物线
        float dist = Radius * (0.25 + 1.45 * rndSpeed * pow(localLife, 0.65));
        float grav = -Radius * 0.55 * localLife * localLife;
        puffPos = Center + dir * dist + vec3(0.0, grav, 0.0);
        quadSize = Radius * (0.36 + 0.26 * localLife) * rndSize;
        vFade = smoothstep(0.0, 0.08, localLife) * (1.0 - smoothstep(0.68, 1.0, localLife));
    }

    // 球面朝向相机公告板（带每簇确定性自旋角度，消除排排坐贴片感！）
    vec3 toCam = bfgSafeNorm(CameraPosition - puffPos, vec3(0.0, 0.0, 1.0));
    vec3 camRight, camUp, camFwd;
    bfgBuildBasis(toCam, camRight, camUp, camFwd);
    float spin = bfgHash(float(idx) * 23.1 + Seed) * BFG_TAU + localLife * (idx % 2 == 0 ? 0.85 : -0.85);
    vec2 rp = vec2(
        Position.x * cos(spin) - Position.y * sin(spin),
        Position.x * sin(spin) + Position.y * cos(spin)
    ) * quadSize;

    vWorldPos = puffPos + camRight * rp.x + camUp * rp.y;
    vWorldNormal = bfgSafeNorm(puffPos - Center, vec3(0.0, 1.0, 0.0)); // 携带相对爆心径向方向用于热光透射！
    gl_Position = ProjMat * ModelViewMat * vec4(vWorldPos, 1.0);
}
