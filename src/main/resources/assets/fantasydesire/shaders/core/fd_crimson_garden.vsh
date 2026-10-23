#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 FieldMat;
uniform float TimeSeconds; // 施放经过的游戏秒。
uniform float Reveal; // 开场展开，0—1。
uniform float FinaleAge; // 终幕游戏 tick；-1 为捕猎阶段。
uniform float Cancelled;
uniform vec3 Crown; // 花瓣起点的局部坐标，格，与几何生成器共用固定种子。
uniform float NodeStages[25];
uniform float NodeAges[25]; // 各节点出生后经过的游戏 tick。
out vec3 viewPosition;
out vec3 viewNormal;
out vec3 fieldPosition;
out float emergence;
out float stage;
flat out int material;
flat out int nodeId;
void main() {
    material=int(Color.r*255.0+.5);
    nodeId=clamp(int(Color.a*255.0+.5),0,24);
    stage=NodeStages[nodeId];
    float rootY=(floor(Color.g*255.0+.5)*256.0+floor(Color.b*255.0+.5))/512.0-32.0;
    vec3 root=vec3(UV0.x,rootY,UV0.y);
    float age=NodeAges[nodeId];
    emergence=nodeId==0?Reveal:smoothstep(0.0,12.0,age);
    vec3 offset=Position-root;
    vec3 p=Position;
    if(material>=2&&material<=4) {
        float growth=nodeId==0?.86+.14*Reveal:smoothstep(0.0,12.0,age);
        float collapse=1.0;
        bool centralFinale=FinaleAge>=0.0&&Cancelled<.5&&nodeId==0;
        if(FinaleAge>=0.0) {
            if(Cancelled>.5||nodeId!=0)collapse=1.0-smoothstep(0.0,10.0,FinaleAge);
            else collapse=1.0-smoothstep(0.0,20.0,FinaleAge);
        }
        float phase=dot(root.xz,vec2(12.17,9.38));
        offset.xz+=vec2(sin(TimeSeconds*1.2+phase),cos(TimeSeconds*.9+phase))*.018*max(0.0,offset.y);
        p=root+offset*growth;
        if(centralFinale) {
            if(material==2) {
                // 花茎仅变细：沿原根到花冠的轴线收窄，根部和各高度不向上移动。
                float height=clamp((p.y-root.y)/max(.001,Crown.y-root.y),0.0,1.0);
                vec3 axis=mix(root,Crown,height);
                p.xz=mix(axis.xz,p.xz,collapse);
            } else p=Crown+(p-Crown)*collapse;
        } else p=root+offset*growth*collapse;
        // 中心首帧已有清晰巨型轮廓，地面仍按十二刻展开。
        if(nodeId==0)emergence=.8+.2*Reveal;
        emergence*=centralFinale?1.0-smoothstep(18.0,20.0,FinaleAge):collapse;
    }
    if(material==1&&FinaleAge>=0.0)emergence=0.0;
    if(material>=5)emergence=material==7?smoothstep(0.0,12.0,age):1.0;
    fieldPosition=p;
    vec4 view=ModelViewMat*FieldMat*vec4(p,1.0);
    viewPosition=view.xyz;
    viewNormal=normalize(mat3(ModelViewMat*FieldMat)*Normal);
    gl_Position=ProjMat*view;
}
