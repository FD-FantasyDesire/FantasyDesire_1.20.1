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
out float animPhase;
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
    animPhase = 0.0;

    vec3 root = vec3(NodeX[nodeId], NodeY[nodeId], NodeZ[nodeId]);
    float age = NodeAges[nodeId];
    vec3 p = Position;
    vec3 nrm = Normal;
    emergence = 1.0;

    if (material == 4) {
        // 荧光猩红向上锋利倒钩血丝冠
        bool isCenter = (nodeId == 0);
        float openT = isCenter ? Reveal : smoothstep(0.0, 12.0, age);
        float whip = smoothstep(0.14, 0.96, openT);
        vec3 rel = Position - root;
        // 0-12t 展开：从花心向外甩出并猛然勾起
        float fold = 1.0 - whip;
        rel.xz *= mix(1.0, 0.22, fold);
        rel.y *= mix(1.0, 0.35, fold);
        float phase = dot(root.xz, vec2(12.17, 9.38)) + param2 * 6.283185;
        rel.xz += vec2(sin(TimeSeconds * 1.9 + phase + param1 * 2.5), cos(TimeSeconds * 1.6 + phase)) * 0.032 * max(0.0, rel.y);
        p = root + rel * mix(0.35, 1.0, whip);

        float collapse = 1.0;
        if (FinaleAge >= 0.0) {
            if (Cancelled > 0.5) {
                float cT = smoothstep(0.0, 10.0, FinaleAge);
                collapse = 1.0 - cT;
                p.y -= cT * param1 * (isCenter ? 0.8 : 0.3);
                p = mix(root, p, mix(0.55, 1.0, collapse));
                animPhase = cT;
            } else if (!isCenter) {
                float wT = smoothstep(0.0, 10.0, FinaleAge);
                collapse = 1.0 - wT;
                p.y -= wT * param1 * 0.4;
                p = mix(root, p, mix(0.35, 1.0, collapse));
                animPhase = wT;
            } else {
                // 母花所有猩红倒钩血丝在 0-19t 向 Crown 剧烈螺旋绞合坍缩！
                if (FinaleAge >= 20.0) {
                    collapse = 0.0;
                } else {
                    float cT = smoothstep(0.0, 19.3, FinaleAge);
                    animPhase = cT;
                    vec3 off = p - Crown;
                    float spin = cT * cT * 3.15 * (0.35 + 0.65 * param1);
                    off.xz = rot2(spin) * off.xz;
                    nrm.xz = rot2(spin) * nrm.xz;
                    float squeeze = 1.0 - 0.90 * pow(cT, 1.45);
                    p = Crown + off * squeeze;
                    collapse = 1.0 - smoothstep(18.2, 20.0, FinaleAge);
                }
            }
        }
        emergence = whip * collapse;
        if (isCenter && FinaleAge < 0.0) {
            emergence = max(emergence, smoothstep(0.05, 0.45, Reveal));
        }
    } else if (material == 1) {
        // 笔直紧绷的刺目猩红缚灵细绳（高频紧绷震颤）
        if (FinaleAge >= 0.0) {
            emergence = 0.0;
        } else {
            float vib = sin(TimeSeconds * 58.0 + param1 * 22.0 + float(nodeId) * 3.1) * 0.014 * sin(3.14159 * param1);
            p += Normal * vib;
        }
    } else if (material == 16) {
        // 缠绕痉挛的黑影触须（不规则剧烈痉挛抽动）
        if (FinaleAge >= 0.0) {
            emergence = 0.0;
        } else {
            float env = sin(3.14159 * param1);
            float spasm = sin(TimeSeconds * 21.0 + param1 * 28.0 + param2 * 19.0)
                        + 0.45 * cos(TimeSeconds * 37.0 - param1 * 17.0);
            p += Normal * (spasm * 0.036 * env);
        }
    } else if (material == 17) {
        // 猎物胸口黑芯猩红裂星死印（外环自转、内星随舒缓呼吸脉动，零频闪）
        if (FinaleAge >= 0.0) {
            emergence = 0.0;
        } else {
            animPhase = 0.5 + 0.5 * sin(TimeSeconds * 3.1 + float(nodeId));
        }
    } else if (material == 14) {
        // 克利弗魔树根须奔涌猩红血浆覆盖流
        emergence = smoothstep(0.0, 12.0, age);
        if (FinaleAge >= 0.0) {
            if (Cancelled > 0.5) emergence *= 1.0 - smoothstep(0.0, 8.0, FinaleAge);
            else emergence *= 1.0 - smoothstep(20.0, 30.0, FinaleAge);
        }
    } else if (material == 19) {
        // Act 4 终幕蓄极：奇点红电日冕与向心引力血丝（FinaleAge 0-19.99t）
        if (Cancelled > 0.5 || FinaleAge < 0.0 || FinaleAge >= 20.0) {
            emergence = 0.0;
            p = Crown;
        } else {
            float grow = smoothstep(0.5, 17.8, FinaleAge);
            float pinch = 1.0 - 0.26 * smoothstep(18.5, 19.95, FinaleAge);
            float r = (0.35 + (1.05 + 0.42 * Charge) * grow) * pinch;
            vec3 spun = Position;
            float spinSpeed = (param2 > 0.24 && param2 < 0.81) ? -FinaleAge * 0.22 : FinaleAge * 0.19;
            spun.xz = rot2(spinSpeed) * spun.xz;
            nrm.xz = rot2(spinSpeed) * nrm.xz;
            p = Crown + spun * r;
            emergence = smoothstep(0.4, 4.0, FinaleAge);
            animPhase = grow;
        }
    } else if (material == 11) {
        // Act 5 第20t：外层狂暴泼墨猩红倒钩裂痕罩（准确膨胀至冻结中心花伤害半径 nodeRadius(0)）
        if (Cancelled > 0.5 || FinaleAge < 20.0 || FinaleAge >= 40.0) {
            emergence = 0.0;
            p = Crown;
        } else {
            float bAge = FinaleAge - 20.0;
            float expT = smoothstep(0.0, 7.5, bAge + 0.45);
            float centerR = min(16.0, Radius + GrowthStep * NodeStages[0]) * CenterRangeScale;
            vec3 burstCenter = mix(Crown, root + vec3(0.0, 0.15, 0.0), smoothstep(0.0, 6.5, bAge));
            float r = max(0.5, centerR * mix(0.14, 1.02, expT));
            vec3 spun = Position;
            float spin = bAge * (param2 > 0.5 ? 0.055 : -0.028);
            spun.xz = rot2(spin) * spun.xz;
            nrm.xz = rot2(spin) * nrm.xz;
            // 27-40t 轻微向外掀裂飘散
            float drift = smoothstep(7.0, 20.0, bAge);
            p = burstCenter + spun * (r * (1.0 + drift * 0.12)) + vec3(0.0, drift * 0.9 * param1, 0.0);
            emergence = smoothstep(0.0, 0.6, bAge + 0.35) * (1.0 - smoothstep(13.5, 20.0, bAge));
            animPhase = clamp(bAge / 20.0, 0.0, 1.0);
        }
    } else if (material == 20) {
        // Act 5 第20t：贴地席卷全结算半径的黑红血浪激波环
        if (Cancelled > 0.5 || FinaleAge < 20.0 || FinaleAge >= 37.0) {
            emergence = 0.0;
            p = root;
        } else {
            float bAge = FinaleAge - 20.0;
            float travel = smoothstep(0.0, 11.5, bAge + 0.35);
            float centerR = min(16.0, Radius + GrowthStep * NodeStages[0]) * CenterRangeScale;
            float ringR = mix(0.85, centerR * 1.04, travel);
            float crestH = mix(0.65, 2.45, smoothstep(0.0, 3.5, bAge)) * (1.0 - 0.65 * smoothstep(5.0, 15.5, bAge));
            vec3 spun = Position;
            spun.xz = rot2(bAge * 0.04) * spun.xz;
            p = vec3(root.x + spun.x * ringR, root.y + 0.05 + spun.y * crestH, root.z + spun.z * ringR);
            emergence = smoothstep(0.0, 0.5, bAge + 0.35) * (1.0 - smoothstep(9.5, 16.5, bAge));
            animPhase = clamp(bAge / 16.5, 0.0, 1.0);
        }
    } else if (material == 5 || material == 10) {
        // 百合星(5) 与 黑红泼墨拖尾(10)
        // param1 >= 0.25 或 FinaleAge >= 20t 标记 Act 5 飞散百合星屑与余烬（支持 ShaderLab 静态预览网格动态辐射炸散）
        if ((material == 5 && param1 >= 0.25) || (material == 10 && FinaleAge >= 20.0)) {
            if (Cancelled > 0.5 || FinaleAge < 20.0 || FinaleAge >= 40.0) {
                emergence = 0.0;
                p = Crown;
            } else {
                float bAge = FinaleAge - 20.0;
                // 延迟 1.8t 错峰由爆破球壳外缘飞出，杜绝第 20t 瞬间在球心扎堆成诡异八瓣贴片！
                float fly = smoothstep(0.0, 17.5, bAge);
                vec3 outVec = Position - Crown;
                float scaleSpread = mix(0.52, 1.24, pow(fly, 0.72));
                p = Crown + outVec * scaleSpread + vec3(0.0, fly * (0.7 + param2 * 1.6), 0.0);
                emergence = smoothstep(1.6, 4.6, bAge) * (1.0 - smoothstep(12.0, 19.8, bAge));
                animPhase = clamp(bAge / 20.0, 0.0, 1.0);
            }
        } else {
            // 噬魂归流 / 终幕汇聚百合星
            if (Cancelled > 0.5) emergence = 0.0;
        }
    }

    fieldPosition = p;
    vec4 view = ModelViewMat * FieldMat * vec4(p, 1.0);
    viewPosition = view.xyz;
    viewNormal = normalize(mat3(ModelViewMat * FieldMat) * nrm);
    gl_Position = ProjMat * view;
}
