// 参数使用裂口尺度下的有符号边距；白芯贴住断面，只扰动崩齿和外侧电弧。
vec3 chargedRimColors(vec2 p, float s, float aa, float time, float projected,
        vec3 coronaColor, vec3 arcColor, vec3 coreColor) {
    if (abs(s) > 0.037+aa) return vec3(0);
    float packet = noise(p*26.0+vec2(time*1.7,-time*2.1));
    float rough = noise(p*mix(115.0,78.0,projected)+vec2(-time*3.1,time*2.7));
    float detail = 1.0-smoothstep(0.0017,0.0065,aa);
    float chip = (rough-0.5)*0.0038*detail;
    float width = 0.0011+0.0018*smoothstep(0.27,0.77,packet)*(0.66+0.52*rough)+0.0048*projected;
    float d = abs(s-chip);
    float core = 1.0-smoothstep(max(0.0,width-aa),width+aa,d);
    float corona = (1.0-smoothstep(0.002,0.012+packet*0.006+0.012*projected,d))*(0.27+packet*0.40);
    float spur = smoothstep(0.44-0.17*projected,0.84-0.15*projected,rough)
            *smoothstep(0.40-0.16*projected,0.76-0.09*projected,packet);
    float arc = 1.0-smoothstep(0.0008+0.002*projected,0.0021+aa*0.55+0.0045*projected,
            abs(s-chip-spur*0.031));
    arc *= smoothstep(0.04,0.24,spur);
    return coronaColor*corona + arcColor*arc*(0.83+0.50*projected)
            + coreColor*core*(0.67+packet*0.64+rough*0.25);
}

vec3 chargedRim(vec2 p, float s, float aa, float time, float projected, vec3 edgeColor) {
    vec3 arcColor = mix(edgeColor, vec3(1.0), 0.35 + projected * 0.12);
    vec3 coreColor = mix(edgeColor, vec3(1.0), 0.86);
    return chargedRimColors(p, s, aa, time, projected, edgeColor, arcColor, coreColor);
}

vec3 chargedRim(vec2 p, float s, float aa, float time, float projected) {
    return chargedRimColors(p, s, aa, time, projected,
            vec3(0.13,0.075,1.0), vec3(0.50,0.26+projected*0.20,1.0), vec3(0.87,0.91,1.0));
}

vec3 chargedRim(vec2 p, float s, float aa, float time) {
    return chargedRim(p,s,aa,time,0.0);
}
