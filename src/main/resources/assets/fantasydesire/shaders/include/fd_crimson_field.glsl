// 球形范围与流体泡场；位置为相对庭院中心的格，时间单位游戏秒。
vec3 node(int i){return vec3(NodeX[i],NodeY[i],NodeZ[i]);}
float nodeRadius(int i){return min(16.0,Radius+GrowthStep*NodeStages[i]);}
float captureRadius(int i){return min(24.0,nodeRadius(i)*CaptureScale);}
// 服务端、空间根须和沿链粒子共用确定性三维曲线。
vec3 rootPoint(vec3 a,vec3 b,int child,float t) {
    vec2 d=b.xz-a.xz;float len=length(d),arc=4.0*t*(1.0-t);
    float bend=min(3.0,len*.18)*(child%2==0?-1.0:1.0)*arc;
    return mix(a,b,t)+vec3(-d.y,0.0,d.x)/max(len,.00001)*bend+vec3(0,min(4.0,.65+len*.15)*arc,0);
}
// 最大值形成球域并集；半径以内全覆盖，至捕获外缘平滑归零。
float fieldCoverage(vec3 p,out int owner) {
    float best=0.0,nearest=1e10;owner=0;
    for(int i=0;i<25;i++) {
        if(float(i)>=NodeCount)break;
        float d=length(p-node(i)),r=nodeRadius(i),outer=captureRadius(i);
        float mask=1.0-smoothstep(r-.025,max(r+.001,outer),d);
        best=max(best,mask);
        float distanceTo=max(0.0,d-r)+d*.0001;
        if(mask>0.0&&distanceTo<nearest){nearest=distanceTo;owner=i;}
    }
    return best;
}
float boundary(vec3 p) {
    float result=1000.0;
    for(int i=0;i<25;i++) {if(float(i)>=NodeCount)break;result=min(result,length(p-node(i))-captureRadius(i));}
    return result;
}
vec2 hash2(vec2 p) {
    vec3 q=fract(vec3(p.xyx)*vec3(.1031,.1030,.0973));
    q+=dot(q,q.yzx+33.33);return fract((q.xx+q.yz)*q.zy);
}
float noise(vec2 p) {
    vec2 i=floor(p),f=fract(p);f=f*f*(3.0-2.0*f);
    return mix(mix(hash2(i).x,hash2(i+vec2(1,0)).x,f.x),mix(hash2(i+vec2(0,1)).x,hash2(i+vec2(1,1)).x,f.x),f.y);
}
// 每个固定种子胶滴从球域外侧向所属花心运动，同时缩小；相邻滴的密度自然融合。
// 纹理坐标含高度，墙体和台阶持续着色；范围仍使用上方完整三维球距。
vec2 fluid(vec3 p,float t,int owner) {
    vec3 rel=p-node(owner);
    vec2 uv=rel.xz+rel.y*vec2(.67,.41);
    float r=nodeRadius(owner),density=0.0;
    vec2 warp=vec2(noise(uv*.32+t*.04),noise(uv*.32+17.7-t*.03))-.5;
    uv+=warp*.28;
    for(int i=0;i<16;i++) {
        vec2 seed=hash2(vec2(float(i),float(owner)+3.0));
        float age=fract(t*(.07+seed.x*.025)+seed.y);
        float angle=float(i)*2.399963+seed.x*.9;
        float travel=1.0-age;
        vec2 center=vec2(cos(angle),sin(angle))*r*(.25+seed.y*.95)*travel;
        float size=(.45+seed.x*.5)*(.22+.78*travel)*sqrt(max(r/4.0,1.0));
        float fade=smoothstep(0.0,.13,age)*(1.0-smoothstep(.85,1.0,age));
        vec2 d=(uv-center)/max(size,.08);
        density+=exp(-dot(d,d)*1.8)*fade;
    }
    float body=smoothstep(.20,.64,density);
    float membrane=exp(-abs(density-.36)*15.0)*smoothstep(.01,.15,density);
    return vec2(body,membrane);
}
