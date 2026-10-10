#version 150

in vec3 Position;

void main() {
    // 独立 POST_WORLD 全屏网格；矩阵用于片元重建，不能再次变换 NDC。
    gl_Position = vec4(Position.xy, 0.0, 1.0);
}
