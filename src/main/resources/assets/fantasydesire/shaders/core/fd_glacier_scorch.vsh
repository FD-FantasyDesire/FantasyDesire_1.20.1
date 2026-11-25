#version 150

in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Age;
uniform float PropagationTime;
uniform int Mode; // 0=16m贴地裂谷, 1=8m永冻星盘冰环, 2=空中(不绘制地表)
uniform float TerrainHeights[99];
uniform vec3 CenterPoint;
uniform vec3 Direction;

out vec2 scarUV;
out vec2 localPolar;
out float localAge;
flat out int vMode;

const int SCORCH_ROWS = 64;
const float WAVE_LENGTH = 32.0;

float spearHalfWidth(float along) {
    // 起点与 32m 终点均按矛头轮廓自然收束，彻底消除终点的矩形横切宽边！
    float baseW = (0.65 + 4.85 * min(along, 0.88)) * 1.18;
    float startTaper = smoothstep(0.0, 0.06, along) * 0.65 + 0.35;
    float tipT = clamp((along - 0.76) / 0.30, 0.0, 1.0);
    float tipTaper = sqrt(max(1.0 - tipT * tipT, 0.02));
    return baseW * startTaper * tipTaper;
}

float sampleGround(int row, int col) {
    int r = clamp(row, 0, 32);
    int c = clamp(col, 0, 2);
    return TerrainHeights[r * 3 + c];
}

float interpGround(float along, int col) {
    float rowF = clamp(along, 0.0, 1.0) * 32.0;
    int r0 = int(floor(rowF));
    int r1 = min(r0 + 1, 32);
    float h0 = sampleGround(r0, col);
    float h1 = sampleGround(r1, col);
    if (h0 < -1000.0 || h1 < -1000.0) return -1024.0;
    return mix(h0, h1, rowF - float(r0));
}

void main() {
    int copyId = gl_VertexID / 6;
    int corner = gl_VertexID % 6;
    int quadCorner = corner == 3 ? 2 : (corner == 4 ? 3 : (corner == 5 ? 0 : corner));
    vMode = Mode;

    if (Mode == 1) {
        if (copyId > 0) {
            localAge = -1.0;
            scarUV = vec2(0.0);
            localPolar = vec2(0.0);
            gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
            return;
        }
        float extent = 8.35;
        vec2 grid = vec2(
            (quadCorner == 1 || quadCorner == 2) ? 1.0 : -1.0,
            (quadCorner == 2 || quadCorner == 3) ? 1.0 : -1.0
        );
        vec3 world = CenterPoint + vec3(grid.x * extent, 0.03, grid.y * extent);
        scarUV = grid * 0.5 + 0.5;
        localPolar = grid;
        localAge = Age;
        gl_Position = ProjMat * (ModelViewMat * vec4(world, 1.0));
        return;
    }

    if (Mode != 0 || copyId >= SCORCH_ROWS * 2) {
        localAge = -1.0;
        scarUV = vec2(0.0);
        localPolar = vec2(0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    // 48 行 × 2 侧带 = 96 面片，延伸至 1.08 (17.28m) 供矛尖冰脉自然收尖消隐
    int row = copyId / 2;
    int sideStrip = copyId % 2;

    float a0 = (float(row) / float(SCORCH_ROWS)) * 1.06;
    float a1 = (float(row + 1) / float(SCORCH_ROWS)) * 1.06;
    int c0 = sideStrip;
    int c1 = sideStrip + 1;

    float h00 = interpGround(a0, c0);
    float h10 = interpGround(a0, c1);
    float h01 = interpGround(a1, c0);
    float h11 = interpGround(a1, c1);
    if (h00 < -1000.0 || h10 < -1000.0 || h01 < -1000.0 || h11 < -1000.0) {
        localAge = -1.0;
        scarUV = vec2(0.0);
        localPolar = vec2(0.0);
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    float along = (quadCorner == 0 || quadCorner == 1) ? a0 : a1;
    int cSel = (quadCorner == 0 || quadCorner == 3) ? c0 : c1;
    float across = float(cSel - 1);
    float h = interpGround(along, cSel);

    vec3 axis = normalize(Direction);
    vec3 ref = abs(axis.y) > 0.98 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
    vec3 side = normalize(cross(axis, ref));

    vec3 world = CenterPoint + axis * (along * WAVE_LENGTH) + side * (across * spearHalfWidth(along)) + vec3(0.0, h + 0.025, 0.0);
    scarUV = vec2(along, across * 0.5 + 0.5);
    localPolar = vec2(along, across);
    localAge = Age;
    gl_Position = ProjMat * (ModelViewMat * vec4(world, 1.0));
}
