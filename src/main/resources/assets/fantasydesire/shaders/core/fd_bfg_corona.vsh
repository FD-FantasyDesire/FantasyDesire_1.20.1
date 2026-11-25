#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 VolumePose;
uniform float Radius;

out vec3 viewNear;
out vec3 viewMid;
out vec4 vertexColor;
flat out vec3 viewCenter;
flat out mat3 viewToLocal;

void main() {
    mat4 localToView = ModelViewMat * VolumePose;
    viewCenter = localToView[3].xyz;
    viewToLocal = transpose(mat3(normalize(localToView[0].xyz), normalize(localToView[1].xyz),
                              normalize(localToView[2].xyz)));
    vec2 lo = vec2(1e6);
    vec2 hi = vec2(-1e6);
    bool nearClip = false;
    bool visible = false;
    // 投影包围盒给出保守覆盖；跨过近裁面时交给片元裁剪。
    for (int i = 0; i < 8; ++i) {
        vec3 corner = vec3((i & 1) != 0 ? 1.0 : -1.0,
                           (i & 2) != 0 ? 1.0 : -1.0,
                           (i & 4) != 0 ? 1.0 : -1.0);
        vec4 clip = ProjMat * vec4(viewCenter + corner * Radius, 1.0);
        nearClip = nearClip || clip.z < -clip.w;
        if (clip.w <= 0.0) continue;
        visible = true;
        vec2 projected = clip.xy / clip.w;
        lo = min(lo, projected);
        hi = max(hi, projected);
    }
    if (nearClip) {
        lo = vec2(-1.0);
        hi = vec2(1.0);
    }
    vec2 ndc = mix(clamp(lo, -1.0, 1.0), clamp(hi, -1.0, 1.0), UV0);
    mat4 unproject = inverse(ProjMat);
    vec4 nearPoint = unproject * vec4(ndc, -1.0, 1.0);
    vec4 midPoint = unproject * vec4(ndc, 0.0, 1.0);
    viewNear = nearPoint.xyz / nearPoint.w;
    viewMid = midPoint.xyz / midPoint.w;
    vertexColor = Color;
    // 硬件深度测试使用片元求得的球体入口。
    gl_Position = vec4(ndc, 0.0, 1.0);
    if (!visible) gl_Position = vec4(2.0, 2.0, 0.0, 1.0);
}
