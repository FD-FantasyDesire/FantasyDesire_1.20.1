# 永恒庭院：吞噬生长网络

正式玩法见 [设计与实现](../../plans/crimson-scythe-super-sa.md)。本轮改为所有花共享的球形伤害域：0–4 阶半径 4/7/10/13/16 格，捕获半径为 1.5 倍；伤害边界至捕获外缘渐变染色。根须是离开地表的三维弧形几何，不额外形成伤害带。近黑底层上的深红胶滴带辉光边缘，向所属花心移动并缩小，相邻密度自然融合。沿用 FrostField 式连续地形投影和实体深度保护，不按台阶高度或网格断开。以下为 2026-10-16 本轮实际验收记录。

![中心巨花](network-main.png)

![成长后的网络](network-stage-4.png)

## 启动与资源

在项目根目录运行：

```powershell
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\CrimsonGarden\main.preview.json
```

| 配置 | 场景 |
| --- | --- |
| main.preview.json | 单中心巨花、染红地面和初始单链接 |
| stage-0/1/2/3/4.preview.json | 中心与三个分支，成长阶段对照 |
| finale-0/10/19/20/25/40.preview.json | 枯萎、直射与链接汇流、暗核膨胀、余辉消散 |
| ground.preview.json | 正式深度投影：台阶、墙面连续包覆，实体与天空保护 |
| filter.preview.json | 正式全屏 shader；FinaleAge 对照汇聚聚焦和爆发闪烁 |
| maximum.preview.json | 25 节点、24 根须、四链接 |
| maximum-lod.preview.json | 最大拓扑的低细分版本 |
| four.preview.json | 四个最大拓扑低细分实例，独立位移与 uniform |
| gap.preview.json | 历史网格采样参考；实际游戏地形行为以 ground.preview.json 和 Forge 画面为准 |

世界网格引用正式 fd_crimson_garden 三件套。压缩 OBJ 由公共 tools/CrimsonGardenReference.java 调用纯 Java 几何导出，游戏不加载 OBJ；其中的采样地面仅作静态参考，正式游戏地面改由 fd_crimson_ground 深度投影。两个独立 pass 分别预览，完整组合由 Forge 截图验证。生成与几何检查：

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
| NodeStages / NodeAges | 各 25 个 float，阶段（0–4）与出生年龄（游戏 tick） |
| Radius / GrowthStep / CaptureScale | 球形基础半径（格）/ 每阶增量（格）/ 捕获比例 |
| FinaleAge | 终幕游戏 tick，-1 表示捕猎 |
| Cancelled / GrowthAge | 是否取消 / 最近吞噬经过的游戏 tick |

材质 1 为链接、2 茎、3 花被、4 花丝、5 圆头汇流粒子/短拖尾、6 地面覆盖、7 根须、8 三维暗核、9 次要冲击波、11 多瓣焰云。材质 10 的尖锐碎屑不再生成。环境粒子起点固定，分批从四周及上方向花心直射；每朵分支额外沿完整父链回流，保留圆头和细拖尾。爆发使用多层闭合椭球面、连续径向法线和流动明暗纹理，属于几何体积近似，未使用深度积分。

NodeStages 参与三维球域半径计算，与服务端采用相同的基础半径、每阶增量和 16/24 格上限。球域取并集；伤害半径内全覆盖，至捕获外缘平滑归零。根须侧弯最多 3 格，向上弧度最多 4 格；服务端落点检查、世界管状几何及沿链汇流粒子共用 12 段采样。根须无须采样地表，地面仅更新节点 uniform。

预乘 RGB 暗部加额外红色发光，ONE / ONE_MINUS_SRC_ALPHA，alpha 为 ZERO / ONE。世界几何开启深度测试和剔除，关闭深度写入；花体、实体链接与终幕在 AFTER_ENTITIES 提交，DEFERRED_WORLD 兼容队列延后重放。每批冻结自己的 uniform，资源重载后取新实例，ShaderRenderScope 恢复状态。

`fd_crimson_ground` 为 GLSL 150、POSITION_TEX、POST_WORLD，新增 InvViewProj（投影与视图旋转的逆矩阵）、FieldCenter（中心相对相机位置，格）、DepthUvScale（实际深度 UV 比例）。AFTER_CUTOUT_BLOCKS 保存独立块深度；原版在 AFTER_ENTITIES 捕获场景深度并于花体前合成，光影在 AFTER_LEVEL 于世界批次重放前执行。深度和输出附件独立，窗口变化重建、重载/退出释放，scope 恢复状态。实体处使用场景深度拒绝地面覆盖，天空不着色。

投影按三维球距连续包覆台阶、坡面和墙体，不再使用固定上下高度裁剪；天空和没有表面的空处不着色。近黑底层 alpha 为 0.97–0.985，深红能量由 16 个固定种子胶滴的密度叠加构成。每滴从所属花周围向花心运动，同时缩小、淡出；深红辉光集中在胶滴边缘。高度参与连续纹理坐标；根须改用世界空间几何，不再投影在地面。正式投影与离线参考共用 fd_crimson_field.glsl，游戏内不提交参考地面网格。

![连续地形投影](ground-projection.png)

![游戏墙面连续包覆](game-first-person.png)

`fd_crimson_finale` 为 GLSL 150、POSITION_TEX、POST_WORLD；AFTER_LEVEL 复制完整场景颜色到独立 TextureTarget，并绑定 SceneSampler，以 ONE / ZERO 替换合成。FinaleAge 为 tick，Strength 为距离衰减，Focus 为花心 UV，ScreenSize 为实际像素尺寸。24 格内全强，64 格外归零，多网络取最强一次，取消时不显示。资源重载/退出释放快照，窗口变化重建，scope 恢复状态，GUI 随后绘制。

汇聚对实际场景去色、染红并轻微压暗边缘，已移除原来的径向线条遮罩。爆发与无星之夜 `fd_starless_impact` 使用相同亮度阈值 0.28、轮廓保护和切换时序：前 0.075 秒正片，随后反片，0.15–0.3 秒退场，配色改为黑红。ShaderLab 的 SceneSampler 绑定 @scene_color；游戏快照还包含已经绘制的庭院世界特效。

ShaderLab 将世界网格与全屏滤镜分别预览；完整合成由隐藏 Forge 截图验证：

![直射及链接汇流近景](network-near.png)

![游戏汇聚滤镜](game-gathering-19.png)

![游戏黑红反片闪](game-finale.png)

![游戏三维爆发](game-cloud-25.png)

## 实际验证

环境：Minecraft 1.20.1、Forge 47.4.0、Java 17.0.12、RTX 3060 Laptop GPU、NVIDIA 576.88、OpenGL 3.2。原始样本见 [validation.json](validation.json)。

| 1080p 正式球域投影，四阶、距离 36 | 顶点 | GPU draw 中位数（1/3/8 秒） |
| --- | ---: | ---: |
| 单中心 | 4 | 2.61–2.62 ms |
| 中心与三个分支 | 4 | 3.56–3.58 ms |
| 最大 25 节点 | 4 | 4.21–4.86 ms |

每时间点预热 4 次、采样 8 次，测量时 Forge 已退出。这里使用四阶最大球域，不能与旧版小范围投影表直接作速度比较。GL_TIME_ELAPSED 只统计投影 draw，不含深度复制、CPU/顶点上传、世界、花体、滤镜或 GUI；不等同游戏完整帧率，不能推算多庭院帧率。原始样本见 [validation.json](validation.json)。

隐藏 Forge 九节点初始化及成长后新增一花的花体/空间根须维护共四次调用，中位 2.01 ms、最大 2.25 ms。每帧共享目标预算约 2 ms，整朵花是不可拆分的工作单元，因此允许小幅超出；等待更新时保留旧花网格。旧同步采样地形仅作诊断参考，约 310.1 ms，正式路径不执行该采样。游戏 RenderTick 观察值中位 23.67 ms、P95 36.28 ms，共 47 帧；当时 ShaderLab 进程仍驻留，不作前后性能比较。

纯几何检查覆盖有限数、绕序/法线、四阶完整花冠预留空间、空间根须、三维爆发、40 tick 清空及最大拓扑预算；25 节点检查网格为 315138 顶点，动态链接/粒子生成 CPU 中位 1.68 ms、P95 3.20 ms。该 CPU 时间不含完整渲染帧。地面扩大与新增分支只更新投影 uniform，不做运行时地面采样或重建。

隐藏 ShaderLab 检查成长 0–4 阶，终幕 0/10/19/20/25/40 tick，近景、俯视、台阶、墙面、悬空、25 节点及四网络。正式地面覆盖和世界网格分别预览，完整组合由 Forge 截图验证。保留终幕实际场景黑红正负片风格，爆发不含尖锐粒子。

![终幕第25 tick](network-finale-25.png)

![最大节点](network-maximum.png)

独立逻辑/协议 163 项、隐藏 Forge 52 项通过，覆盖球形垂直/对角边界、每秒五次律动、最低绝对生命值链接、域内有猎物全网停拉、独立伤害不触发近战/斩击事件与耐久、保留其他攻击无敌帧、链接精确二倍、实际扣血去重、域外链接死亡、取消死亡、四阶花冠防嵌入与终幕单次释放等。诊断 FakePlayer 独立绕过默认免疫，临时开放目标规则后恢复配置。

游戏完整帧检查第一/第三人称、Fabulous、资源重载、汇聚/爆发滤镜及结束后状态。滤镜最暗汇聚帧和爆发焰云帧还检查场景蓝色分量，防止混合未开启导致整屏覆盖。所有运行使用隐藏窗口和隔离存档，未控制用户桌面。

![游戏 Fabulous](game-fabulous.png)

普通 clean / compileJava / build 与逻辑检查通过；新增独立伤害类型后 runData 通过，两个发布 JAR 均排除诊断/ShaderLab 类，并包含三组 shader、共享 include、独立伤害类型和冷却标签。公共 ShaderLab 宿主未改动；SmokeTest、Verify、debug-api.ps1 沿用 2026-10-15 的通过记录，本轮通过隐藏 API 检查正式资源与画面。

本轮未安装 Oculus/光影包，未进行光影包实际视觉验收；DEFERRED_WORLD 注册和状态恢复契约保留，不能据此宣称任意光影包已兼容。
