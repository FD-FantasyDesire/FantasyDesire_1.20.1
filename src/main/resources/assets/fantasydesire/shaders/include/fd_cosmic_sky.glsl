// 两种裂口共用同一片方向天空；动画只读取共享的单调秒数，与施放位置和年龄无关。
const float SKY_TAU = 6.2831853;
vec3 skyStars(vec2 p,float footprint,float time,float layer) {
    // 星位与光芒都留在单元格内，星层只需查询当前格；第三层在远处提前隐去。
    if(footprint>=0.27)return vec3(0);
    vec2 key=floor(p)+Seed*vec2(2.13,1.73)+layer*19.1;
    vec3 h=hash23(key);
    if(h.z>=clamp(StarDensity,0.0,1.0)*0.68)return vec3(0);
    vec2 delta=fract(p)-mix(vec2(0.22),vec2(0.78),h.xy);
    float r=length(delta);
    if(r>=0.22)return vec3(0);
    float bright=pow(fract(h.x+h.y*7.1),4.5);
    float size=mix(0.017,0.048,bright);
    float aa=max(footprint*0.65,0.0015);
    float core=(1.0-smoothstep(max(0.0,size-aa),size+aa,r))*min(1.0,size*size/(aa*aa));
    float halo=exp(-r*23.0)*bright*0.48;
    vec2 d=abs(delta);
    float crossStar=(exp(-d.x/max(0.011,aa*0.35)-d.y*16.0)
                    +exp(-d.y/max(0.011,aa*0.35)-d.x*16.0))*bright*bright;
    float sparkle=0.80+0.20*sin(time*(1.5+h.x*3.5)+h.y*31.0);
    vec3 cold=mix(vec3(0.28,0.72,1.22),vec3(0.86,0.56,1.15),smoothstep(0.06,0.37,h.y));
    vec3 tint=mix(cold,vec3(1.28,0.69,0.28),smoothstep(0.50,0.88,h.y));
    return (mix(tint,vec3(1.0),0.54)*core*(1.17+bright*1.45)+tint*(halo+crossStar*0.72))
           *sparkle*(1.0-smoothstep(0.13,0.22,r))*(1.0-smoothstep(0.15,0.27,footprint));
}

vec3 stellarBody(vec3 ray,vec3 axis,float radius,vec3 color,float pixelAngle,float time,bool giant) {
    float alignment=dot(ray,axis);
    if(alignment<0.90)return vec3(0.0);
    vec3 east=normalize(cross(axis,vec3(0,1,0))),north=cross(east,axis);
    vec2 p=vec2(dot(ray,east),dot(ray,north));
    float r=length(p),aa=max(pixelAngle*0.7,0.0002);
    float coverage=1.0-smoothstep(radius-aa,radius+aa,r);
    float surface=1.0;
    if(coverage>0.0) {
        vec2 xy=p/radius;
        vec3 sphere=vec3(xy,sqrt(max(1.0-dot(xy,xy),0.0)));
        float grain=noise3(sphere*12.0+vec3(Seed,time*0.08,0));
        surface=giant?(0.65+grain*0.60)*(0.38+sphere.z*0.62)
            :(0.85+grain*0.20)*(0.48+sphere.z*0.75);
    }
    float halo=exp(-r*r/(radius*radius*9.0));
    float corona=exp(-max(r-radius,0.0)/(radius*1.2))*(1.0-coverage);
    float jets=0.0;
    if(!giant)jets=(exp(-abs(p.x)/aa-abs(p.y)/(radius*6.0))
        +exp(-abs(p.y)/aa-abs(p.x)/(radius*6.0)))*0.36;
    // 恒星拥有独立的角位置、尺度与材质；蓝星细光芒，红巨星颗粒表面。
    return color*(coverage*surface*2.0+halo*0.22+corona*0.25+jets);
}

vec2 sceneryPlane(vec3 ray,vec3 axis) {
    vec3 east=unit(cross(axis,vec3(0,1,0)),vec3(1,0,0));
    return vec2(dot(ray,east),dot(ray,cross(east,axis)));
}
vec3 sceneryColor(float hue) {
    return 0.52+0.48*cos(6.2831853*(hue+vec3(0,0.67,0.33)));
}
vec3 spiralGalaxy(vec3 ray,vec3 axis,float arms,vec3 variation,float pixelAngle,float time) {
    float alignment=dot(ray,axis);
    if(alignment<0.91 || NebulaStrength<=0.0)return vec3(0);
    vec2 p=sceneryPlane(ray,axis)*mix(4.8,7.4,variation.x);
    float rotation=variation.y*SKY_TAU;
    p=mat2(cos(rotation),-sin(rotation),sin(rotation),cos(rotation))*p;
    vec2 disk=p*vec2(1.0,mix(1.30,1.95,variation.z));
    float radius=length(disk);
    if(radius>1.85)return vec3(0);
    float angle=radius>0.00001?atan(disk.y,disk.x):0.0;
    float seedPhase=Seed*0.173+variation.z*17.0;
    // 旋臂图案整体转动，尘埃与亮结再用各自的节奏变化。
    float rot = mod(time*0.24,SKY_TAU);
    vec2 grain = mat2(cos(rot),-sin(rot),sin(rot),cos(rot))*disk;
    float swell = noise(grain*4.0+seedPhase);
    float knots = noise(grain*19.0+vec2(swell*2.3,seedPhase));
    float phase = arms*(angle-rot+1.21*log(radius+0.052))+swell*1.6+seedPhase;
    float armAA = clamp(pixelAngle*arms*10.0/max(radius,0.13),0.0,1.0);
    float arm = pow(0.5+0.5*cos(phase),mix(4.8,2.0,armAA));
    float dustLane = pow(0.5+0.5*cos(phase+0.85),14.0)*(1.0-armAA);
    float envelope = (1.0-smoothstep(1.26,1.85,radius))*exp(-radius*1.15);
    float pulse = 0.88+0.12*sin(time*1.8-radius*8.0+swell*3.4);
    vec3 cold = mix(vec3(0.09,0.76,1.75),sceneryColor(variation.y)*1.55,0.30);
    vec3 warm = mix(vec3(1.42,0.12,0.80),sceneryColor(variation.y+0.28)*1.65,0.29);
    vec3 armColor = mix(cold,warm,smoothstep(0.22,0.79,swell));
    vec3 galaxy = armColor*arm*envelope*(0.26+knots*knots*1.85)*pulse*(1.0-0.84*dustLane);
    galaxy += vec3(1.8,0.65,0.14)*exp(-radius*4.9)*pulse*0.87;
    galaxy += vec3(3.0,2.18,1.38)*exp(-radius*radius*113.0)*pulse;
    return galaxy*smoothstep(0.91,0.965,alignment);
}
vec3 compactStar(vec3 ray,vec3 axis,vec3 variation,float pixelAngle,float time,bool pulsar) {
    if(dot(ray,axis)<0.97)return vec3(0);
    vec2 p=sceneryPlane(ray,axis);
    float radius=mix(0.006,0.010,variation.x),r=length(p);
    float aa=max(pixelAngle*0.7,0.0002);
    float coverage=1.0-smoothstep(radius-aa,radius+aa,r);
    vec3 color=mix(vec3(0.20,0.65,1.7),vec3(0.8,0.35,1.4),variation.y);
    float pulse=1.0,beams=0.0;
    if(pulsar) {
        float spin=time*mix(6.0,10.0,variation.z)+variation.x*6.2831853;
        pulse=0.55+0.45*pow(0.5+0.5*sin(spin),4.0);
        vec2 jet=mat2(cos(spin),-sin(spin),sin(spin),cos(spin))*p;
        beams=exp(-abs(jet.x)/max(aa,radius*0.28)-abs(jet.y)/0.07)*pulse;
    } else {
        // 中子星保留热表面与倾斜吸积盘，区别于脉冲星的旋转双束。
        vec2 disk=mat2(0.82,-0.57,0.57,0.82)*p;
        float ring=length(disk*vec2(1,3.6));
        beams=exp(-abs(ring-radius*2.9)/max(aa,radius*0.36))*0.4;
    }
    float halo=exp(-r*r/(radius*radius*16.0));
    return mix(color,vec3(1.4,1.65,2.0),0.4)*coverage*2.4*pulse+color*(halo*0.36+beams*0.65);
}
vec3 ringedPlanet(vec3 background,vec3 ray,vec3 axis,vec3 variation,float pixelAngle) {
    float facing=smoothstep(0.97,0.99,dot(ray,axis))*clamp(PlanetStrength,0.0,1.0);
    if(facing<=0.0)return background;
    vec2 body=sceneryPlane(ray,axis);
    float rotation=variation.z*6.2831853;
    body=mat2(cos(rotation),-sin(rotation),sin(rotation),cos(rotation))*body;
    float bodyRadius=mix(0.020,0.033,variation.x),bodyDistance=length(body);
    float aa=max(pixelAngle,0.0001);
    float coverage=1.0-smoothstep(bodyRadius-aa,bodyRadius+aa,bodyDistance);
    vec2 ringUV=mat2(0.94,-0.342,0.342,0.94)*body;
    float ringRadius=length(ringUV*vec2(1.0,3.9))/bodyRadius;
    float ringAA=aa/bodyRadius;
    float ring=smoothstep(1.42-ringAA,1.50+ringAA,ringRadius)
        *(1.0-smoothstep(2.25-ringAA,2.34+ringAA,ringRadius));
    float footprint=ringAA*29.0*0.5;
    float bands=0.72+0.28*cos(ringRadius*29.0)*exp(-footprint*footprint);
    vec3 color=sceneryColor(variation.y);
    vec3 ringLight=mix(vec3(0.70,0.49,0.34),color,0.6)*ring*bands*0.62;
    vec3 rgb=background+ringLight*facing;
    if(coverage>0.0) {
        vec2 xy=body/bodyRadius;
        vec3 sphere=vec3(xy,sqrt(max(1.0-dot(xy,xy),0.0)));
        float daylight=max(dot(sphere,normalize(vec3(0.65,0.45,0.55))),0.0);
        float belts=noise(vec2(xy.x*3.5+Seed,xy.y*19.0+sin(xy.x*5.0)*0.6));
        vec3 surface=mix(color*0.08,color*0.58+vec3(0.04,0.1,0.15),belts);
        vec3 bodyColor=surface*(0.08+daylight*1.9)+color*pow(max(1.0-sphere.z,0.0),3.0)*daylight*0.6;
        rgb=mix(rgb,bodyColor,coverage*facing);
    }
    rgb+=ringLight*smoothstep(-aa,aa,-ringUV.y)*coverage*facing;
    rgb+=color*exp(-abs(bodyDistance-bodyRadius)/max(bodyRadius*0.07,aa))*(1.0-coverage)*facing*0.35;
    return rgb;
}

vec3 skyNebula(vec3 ray,float time) {
    float phase = mod(time*0.19,SKY_TAU);
    vec3 drift = vec3(sin(phase),cos(phase),sin(phase*2.0));
    vec3 q = ray*2.8+vec3(5.8,Seed*0.173,8.3);
    // 疏朗的大云带，发光团块之间留出暗空；小尺度噪声只刻画气体边缘和尘埃。
    float warp = noise3(q);
    float lane = dot(ray,vec3(0.91,0.15,-0.39))+(warp-0.50)*0.43;
    float belt = 1.0-smoothstep(0.19,0.56,abs(lane));
    if(belt<=0.0)return vec3(0);
    float body = noise3(q*1.25+vec3(0.7,1.8,-1.2)*warp+drift*0.09);
    vec3 detail = q.zxy*4.2+vec3(1.6,-1.1,0.8)*body+drift.zxy*0.23;
    float folds = noise3(detail);
    float grains = noise3(detail.yzx*3.3+folds*0.43);
    float density = body*0.65+folds*0.25+grains*0.10;
    float haze = smoothstep(0.32,0.65,density)*belt;
    float lit = smoothstep(0.52,0.78,density)*belt;
    float dust = smoothstep(0.30,0.67,folds*0.65+grains*0.35);
    float vein = 1.0-smoothstep(0.07,0.31,abs(lane+0.08+(folds-0.5)*0.29));
    vec3 violet = vec3(0.19,0.055,0.40);
    vec3 blue = mix(violet,vec3(0.040,0.37,0.55),smoothstep(0.25,0.67,warp));
    vec3 rose = mix(vec3(0.48,0.075,0.26),vec3(0.83,0.34,0.12),smoothstep(0.59,0.79,body));
    vec3 core = mix(blue,rose,smoothstep(0.44,0.76,body*0.62+warp*0.38));
    return blue*haze*(0.06+0.20*dust)+core*lit*(0.28+0.84*dust)*(0.64+0.36*vein);
}

vec3 skyMeteor(vec3 ray,vec3 axis,float pixelAngle,float time,float lane) {
    float clock = time+lane;
    float age = mod(clock,7.0);
    if(age>=1.20 || dot(ray,axis)<0.89)return vec3(0);
    vec3 h = hash23(vec2(floor(clock/7.0)+Seed,lane));
    vec2 p = sceneryPlane(ray,axis)-vec2(0.0,(h.y-0.5)*0.21);
    vec2 dir = vec2(0.81,h.x<0.46?-0.59:0.59);
    float t = age/1.20;
    float behind = mix(-0.22,0.24,t)-dot(p,dir);
    float lateral = abs(p.y*dir.x-p.x*dir.y);
    float aa = max(pixelAngle*0.58,0.00025);
    float tail = smoothstep(-aa,aa,behind)*(1.0-smoothstep(0.0,0.126,behind));
    float line = 1.0-smoothstep(0.0010,0.0010+aa,lateral);
    float head = 1.0-smoothstep(0.0025,0.0025+aa,length(vec2(behind,lateral)));
    float life = smoothstep(0.0,0.14,t)*(1.0-smoothstep(0.72,1.0,t));
    vec3 hot = mix(vec3(0.21,0.82,1.65),vec3(1.75,0.65,0.23),h.z);
    return (hot*tail*(line*0.90+exp(-lateral*410.0)*0.21)+vec3(2.1,1.76,1.40)*head)*life;
}

vec3 universe(vec3 ray,float pixelAngle,float time) {
    // 星点用立方体面坐标避免天顶极点拥挤；星云和星系直接采样世界方向。
    float nebulaStrength = max(NebulaStrength,0.0);
    vec3 rgb = vec3(0.0032,0.0045,0.016);
    if(nebulaStrength>0.0)rgb += skyNebula(ray,time)*nebulaStrength;
    vec3 a = abs(ray);
    vec2 uv;
    float face;
    if(a.x>=max(a.y,a.z)) {uv=ray.yz/a.x;face=ray.x>0.0?0.0:1.0;}
    else if(a.y>=a.z) {uv=ray.zx/a.y;face=ray.y>0.0?2.0:3.0;}
    else {uv=ray.xy/a.z;face=ray.z>0.0?4.0:5.0;}
    uv=uv*0.5+0.5;
    float footprint = pixelAngle*0.5/max(max(a.x,a.y),a.z);
    rgb+=skyStars(uv*27.0,footprint*27.0,time,face*3.0)*0.86;
    rgb+=skyStars(uv*77.0,footprint*77.0,time,face*3.0+1.0)*0.67;
    rgb+=skyStars(uv*118.0,footprint*118.0,time,face*3.0+2.0)*0.32;
    if(StarDensity>0.0) {
        rgb+=skyMeteor(ray,normalize(vec3(-0.22,0.93,-0.31)),pixelAngle,time,1.85);
        rgb+=skyMeteor(ray,normalize(vec3(-0.44,-0.22,-0.87)),pixelAngle,time,4.05);
        rgb+=skyMeteor(ray,normalize(vec3(0.78,0.12,0.61)),pixelAngle,time,5.69);
    }
    // 16 个分离锚点，共用模板但尺寸、颜色和旋臂数不同；昂贵材质只在各自角域求值。
    for(int k=0;k<16;k++) {
        vec3 axis=k==0?normalize(vec3(-0.39,0.90,0.20)):
                  k==4?normalize(vec3(-0.39,-0.18,-0.90)):sceneryDirection(k);
        float alignment=dot(ray,axis);
        if(alignment<0.90)continue;
        vec3 variation=hash23(vec2(float(k)*19.7,Seed*2.13));
        int kind=k%4;
        if(kind==0) {
            float arms=k==0?2.0:k==4?4.0:k==8?6.0:4.0;
            rgb+=spiralGalaxy(ray,axis,arms,variation,pixelAngle,time)*nebulaStrength;
        } else if(kind==1) {
            bool giant=k==9 || k==13;
            vec3 color=sceneryColor(variation.y)*1.5+vec3(0.05,0.08,0.15);
            rgb+=stellarBody(ray,axis,giant?0.033:0.017,color,pixelAngle,time,giant);
        } else if(kind==2) {
            rgb+=compactStar(ray,axis,variation,pixelAngle,time,k==2 || k==10);
        } else rgb=ringedPlanet(rgb,ray,axis,variation,pixelAngle);
    }
    return vec3(1.0)-exp(-max(rgb,vec3(0.0))*1.65);
}
