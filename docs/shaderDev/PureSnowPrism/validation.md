# 七曜棱镜验收记录

最新结果为下方 2026-11-05 的固定 20 格气旋母形与端点剪切修订；之后保留 2026-11-03 的历史验收。以下结果仅对应明确列出的环境与检查；旧虹彩轰击验收不作为本方案的证明。

## 七色合束、世界版材质与圆环朝向（2026-11-04）

### 构建与真实 Forge

- Java 17.0.12、Minecraft 1.20.1、Forge 47.4.0。隔离存档、隐藏 GLFW 与临时 init.gradle 接入诊断，最终 **777 项检查全部通过**；没有接管用户窗口。当前共享 `DURATION=600`，保留用户修改的 30 秒持续时间，验证第 10～590 刻共 59 次、每节拍七通道伤害以及十个目标轮换覆盖。
- 棱镜球心为碰撞箱顶部上方 5 格，半径 3 格，晶体 1.75 倍。验证固定偏移圆、每秒 0.9 格恒定线速度、玩家距离/视线选敌、同目标自动分组、手动聚焦、网络协议 29 与普通 SA 既有追踪批次。
- 单色/2～6 色公共段只伤害分配目标，每通道 0.66 倍；七色完整可达才使公共段每通道 1 倍并开启沿途横扫。验证入射段不横扫、部分受阻退化、薄墙遮挡、16 命中上限与受击速度保持。
- 在 Fancy、Fabulous 与资源重载后导出完整游戏帧；实际气旋附件为半分辨率 RGBA16F。检查独立同窗口尺寸的场景颜色快照与主颜色/深度附件不共用，实际上传强度 1、尺寸 1、80 步与 1.48 秒动画相位。提交日志 `glError=0x0`，HUD 与结束后画面正常。
- 独立正式 `build`（含重混淆）通过，产物位于 `shaderDev/MinecraftShaderLab/build/debug/prism-sphere-release/libs/`，没有覆盖用户根 build。无数据生成变更；没有运行 runData。
- 两个正式 jar 的 80 份 shader 资源均与工作区源码一致，不含 diagnostics 类；反编译常量确认持续 600 刻、半径 3、倍率 0.66/1 与协议 29。
- 本次方向修复复验日志为 `build/debug/direction-forge-final.log` 与 `prism-sphere-release-final.log`；诊断源仅由临时 init 注入，不进入发布包。

### ShaderLab 与原型对照

NVIDIA GeForce RTX 3060 Laptop GPU、OpenGL 3.2.0 NVIDIA 576.88，独立隐藏 DebugServer。

- 四个预览直接加载正式资源，无 shader 警告。分光、混色与完整虹彩检查 0、0.15、3、7、10、29.85、30 秒；0/30 秒 RGB 与独立场景副本逐像素一致。晶体展示按固定 Age=3 单独检查。相同相机、场景和第 3 秒下，四个预览重载前后 PNG SHA-256 相同。
- 世界版原型与正式虹彩使用相同场景、1000×720 分辨率、相机、Source/Target、种子 17、强度 1、尺寸 1 和 80 步；关闭原型 Cinematic/Feedback，正式材质关闭持续模式并暂时隐藏七枚棱镜，统一 SkillAge/AnimationTime。0.8、2.75、4.2 秒的逐通道最大差异均为 **1/255**，平均绝对差异不超过 0.047/255；这是受控条件的材质对照，不声称游戏管线逐像素一致。
- 蓄力 0.8 秒与发射 1.38 秒检查斜射、水平、垂直方向。额外蓄力轨道、源端三环和移动束箍使用垂直束轴的环面，地面环保持水平；另将两个时钟固定在发射 1.38 秒，单独改变目标方向，以 48 帧录制 720×520、4 秒 GIF，隔离观察圆环朝向。
- 气旋纵向母形固定为 20 格，分别用短于、接近和长于 20 格的束段检查；线带只沿实际端点裁切，未再按束长压缩或伸长。
- 1000×720、单施放者、3/7 秒、每时刻两次热身和三次 GPU 样本：分光约 3.54～3.81 ms，混色约 3.93～4.13 ms，完整虹彩约 8.15～8.77 ms（含气旋 draw），晶体约 0.90 ms。仅是本预览覆盖面积下的自定义 draw 时间，不包含场景、复制、CPU 与完整游戏帧；游戏气旋附件为半分辨率，工具为原生分辨率。

## 固定 20 格母形端点剪切回归（2026-11-05）

- 独立隐藏 DebugServer 重新加载正式 `fd_rainbow_filaments` 后，以相同相机、时间 3 秒和 1000×720 画面测试束长 5、20、30 格；三次均无 shader warning 或 `lastError`。
- 5 格画面在目标处结束，未出现移出端点的大三角形；20 格和 30 格均保留同一 20 格气旋母形，30 格没有按束长拉伸旋涡。短于母形的情况由实际端点钳制，半径在端点处平滑归零。
- 帧文件为 `shaderDev/MinecraftShaderLab/build/debug/captures-33856/frame-00004/color.png`、`frame-00005/color.png` 和 `frame-00006/color.png`；对应完整画面 SHA-256 为 `3a2af6b4963b3b0ae2cb003623c5f6f38ec853e614f94f97969c5124416d4f63`、`de32f304a016e8afb24f43cb4934fc42930277cfad32410a97484d92a6450921`、`2b5b46f12529089eb5e637e0781246b03814d152375619e81061057d214b5928`。自定义 draw GPU 样本分别为约 1.00、1.21、1.16 ms；样本只代表该场景的 shader draw。

本地证据均位于 `shaderDev/MinecraftShaderLab/build/debug/`：`prism-world-final-validation.json`、`prism-world-comparison.json`、`prism-world-same-input-comparison.png`、`prism-ring-direction-validation.{json,png}`、`prism-ring-tracking.gif` 与对应 captures 清单。既有 `prism-rainbow-cyclone.gif` 等文件是上一版较低强度的历史画面，不能代表最终版本。

实际 Oculus 光影包开/关切换、第二真实联机客户端、其他显卡与八名施放者满覆盖压力仍未实测。协议 29 要求联机双方使用相同版本，ShaderLab 结果不替代光影管线验收。

## 上一轮平面晶片基线

下述 265 项与性能数字对应此前的水平轨道和薄片造型；新版球面造型见文末。

### 构建与真实 Forge

- Java 17.0.12、Forge 47.4.0、Minecraft 1.20.1；`gradlew compileJava` 和正式 `gradlew build`（含重混淆）通过。既有弃用警告仍存在。
- 使用隔离存档、隐藏 GLFW agent 和临时 init.gradle 接入 `tools/puresnow/PureSnowForgeCheck.java`，未显示或接管用户窗口；最终结果为 **265 项检查全部通过**。
- 验证真实超 SA 输入与半耐久消耗、1.2 格七等分旋转轨道、32 格范围、友军与墙体过滤、单色伤害、力量加成、目标速度保持。200 刻会话产生 10/20/…/190 刻共 19 个节拍，十个预设目标均被轮换覆盖。
- 验证七段入射路径汇于同一点；部分棱镜被挡时其余通道继续汇流；聚焦网络包显式携带汇聚点和每段截断终点；编解码、缺槽拒绝、重复包和取消墓碑通过。
- 验证实际光路对每目标每槽每节拍不重复结算，单槽最多命中 16 个实体；以沿共用白束排列的 18 个木桩验证上限。扩张命中区域另检查接触点到实体表面的遮挡，避免薄墙侧面误伤。
- 普通 SA 保留 21 把剑、每槽三把、5–25 刻错峰、原伤害公式和虹羽七刃增益；验证分光与聚焦、潜行、有限转向、批次内转火、全部目标失效、超 SA 到期/取消/重施放，以及原散射批次不追溯转换。虹彩冲击只在服务端执行，并在处理前置位，防止重入与重复爆发。
- 游戏内导出第一人称、第三人称、Fabulous 资源重载及结束后的完整画面。最后删除未使用的预览复合分支后，游戏仍走相同的发光输出及混合路径；最终源码再次正式构建通过。
- 正式 jar 检查不含 `diagnostics/` 类，包含新版 shader 与技能类；诊断接入不进入发布包。

日志与画面位于本地 `shaderDev/MinecraftShaderLab/build/debug/`：`prism-redesign-final-forge.log`、`prism-redesign-release-build.log`、`prism-evidence/`。

## ShaderLab

NVIDIA GeForce RTX 3060 Laptop GPU，驱动 576.88，OpenGL 3.2；隐藏 DebugServer，正式 GLSL 150 三件套。

- 分光与聚焦预览均通过真实 GPU 编译；最终材质没有未使用 uniform 警告。
- 检查 0、0.15、3、9.85、10 秒，分别覆盖零输出、展开、维持、消散和结束。0 秒及 10 秒合成图与各自 `scene-color.png` 的 RGB 通道逐像素一致（差异为零）。
- 3 秒画面在 reload 前后 SHA-256 相同；可见光路和晶片对地形、实体深度进行遮挡。
- 同一 1280×800 场景加入保守屏幕包围盒排除后，聚焦 draw 样本由约 3.6 ms 降至约 1.6 ms；最终分光样本约 1.15–1.62 ms，1100×750 聚焦约 1.31–1.33 ms。仅为单施放者 shader draw 时间，不是总帧耗时或多人性能保证。
- 生命周期记录：`build/debug/prism-redesign-lifecycle.json`；GPU 样本：`build/debug/prism-redesign-split-benchmark.json`。`build/debug/captures-27360/` 保存本轮原始颜色、深度和 uniform 状态。

## 本机 Gradle 启动兼容

本机 Java 的 Unix-domain 临时管道连接曾报 `Unable to establish loopback connection`。本轮仅在构建命令的进程环境中设置 `JAVA_HOME=D:/Program Files/Java/jdk-17` 及 `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=H:/__prism_no_unix_socket_directory__`，使管道初始化回退 TCP；该目录必须不存在。未修改系统设置、Gradle 项目配置或用户全局环境。

## 尚未覆盖

实际 Oculus 光影包开/关与切换、第二真实联机客户端、不同显卡及多施放者满负载仍待独立实测。协议已升为 27，联机双方需要相同版本。七种伤害原有机制与 21 次虹彩冲击集火后的平衡仍需实际战斗调参。

## 球面运动与立体晶体修订（2026-11-03）

- 固定半径 1.2 格，球心为实际碰撞箱中心。施放 UUID 与槽位播种，按游戏秒采样平滑球坐标；第一人称取消镜头投影和缩放，玩家转头不影响路径。
- 隐藏 Forge 269 项全部通过。每槽 120 FPS、十秒共 1201 时刻检查半径与连续性，同时验证上下游动、确定性、平移、不同种子与转头不变。无遮挡场景每节拍七路伤害，十个预设目标均覆盖。
- 固定半径球面下侧可能进入地面，因此无遮挡回归使用距地面三格的悬空位置；另在实际发射端放入实体方块，验证埋入的光路不能穿出。贴地时不承诺七路始终可用。
- 立体晶体使用 14 个凸平面解析求交，保留深度遮挡、POST_WORLD 和 screen 混合。尖端与色调最终调整后在 ShaderLab 重新编译并录制，121 帧无 shader 警告。
- Java 导出 121 组实际位置，由统一 Debug API 录制十秒 GIF。造型观察关闭光束和地形，Age 固定为 3；分光/聚焦另行检查 0、0.15、3、9.85、10 秒及同刻重载。
- 分光和聚焦在 0/10 秒的 RGB 与场景底图逐像素一致，3 秒画面在重载前后 SHA-256 一致。1100×800 的单施放者热身后 draw 样本：分光约 0.80–0.90 ms，聚焦约 0.46 ms；仅对应本场景，不代表完整游戏帧或多人负载。
- 最终正式 `build`（含重混淆）通过，独立产物位于 `build/debug/prism-sphere-release/libs/`，日志为 `prism-sphere-build.log`。两个 jar 均包含与源码一致的最终晶体 shader，且不含 diagnostics 类。未覆盖用户正在使用的根 build 目录。
- 另一个客户端构建曾并发改写共享 classes，引发隐藏客户端加载失败；本轮用临时 init.gradle 指向独立 buildDirectory 后通过，不终止用户客户端、不修改项目构建配置。
- 本轮记录在 `shaderDev/MinecraftShaderLab/build/debug/`：`prism-sphere-forge.log`、`prism-sphere-motion.json`、`prism-sphere-captures.json`、`prism-sphere-lifecycle.json` 与 `prism-sphere-motion.gif`。

## 匀速偏移圆与玩家选敌修订（2026-11-03）

- 七槽以施放 UUID 确定轨道倾角、平面偏移、相位及顺逆方向，运动中固定；圆平面距球心最多偏移 0.336 格，圆半径取球面交线，距实际玩家碰撞箱中心始终为 1.2 格。七枚线速度统一为每游戏秒 0.9 格。
- 自动候选、既有锁定保持及手动聚焦统一校验玩家视线和玩家 32 格距离；移除逐棱镜的光路可达性选敌。棱镜位置仍决定实际光路遮挡和命中。普通 SA 施放继承该目标快照，已生成批次的独立追踪规则不变。
- 隐藏 Forge 276 项全部通过，包括 120 FPS 十秒固定圆平面、圆半径、球面距离与恒定步长，玩家可见但棱镜受阻时分配不变，玩家受阻但棱镜可见时不锁定，31.8/32.1 格范围边界、普通 SA 快照与原伤害回归。
- 121 组 Java 圆轨道位置通过统一 ShaderLab 隐藏 API 渲染，分光/聚焦与无光束造型画面均检查，无 shader 警告。运动动画位于 `build/debug/prism-circle-motion.gif`，帧清单为 `prism-circle-captures.json`；本轮未修改正式材质。
- 独立正式 build（含重混淆）通过，日志为 `prism-circle-build.log`，Forge 记录为 `prism-circle-forge.log`。产物仍在 `build/debug/prism-sphere-release/libs/`；两个 jar 均不包含 diagnostics 类，网络协议已升为 27，防止旧轨道算法客户端混用。
