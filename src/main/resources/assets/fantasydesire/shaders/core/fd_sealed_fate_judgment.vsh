#version 150
in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float SigilCharge;
uniform float HammerFlash;
uniform float PillarIntensity;
uniform float ShockExpand;
uniform float Dissolve;
uniform float AnimTime;
uniform float Seed;

#moj_import <fantasydesire:fd_sealed_fate_common.glsl>

out vec2 vUV;
flat out int vPart;
flat out float vPartIndex;

void main() {
    int slice = gl_VertexID / 6;
    vUV = UV0 * 2.0 - 1.0; // [-1, 1]^2
    vPartIndex = float(slice);

    if (Dissolve >= 0.999) {
        vPart = -1;
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    if (slice == 0) {
        // Part 0：地面「尘封天命 · 九钉锁印」与第三拍十字断界冲击环
        vPart = 0;
        float r = mix(3.6, 8.8, ShockExpand);
        vec3 wp = vec3(vUV.x * r, 0.04, vUV.y * r);
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
    } else if (slice == 1) {
        // Part 1：高空「先驱王座 · 天命星门」（裁决主枪自此零延迟贯下）
        vPart = 1;
        float gateScale = 4.6 * smoothstep(0.0, 0.35, max(SigilCharge, PillarIntensity));
        vec3 wp = vec3(vUV.x * gateScale, 10.6, vUV.y * gateScale);
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
    } else if (slice >= 2 && slice < 18) {
        // Part 2：16 片径向交错立体棱面构成的「尘封天命 · 苍穹裁决主枪柱」（零延迟贯通天地）
        vPart = 2;
        if (PillarIntensity <= 0.002) {
            vPart = -1;
            gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
            return;
        }
        float planeIdx = float(slice - 2);
        float ang = planeIdx * (SF_PI / 16.0);
        float halfWidth = 1.85;
        float y = mix(-0.15, 10.8, UV0.y);
        vec3 wp = vec3(cos(ang) * vUV.x * halfWidth, y, sin(ang) * vUV.x * halfWidth);
        gl_Position = ProjMat * (ModelViewMat * vec4(wp, 1.0));
    } else {
        // Part 3：三拍重锤深楔与贯爆瞬间的变形宽银幕十字星闪（朝向相机）
        vPart = 3;
        float flashPower = max(HammerFlash, PillarIntensity * (1.0 - smoothstep(0.0, 0.38, ShockExpand)));
        if (flashPower <= 0.005) {
            vPart = -1;
            gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
            return;
        }
        float subIdx = float(slice - 18);
        float centerY = (subIdx < 2.0) ? 1.15 : ((subIdx < 4.0) ? 0.18 : 10.5);
        vec4 viewCenter = ModelViewMat * vec4(0.0, centerY, 0.0, 1.0);
        float rot = (int(subIdx) % 2 == 0) ? 0.0 : 0.785398;
        mat2 rm = mat2(cos(rot), -sin(rot), sin(rot), cos(rot));
        vec2 span = vec2(4.2, 1.55) * (0.55 + 0.55 * flashPower);
        viewCenter.xy += rm * (vUV * span);
        gl_Position = ProjMat * viewCenter;
    }
}
