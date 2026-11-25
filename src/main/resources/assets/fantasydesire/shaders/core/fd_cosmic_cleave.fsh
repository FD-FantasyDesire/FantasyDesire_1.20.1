#version 150

uniform sampler2D CoverageSampler;
// 深度附件保留场景与最近可见裂口的深度，防止墙边的外光溢到前景。
uniform sampler2D VisibilityDepthSampler;
uniform vec4 CoverageRect;
uniform mat4 InvViewProj;
uniform float SkyTime, Seed, Intensity, StarDensity, NebulaStrength, PlanetStrength;
out vec4 fragColor;

#moj_import <fantasydesire:fd_cosmic_sky_common.glsl>
#moj_import <fantasydesire:fd_cosmic_sky.glsl>
#moj_import <fantasydesire:fd_charged_rim.glsl>

vec4 coverageSampleAt(ivec2 p, ivec4 rect) {
    if(any(lessThan(p,rect.xy)) || any(greaterThanEqual(p,rect.zw)))return vec4(0.0);
    return texelFetch(CoverageSampler,p,0);
}

float coverageAt(ivec2 p, ivec4 rect) {
    return coverageSampleAt(p,rect).a;
}

vec4 visibleCoverage(ivec2 p, ivec4 rect, float sceneDepth) {
    vec4 c=coverageSampleAt(p,rect);
    return c.a>0.0 && texelFetch(VisibilityDepthSampler,p,0).r<=sceneDepth?c:vec4(0.0);
}

vec4 outerRim(ivec2 p, ivec2 step, ivec4 rect, float sceneDepth) {
    vec4 best=visibleCoverage(p+step,rect,sceneDepth);
    vec4 c=visibleCoverage(p-step,rect,sceneDepth);
    if(c.a>best.a)best=c;
    c=visibleCoverage(p+step.yx,rect,sceneDepth);
    if(c.a>best.a)best=c;
    c=visibleCoverage(p-step.yx,rect,sceneDepth);
    if(c.a>best.a)best=c;
    return best;
}

bool bordersGap(ivec2 p, ivec2 step, ivec2 lastPixel, ivec4 rect) {
    return min(min(coverageAt(min(p+step,lastPixel),rect),coverageAt(max(p-step,ivec2(0)),rect)),
               min(coverageAt(min(p+step.yx,lastPixel),rect),coverageAt(max(p-step.yx,ivec2(0)),rect)))==0.0;
}

// 白芯向内加宽，外侧电弧仍从最近的可见并集边缘生长。外扩上限与渲染器的六像素留边一致。
vec2 rimDistance(ivec2 p, bool inside, ivec2 lastPixel, ivec4 rect, inout vec3 rimColor) {
    const ivec2 X=ivec2(1,0);
    if(inside) {
        if(bordersGap(p,X,lastPixel,rect))return vec2(-0.5,1.0);
        if(bordersGap(p,2*X,lastPixel,rect))return vec2(-1.5,1.0);
        return vec2(0.0);
    }
    float sceneDepth=texelFetch(VisibilityDepthSampler,p,0).r;
    for(int ring=1;ring<=6;ring++) {
        vec4 c=outerRim(p,ring*X,rect,sceneDepth);
        if(c.a>0.0) {
            rimColor=c.rgb;
            return vec2(float(ring)-0.5,c.a);
        }
    }
    return vec2(0.0);
}

void main() {
    ivec2 p=ivec2(gl_FragCoord.xy);
    vec4 cov=texelFetch(CoverageSampler,p,0);
    float opacity=cov.a;
    bool inside=opacity>0.0;
    ivec2 lastPixel=textureSize(CoverageSampler,0)-1;
    // 全屏清理覆盖图的预览宿主可省略裁剪范围。
    ivec4 rect=CoverageRect.z>0.0?ivec4(CoverageRect):ivec4(0,0,lastPixel+1);
    vec3 rimColor=cov.rgb;
    vec2 rim=rimDistance(p,inside,lastPixel,rect,rimColor);
    if(!inside && rim.y==0.0)discard;
    vec3 color=vec3(0.0);
    if(rim.y>0.0) {
        vec2 rimUV=gl_FragCoord.xy*(1.75/float(lastPixel.y+1));
        const float RIM_UNIT=1.0/175.0;
        float fade=1.0-smoothstep(4.5,6.0,rim.x);
        color=chargedRim(rimUV,rim.x*RIM_UNIT,0.48*RIM_UNIT,SkyTime,1.0,rimColor)*fade*(inside?opacity:rim.y);
    }
    if(inside) {
        vec2 pixelStep=2.0/vec2(lastPixel+1);
        vec2 ndc=gl_FragCoord.xy*pixelStep-1.0;
        vec3 ray=(InvViewProj*vec4(ndc,1,1)).xyz;
        vec3 direction=unit(ray,vec3(0,0,-1));
        // 由重建射线的步距估算角足迹，避免在非一致覆盖分支内调用 fwidth。
        vec3 dx=InvViewProj[0].xyz*pixelStep.x, dy=InvViewProj[1].xyz*pixelStep.y;
        float pixelAngle=max((length(cross(direction,dx))+length(cross(direction,dy)))
            /max(length(ray),0.000001),0.0001);
        color+=universe(direction,pixelAngle,max(SkyTime,0.0))*Intensity*opacity;
    }
    fragColor=vec4(color,opacity);
}
