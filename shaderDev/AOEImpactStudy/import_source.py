"""从已解包的合法本地参考生成 GLSL 150 组件；不下载、不读取凭据。

输入为 build/references/aoe-pack-242246 的结构化资产。只支持本包实际用到的节点，
遇到未知节点立即失败，避免悄悄以近似材质替换。Unity 的物理噪声另见移植说明。
"""
import json
import math
import re
import sys
import random
import argparse
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--preset', choices=['wind', 'normal', 'arcane', 'tech', 'prism'])
parser.add_argument('--materials-only', action='store_true')
parser.add_argument('--runtime-tech', action='store_true', help='导出不含弹道的 Tech 游戏粒子资源')
parser.add_argument('--runtime-arcane', action='store_true', help='导出 Arcane 单次命中爆炸')
OPTIONS = parser.parse_args() if __name__ == '__main__' else argparse.Namespace(preset=None, materials_only=False)
if getattr(OPTIONS, 'runtime_tech', False):OPTIONS.preset='tech'
if getattr(OPTIONS, 'runtime_arcane', False):OPTIONS.preset='arcane'

ROOT = Path(__file__).resolve().parent
REF = ROOT.parent / 'MinecraftShaderLab/build/references/aoe-pack-242246'
CORE = ROOT / 'assets/aoeimpact/shaders/core/imported'
COMP = ROOT / 'components/imported'
CORE.mkdir(parents=True, exist_ok=True)
COMP.mkdir(parents=True, exist_ok=True)


def read(name):
    return json.loads((REF / name).read_text(encoding='utf-8'))


def write(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


def num(x):
    x = float(x)
    if not math.isfinite(x):
        raise ValueError('非有限节点参数')
    return format(x, '.9g') + ('.0' if x == int(x) and abs(x) < 1e9 else '')


def vec(values):
    return 'vec%d(%s)' % (len(values), ','.join(num(x) for x in values))


def channels(value, n=4):
    if isinstance(value, dict):
        keys = 'rgba' if 'r' in value else 'xyzw' if 'x' in value else ['e00', 'e01', 'e02', 'e03']
        return [value[k] for k in keys[:n]]
    return [value] * n


def slug(name):
    return re.sub('[^a-z0-9]+', '-', name.lower()).strip('-')


GRAPHS = {g['path']: g for g in read('graphs.json')}
MATERIALS = {m['path']: m for m in read('materials.json')}
sys.path.insert(0, str(REF / '.deps'))
from PIL import Image
TEXTURES = {}
# 公开预览校准：Noise17 直接按线性值采样会在球壳正面形成宽白条。
# 此单张贴图增加 sRGB 解码，使原阈值呈现公开图中的青绿面与细白侵蚀边。
# 保留该差异的显式记录；这不是对 Unity TextureImporter 行为的等价声明。
VISUAL_SRGB = {'Noise17.png'}
for asset in read('inventory.json'):
    if Path(asset['path']).suffix.lower() not in ['.png', '.tga', '.psd']:
        continue
    name = slug(Path(asset['path']).stem).replace('-', '_') + '.png'
    output = ROOT / 'assets/aoeimpact/textures/source' / name
    if not OPTIONS.preset or not output.exists():
        with Image.open(REF / 'unpacked' / asset['guid'] / 'asset') as img:
            img.convert('RGBA').save(output)
    meta = (REF / 'unpacked' / asset['guid'] / 'asset.meta').read_text(encoding='utf-8')
    clamp = bool(re.search(r'wrapU:\s*1', meta))
    if not OPTIONS.preset or not Path(str(output) + '.mcmeta').exists():
        write(Path(str(output) + '.mcmeta'), {'texture': {'blur': True, 'clamp': clamp}})
    TEXTURES[asset['guid']] = {'output': 'assets/aoeimpact/textures/source/' + name,
                               'linear': bool(re.search(r'sRGBTexture:\s*0', meta)) and Path(asset['path']).name not in VISUAL_SRGB}


class Expr:
    def __init__(self, code, width=1, constant=None):
        self.code, self.width, self.constant = code, width, constant

    def as_n(self, n):
        if self.width == n:
            return self.code
        if n == 1:
            return '(' + self.code + ').x'
        if self.width == 1:
            return f'vec{n}({self.code})'
        if self.width > n:
            return '(' + self.code + ').' + 'xyzw'[:n]
        return f'vec{n}({self.code},' + ','.join('0.0' for _ in range(n-self.width)) + ')'


def literal(value, width=1):
    if isinstance(value, bool):
        return Expr(num(int(value)), constant=value)
    vals = channels(value, width)
    return Expr(num(vals[0]) if width == 1 else vec(vals), width, vals[0] if width == 1 else None)


class Graph:
    def __init__(self, material):
        self.material = material
        self.objects = {x['m_ObjectId']: x for x in GRAPHS[material['shader']]['objects']}
        self.graph = next(x for x in self.objects.values() if x['m_Type'].endswith('.GraphData'))
        self.edges = {(e['m_InputSlot']['m_Node']['m_Id'], e['m_InputSlot']['m_SlotId']):
                      (e['m_OutputSlot']['m_Node']['m_Id'], e['m_OutputSlot']['m_SlotId'])
                      for e in self.graph['m_Edges']}
        self.values = {k: v for group in material['properties'].values() if isinstance(group, list)
                       for item in group if isinstance(item, dict) for k, v in item.items()}
        self.memo, self.lines, self.samplers, self.linear_samplers = {}, [], {}, set()

    def slots(self, node):
        return {self.objects[x['m_Id']]['m_Id']: self.objects[x['m_Id']] for x in node['m_Slots']}

    def input(self, node, slot_id, width=None):
        key = (node['m_ObjectId'], slot_id)
        if key in self.edges:
            result = self.output(*self.edges[key])
        else:
            slot = self.slots(node)[slot_id]
            typ = slot['m_Type'].split('.')[-1]
            if typ == 'UVMaterialSlot':
                result = Expr('uv', 2)
            else:
                n = {'Vector1MaterialSlot': 1, 'Vector2MaterialSlot': 2, 'Vector3MaterialSlot': 3,
                     'Vector4MaterialSlot': 4, 'ColorRGBMaterialSlot': 3, 'ColorRGBAMaterialSlot': 4}.get(typ, 1)
                result = literal(slot.get('m_Value', 0), n)
        return Expr(result.as_n(width), width, result.constant) if width else result

    def output(self, object_id, slot_id):
        key = object_id, slot_id
        if key in self.memo:
            return self.memo[key]
        node = self.objects[object_id]
        typ = node['m_Type'].split('.')[-1]
        inp = lambda i, n=None: self.input(node, i, n)
        if typ == 'PropertyNode':
            prop = self.objects[node['m_Property']['m_Id']]
            ref = prop.get('m_OverrideReferenceName') or prop['m_DefaultReferenceName']
            ptyp = prop['m_Type'].split('.')[-1]
            value = self.values.get(ref, prop['m_Value'])
            if ptyp == 'Texture2DShaderProperty':
                guid = value.get('m_Texture', {}).get('guid', '')
                if not guid:
                    guid = prop['m_Value'].get('m_Guid', '')
                resource = TEXTURES.get(guid)
                sampler = 'S' + str(len(self.samplers))
                self.samplers[sampler] = ('aoeimpact:' + resource['output'].replace('\\', '/').split('assets/aoeimpact/')[1].lower()) if resource else '@white'
                if resource and resource['linear']:self.linear_samplers.add(sampler)
                result = Expr(sampler, 0)
            else:
                width = {'Vector1ShaderProperty': 1, 'BooleanShaderProperty': 1, 'Vector2ShaderProperty': 2,
                         'Vector3ShaderProperty': 3, 'Vector4ShaderProperty': 4, 'ColorShaderProperty': 4}[ptyp]
                # Unity 材质中的 Color 存储在线性域，Vector2 的 m_Colors 不转换。
                result = literal(value, width)
        elif typ == 'BranchNode':
            pred = inp(0)
            if pred.constant is None:
                a,b=inp(1),inp(2)
                n=max(a.width,b.width)
                result=Expr(f'({pred.code}>0.5?{a.as_n(n)}:{b.as_n(n)})',n)
            else:
                result = inp(1 if pred.constant else 2)
        elif typ == 'KeywordNode':
            prop = self.objects[node['m_Keyword']['m_Id']]
            ref = prop.get('m_OverrideReferenceName') or prop['m_DefaultReferenceName']
            result = inp(prop['m_Entries'][int(self.values.get(ref, prop['m_Value']))]['id'])
        elif typ == 'RedirectNodeData':
            result = inp(0)
        elif typ == 'VertexColorNode':
            result = Expr('particleColor', 4)
        elif typ == 'UVNode':
            result = Expr('vec4(uv,0.0,0.0)' if node['m_OutputChannel'] == 0 else 'customData', 4)
        elif typ == 'TimeNode':
            result = Expr({0: 'LayerAge', 1: 'sin(LayerAge)', 2: 'cos(LayerAge)', 3: '0.016666667', 4: '60.0'}[slot_id])
        elif typ in ['Vector1Node', 'SliderNode']:
            result = inp(1,1)
        elif typ == 'BooleanNode':
            result = literal(node['m_Value'])
        elif typ == 'Vector2Node':
            result = Expr('vec2(%s,%s)' % (inp(1, 1).code, inp(2, 1).code), 2)
        elif typ == 'SplitNode':
            result = Expr('(' + inp(0, 4).code + ').' + 'xyzw'[slot_id-1])
        elif typ == 'CombineNode':
            n = {4: 4, 5: 3, 6: 2}[slot_id]
            result = Expr(f'vec{n}(' + ','.join(inp(i, 1).code for i in range(n)) + ')', n)
        elif typ == 'SampleTexture2DNode':
            tex = inp(1).code
            # 工具按 PNG 顶部行上传；保持 Unity 的 UV 向上，再在采样边界翻转。
            result = Expr(f'{"sampleLinear" if tex in self.linear_samplers else "sampleSource"}({tex},{inp(2,2).code})', 4)
            if slot_id != 0:
                result = Expr('(' + result.code + ').' + 'rgba'[slot_id-4])
        elif typ == 'TilingAndOffsetNode':
            result = Expr(f'({inp(0,2).code}*{inp(1,2).code}+{inp(2,2).code})', 2)
        elif typ == 'RotateNode':
            angle = inp(2, 1).code
            if node.get('m_Unit') == 1:
                angle = f'radians({angle})'
            result = Expr(f'rotateUV({inp(0,2).code},{inp(1,2).code},{angle})', 2)
        elif typ in ['AddNode', 'SubtractNode', 'MultiplyNode', 'PowerNode', 'DivideNode', 'DotProductNode']:
            a, b = inp(0), inp(1)
            width = max(a.width, b.width)
            aa, bb = a.as_n(width), b.as_n(width)
            if typ == 'PowerNode':
                result = Expr(f'pow(abs({aa}),{bb})', width)
            elif typ == 'DotProductNode':
                result = Expr(f'dot({aa},{bb})')
            else:
                result = Expr('(' + aa + {'AddNode': '+', 'SubtractNode': '-', 'MultiplyNode': '*', 'DivideNode': '/'}[typ] + bb + ')', width)
        elif typ in ['OneMinusNode', 'SaturateNode', 'AbsoluteNode', 'SineNode']:
            a = inp(0)
            result = Expr({'OneMinusNode': f'(1.0-{a.code})', 'SaturateNode': f'clamp({a.code},0.0,1.0)',
                           'AbsoluteNode': f'abs({a.code})', 'SineNode': f'sin({a.code})'}[typ], a.width)
        elif typ == 'SmoothstepNode':
            inputs = [inp(i) for i in [0, 1, 2]]
            n = max(x.width for x in inputs)
            result = Expr('safeSmooth(' + ','.join(x.as_n(n) for x in inputs) + ')', n)
        elif typ == 'SubGraphNode':
            slots = self.slots(node)
            ids = {s['m_DisplayName']: i for i, s in slots.items()}
            result = Expr('dissolve(' + ','.join(inp(ids[name], 1).code for name in ['In', 'Dissolve Amount', 'Falloff']) + ')')
        elif typ == 'RemapNode':
            a, r, t = inp(0), inp(1, 2), inp(2, 2)
            result = Expr(f'(({t.code}).x+({a.code}-({r.code}).x)*(({t.code}).y-({t.code}).x)/max(0.00001,({r.code}).y-({r.code}).x))', a.width)
        elif typ == 'PosterizeNode':
            a, steps = inp(0), inp(1)
            n = max(a.width, steps.width)
            result = Expr(f'(floor({a.as_n(n)}*{steps.as_n(n)})/{steps.as_n(n)})', n)
        elif typ == 'NormalVectorNode':
            result = Expr('normalize(normalView)', 3)
        elif typ == 'ViewDirectionNode':
            result = Expr('normalize(-viewPosition)', 3)
        elif typ == 'ColorspaceConversionNode':
            conversion = node['m_Conversion']
            result = Expr(('toSrgb' if conversion == {'from': 1, 'to': 0} else 'toLinear') + '(' + inp(0, 3).code + ')', 3)
        elif typ == 'SceneDepthNode':
            # 原图的 Linear01 深度乘 FarPlane 后再减 ScreenPosition.w。
            # 这里用平地高度近似 gap，同时保留这条节点链的实际单位关系。
            result = Expr('(-viewPosition.z+groundDepthGap)/1000.0')
        elif typ == 'ScreenPositionNode':
            result = Expr('vec4(0.0,0.0,0.0,-viewPosition.z)', 4)
        elif typ == 'CameraNode' and slot_id == 4:
            result = Expr('1000.0')
        elif typ == 'FlipbookNode':
            result = Expr(f'flipbook({inp(0,2).code},{inp(1,1).code},{inp(2,1).code},{inp(3,1).code})', 2)
        else:
            raise ValueError(f'未知节点 {typ}: {node}')
        if typ not in ['PropertyNode', 'BranchNode', 'KeywordNode', 'RedirectNodeData'] and result.width and result.constant is None:
            name = 'n' + str(len(self.lines))
            self.lines.append(f'    {"float" if result.width==1 else "vec"+str(result.width)} {name} = {result.code}; // {typ} {object_id[:8]}:{slot_id}')
            result = Expr(name, result.width)
        self.memo[key] = result
        return result

    def fragment(self):
        outputs = {}
        for node in self.objects.values():
            if node['m_Type'].endswith('.BlockNode') and node.get('m_SerializedDescriptor', '').startswith('SurfaceDescription.'):
                outputs[node['m_SerializedDescriptor'].split('.')[-1]] = self.input(node, 0)
        color = outputs['BaseColor'].as_n(3)
        alpha = outputs['Alpha'].as_n(1)
        samplers = '\n'.join('uniform sampler2D ' + s + ';' for s in self.samplers)
        return ('''#version 150
// 由源 ShaderGraph 连接生成，静态分支按对应 Material 折叠。
in vec2 uv;
in vec3 normalView;
in vec3 viewPosition;
in vec3 worldPosition;
in vec4 particleColor;
in vec4 customData;
flat in float alive;
uniform float LayerAge;
out vec4 fragColor;
''' + samplers + '''
vec3 toLinear(vec3 c){return mix(c/12.92,pow((c+0.055)/1.055,vec3(2.4)),step(vec3(0.04045),c));}
vec3 toSrgb(vec3 c){return mix(c*12.92,1.055*pow(max(c,vec3(0.0)),vec3(1.0/2.4))-0.055,step(vec3(0.0031308),c));}
vec2 rotateUV(vec2 p,vec2 c,float a){p-=c;float s=sin(a),k=cos(a);return mat2(k,-s,s,k)*p+c;}
vec2 flipbook(vec2 p,float w,float h,float frame){float f=mod(floor(frame),w*h);return (p+vec2(mod(f,w),h-1.0-floor(f/w)))/vec2(w,h);}
float safeSmooth(float a,float b,float x){return smoothstep(a,max(a+0.00001,b),x);}
vec2 safeSmooth(vec2 a,vec2 b,vec2 x){return smoothstep(a,max(a+0.00001,b),x);}
vec3 safeSmooth(vec3 a,vec3 b,vec3 x){return smoothstep(a,max(a+0.00001,b),x);}
vec4 safeSmooth(vec4 a,vec4 b,vec4 x){return smoothstep(a,max(a+0.00001,b),x);}
float dissolve(float x,float amount,float falloff){float edge=mix(-falloff,1.0,amount);return safeSmooth(edge,edge+falloff,x);}
vec4 sampleSource(sampler2D s,vec2 p){vec4 c=texture(s,vec2(p.x,1.0-p.y));return vec4(toLinear(c.rgb),c.a);}
vec4 sampleLinear(sampler2D s,vec2 p){return texture(s,vec2(p.x,1.0-p.y));}
void main(){
    if(alive<0.5)discard;
    float groundDepthGap=max(worldPosition.y,0.0);
''' + '\n'.join(self.lines) + f'\n    fragColor=vec4({color},clamp({alpha},0.0,1.0));\n' + '}\n')


def animation_curve(curve, t):
    keys = curve['m_Curve']
    if not keys:
        return 0.0
    if t <= keys[0]['time']:
        return keys[0]['value']
    for a, b in zip(keys, keys[1:]):
        if t > b['time']:
            continue
        dt = b['time'] - a['time']
        x = (t - a['time']) / dt
        if not math.isfinite(a['outSlope']):
            return a['value']
        return ((2*x**3-3*x*x+1)*a['value'] + (x**3-2*x*x+x)*dt*a['outSlope']
                + (-2*x**3+3*x*x)*b['value'] + (x**3-x*x)*dt*b['inSlope'])
    return keys[-1]['value']


def minmax(curve, t, r):
    mode = curve['minMaxState']
    if mode == 0:
        return curve['scalar']
    if mode == 3:
        return curve['minScalar'] + (curve['scalar']-curve['minScalar'])*r
    a = animation_curve(curve['maxCurve'], t)*curve['scalar']
    if mode == 2:
        a = animation_curve(curve['minCurve'], t)*curve['minScalar']*(1-r)+a*r
    return a


def gradient(value, t, r):
    mode = value['minMaxState']
    if mode == 0:
        return channels(value['maxColor'])
    if mode == 2:
        return [a+(b-a)*r for a,b in zip(channels(value['minColor']), channels(value['maxColor']))]
    if mode == 4:
        t = r
    def at(g):
        result = []
        for count, times, components in [('m_NumColorKeys','ctime','rgb'),('m_NumAlphaKeys','atime','a')]:
            keys=[(g[times+str(i)]/65535, [g['key'+str(i)][c] for c in components]) for i in range(g[count])]
            keys.sort()
            vals=keys[-1][1]
            if t <= keys[0][0]: vals=keys[0][1]
            else:
                for (ta,a),(tb,b) in zip(keys,keys[1:]):
                    if t<=tb:
                        f=(t-ta)/max(tb-ta,1e-8)
                        vals=[x+(y-x)*f for x,y in zip(a,b)]
                        break
            result+=vals
        return result
    a=at(value['maxGradient'])
    if mode==3:
        a=[x+(y-x)*r for x,y in zip(at(value['minGradient']),a)]
    return a


def add(a,b): return [x+y for x,y in zip(a,b)]
def mul(a,s): return [x*s for x in a]
def length(a): return math.sqrt(sum(x*x for x in a))
def normalize(a): return mul(a,1/max(length(a),1e-8))
def to_linear(c):return c/12.92 if c<=0.04045 else ((c+0.055)/1.055)**2.4


def rotate(p, angles):
    # Unity 的 Euler 顺序 Z -> X -> Y；粒子 Mesh 引用不带 FBX GameObject 变换。
    x,y,z=p; a,b,c=angles
    x,y=x*math.cos(c)-y*math.sin(c),x*math.sin(c)+y*math.cos(c)
    y,z=y*math.cos(a)-z*math.sin(a),y*math.sin(a)+z*math.cos(a)
    return [x*math.cos(b)+z*math.sin(b),y,-x*math.sin(b)+z*math.cos(b)]


def mesh_sources():
    meshes={}
    for asset in read('inventory.json'):
        if not asset['path'].lower().endswith('.fbx'):continue
        name=Path(asset['path']).stem
        data=read(name+'.fbx.json')
        objects=next(x for x in data if x['name']=='Objects')['children']
        geometry=next(x for x in objects if x['name']=='Geometry')
        fields={x['name']:x for x in geometry['children']}
        v=fields['Vertices']['props'][0]
        indices=fields['PolygonVertexIndex']['props'][0]
        nf={x['name']:x['props'] for x in fields['LayerElementNormal']['children']}
        tf={x['name']:x['props'] for x in fields['LayerElementUV']['children']}
        normals=nf['Normals'][0];uvs=tf['UV'][0];uvindex=tf['UVIndex'][0]
        lines=['# FBX Mesh 本地坐标；保留逐角法线；X 镜像转入右手渲染坐标。',
               '# V 预补偿 ShaderLab/SlashBlade OBJ 读取器的 1-V，使 ShaderGraph 收到源 Unity UV。']
        for i in range(0,len(v),3):lines.append('v '+ ' '.join(num(x) for x in [-v[i],v[i+1],v[i+2]]))
        for i in range(0,len(uvs),2):lines.append('vt '+ ' '.join(num(x) for x in [uvs[i],1-uvs[i+1]]))
        for i in range(0,len(normals),3):lines.append('vn '+ ' '.join(num(x) for x in [-normals[i],normals[i+1],normals[i+2]]))
        polygon=[];draw=0
        for corner,index in enumerate(indices):
            polygon.append(f'{(index if index>=0 else -index-1)+1}/{uvindex[corner]+1}/{corner+1}')
            if index<0:
                for j in range(1,len(polygon)-1):
                    lines.append('f '+ ' '.join([polygon[0],polygon[j+1],polygon[j]]));draw+=3
                polygon=[]
        out=ROOT/'assets/aoeimpact/meshes/source'/ (slug(name)+'.obj')
        out.write_text('\n'.join(lines)+'\n',encoding='utf-8')
        meshes[asset['guid']] = (out,draw)
    return meshes


FPS=60
FRAMES=193
ROWS=11
TRACKS=ROOT/'assets/aoeimpact/textures/source/tracks'
TRACKS.mkdir(exist_ok=True)


def build_particles(prefab, root_id=None, *, emitter_delay=False):
    systems={x['id']:x for x in prefab['particles']}
    root=systems[root_id] if root_id is not None else next(x for x in systems.values() if x['name'].startswith('explosion_'))
    particles={k:[] for k in systems}
    rng=random.Random(242246)
    def emit(s, start, anchor, parent_velocity, window):
        modules=s['modules'];initial=modules['InitialModule'];emission=modules['EmissionModule']
        if emitter_delay and s['delay']['scalar'] != 0:
            delay = s['delay']
            start += minmax(delay, 0, rng.random() if delay['minMaxState'] in (2, 3) else 0.5)
        schedule=[]
        for burst in emission['m_Bursts']:
            cycles=max(1,burst['cycleCount'])
            if burst['cycleCount']==0 and s is not root:cycles=max(1,math.ceil(window/burst['repeatInterval']))
            for cycle in range(cycles):
                dt=burst['time']+cycle*burst['repeatInterval']
                if s is not root and dt>window:continue
                schedule.extend([dt]*round(minmax(burst['countCurve'],0,rng.random())))
        rate=minmax(emission['rateOverTime'],0,rng.random())
        distance=minmax(emission['rateOverDistance'],0,rng.random())*length(parent_velocity)
        rate+=distance
        if rate>0:schedule.extend(i/rate for i in range(1,int(window*rate)+1))
        for dt in schedule:
            rnd=[rng.random() for _ in range(20)]
            life=max(0.001,minmax(initial['startLifetime'],0,rnd[0]))
            pos=add(anchor,mul(parent_velocity,dt))
            shape=modules.get('ShapeModule')
            direction=[0,0,1]
            if shape:
                angle=math.radians(shape['angle']);phi=rnd[1]*math.tau
                radius=shape.get('radius',{}).get('value',0)*math.sqrt(rnd[2])
                angles=[math.radians(x) for x in channels(shape['m_Rotation'],3)]
                if shape['type']==0:
                    z=rnd[3]*2-1
                    d=[math.sqrt(max(0,1-z*z))*math.cos(phi),math.sqrt(max(0,1-z*z))*math.sin(phi),z]
                    inner=1-shape.get('radiusThickness',1)
                    offset=mul(d,shape.get('radius',{}).get('value',0)*(inner**3+(1-inner**3)*rnd[2])**(1/3))
                    direction=rotate(d,angles)
                elif shape['type']==4:
                    offset=[radius*math.cos(phi),radius*math.sin(phi),0]
                    theta=angle*math.sqrt(rnd[3])
                    direction=rotate([math.sin(theta)*math.cos(phi),math.sin(theta)*math.sin(phi),math.cos(theta)],angles)
                else:raise ValueError('未实现源 Shape 类型: '+str(shape['type']))
                pos=add(pos,add(channels(shape['m_Position'],3),rotate(offset,angles)))
            velocity=mul(direction,minmax(initial['startSpeed'],0,rnd[4]))
            if 'InheritVelocityModule' in modules:velocity=add(velocity,parent_velocity)
            if s is root and 'CollisionModule' in modules:
                # Collision 的 radiusScale=0.14，以源尺寸估算平地死亡点。
                radius=minmax(initial['startSize'],0,rnd[5])*0.5*modules['CollisionModule']['radiusScale']
                life=min(life,max(0,(pos[1]-radius)/max(-velocity[1],1e-6)))
            particle={'birth':start+dt,'life':life,'position':pos,'velocity':velocity,'random':rnd,'system':s}
            if root['name']=='explosion_tech' and s['id']==4767092633704841884:
                # 公开预览校准：仅绘制方向跟随父弹道，不把父速度加入子粒子物理运动。
                # Mesh 的速度槽只用于定向，烘焙前归一化避免 0.001 低速被定点误差偏转。
                particle['meshDirection']=normalize(parent_velocity)
            particles[s['id']].append(particle)
            for sub in modules.get('SubModule',{}).get('subEmitters',[]):
                if sub['type'] not in [0,2]:raise ValueError('未实现 SubEmitter trigger')
                wait=life if sub['type']==2 else 0
                child=systems[sub['emitter']['fileID']]
                emit(child,start+dt+wait,add(pos,mul(velocity,wait)),velocity,life if sub['type']==0 else child['length'])
    emit(root,0,[0,0,0],[0,0,0],root['length'])
    return root, particles


def particle_frames(particle):
    s=particle['system'];m=s['modules'];i=m['InitialModule'];rnd=particle['random']
    position=particle['position'][:];velocity=particle['velocity'][:]
    base_size=[minmax(i[k],0,rnd[5+j]) for j,k in enumerate(['startSize','startSizeY','startSizeZ'])]
    if not i['size3D']:base_size=[base_size[0]]*3
    base_rot=[minmax(i[k],0,rnd[8+j]) for j,k in enumerate(['startRotationX','startRotationY','startRotation'])]
    if not i['rotation3D']:base_rot[:2]=[0,0]
    base_color=gradient(i['startColor'],0,rnd[11])
    previous=0
    for frame in range(FRAMES):
        age=frame/FPS-particle['birth'];t=max(0,min(1,age/particle['life']))
        active=0<=age<particle['life'];dt=max(0,min(age,particle['life']))-previous;previous+=dt
        if dt>0:
            force=m.get('ForceModule');grav=minmax(i['gravityModifier'],t,rnd[12])
            acceleration=[0,-9.81*grav,0]
            if force:acceleration=add(acceleration,[minmax(force[k],t,rnd[12+j]) for j,k in enumerate('xyz')])
            velocity=add(velocity,mul(acceleration,dt))
            clamp=m.get('ClampVelocityModule')
            if clamp:
                limit=minmax(clamp['magnitude'],t,rnd[13]);speed=length(velocity)
                if speed>limit:
                    damping=1-(1-clamp['dampen'])**(dt*60)
                    velocity=mul(velocity,(speed+(limit-speed)*damping)/speed)
            position=add(position,mul(velocity,dt))
        size=base_size[:]
        if 'SizeModule' in m:
            module=m['SizeModule'];curves=[module['curve'],module['y'],module['z']] if module['separateAxes'] else [module['curve']]*3
            size=[a*max(0,minmax(c,t,rnd[14])) for a,c in zip(size,curves)]
        color=base_color[:]
        if 'ColorModule' in m:color=[a*b for a,b in zip(color,gradient(m['ColorModule']['gradient'],t,rnd[15]))]
        if s['renderer']['m_ApplyActiveColorSpace']:
            color[:3]=[to_linear(c) for c in color[:3]]
        rotation=base_rot[:]
        if 'RotationModule' in m:
            rotation[2]+=minmax(m['RotationModule']['curve'],t,rnd[14])*max(age,0)
        custom=[0]*4;data=m.get('CustomDataModule')
        if data and data['mode0']==1:
            custom=[minmax(data['vector0_'+str(j)],t,rnd[16]) for j in range(4)]
        elif data and data['mode0']==2:
            custom=gradient(data['color0'],t,rnd[16])
        uvmod=m.get('UVModule')
        uvframe=0
        if uvmod:
            uvframe=minmax(uvmod['startFrame'],0,rnd[17])+minmax(uvmod['frameOverTime'],t,rnd[18])*uvmod['tilesX']*uvmod['tilesY']
        # 原包 NoiseModule 的算法属于 Unity，保留小幅确定性位移近似并在文档标明。
        pos=position[:]
        if 'NoiseModule' in m:
            noise=m['NoiseModule'];amp=minmax(noise['strength'],t,rnd[18])
            pos=add(pos,[math.sin(age*noise['frequency']*math.tau+rnd[j]*math.tau)*amp*0.15 for j in range(3)])
        draw_velocity=particle.get('meshDirection',velocity)
        yield [-pos[0],pos[1],pos[2],float(active),size[0],size[1],size[2],uvframe,
               rotation[0],-rotation[1],-rotation[2],max(age,0),*custom,*color,-draw_velocity[0],draw_velocity[1],draw_velocity[2],0]


def bake(name,particles):
    # 24 标量 / 帧，其中颜色使用 RGBA8，其余成对 16 位定点；位置误差 < 0.0005 格。
    # Mesh 球壳在默认 +Z 观察方向按锚点由远至近；任意机位的动态排序留给运行端。
    if particles and particles[0]['system']['renderer']['m_RenderMode']==4:
        particles=sorted(particles,key=lambda p:p['position'][2])
    w=len(particles);image=Image.new('RGBA',(w,FRAMES*ROWS))
    pixels=image.load()
    for col,particle in enumerate(particles):
        for frame,values in enumerate(particle_frames(particle)):
            packed=[]
            for k in range(0,16,2):
                pair=[round((max(-32,min(32,x))+32)/64*65535) for x in values[k:k+2]]
                packed.append((pair[0]>>8,pair[0]&255,pair[1]>>8,pair[1]&255))
            packed.append(tuple(round(max(0,min(1,x))*255) for x in values[16:20]))
            for k in [20,22]:
                pair=[round((max(-32,min(32,x))+32)/64*65535) for x in values[k:k+2]]
                packed.append((pair[0]>>8,pair[0]&255,pair[1]>>8,pair[1]&255))
            for row,pixel in enumerate(packed):pixels[col,frame*ROWS+row]=pixel
    path=TRACKS/(name+'.png');image.save(path)
    write(Path(str(path)+'.mcmeta'),{'texture':{'blur':False,'clamp':True}})
    return 'aoeimpact:textures/source/tracks/'+name+'.png'


def uniform(name,typ,count,values):return {'name':name,'type':typ,'count':count,'values':values}
MATRICES=[uniform(n,'matrix4x4',16,[1 if j%5==0 else 0 for j in range(16)]) for n in ['ModelViewMat','ProjMat']]


def tech_render_state(mat):
    target=next(o for o in GRAPHS[mat['shader']]['objects'] if o['m_Type'].endswith('.UniversalTarget'))
    if target['m_AllowMaterialOverride']:
        raise ValueError('Tech 材质意外启用了状态覆盖，需显式解析源 Material')
    if target['m_RenderFace'] not in [0,2] or target['m_ZTestMode'] not in [4,8]:
        raise ValueError('未支持的 Tech 源图渲染状态')
    # Graph 禁止覆盖时，旧 Material._Cull 值不能替代 Graph 的 RenderFace。
    return {'depthTest':target['m_ZTestMode']!=8,'depthWrite':False,'cull':target['m_RenderFace']==2}


def generate_components(meshes):
    manifest_path=ROOT/'source-manifest.json'
    previous=json.loads(manifest_path.read_text(encoding='utf-8')) if OPTIONS.preset and manifest_path.exists() else {}
    manifests=previous.get('presets',[])[:]
    for prefab in read('prefabs.json'):
        root,particles=build_particles(prefab)
        mode=root['name'].split('_')[-1]
        if OPTIONS.preset and mode!=OPTIONS.preset:continue
        layers=[{'id':'ground','preview':'components/source-ground.preview.json','start':0,'duration':3.2}]
        systems=sorted(prefab['particles'],key=lambda s:s['renderer']['m_SortingOrder'])
        info=[]
        for s in systems:
            tracks=particles[s['id']]
            if not tracks:continue
            name=mode+'-'+slug(s['name'])+'-'+str(s['id'])[-4:]
            texture=bake(name,tracks)
            mat=MATERIALS[s['materials'][0]];material_name=slug(mat['name'])+('-sphere' if mat['name']=='Scifi' else '')
            r=s['renderer'];render_mode=r['m_RenderMode'];stride=6
            mesh={'copies':len(tracks)}
            if render_mode==4:
                guid=r['m_Mesh']['guid']
                if guid=='0000000000000000e000000000000000':
                    model=ROOT/'assets/aoeimpact/meshes/impact-sphere.obj';stride=11904
                else:model,stride=meshes[guid]
                mesh['model']='../../'+model.relative_to(ROOT).as_posix()
            shader={
                'vertex':'aoeimpact:imported/track','fragment':'aoeimpact:imported/'+material_name,
                'attributes':['Position','UV0','Normal'],
                'samplers':[{'name':'TrackTex'},{'name':'TrailTex'}]+[{'name':k} for k in read_samplers(material_name)],
                'uniforms':MATRICES+[uniform('LayerAge','float',1,[0.85]),uniform('Stride','float',1,[stride]),
                                    uniform('RenderMode','float',1,[render_mode]),uniform('Alignment','float',1,[r['m_RenderAlignment']]),
                                    uniform('LengthScale','float',1,[r['m_LengthScale']]),uniform('VelocityScale','float',1,[r['m_VelocityScale']]),
                                    uniform('Pivot','float',3,channels(r['m_Pivot'],3)),
                                    uniform('TrailLifetime','float',1,[0.15]),
                                    uniform('Tiles','float',2,[s['modules'].get('UVModule',{}).get('tilesX',1),s['modules'].get('UVModule',{}).get('tilesY',1)])],
                'blend':{'func':'add','srcrgb':'srcalpha','dstrgb':'one' if mat['shader'].endswith(('SH_Base_Additive.shadergraph','SH_Sequence.shadergraph')) else '1-srcalpha','srcalpha':'one','dstalpha':'1-srcalpha'}
            }
            write(CORE/(name+'.json'),shader)
            preview={'shader':'../../assets/aoeimpact/shaders/core/imported/'+name+'.json','resourceRoots':['../..'],
                     'target':'quad','scale':1,'mesh':mesh,'state':{'depthTest':True,'depthWrite':False,'cull':render_mode==4},
                     'textures':{'TrackTex':texture,'TrailTex':'@white',**read_samplers(material_name)}}
            if mode=='tech':preview['state']=tech_render_state(mat)
            write(COMP/(name+'.preview.json'),preview)
            layers.append({'id':name,'preview':'components/imported/'+name+'.preview.json','start':0,'duration':3.2})
            info.append({'id':name,'sourceId':s['id'],'sourceMaterial':mat['path'],'particles':len(tracks),'verticesPerParticle':stride})
            if s is root:
                trail_mat=MATERIALS[s['materials'][1]];trail_name=slug(trail_mat['name']);trail_id=mode+'-trails'
                trail_shader=json.loads(json.dumps(shader));trail_shader['fragment']='aoeimpact:imported/'+trail_name
                trail_shader['samplers']=[{'name':'TrackTex'},{'name':'TrailTex'}]+[{'name':k} for k in read_samplers(trail_name)]
                trail=s['modules']['TrailModule']
                gradient_image=Image.new('RGBA',(256,1))
                for j in range(256):
                    col=gradient(trail['colorOverTrail'],j/255,0.5)
                    col[:3]=[to_linear(c) for c in col[:3]]
                    gradient_image.putpixel((j,0),tuple(round(max(0,min(1,c))*255) for c in col))
                gradient_path=TRACKS/(trail_id+'-gradient.png');gradient_image.save(gradient_path)
                write(Path(str(gradient_path)+'.mcmeta'),{'texture':{'blur':True,'clamp':True}})
                for u in trail_shader['uniforms']:
                    if u['name']=='RenderMode':u['values']=[9]
                    if u['name']=='Stride':u['values']=[6]
                    # Trail lifetime 是粒子初始寿命的倍数，碰撞提前死亡不缩短该倍数。
                    if u['name']=='TrailLifetime':u['values']=[trail['lifetime']['scalar']*s['modules']['InitialModule']['startLifetime']['scalar']]
                trail_shader['blend']['dstrgb']='1-srcalpha'
                write(CORE/(trail_id+'.json'),trail_shader)
                trail_preview=json.loads(json.dumps(preview));trail_preview['shader']='../../assets/aoeimpact/shaders/core/imported/'+trail_id+'.json'
                trail_preview['mesh']={'copies':len(tracks)*12};trail_preview['state']['cull']=False
                if mode=='tech':trail_preview['state']=tech_render_state(trail_mat)
                trail_preview['textures']={'TrackTex':texture,'TrailTex':'aoeimpact:textures/source/tracks/'+trail_id+'-gradient.png',**read_samplers(trail_name)}
                write(COMP/(trail_id+'.preview.json'),trail_preview)
                layers.insert(-1,{'id':trail_id,'preview':'components/imported/'+trail_id+'.preview.json','start':0,'duration':3.2})
        config={'shader':'assets/aoeimpact/shaders/core/source-particles.json','resourceRoots':['.'],'target':'quad','scale':1,
                'textures':{'MainTex':'@white','DissolveTex':'@white'},
                'scene':{'terrain':False,'entity':False,'background':False},'camera':{'yaw':4,'pitch':8,'distance':9.2,'fov':60},
                'sequence':{'duration':3.2,'loop':False,'postprocess':'components/source-composite.preview.json','layers':layers}}
        if mode=='tech':
            config['sequence']['postprocess']='components/tech-composite.preview.json'
            config['camera']={'yaw':4,'pitch':8,'distance':14,'fov':60}
        write(ROOT/('imported-'+mode+'.preview.json'),config)
        if mode=='wind':write(ROOT/'main.preview.json',config)
        entry={'preset':mode,'components':info}
        old=next((i for i,x in enumerate(manifests) if x['preset']==mode),None)
        if old is None:manifests.append(entry)
        else:manifests[old]=entry
    write(manifest_path,{'sourcePackageSha256':'75a15404d7881e5240ac14b51f16e97adcecafb02bbbb40277a794bafba29e25','fps':FPS,'frames':FRAMES,'visualCalibrations':{'Noise17.png':'额外 sRGB 解码以匹配公开截图的球壳阈值，非 Unity 导入器等价保证','tech-launch-rings':'仅绘制定向沿父弹道，归一化后烘焙；位置仍按源低速，未证明 Unity 定向完全等价','tech-bloom':'Tech BloomIntensity=0.6，其他套默认=2；有限 Gaussian 不等同 URP mip pyramid'},'presets':manifests})


def read_samplers(name):return json.loads((CORE/(name+'.samplers.json')).read_text(encoding='utf-8'))


if __name__ == '__main__':
    if OPTIONS.runtime_arcane:
        from export_arcane_runtime import export
        export(sys.modules[__name__])
        sys.exit(0)
    if OPTIONS.runtime_tech:
        from export_tech_runtime import export
        export(sys.modules[__name__])
        sys.exit(0)
    for path, mat in MATERIALS.items():
        if OPTIONS.preset:
            prefabs=[p for p in read('prefabs.json') if any(s['name']=='explosion_'+OPTIONS.preset for s in p['particles'])]
            used={m for p in prefabs for s in p['particles'] for m in s['materials']}
            if path not in used:continue
        graph = Graph(mat)
        fragment = graph.fragment()
        name = slug(mat['name'])
        # 文件系统大小写不敏感，两个 scifi 材质必须按源路径区分。
        if mat['name'] == 'Scifi':
            name += '-sphere'
        (CORE / (name + '.fsh')).write_text(fragment, encoding='utf-8')
        write(CORE / (name + '.samplers.json'), graph.samplers)
        print(name, len(graph.lines), graph.samplers)
    if not OPTIONS.materials_only:
        generate_components(mesh_sources())
