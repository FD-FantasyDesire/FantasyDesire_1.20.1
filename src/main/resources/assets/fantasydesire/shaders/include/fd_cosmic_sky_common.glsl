// cosmic_cleave 与天空圆形空间共享噪声和景观锚点。
vec3 hash23(vec2 p) {
    vec3 q=fract(vec3(p.xyx)*vec3(0.1031,0.1030,0.0973));
    q+=dot(q,q.yxz+33.33);
    return fract((q.xxy+q.yzz)*q.zyx);
}
float noise(vec2 p) {
    vec2 c=floor(p),f=fract(p);f=f*f*(3.0-2.0*f);
    return mix(mix(hash23(c).x,hash23(c+vec2(1,0)).x,f.x),
        mix(hash23(c+vec2(0,1)).x,hash23(c+vec2(1,1)).x,f.x),f.y);
}
float fbm(vec2 p) {
    float n=0.0,a=0.53;
    for(int i=0;i<4;i++){n+=noise(p)*a;p=mat2(1.64,-1.18,1.18,1.64)*p+vec2(7.1,13.7);a*=0.47;}
    return n;
}
vec3 unit(vec3 v,vec3 fallback) {return dot(v,v)>0.0001?normalize(v):fallback;}
float noise3(vec3 p) {
    vec3 c=floor(p),f=fract(p);f=f*f*(3.0-2.0*f);
    vec2 key=c.xy+c.z*vec2(37.0,113.0);
    float a=mix(mix(hash23(key).x,hash23(key+vec2(1,0)).x,f.x),
        mix(hash23(key+vec2(0,1)).x,hash23(key+vec2(1,1)).x,f.x),f.y);
    key+=vec2(37.0,113.0);
    float b=mix(mix(hash23(key).x,hash23(key+vec2(1,0)).x,f.x),
        mix(hash23(key+vec2(0,1)).x,hash23(key+vec2(1,1)).x,f.x),f.y);
    return mix(a,b,f.z);
}
float cosmicCloud(vec3 p) {
    float n=0.0,a=0.57;
    for(int i=0;i<3;i++) {
        n+=noise3(p)*a;
        p=p.yzx*2.07+vec3(11.7,3.1,7.3);a*=0.46;
    }
    return n;
}
vec3 sceneryDirection(int index) {
    float y=1.0-2.0*(float(index)+0.5)/16.0;
    float radius=sqrt(max(1.0-y*y,0.0));
    float azimuth=float(index)*2.39996323+Seed*0.731;
    vec3 axis=vec3(cos(azimuth)*radius,y,sin(azimuth)*radius);
    float tilt=fract(Seed*0.61803399)*6.2831853;
    return vec3(axis.x,axis.y*cos(tilt)-axis.z*sin(tilt),axis.y*sin(tilt)+axis.z*cos(tilt));
}
