// 原虹彩轰击的等离子、冲击壳、接收面和裂纹材质，由正式轰击与七曜棱镜共用。
// 输入为格、游戏秒；依赖 fd_rainbow_common.glsl 的公共参数。
uniform int RaySteps;
vec2 sphereInterval(vec3 ro, vec3 rd, vec3 center, float radius) {
    vec3 p = ro - center;
    float b = dot(p, rd), h = b * b - dot(p, p) + radius * radius;
    if (h <= 0.0) return vec2(1.0, -1.0);
    h = sqrt(h);
    return vec2(-b - h, -b + h);
}
vec3 plasmaLight(vec3 ro, vec3 rd, float limit, float t, vec3 center, float radius, float strength, bool impact) {
    if (strength <= 0.0) return vec3(0);
    float sc = safeScale();
    vec2 range = sphereInterval(ro, rd, center, radius * sc);
    range = vec2(max(range.x,0.0), min(range.y, limit));
    if (range.y <= range.x) return vec3(0);
    int count = clamp(RaySteps / 2, 20, 56);
    float stride = (range.y - range.x) / float(count);
    vec3 sum = vec3(0);
    for (int i = 0; i < 56; ++i) {
        if (i >= count) break;
        vec3 q = (ro + rd * (range.x + (float(i)+0.5)*stride) - center) / sc;
        float r = length(q);
        float heightMask = impact ? smoothstep(-0.18,0.02,q.y + 0.55) : 1.0;
        vec3 flow = q * 2.9 + vec3(Seed, -animationTime(t) * 3.6, animationTime(t) * 0.8);
        float n = noise3(flow) * 0.68 + noise3(flow * 2.05) * 0.32;
        float inner = gauss(r, impact ? 0.60 : 0.23);
        float fog = gauss(r, radius * 0.64) * smoothstep(0.24,0.73,n);
        float envelope = 1.0 - smoothstep(radius * 0.75, radius, r);
        vec3 hue = spectrum(r * 0.31 + n * 0.55 - animationTime(t) * 0.12);
        sum += (hue * fog * (impact ? 3.5 : 2.0) + vec3(1.0,0.86,0.68) * inner * 12.0)
             * envelope * heightMask * strength * stride / sc;
    }
    return sum;
}

vec3 groundLight(vec3 p, float t, float aa) {
    vec3 q = (p - Target) / safeScale();
    float r = length(q.xz), a = angle2(q.xz);
    float receive = 1.0 - smoothstep(0.10,0.36,abs(q.y));
    float charge = chargeAt(t), hit = hitAt(t);
    float annulus = gauss(r - mix(3.1,1.2,smoothstep(0.0,1.25,t)), max(0.025,aa));
    float ticks = pow(max(cos(a * 24.0 + animationTime(t) * 0.7),0.0),22.0);
    vec3 light = spectrum(a / TAU + animationTime(t) * 0.09) * charge * (annulus * 1.8 + ticks * gauss(r - 2.4,0.12) * 0.9);
    for (int i = 0; i < 4; ++i) {
        float age = waveAge(t,i), life = waveLife(age);
        float radius = waveRadius(age) / safeScale();
        float width = max(aa, 0.07 + max(age,0.0)*0.035);
        float front = gauss(r - radius, width);
        float trail = gauss(r - radius + 0.18,0.30) * 0.16;
        light += spectrum(a / TAU + float(i)*0.18 - animationTime(t) * 0.08) * (front*3.5 + trail) * life;
    }
    // 稳定角向热裂纹和近区受热；只作用于目标参考平面附近的表面。
    float angular = abs(sin(a * 13.0 + sin(r * 2.5 + Seed)*0.9));
    float cracks = 1.0 - smoothstep(0.018,0.055+aa,angular);
    float scar = cracks * smoothstep(0.35,0.9,r) * (1.0 - smoothstep(2.0,4.0,r));
    light += spectrum(a / TAU - r*0.10 + animationTime(t) * 0.06) * (gauss(r,1.7)*0.32 + scar*1.2) * hit;
    return light * receive;
}

vec3 fdRainbowImpact(vec3 ro,vec3 rd,float limit,float t,vec3 surface,float depth,float aa) {
    float charge=chargeAt(t),fire=firingAt(t),hit=hitAt(t);
    vec3 light=vec3(0);
        light += plasmaLight(ro,rd,limit,t,Source,1.75,charge*1.1+fire*0.40,false);
        float impactClock = animationTime(t)-HIT_TIME;
        if(ContinuousBeam != 0 && impactClock>=0.0) impactClock=mod(impactClock,2.52);
        float age = max(impactClock,0.0);
        float pulse = exp(-age*6.0)*(ContinuousBeam != 0 ? alive(t) : smoothstep(HIT_TIME,HIT_TIME+0.035,t));
        light += plasmaLight(ro,rd,limit,t,Target+vec3(0,0.55*safeScale(),0),2.7,hit*0.55+pulse*2.0,true);
        if (age > 0.0 && age < 1.15) {
            float radius = (0.4+age*5.2)*safeScale();
            vec2 interval = sphereInterval(ro,rd,Target,radius);
            float entry = interval.x > 0.0 ? interval.x : interval.y;
            if (interval.y > interval.x && entry > 0.0 && entry < limit) {
                vec3 q = (ro+rd*entry-Target)/max(radius,0.001);
                float rim = pow(sat(1.0-abs(dot(q,rd))),3.0);
                float pattern = 0.55+0.45*sin(angle2(q.xz)*23.0+q.y*19.0-animationTime(t) * 12.0);
                light += spectrum(q.y*0.5+angle2(q.xz)/TAU)*rim*pattern
                       *(1.0-smoothstep(0.22,1.15,age))*1.3;
            }
        }
        if (depth < 0.999999) light += groundLight(surface,t,clamp(aa,0.015,0.16));
    return light;
}
