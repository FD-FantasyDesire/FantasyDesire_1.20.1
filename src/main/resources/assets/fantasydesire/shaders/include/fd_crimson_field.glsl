// 球形范围与侵蚀血脉；位置为相对庭院中心的格，时间单位游戏秒。
vec3 node(int i){return vec3(NodeX[i],NodeY[i],NodeZ[i]);}
float rangeScale(int i){return i==0?CenterRangeScale:1.0;}
float nodeRadius(int i){return min(16.0,Radius+GrowthStep*NodeStages[i])*rangeScale(i);}
float captureRadius(int i){return min(24.0,min(16.0,Radius+GrowthStep*NodeStages[i])*CaptureScale)*rangeScale(i);}
// 服务端、空间根须和沿链粒子共用确定性三维曲线。
vec3 rootPoint(vec3 a,vec3 b,int child,float t) {
    vec2 d=b.xz-a.xz;float len=length(d),arc=4.0*t*(1.0-t);
    float bend=min(3.0,len*.18)*(child%2==0?-1.0:1.0)*arc;
    return mix(a,b,t)+vec3(-d.y,0.0,d.x)/max(len,.00001)*bend+vec3(0,min(4.0,.65+len*.15)*arc,0);
}
// 每个花域只贡献覆盖权重，展开也在并集之前计算，交叠处不会切换所属花。
float nodeCoverage(vec3 p,int i) {
    float d=length(p-node(i)),r=nodeRadius(i),outer=captureRadius(i);
    float mask=1.0-smoothstep(r-.025,max(r+.001,outer),d);
    float radial=d/max(outer,1.0)*.7;
    float reveal=i==0?Reveal:smoothstep(0.0,12.0,NodeAges[i]);
    return mask*smoothstep(radial,radial+.25,reveal);
}
// 最大值形成球域并集；黑底仅合成一次，重叠花域不叠加透明度。
float fieldCoverage(vec3 p) {
    float best=0.0;
    for(int i=0;i<25;i++) {
        if(float(i)>=NodeCount)break;
        best=max(best,nodeCoverage(p,i));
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
// 单花分叉血脉；空间扰动由全网共享，生长时不会重新播种背景纹理。
vec3 flowerVeins(vec2 local,float t,int owner,float flowNoise,float footprint) {
    float r=length(local);
    // 弯曲在连续坐标中完成，主脉与分叉一起蜿蜒，避免放射状直线。
    float seed=NodeSeeds[owner];
    vec2 randomBend=hash2(vec2(seed,31.17)),randomPhase=hash2(vec2(seed,73.91));
    float handedness=randomBend.x<.5?-1.0:1.0;
    float angle=mix(.13,.35,randomBend.y),frequency=mix(.30,.62,randomPhase.x),bendPhase=randomPhase.y*6.283185;
    float bend=handedness*angle*(sin(r*frequency+bendPhase)-sin(bendPhase));
    bend+=handedness*.07*sin(r*(frequency*1.9)+bendPhase*.7)+.12*(flowNoise-.5);
    bend+=seed*2.399963;
    float c=cos(bend),sine=sin(bend);
    local=mat2(c,-sine,sine,c)*local;
    vec2 s=vec2(local.x>=0.0?1.0:-1.0,local.y>=0.0?1.0:-1.0);
    vec2 a=abs(local),direction;
    float sector;
    // 八向根脉用点积折叠，避免每朵花、每像素反复 atan/sin/asin。
    if(a.y<a.x*.414214){direction=vec2(s.x,0);sector=s.x>0.0?0.0:4.0;}
    else if(a.x<a.y*.414214){direction=vec2(0,s.y);sector=s.y>0.0?2.0:6.0;}
    else {direction=s*.707107;sector=s.x>0.0?(s.y>0.0?1.0:7.0):(s.y>0.0?3.0:5.0);}
    float signedTrunk=direction.x*local.y-direction.y*local.x;
    float trunk=abs(signedTrunk);
    float aa=max(.008,footprint*.65);
    float mainVein=1.0-smoothstep(.025,.065+aa,trunk);
    vec2 forkSeed=hash2(vec2(sector,seed+7.0));
    float branches=0.0,branchGlow=0.0;
    for(int i=0;i<3;i++) {
        float start=1.0+float(i)*2.9+forkSeed.x*2.0;
        float spread=max(0.0,r-start)*(.23+forkSeed.y*.16);
        float branch=abs(signedTrunk-(i%2==0?spread:-spread));
        float branchAA=max(.008,footprint*.8);
        float life=smoothstep(start,start+.55,r)*(1.0-smoothstep(start+4.0,start+7.0,r));
        branches=max(branches,(1.0-smoothstep(.015,.042+branchAA,branch))*life);
        branchGlow=max(branchGlow,(1.0-smoothstep(.02,.32+branchAA,branch))*life);
    }
    float veins=max(mainVein,branches*.72);
    float halo=(1.0-smoothstep(.03,.40+aa,trunk))*.50+branchGlow*.20;
    float phase=r*1.8+t*3.4+max(FinaleAge,0.0)*.20+flowNoise*3.0;
    float stream=pow(1.0-abs(fract(phase*.159155)*2.0-1.0),8.0)*veins;
    return vec3(veins,halo,stream);
}
// 多尺度侵蚀、细脉和碎光始终采用同一世界坐标。所有花的根脉按最大值融合，
// 不截断到最近花的分区，也不随绘制顺序覆盖先前的花脉。
vec4 bloodVeins(vec3 p,float t) {
    vec2 uv=p.xz+p.y*vec2(.67,.41);
    vec2 warp=vec2(noise(uv*.31),noise(uv*.31+19.7))-.5;
    vec2 q=uv+warp*1.8;
    vec2 detail=warp*1.1+(vec2(noise(q*1.6),noise(q*1.6+9.2))-.5)*.22;
    float stain=.65*noise(uv*.23)+.35*noise(q*.82+4.1);
    float flowNoise=noise(q*.35);
    float footprint=max(length(dFdx(uv)),length(dFdy(uv)));
    vec3 roots=vec3(0.0);
    for(int i=0;i<25;i++) {
        if(float(i)>=NodeCount)break;
        float influence=nodeCoverage(p,i);
        if(influence<=.0001)continue;
        vec3 rel=p-node(i);
        vec2 local=rel.xz+rel.y*vec2(.67,.41);
        // 扰动在各花根处归零；共享背景仍使用世界坐标，裂纹交叠不改变所属中心。
        local+=detail*smoothstep(0.0,2.0,length(local));
        roots=max(roots,flowerVeins(local,t,i,flowNoise,footprint)*influence);
    }
    float fine=abs(noise(q*2.3+7.8)-.52);
    float fineAA=max(.003,fwidth(fine)*.65);
    float capillary=(1.0-smoothstep(.005,.016+fineAA,fine))*smoothstep(.44,.70,stain);
    vec2 cell=floor(uv*3.0),seed=hash2(cell);
    float fleck=length(fract(uv*3.0)-(.18+seed*.64));
    float fleckAA=max(.012,fwidth(fleck));
    float sparks=(1.0-smoothstep(.025,.045+fleckAA,fleck))*step(.78,seed.x);
    sparks*=pow(.5+.5*sin(t*2.8+seed.y*31.0),6.0);
    return vec4(stain,max(roots.x,capillary*.20),roots.y,roots.z+sparks*.7);
}
// 正式深度投影和离线参考使用相同预乘色，保留底层地形的纹理与明暗。
vec4 crimsonSurface(vec3 p,float t,float coverage) {
    vec4 blood=bloodVeins(p,t);
    float erosion=clamp(coverage*1.16-(1.0-coverage)*(.12+.35*blood.x),0.0,1.0);
    float alpha=(.70+.20*blood.x)*erosion;
    vec3 dark=vec3(.006,.0006,.0016)*(.65+blood.x*.55);
    float growth=exp(-max(0.0,GrowthAge)*.15);
    vec3 emission=vec3(.46,.0015,.018)*blood.y*(.55+.30*Charge);
    emission+=vec3(.12,.0004,.006)*blood.z;
    emission+=vec3(.85,.012,.042)*blood.w*(.65+.35*Charge);
    emission+=vec3(.05,.0005,.004)*blood.y*growth;
    return vec4(dark*alpha+emission*erosion,alpha);
}
