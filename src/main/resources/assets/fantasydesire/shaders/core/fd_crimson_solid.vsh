#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 FieldMat;
uniform float TimeSeconds;
uniform float Radius;
uniform float GrowthStep;
uniform float CenterRangeScale;
uniform float Reveal;
uniform float Charge;
uniform float FinaleAge;
uniform float Cancelled;
uniform float PulseSeconds;
uniform vec3 Crown;
uniform float NodeX[25];
uniform float NodeY[25];
uniform float NodeZ[25];
uniform float NodeStages[25];
uniform float NodeAges[25];

out vec3 viewPosition;
out vec3 viewNormal;
out vec3 fieldPosition;
out vec2 texCoord;
out float param1;
out float param2;
out float emergence;
out float stage;
out float twistFactor;
flat out int material;
flat out int nodeId;

mat2 rot2(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, -s, s, c);
}

void main() {
    material = int(Color.r * 255.0 + 0.5);
    param1 = Color.g;
    param2 = Color.b;
    nodeId = clamp(int(Color.a * 255.0 + 0.5), 0, 24);
    stage = NodeStages[nodeId];
    texCoord = UV0;
    twistFactor = 0.0;

    vec3 root = vec3(NodeX[nodeId], NodeY[nodeId], NodeZ[nodeId]);
    float age = NodeAges[nodeId];
    // 舒缓有机呼吸（与 4t 伤害律动解耦，彻底消除 5Hz 频闪）
    float breath = 0.5 + 0.5 * sin(TimeSeconds * 3.1 + float(nodeId) * 0.9);
    vec3 p = Position;
    vec3 nrm = Normal;
    emergence = 1.0;

    // 18 = 湮灭奇点黑洞球(p2<0.5, FinaleAge 0-19t) / 终幕内层纯黑吞光爆核(p2>=0.5, FinaleAge 20-34t)
    if (material == 18) {
        if (Cancelled > 0.5 || FinaleAge < 0.0) {
            emergence = 0.0;
            p = Crown;
        } else if (param2 < 0.5) {
            // Act 4 终幕蓄极：在 Crown 处坍缩成形的纯黑反物质奇点球，第19t微收束颤动
            if (FinaleAge >= 20.0) {
                emergence = 0.0;
                p = Crown;
            } else {
                float grow = smoothstep(0.5, 17.5, FinaleAge);
                float pinch = 1.0 - 0.22 * smoothstep(18.6, 19.95, FinaleAge);
                float jitter = sin(TimeSeconds * 48.0 + Position.y * 9.0 + Position.x * 7.0) * 0.035 * grow;
                float r = (0.18 + (1.02 + 0.42 * Charge) * pow(grow, 0.85)) * pinch;
                vec3 spun = Position;
                spun.xz = rot2(FinaleAge * 0.14) * spun.xz;
                nrm.xz = rot2(FinaleAge * 0.14) * nrm.xz;
                p = Crown + spun * (r + jitter);
                emergence = smoothstep(0.2, 3.0, FinaleAge);
                twistFactor = grow;
            }
        } else {
            // Act 5 第20t：内层纯黑吞光核猛烈炸开并在 26-34t 碎解
            if (FinaleAge < 20.0 || FinaleAge >= 35.0) {
                emergence = 0.0;
                p = Crown;
            } else {
                float bAge = FinaleAge - 20.0;
                float expT = smoothstep(0.0, 6.5, bAge + 0.35);
                float centerR = min(16.0, Radius + GrowthStep * NodeStages[0]) * CenterRangeScale;
                vec3 burstCenter = mix(Crown, root + vec3(0.0, 0.35, 0.0), smoothstep(0.0, 7.0, bAge));
                float r = max(0.35, centerR * 0.46 * expT);
                vec3 spun = Position;
                spun.xz = rot2(-bAge * 0.08) * spun.xz;
                nrm.xz = rot2(-bAge * 0.08) * nrm.xz;
                p = burstCenter + spun * r;
                emergence = 1.0 - smoothstep(7.5, 14.5, bAge);
                twistFactor = smoothstep(0.0, 14.5, bAge);
            }
        }
    } else if (material == 7) {
        // 克利弗魔树荆棘根须外皮
        float g = smoothstep(0.0, 12.0, age);
        emergence = g;
        if (FinaleAge >= 0.0) {
            if (Cancelled > 0.5) {
                emergence *= 1.0 - smoothstep(0.0, 10.0, FinaleAge);
                p.y -= smoothstep(0.0, 10.0, FinaleAge) * 0.25;
            } else {
                emergence *= 1.0 - smoothstep(20.0, 32.0, FinaleAge);
            }
        }
    } else {
        // 实体花部：2=荆棘茎, 3=暗血泼墨肉萼, 9=纯黑虚无奇点核, 15=上升黑墨刺背衬
        bool isCenter = (nodeId == 0);
        float openT = isCenter ? Reveal : smoothstep(0.0, 12.0, age);
        vec3 rel = Position - root;

        // 0-12t 破茧爆发节奏（梅瑟莫暗火式骤开）
        float growth = 1.0;
        if (material == 9) {
            growth = smoothstep(0.0, 0.45, openT);
            float coreBoost = (isCenter ? (1.0 + Charge * 0.35 + breath * 0.05) : (1.0 + breath * 0.04));
            vec3 cOff = Position - (isCenter ? Crown : (root + vec3(0.0, (0.88 * (0.58 + stage * 0.24)), 0.0)));
            if (isCenter) {
                p = Crown + cOff * (growth * coreBoost);
            } else {
                p = root + rel * (growth * coreBoost);
            }
        } else {
            if (material == 3) {
                // 三层彼岸花瓣平滑破茧舒展：未完全展开时向心拢起，展开后保持离地高度
                float fold = 1.0 - smoothstep(0.08, 0.88, openT);
                growth = smoothstep(0.02, 0.72, openT);
                rel.xz *= mix(1.0, 0.28, fold);
                rel.y += fold * param1 * (isCenter ? 0.65 : 0.22);
            } else if (material == 15) {
                growth = smoothstep(0.16, 0.82, openT);
                rel.y *= mix(0.25, 1.0, growth);
            } else {
                growth = smoothstep(0.0, 0.52, openT);
            }
            // 有机微幅缓摇（零高频抖动）
            float phase = dot(root.xz, vec2(11.3, 7.9)) + param2 * 6.283185;
            float swayAmp = (material == 2 ? 0.006 : 0.018) * max(0.0, rel.y);
            rel.xz += vec2(sin(TimeSeconds * 1.25 + phase), cos(TimeSeconds * 0.98 + phase)) * swayAmp;
            p = root + rel * growth;
        }

        // 终幕 / 提前取消形变
        float collapse = 1.0;
        if (FinaleAge >= 0.0) {
            if (Cancelled > 0.5) {
                float cT = smoothstep(0.0, 10.0, FinaleAge);
                collapse = 1.0 - cT;
                p.y -= cT * param1 * (isCenter ? 0.9 : 0.35);
                p = mix(root, p, mix(0.62, 1.0, collapse));
                twistFactor = cT;
            } else if (!isCenter) {
                // 子花在 0-10t 迅速失血黑化枯缩
                float wT = smoothstep(0.0, 10.0, FinaleAge);
                collapse = 1.0 - wT;
                p.y -= wT * param1 * 0.45;
                p = mix(root, p, mix(0.38, 1.0, collapse));
                twistFactor = wT;
            } else {
                // 母花在 0-19t 向 Crown 剧烈绞合坍缩；20t 瞬间交由湮灭黑洞球与爆破罩接管
                if (FinaleAge >= 20.0) {
                    collapse = 0.0;
                } else {
                    float cT = smoothstep(0.0, 19.2, FinaleAge);
                    twistFactor = cT;
                    if (material == 2) {
                        float h = clamp((p.y - root.y) / max(0.001, Crown.y - root.y), 0.0, 1.0);
                        vec3 axis = mix(root, Crown, h);
                        p.xz = mix(axis.xz, p.xz, 1.0 - cT * 0.85);
                        collapse = 1.0 - smoothstep(17.5, 20.0, FinaleAge);
                    } else if (material == 9) {
                        // 母花虚无核平滑融入正在膨胀的奇点球
                        vec3 off = p - Crown;
                        p = Crown + off * (1.0 - 0.55 * smoothstep(14.0, 20.0, FinaleAge));
                        collapse = 1.0 - smoothstep(16.0, 20.0, FinaleAge);
                    } else {
                        // 肉萼(3)与黑墨背刺(15)向内剧烈螺旋绞合入 Crown！
                        vec3 off = p - Crown;
                        float spin = cT * cT * (material == 3 ? 2.15 : -2.65) * (0.45 + 0.55 * param1);
                        off.xz = rot2(spin) * off.xz;
                        nrm.xz = rot2(spin) * nrm.xz;
                        float squeeze = 1.0 - 0.86 * pow(cT, 1.35);
                        p = Crown + off * squeeze;
                        collapse = 1.0 - smoothstep(18.0, 20.0, FinaleAge);
                    }
                }
            }
        }
        emergence = clamp(openT * 1.6, 0.0, 1.0) * collapse;
        if (isCenter && FinaleAge < 0.0) {
            emergence = max(emergence, 0.65 + 0.35 * Reveal);
        }
    }

    fieldPosition = p;
    vec4 view = ModelViewMat * FieldMat * vec4(p, 1.0);
    viewPosition = view.xyz;
    viewNormal = normalize(mat3(ModelViewMat * FieldMat) * nrm);
    gl_Position = ProjMat * view;
}
