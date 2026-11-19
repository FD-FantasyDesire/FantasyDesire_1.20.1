// 秒、米；复现源 prefab 的两枚一组、0.1 秒间隔、10 组落击。
// 原包使用 Unity 碰撞回调；隔离预览以 y=0 平面求交，固定种子便于比较。
float hash(float n) { return fract(sin(n * 127.1 + 17.3) * 43758.5453); }
float birth(float id) { return floor(id / 2.0) * 0.1; }
vec3 velocity(float id) {
    float a = hash(id + 5.0) * 6.2831853;
    float r = sqrt(hash(id + 19.0)) * 0.2523;
    return normalize(vec3(cos(a) * r, -1.0, sin(a) * r)) * mix(10.0, 15.0, hash(id + 2.0));
}
vec3 origin(float id) {
    float a = hash(id + 31.0) * 6.2831853;
    float r = sqrt(hash(id + 47.0)) * 0.5;
    return vec3(cos(a) * r, 7.0, sin(a) * r);
}
float flight(float id) { return -7.0 / velocity(id).y; }
vec3 contact(float id) { return origin(id) + velocity(id) * flight(id); }
vec3 palette(float mode, float id) {
    if (mode < 0.5) return vec3(1.0, 0.39, 0.045);
    if (mode < 1.5) return vec3(0.1, 0.56, 1.0);
    if (mode < 2.5) return vec3(0.25, 0.95, 0.78);
    if (mode < 3.5) return vec3(0.1, 0.85, 1.0);
    return 0.55 + 0.45 * cos(vec3(0.0, 2.1, 4.2) + hash(id + 71.0) * 6.2831853);
}
