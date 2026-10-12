#version 150

in vec3 Position;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float TimeTicks; // 游戏刻，预览秒数乘以 20；角速度为每刻 2 度。
uniform int Flying;
uniform int VerticesPerBlade;
out vec2 texCoord;
out vec4 bladeColor;

vec3 rx(vec3 p, float degrees) {
    float a = radians(degrees), c = cos(a), s = sin(a);
    return vec3(p.x, c * p.y - s * p.z, s * p.y + c * p.z);
}
vec3 ry(vec3 p, float degrees) {
    float a = radians(degrees), c = cos(a), s = sin(a);
    return vec3(c * p.x + s * p.z, p.y, -s * p.x + c * p.z);
}
vec3 rz(vec3 p, float degrees) {
    float a = radians(degrees), c = cos(a), s = sin(a);
    return vec3(c * p.x - s * p.y, s * p.x + c * p.y, p.z);
}

void main() {
    // 原样复现 CometBladeLayer 的 PoseStack 后乘顺序；每个 OBJ 副本对应一柄剑。
    int blade = gl_VertexID / max(VerticesPerBlade, 1);
    float time = TimeTicks * 2.0;
    vec3 p;
    if (blade == 0) {
        p = rx(ry(Position * 0.0075, 180.0), 90.0) + vec3(0.0, 0.35, 0.45);
        if (Flying != 0) p += vec3(0.0, 0.75, -0.2);
        bladeColor = vec4(136.0 / 255.0, 170.0 / 255.0, 1.0, 1.0);
    } else if (blade <= 8) {
        float angle = time + float(blade - 1) * 45.0;
        if (Flying != 0) {
            p = ry(rx(Position * 0.00225, -60.0) + vec3(0.0, 0.0, 1.0), angle) + vec3(0.0, 0.7, 0.0);
        } else {
            float radius = 1.0 - pow(sin(2.0 * radians(angle)), 2.0) * 0.5;
            p = rx(ry(Position * 0.00225, 90.0 - angle), 90.0)
                + vec3(cos(radians(angle)) * radius, -sin(radians(angle)) * radius, 0.0)
                + vec3(0.0, 0.35, 0.65);
        }
        bladeColor = vec4(0.0, 1.0, 1.0, 1.0);
    } else {
        float angle = time + float(blade - 9) * 90.0;
        if (Flying != 0) {
            p = ry(rx(Position * 0.0045, 70.0) + vec3(0.0, 0.0, -0.5), -angle) + vec3(0.0, -0.5, 0.0);
        } else {
            p = rx(ry(rz(Position * 0.00375, angle * 4.0), angle), 90.0)
                + vec3(-sin(radians(angle)) * 0.8, cos(radians(angle)) * 0.8, 0.0)
                + vec3(0.0, 0.35, 0.55);
        }
        bladeColor = vec4(1.0, 1.0, 0.0, 1.0);
    }
    // 玩家模型 Y 向下，公共工具世界 Y 向上；quad 宿主平移与 scale 由预览配置控制。
    p.y = -p.y;
    gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
    texCoord = UV0;
}
