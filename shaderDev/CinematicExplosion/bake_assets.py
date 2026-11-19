"""原创烟火数据贴图：确定性椭球表面投影，不读取 Unity 或 Minecraft 美术资产。"""
from pathlib import Path
import json
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parent
OUT = ROOT / 'assets/cinematicexplosion/textures'
TILE, GRID, FRAMES = 128, 8, 64

# 随机方向的连续谱避免少数轴向正弦在烟雾里形成织物条纹。
_noise_rng = np.random.default_rng(124791)
NOISE_BANDS = []
for frequency, amplitude, count in [(5.5, .32, 14), (11., .16, 12),
                                     (22., .07, 10), (44., .025, 8)]:
    directions = _noise_rng.normal(size=(count, 3))
    directions /= np.linalg.norm(directions, axis=1, keepdims=True)
    phases = _noise_rng.uniform(0, 2*np.pi, count)
    NOISE_BANDS.append((directions*frequency, phases,
                        amplitude/np.sqrt(count*.5)))

def smooth(a, b, x):
    q = np.clip((x-a)/(b-a), 0, 1)
    return q*q*(3-2*q)

def noise(x, y, z):
    # 各向同性方向采样；z 是连续演化坐标，不是逐帧随机种子。
    value = np.zeros_like(x)
    for waves, phases, weight in NOISE_BANDS:
        for (wx, wy, wz), phase in zip(waves, phases):
            value += np.sin(x*wx+y*wy+z*wz+phase)*weight
    return value

def bake():
    OUT.mkdir(parents=True, exist_ok=True)
    rng = np.random.default_rng(81073)
    lobes = [(0., 0., .14, .55, .56, .48)]
    for j in range(17):
        angle = j*2.399963
        ring = .20 + .29*(j/16)**.5
        lobes.append((np.cos(angle)*ring, np.sin(angle)*ring*.88,
                      rng.uniform(-.16,.24), rng.uniform(.19,.32),
                      rng.uniform(.19,.31), rng.uniform(.17,.29)))
    yy, xx = np.mgrid[0:TILE, 0:TILE].astype(np.float32)
    x = (xx+.5)/TILE*2-1
    y = 1-(yy+.5)/TILE*2
    field = np.zeros((GRID*TILE, GRID*TILE, 4), np.uint8)
    normal = np.zeros_like(field)
    for f in range(FRAMES):
        age = f/(FRAMES-1)
        warp = noise(x, y, age*2.0)
        depth = np.full_like(x, -2)
        coverage = np.zeros_like(x)
        thickness = np.zeros_like(x)
        for j, (cx,cy,cz,rx,ry,rz) in enumerate(lobes):
            spin = .17*age
            tx = cx*np.cos(spin)-cy*np.sin(spin)
            ty = cx*np.sin(spin)+cy*np.cos(spin)
            q = ((x-tx)/rx)**2 + ((y-ty)/ry)**2
            q += warp*(.12+.12*age)
            inside = np.maximum(1-q, 0)
            front = cz + rz*np.sqrt(inside)
            depth = np.maximum(depth, np.where(q<1, front, -2))
            coverage = np.maximum(coverage, 1-smooth(.78,1.035,q))
            thickness += np.sqrt(inside)*.26
        # 密度退化和细节运动与 billboard 的尺度增长分别控制。
        turbulence = noise(x*1.25, y*1.25-age*.27, age*5.7)
        erosion = smooth(.72,1,age)*.57
        coverage *= smooth(-.45+erosion,.05+erosion,turbulence+thickness*.33)
        silhouette = smooth(.98,.87,np.sqrt(x*x+y*y))
        coverage *= silhouette
        z = np.where(depth>-1, depth, 0)
        z += turbulence*.028 * (coverage>.15)
        gy, gx = np.gradient(z, 2/TILE)
        # 图像 Y 向下，世界局部 Y 向上。
        n = np.stack([-gx,gy,np.ones_like(x)],axis=-1)
        n /= np.maximum(np.linalg.norm(n,axis=-1,keepdims=True),.001)
        n = n*.82 + np.array([0,0,.18],dtype=np.float32)
        n /= np.linalg.norm(n,axis=-1,keepdims=True)
        # 温度的大块分区与表面侵蚀分开，避免每处细节同时发亮。
        temperature = noise(x*.55, y*.55, age*1.4+11.7)
        hot = np.clip(.48 + temperature*.42 + thickness*.24
                      + turbulence*.18 - age*.85,0,1)
        data = np.stack([hot,np.clip(turbulence*.5+.5,0,1),
                         np.clip(thickness,0,1),coverage],axis=-1)
        norm = np.concatenate([n*.5+.5,coverage[...,None]],axis=-1)
        row,col = divmod(f,GRID)
        region = np.s_[row*TILE:(row+1)*TILE,col*TILE:(col+1)*TILE,:]
        field[region] = np.round(np.clip(data,0,1)*255).astype(np.uint8)
        normal[region] = np.round(np.clip(norm,0,1)*255).astype(np.uint8)
    for name,data in [('field',field),('normal',normal)]:
        Image.fromarray(data).save(OUT/(name+'.png'))
        (OUT/(name+'.png.mcmeta')).write_text(json.dumps(
            {'texture':{'blur':True,'clamp':True}},indent=2)+'\n',encoding='utf-8')
    print(json.dumps({'frames':FRAMES,'tile':TILE,'atlas':GRID*TILE,
                      'seed':81073,'output':str(OUT)},ensure_ascii=False))

if __name__ == '__main__':
    bake()
