#version 150
uniform float Gain;
in vec2 uv;
out vec4 fragColor;
void main() {
    float r = length(uv);
    float core = exp(-r*r*39.0);
    float halo = exp(-r*r*8.5)*0.22*(1.0-smoothstep(0.65,1.0,r));
    float horizontal = exp(-abs(uv.y)*110.0)*exp(-abs(uv.x)*4.5)*0.22;
    fragColor = vec4((vec3(1.0,0.79,0.35)*core+vec3(1.0,0.23,0.012)*(halo+horizontal))*Gain,0.0);
}
