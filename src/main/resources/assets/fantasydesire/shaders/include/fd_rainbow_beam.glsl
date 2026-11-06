// 虹彩轰击与七曜棱镜共用的有限体积光束。位置/宽度单位为格，time 为游戏秒。
// tint 为单色/混合色；rainbow=1 使用原虹彩光谱，0 保留带横向色差的输入颜色。
vec3 fdBeamSpectrum(float h) {
    vec3 c = .5 + .5 * cos(6.28318530718 * (h + vec3(0, .666667, .333333)));
    return pow(c, vec3(1.65)) * .995 + .005;
}
float fdBeamGauss(float d, float width) {
    float q = d / max(width, .0001);
    return exp(-q * q);
}
vec2 fdBeamInterval(vec3 ro, vec3 rd, vec3 start, vec3 axis, float extent, float radius) {
    vec3 p = ro - start;
    float u = dot(p, axis), v = dot(rd, axis);
    vec3 radialP = p - axis * u, radialD = rd - axis * v;
    float a = dot(radialD, radialD), b = dot(radialP, radialD);
    float c = dot(radialP, radialP) - radius * radius;
    vec2 range = vec2(-10000, 10000);
    if (a < 1e-8) { if (c > 0.0) return vec2(1, -1); }
    else {
        float h = b * b - a * c;
        if (h <= 0.0) return vec2(1, -1);
        range = vec2(-b - sqrt(h), -b + sqrt(h)) / a;
    }
    if (abs(v) < 1e-7) { if (u < 0.0 || u > extent) return vec2(1, -1); }
    else {
        vec2 caps = vec2(-u, extent - u) / v;
        range = vec2(max(range.x, min(caps.x, caps.y)), min(range.y, max(caps.x, caps.y)));
    }
    return range;
}
vec3 fdRainbowBeam(vec3 ro, vec3 rd, float limit, vec3 start, vec3 end,
        float sc, float time, vec3 tint, float rainbow, int raySteps) {
    vec3 delta = end - start;
    float extent = length(delta);
    if (extent < .001 || sc < .001) return vec3(0);
    vec3 axis = delta / extent;
    float signY = axis.y < 0.0 ? -1.0 : 1.0;
    float a = -1.0 / (signY + axis.y), b = axis.x * axis.z * a;
    vec3 side = vec3(1.0 + signY * axis.x * axis.x * a, -signY * axis.x, signY * b);
    vec3 up = cross(side, axis);
    vec2 range = fdBeamInterval(ro, rd, start, axis, extent, 2.4 * sc);
    range = vec2(max(range.x, 0.0), min(range.y, limit));
    if (range.y <= range.x) return vec3(0);
    int steps = clamp(raySteps, 32, 128);
    float stride = (range.y - range.x) / float(steps);
    vec3 sum = vec3(0);
    for (int i = 0; i < 128; ++i) {
        if (i >= steps) break;
        vec3 p = ro + rd * (range.x + (float(i) + .5) * stride) - start;
        float z = dot(p, axis);
        vec2 q = vec2(dot(p, side), dot(p, up)) / sc;
        float radius = length(q);
        float ripple = sin(z * 10.0 / sc - time * 43.0);
        float width = .57 + .04 * ripple + .025 * sin(z * 23.0 / sc + time * 19.0);
        float core = fdBeamGauss(radius, width * .28);
        float body = fdBeamGauss(radius, width) * (.82 + .18 * sin(z * 65.0 / sc - time * 110.0));
        float mantle = fdBeamGauss(radius - .62, .21);
        // 单色保留本色，以 RGB 不同的横向相位形成边缘色差；完整七色恢复原虹彩谱。
        vec3 dispersion = .80 + .20 * cos(q.x * 2.2 + vec3(-.9, 0, .9));
        vec3 color = mix(tint * dispersion, fdBeamSpectrum(q.x * .58 + z * .055 / sc - time * .12), rainbow);
        vec3 coreColor = mix(mix(tint, vec3(1), .22), vec3(1, .97, .91), rainbow);
        vec3 haloColor = mix(tint, fdBeamSpectrum(z * .04 - time * .08), rainbow);
        float edgeFade = 1.0 - smoothstep(1.7, 2.4, radius);
        float cap = smoothstep(0.0, .15 * sc, z) * (1.0 - smoothstep(extent - .18 * sc, extent, z));
        sum += (coreColor * core * 24.0 + color * (body * 5.5 + mantle * 1.4)
                + haloColor * fdBeamGauss(radius, 1.45) * .075) * edgeFade * cap * stride / sc;
    }
    return sum;
}
