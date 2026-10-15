# 永恒庭院：吞噬生长网络

正式玩法见 [设计与实现](../../plans/crimson-scythe-super-sa.md)。开场只有一朵巨型彼岸花，链接目标的死亡催生分支并使已有节点成长；终幕分支枯萎、根须逐级回流、中心以黑红闪光破灭。以下截图和数据均为 2026-10-15 网络版的新验收，已替换旧花海/三层荆棘资料。

![中心巨花](network-main.png)

![成长后的网络](network-stage-3.png)

## 启动与资源

在项目根目录运行：

```powershell
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\CrimsonGarden\main.preview.json
```

| 配置 | 场景 |
| --- | --- |
| main.preview.json | 单中心巨花、染红地面和初始单链接 |
| stage-0/1/2/3.preview.json | 中心与三个分支，成长阶段对照 |
| finale-0/10/19/20/25/40.preview.json | 枯萎、逐级汇流、黑红闪光、冲击波、彻底消失 |
| maximum.preview.json | 25 节点、24 根须、四链接 |
| maximum-lod.preview.json | 最大拓扑的低细分版本 |
| four.preview.json | 四个最大拓扑低细分实例，独立位移与 uniform |
| gap.preview.json | 台阶、立柱、悬空采样断开 |

直接引用正式 fd_crimson_garden 三件套。压缩 OBJ 只用于工具参考，由公共目录 tools/CrimsonGardenReference.java 调用正式纯 Java 几何导出，游戏不加载 OBJ。生成与几何检查：

```powershell
javac -encoding UTF-8 -cp "shaderDev/MinecraftShaderLab/.deps/*" -d shaderDev/MinecraftShaderLab/build/crimson-reference src/main/java/tennouboshiuzume/mods/FantasyDesire/specialeffects/effects/crimsonscythe/CrimsonGardenState.java src/main/java/tennouboshiuzume/mods/FantasyDesire/client/renderer/CrimsonGardenGeometry.java shaderDev/MinecraftShaderLab/tools/CrimsonGardenReference.java shaderDev/MinecraftShaderLab/tools/CrimsonGardenGeometryCheck.java
java -cp "shaderDev/MinecraftShaderLab/build/crimson-reference;shaderDev/MinecraftShaderLab/.deps/*" CrimsonGardenReference shaderDev/CrimsonGarden
java -cp "shaderDev/MinecraftShaderLab/build/crimson-reference;shaderDev/MinecraftShaderLab/.deps/*" CrimsonGardenGeometryCheck
```

## 输入契约

GLSL 150，POSITION_TEX_COLOR_NORMAL，Position/UV0/Color/Normal 顺序与注册一致。Position 保留庭院局部坐标；UV0 为花根 X/Z；Color.r 编码材质，g/b 为 round((rootY+32)*512) 的高低字节，a 为节点 ID（0–24）。Normal 是曲面法线。OBJ 的 V 翻转由导出器处理。

| uniform | 单位/用途 |
| --- | --- |
| FieldMat | 局部到当前绘制坐标的矩阵；ShaderLab 的 Y=-1.5 抵消默认模型平移 |
| TimeSeconds / PulseSeconds | 游戏秒 / 律动间隔秒 |
| Reveal / Opacity / Charge | 展开进度 / 透明度 / 池比例，0–1 |
| NodeCount | 节点数量，1–25 |
| NodeX/Y/Z、NodeParents | 各 25 个 float，局部根位置（格）与父 ID |
| NodeStages / NodeAges | 各 25 个 float，阶段（0–3）与出生年龄（游戏 tick） |
| Radius / BranchRadius / BandWidth / HalfHeight | 格；带宽为完整宽度 |
| FinaleAge | 终幕游戏 tick，-1 表示捕猎 |
| Cancelled / GrowthAge | 是否取消 / 最近吞噬经过的游戏 tick |

材质 1 为链接、2 茎、3 花被、4 花丝、5 汇流、6 地面覆盖、7 根须、8 黑红闪光、9 冲击波、10 碎屑。局部展开、Fresnel 边缘、纹理流动、吞噬脉冲与终幕增亮均由正式 shader 处理。标量 uniform 数组使用 Minecraft 的 count>4 / glUniform1fv 语义；工具扩展同步支持上传、类型校验和逐元素 GPU 读回。

预乘 RGB 暗部加额外红色发光，ONE / ONE_MINUS_SRC_ALPHA，alpha 为 ZERO / ONE。深度测试、剔除开启，关闭深度写入；AFTER_ENTITIES 提交，DEFERRED_WORLD 兼容队列延后重放。每批冻结自己的 uniform，资源重载后获取新实例，ShaderRenderScope 恢复状态。效果没有全屏闪白或全屏黑幕。

## 实际验证

环境：Minecraft 1.20.1、Forge 47.4.0、Java 17.0.12、RTX 3060 Laptop GPU、NVIDIA 576.88、OpenGL 3.2。原始样本见 [validation.json](validation.json)。

| 1080p 场景 | 顶点 | GPU draw 中位数（1/3/8 秒） |
| --- | ---: | ---: |
| 单中心近景 | 17208 | 0.37–0.38 ms |
| 最大 25 节点 | 192888 | 1.53–1.54 ms |
| 四个最大拓扑低细分网络 | 344400 | 4.15–4.17 ms |
| 终幕第 20 tick | 69996 | 1.03 ms |

每时间点预热 4 次、采样 8 次，测量期间本轮 Forge 进程已关闭。GL_TIME_ELAPSED 只统计自定义 draw，不包含 CPU 地形采样、顶点打包/上传、场景或兼容队列，不等同于游戏总帧率。四网络沿用低细分预算，不能解释为四个近景完整质量。

几何检查覆盖有限数、绕序/法线、台阶、悬空、终幕各时刻与 25 节点顶点预算；最大网络动态链接/汇流生成 CPU 中位约 0.30 ms、P95 0.36 ms。花体和地面缓存，只有链接与终幕流束动态生成。地面每 80 tick 或拓扑/阶段变化重建，游戏实际碰撞采样成本没有计入上述纯几何时间。

隐藏 ShaderLab 检查开场 0/6/12 tick、成长 0–3 阶、终幕 0/10/19/20/25/40 tick、近景、俯视、台阶/立柱遮挡、悬空、25 节点和四网络。第 40 tick 的截图与同场景 Opacity=0 对照哈希一致，无阶段残留。gap 场景验证效果几何断开；宿主地形仍是参考平台，不等同 Minecraft 任意地形。

![终幕第20 tick](network-finale-20.png)

![最大节点](network-maximum.png)

独立逻辑/协议 138 项通过；隔离存档隐藏 Forge 检查 24 项通过，涵盖真实超 SA、半耐久、外部及 Player 实际扣血去重、护盾/抗性、域外链接死亡、未链接死亡、取消死亡、牵引/墙体、冻结/单次释放、换刀和旁观取消。测试禁用自然刷怪，避免新刷怪参与伤害池均分；诊断 FakePlayer 单独绕过默认永久免疫/出生保护，临时开放目标规则后恢复配置。

游戏完整帧检查第一/第三人称、Fabulous、资源重载与取消后状态。隐藏游戏 RenderTick START–END 区间为整套客户端渲染 CPU 时间，中位 21.53 ms、P95 30.12 ms（54 样本），包含世界、实体、GUI 和其他模组，不能归因为单个庭院或与 ShaderLab GPU 时间相加。

![游戏 Fabulous](game-fabulous.png)

MinecraftShaderLab 的 SmokeTest、Verify（含 25 元素标量数组末值 GPU 读回）、debug-api.ps1 回归通过。Windows PowerShell 5.1 启动器已验证；API 测试父进程使用 PowerShell 7，隐藏子进程仍由 Windows PowerShell 5.1 启动。普通 clean build / compileJava / build 与逻辑检查通过，发布 JAR 排除诊断类。

本轮未安装 Oculus/光影包，未进行光影包实际视觉验收；DEFERRED_WORLD 注册和状态恢复契约保留，不能据此宣称任意光影包已兼容。