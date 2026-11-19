#version 150
in vec2 uv;
in vec3 normalView;
in vec3 viewPosition;
in vec3 tint;
flat in float age;
flat in float progress;
flat in float visible;
uniform sampler2D MainTex;
uniform float LayerAge;
out vec4 fragColor;

void main() {
    if (visible <= 0.0) discard;
    // SH_WindExplosion 的实际连接：贴图 + abs(N dot V)^2 + 三段 smoothstep。
    // 原材质 _pow=0，所以顶点法线方向的正弦位移为零。
    float facing = pow(abs(dot(normalize(normalView), normalize(-viewPosition))), 2.0);
    float rimMask = smoothstep(0.0, 1.16, 1.0 - facing);
    float sampleValue = texture(MainTex, uv * vec2(2.0, 4.0) + LayerAge * vec2(2.0, -3.0)).r;
    float hardShape = smoothstep(0.48, 0.72, sampleValue * (1.0 - rimMask) + rimMask);
    float dissolveAmount = 1.0 - visible;
    float threshold = mix(-0.21, 1.0, dissolveAmount);
    float erosion = smoothstep(threshold, threshold + 0.21, sampleValue);
    float alpha = clamp(erosion * smoothstep(0.0, 0.36, facing), 0.0, 1.0);
    vec3 sourceColor = vec3(0.121840514, 0.6981132, 0.5444405);
    vec3 color = vec3(hardShape) + sourceColor * (1.0 - hardShape) + sourceColor * pow(facing, 6.36);
    fragColor = vec4(color, alpha);
}
