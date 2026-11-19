"""由 import_source.py --runtime-tech 调用；导出单次冲击，排除母弹体及其飞行子发射器。"""
import copy
import json
import math
import shutil
from pathlib import Path


def export(source):
    resources=source.ROOT.parents[1]/'src/main/resources/assets/fantasydesire'
    core=resources/'shaders/core'
    textures=resources/'textures/vfx/tech'
    models=resources/'models/vfx/tech'
    for path in [core,textures,models,resources/'vfx']:path.mkdir(parents=True,exist_ok=True)
    prefab=next(p for p in source.read('prefabs.json') if any(s['name']=='explosion_tech' for s in p['particles']))
    root,particles=source.build_particles(prefab,4767092633271525210)
    ids={4767092633271525210:'shell',4767092634117676668:'ring',4767092633634138324:'filled',
         4767092634044448170:'outline',4767092632895688846:'flash'}
    meshes=source.mesh_sources()
    source.Image.new('RGBA',(1,1),'white').save(textures/'white.png')
    layers=[];duration=0
    for system in sorted(prefab['particles'],key=lambda s:s['renderer']['m_SortingOrder']):
        sid=system['id']
        if sid not in ids:continue
        name=ids[sid];tracks=particles[sid]
        texture=source.bake('runtime-tech-'+name,tracks)
        shutil.copyfile(source.TRACKS/('runtime-tech-'+name+'.png'),textures/(name+'-track.png'))
        source.write(textures/(name+'-track.png.mcmeta'),{'texture':{'blur':False,'clamp':True}})
        renderer=system['renderer'];mesh=renderer['m_RenderMode']==4
        model=None;stride=6
        if mesh:
            guid=renderer['m_Mesh']['guid']
            if guid=='0000000000000000e000000000000000':
                model=source.ROOT/'assets/aoeimpact/meshes/impact-sphere.obj';stride=11904
            else:model,stride=meshes[guid]
            shutil.copyfile(model,models/(name+'.obj'))
        mat=source.MATERIALS[system['materials'][0]]
        graph=source.Graph(mat);fragment=graph.fragment()
        # 颜色由公开参数统一控制；源 Point 的白->黑->黄->蓝曲线不作为不透明球体覆盖场景。
        fragment=fragment.replace('uniform float LayerAge;','uniform float LayerAge;\nuniform vec4 Tint;')
        finish=fragment.rindex('    fragColor=')
        expression=fragment[finish:].split('fragColor=',1)[1].split(';',1)[0]
        fragment=fragment[:finish]+f'    vec4 sourceColor={expression};\n'
        fragment+='    float strength=max(max(sourceColor.r,sourceColor.g),sourceColor.b);\n'
        fragment+='    float opacity=sourceColor.a*Tint.a;\n'
        if name=='flash':
            fragment+='    opacity*=0.24*exp(-LayerAge*22.0); // 短促加色闪光，不保留黑色/黄色球体。\n'
        else:
            fragment+='    opacity*=smoothstep(0.0,0.025,strength); // 零发光区域透明，不形成黑球。\n'
        fragment+='    vec3 linearColor=toLinear(Tint.rgb)*strength;\n'
        fragment+='    vec3 mapped=clamp((linearColor*(2.51*linearColor+0.03))/(linearColor*(2.43*linearColor+0.59)+0.14),0.0,1.0);\n'
        fragment+='    fragColor=vec4(toSrgb(mapped),clamp(opacity,0.0,1.0));\n}\n'
        (core/('fd_tech_explosion_'+name+'.fsh')).write_text(fragment,encoding='utf-8')
        samplers={'TrackTex':'fantasydesire:textures/vfx/tech/'+name+'-track.png'}
        for sampler,resource in graph.samplers.items():
            filename='white.png' if resource=='@white' else resource.split('/')[-1]
            if resource!='@white':
                sourcepath=source.ROOT/'assets/aoeimpact/textures/source'/filename
                shutil.copyfile(sourcepath,textures/filename)
                shutil.copyfile(Path(str(sourcepath)+'.mcmeta'),textures/(filename+'.mcmeta'))
            samplers[sampler]='fantasydesire:textures/vfx/tech/'+filename
        shader={'vertex':'fantasydesire:fd_tech_explosion','fragment':'fantasydesire:fd_tech_explosion_'+name,
                'attributes':['Position','Color','UV0'],'samplers':[{'name':s} for s in samplers],
                'blend':{'func':'add','srcrgb':'srcalpha','dstrgb':'1-srcalpha' if name=='shell' else 'one',
                         'srcalpha':'one','dstalpha':'1-srcalpha'},
                'uniforms':source.MATRICES+[source.uniform('LayerAge','float',1,[0]),source.uniform('Stride','float',1,[stride]),
                    source.uniform('RenderMode','float',1,[renderer['m_RenderMode']]),
                    source.uniform('Pivot','float',3,source.channels(renderer['m_Pivot'],3)),
                    source.uniform('CenterPoint','float',3,[0,0,0]),source.uniform('EffectScale','float',1,[1]),
                    source.uniform('Tint','float',4,[0.25,0.85,1,1]),
                    source.uniform('LayerKind','int',1,[{'flash':0,'filled':1,'outline':2,'ring':3,'shell':4}[name]]),
                    source.uniform('Variation','float',4,[0,1,0,0])]}
        source.write(core/('fd_tech_explosion_'+name+'.json'),shader)
        # 记录各层源包络用于诊断；整套只按主球壳统一缩放，保留组件比例。
        extent=0.707107
        if mesh:
            pivot=source.channels(renderer['m_Pivot'],3)
            extent=max(source.length([float(v)-pivot[i] for i,v in enumerate(line.split()[1:])])
                       for line in model.read_text(encoding='utf-8').splitlines() if line.startswith('v '))
        for track in tracks:
            duration=max(duration,track['birth']+track['life'])
        # 从实际 RGBA8 定点轨迹读回，校准上传端真正绘制的尺寸。
        radius=0
        image=source.Image.open(textures/(name+'-track.png'))
        def pair(index,frame,row):
            b=image.getpixel((index,frame*11+row))
            return [(b[0]*256+b[1])/65535*64-32,(b[2]*256+b[3])/65535*64-32]
        for frame in range(source.FRAMES):
            for index in range(len(tracks)):
                p0,p1,s0,s1=[pair(index,frame,row) for row in range(4)]
                if p1[1]<0.5:continue
                center=p0+[p1[0]]
                if source.length(center)<0.001:center=[0,0,0]
                radius=max(radius,source.length(center)+extent*max(s0+[s1[0]]))
        layers.append({'id':name,'copies':len(tracks),'model':'fantasydesire:models/vfx/tech/'+name+'.obj' if mesh else None,
                       'textures':samplers,'referenceRadius':radius,'sourceId':sid,'sourceMaterial':mat['path']})
    radius=next(layer['referenceRadius'] for layer in layers if layer['id']=='shell')
    manifest={'sourceAuthor':'Namu',
              'sourceAssetUrl':'https://assetstore.unity.com/packages/vfx/particles/fire-explosions/aoe-explosions-pack-1-242246',
              'sourcePackageSha256':'75a15404d7881e5240ac14b51f16e97adcecafb02bbbb40277a794bafba29e25',
              'sourcePrefab':'explosion_tech/impact01','sourceDuration':duration,'referenceRadius':radius,
              'radiusMeaning':'主球壳完整展开半径与参数一致；全部组件共用主球壳缩放，保留源尺寸和扩散距离比例',
              'frames':source.FRAMES,'fps':source.FPS,'layers':layers,
              'corrections':['各层启用场景深度测试，关闭深度写入和背面剔除','Point 改短促加色闪光，去除黄黑核心','颜色统一由 RRGGBB 指定；不包含飞行母发射器及发射环',
                             '五层以主球壳为基准统一缩放，保留外环与碎片的源比例；固定种子控制水平旋转与碎片，不添加倾斜']}
    source.write(resources/'vfx/tech_explosion.json',manifest)
    preview_components=source.ROOT/'components/runtime-tech'
    preview_components.mkdir(exist_ok=True)
    clips=[]
    for layer in layers:
        name=layer['id']
        model={'copies':layer['copies']}
        if layer['model']:model['model']='../../../../src/main/resources/assets/fantasydesire/models/vfx/tech/'+name+'.obj'
        preview={'shader':'../../../../src/main/resources/assets/fantasydesire/shaders/core/fd_tech_explosion_'+name+'.json',
                 'resourceRoots':['../../../../src/main/resources'],'target':'quad','scale':1,'mesh':model,
                 'textures':layer['textures'],'state':{'depthTest':True,'depthWrite':False,'cull':False},
                 'uniforms':{'CenterPoint':[0,0,0],'EffectScale':3/radius,
                             'Variation':[0,1,0,0],'Tint':[0.25,0.85,1,1]}}
        source.write(preview_components/(name+'.preview.json'),preview)
        clips.append({'id':name,'preview':'components/runtime-tech/'+name+'.preview.json','start':0,'duration':duration})
    source.write(source.ROOT/'runtime-tech.preview.json',{
        'shader':'../../src/main/resources/assets/fantasydesire/shaders/core/fd_tech_explosion_shell.json',
        'textures':layers[-1]['textures'],
        'resourceRoots':['../../src/main/resources'],'target':'quad','scene':{'terrain':True,'entity':True,'background':True},
        'camera':{'yaw':25,'pitch':20,'distance':11,'fov':60},'sequence':{'duration':duration,'loop':False,'layers':clips}})
    print('Tech runtime:',len(layers),'layers, duration',duration,'radius',radius)
