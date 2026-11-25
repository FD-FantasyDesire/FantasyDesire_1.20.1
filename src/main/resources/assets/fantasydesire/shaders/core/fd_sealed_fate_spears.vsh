#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float ArrivalProgress;
uniform float HammerDepth;
uniform float Resonance;
uniform float Dissolve;
uniform float SpearScale;
uniform float Seed;

#moj_import <fantasydesire:fd_sealed_fate_common.glsl>

// spear.obj 共 436 个三角面 = 每实例 1308 顶点
const int VERTS_PER_SPEAR = 1308;

out vec3 vModelPos;
out vec3 vViewNormal;
out vec3 vViewPos;
flat out float vSpearIdx;
flat out float vPinImpact;
flat out float vVisible;

void main() {
    int idx = gl_VertexID / VERTS_PER_SPEAR;
    float fIdx = float(idx);
    vSpearIdx = fIdx;
    vModelPos = Position;

    if (Dissolve >= 0.999 || ArrivalProgress <= 0.001) {
        vVisible = 0.0;
        vPinImpact = 0.0;
        vViewNormal = vec3(0.0, 1.0, 0.0);
        vViewPos = vec3(0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    // 9 根钉枪错峰穿界刺落：第 0 根首发，第 1~2 根（<90% 先驱断点双金钉）紧随，3~8 根依次合围成九钉刑架
    float startFrac = fIdx * 0.088;
    float localArrive = clamp((ArrivalProgress - startFrac) / 0.24, 0.0, 1.0);
    if (localArrive <= 0.001) {
        vVisible = 0.0;
        vPinImpact = 0.0;
        vViewNormal = vec3(0.0, 1.0, 0.0);
        vViewPos = vec3(0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }
    vVisible = smoothstep(0.0, 0.14, localArrive);

    // 确定性方位角与 68°~79° 陡峭斜刺俯角，使九根巨枪交错穿过中心猎物并深钉入地面
    float jitter = (sfHash11(fIdx * 13.7 + Seed) - 0.5) * 0.22;
    float azim = fIdx * (SF_TAU / 9.0) + jitter;
    float elevDeg = 68.5 + 10.5 * fract(fIdx * 0.618034);
    float elev = radians(elevDeg);

    // 枪尖指向中心斜下方地面锚点，枪杆向四周高空斜扬
    vec3 spearForward = normalize(vec3(-sin(azim) * cos(elev), -sin(elev), -cos(azim) * cos(elev)));
    vec3 worldUp = vec3(0.0, 1.0, 0.0);
    vec3 spearRight = normalize(cross(worldUp, spearForward));
    vec3 spearUp = cross(spearForward, spearRight);

    // 绕自身枪轴旋转不同 roll 角，呈现立体棱刃层次
    float roll = fIdx * 1.15 + Seed * 0.3;
    float cr = cos(roll);
    float sr = sin(roll);
    vec3 rolledRight = spearRight * cr + spearUp * sr;
    vec3 rolledUp    = -spearRight * sr + spearUp * cr;

    // 地面插点围绕 (0, 0, 0) 错落分布，交叉锁死在猎物躯干中心
    float pinRing = 0.34 + 0.28 * float(idx % 3);
    vec3 groundAnchor = vec3(sin(azim) * pinRing, 0.02, cos(azim) * pinRing)
                      - spearForward * (0.26 * SpearScale);

    // 高空刺落位移 + 终幕第一拍/第二拍无形巨锤深楔位移
    float flightEase = 1.0 - pow(1.0 - localArrive, 3.2);
    float skyPullback = (1.0 - flightEase) * 14.5;
    float hammerPush = HammerDepth * 0.32 * SpearScale;
    // 刚钉入地面瞬间的短促弹性震颤闪光
    vPinImpact = exp(-max(0.0, localArrive - 0.92) * 26.0) * step(0.88, localArrive);

    float unitScale = 0.0075 * SpearScale * (0.94 + 0.12 * float((idx + 1) % 2));
    vec3 scaledLocal = Position * unitScale;
    vec3 worldPos = groundAnchor
                  - spearForward * skyPullback
                  + spearForward * hammerPush
                  + rolledRight * scaledLocal.x
                  + rolledUp * scaledLocal.y
                  + spearForward * scaledLocal.z;

    vec3 worldNorm = normalize(
        rolledRight * Normal.x + rolledUp * Normal.y + spearForward * Normal.z
    );

    vec4 viewP = ModelViewMat * vec4(worldPos, 1.0);
    vViewPos = viewP.xyz;
    vViewNormal = normalize(mat3(ModelViewMat) * worldNorm);
    gl_Position = ProjMat * viewP;
}
