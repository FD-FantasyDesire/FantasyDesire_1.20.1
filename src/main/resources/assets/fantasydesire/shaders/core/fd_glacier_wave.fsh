#version 150

uniform vec3 CameraPosition;
uniform vec3 CenterPoint;
uniform float Age;
uniform float DisappearanceStart;
uniform float DisappearanceDuration;
in vec3 worldPosition;
in vec2 detailUV;
in float localAge;
in float waveAge;

flat in int material;
flat in float crystalSeed;
out vec4 fragColor;

float hash(vec3 p) { return fract(sin(dot(p, vec3(127.1,311.7,74.7))) * 43758.5453); }
float noise(vec3 p) {
    vec3 i=floor(p), f=fract(p); f=f*f*(3.0-2.0*f);
    return mix(mix(mix(hash(i),hash(i+vec3(1,0,0)),f.x),mix(hash(i+vec3(0,1,0)),hash(i+vec3(1,1,0)),f.x),f.y),
               mix(mix(hash(i+vec3(0,0,1)),hash(i+vec3(1,0,1)),f.x),mix(hash(i+vec3(0,1,1)),hash(i+vec3(1,1,1)),f.x),f.y),f.z);
}

void main() {
    vec3 effectPosition = worldPosition - CenterPoint; // 随相机平移抵消，固定晶面纹理。
    if (waveAge < 0.0 || waveAge >= 5.0) discard;

    if (material == 2) {
        if (localAge <= 0.0) discard;
        float radius = length(detailUV);
        float turbulence = noise(vec3(detailUV * 3.8, crystalSeed * 9.0 + localAge * 0.55));
        float cloudEdge = mix(0.52, 0.76, turbulence);
        // 在 billboard 的矩形边界前将雾片透明度衰减到零，避免方形剪切边。
        float softEdge = 1.0 - smoothstep(cloudEdge, 1.0, radius);
        float rise = smoothstep(0.0, 0.12, localAge);
        float fade = 1.0 - smoothstep(DisappearanceStart,
                DisappearanceStart + max(DisappearanceDuration, 0.001), Age);
        float alpha = softEdge * (0.15 + turbulence * 0.19) * rise * fade;
        if (alpha < 0.012) discard;
        vec3 mistColor = mix(vec3(0.38,0.62,0.69), vec3(0.72,0.88,0.91), turbulence);
        fragColor = vec4(mistColor, alpha);
        return;
    }
    if (material == 1) {
        float grow = smoothstep(0.0, 0.16, localAge);
        float retreat = 1.0 - smoothstep(DisappearanceStart,
                DisappearanceStart + max(DisappearanceDuration, 0.001), Age);
        float edge = 1.0 - smoothstep(0.62, 1.0, abs(detailUV.y));
        float grain = noise(vec3(detailUV.x * 2.2, effectPosition.xz * 1.7));
        float alpha = (0.10 + grain * 0.13) * edge * grow * retreat;
        if (alpha < 0.012) discard;
        vec3 color = mix(vec3(0.12,0.32,0.40), vec3(0.48,0.74,0.80), grain);
        fragColor = vec4(color, alpha);
        return;
    }
    if (localAge <= 0.0) discard;

    vec3 n = normalize(cross(dFdx(worldPosition), dFdy(worldPosition)));
    if (!gl_FrontFacing) n = -n;
    vec3 viewDir = normalize(CameraPosition - worldPosition);
    vec3 lightDir = normalize(vec3(-0.35, 0.84, 0.42));
    float diffuse = max(dot(n, lightDir), 0.0);
    float fresnel = pow(1.0 - max(dot(n, viewDir), 0.0), 2.4);
    float specular = pow(max(dot(reflect(-lightDir, n), viewDir), 0.0), 36.0);
    float facet = noise(effectPosition * vec3(2.8, 1.7, 3.3) + crystalSeed * 6.0);
    float growthFlash = exp(-localAge * 9.0);
    float dissolve = smoothstep(DisappearanceStart,
            DisappearanceStart + max(DisappearanceDuration, 0.001), Age);
    float dissolveField = noise(effectPosition * 5.3 + crystalSeed * 8.0);
    if (dissolve >= dissolveField) discard;
    vec3 color = mix(vec3(0.13,0.30,0.36), vec3(0.53,0.76,0.81), 0.34 + diffuse * 0.42 + facet * 0.18);
    color = mix(color, vec3(0.78,0.93,0.96), fresnel * 0.50);
    color += vec3(0.52,0.82,0.9) * specular * 0.64;
    color += vec3(0.34,0.76,0.9) * growthFlash * 0.42;
    float veins = pow(max(0.0, 1.0 - abs(sin(effectPosition.y * 8.0 + effectPosition.x * 3.1 + facet * 3.0))), 18.0);
    color += vec3(0.28,0.65,0.73) * veins * 0.3;
    fragColor = vec4(color, 0.96);
}
