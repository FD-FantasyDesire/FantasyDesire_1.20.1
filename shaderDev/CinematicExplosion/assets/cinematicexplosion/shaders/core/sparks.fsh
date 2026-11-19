#version 150
uniform float Gain;
in vec2 uv;
flat in float visibility;
flat in float randomValue;
out vec4 fragColor;
void main() {
    float mask = exp(-pow((uv.y-0.5)*3.6,2.0))*sin(uv.x*3.14159265);
    vec3 color = mix(vec3(1.0,0.13,0.006),vec3(1.0,0.70,0.16),randomValue);
    fragColor = vec4(color*mask*visibility*Gain,0.0);
}
