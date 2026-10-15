# TwinBladeDuel：镜像交锋与周期能量爆发

正式资源与预览共用 `src/main/resources/assets/fantasydesire/shaders/core/fd_twin_duel.{json,vsh,fsh}`。Java 接入、目标与伤害规则见 [技能方案](../../plans/twinblade-super-sa.md)，后续技能参考 [超 SA 开发流程](../../plans/super-sa-development.md)。

## 启动与预览

从项目根目录运行：

```powershell
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\TwinBladeDuel\main.preview.json
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\TwinBladeDuel\flow.preview.json
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\TwinBladeDuel\clash.preview.json
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\TwinBladeDuel\burst.preview.json
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\TwinBladeDuel\burst-stress.preview.json
```

`main` 为持续蓄能核，Charge 默认 1；`flow` 为持续能流；`clash` 在 0–0.4 秒播放弧刃交锋；`burst` 在 0–1.2 秒播放八格爆发。`burst-stress` 将同一爆发面片重复八次，测试重叠覆盖开销。它是统一工具的一个批量 draw，不代表游戏中八个独立会话、网络或兼容快照开销。

流光预览的顶点为白色，用于轮廓与运动验证；正式渲染器从玩家侧传入青色、虚影侧传入紫色顶点颜色。预览使用默认地形试件检查遮挡，不模拟玩家皮肤、拔刀动作、实体 AI 或伤害。

## 资源与输入契约

采用桌面 GLSL 150。顶点格式为 POSITION_COLOR_TEX，Position/Color/UV0 共 24 字节；UV 域为 [-1,1]，preview 显式设 scale=1，网格宽高为 Extent 的两倍。无采样纹理，不需要离屏附件。

| uniform | 单位/输入 | 语义 |
| --- | --- | --- |
| `ModelViewMat` / `ProjMat` | 矩阵 | 原版世界变换；JSON 默认为单位矩阵 |
| `Mode` | 整数 0–4 | 蓄能核、持续能流、交锋、爆发、交锋脉冲 |
| `TimeSeconds` | 游戏秒 | 持续流动；Java 使用 `(tick % 24000) / 20` |
| `AgeTicks` | 游戏 tick | 事件绝对发生时刻之后的年龄，预览绑定秒 × 20 |
| `Charge` | [0,1] | 服务端蓄能进度 |
| `Strength` | 无量纲 | 爆发亮度，终幕额外乘 1.2 |
| `RollRadians` | 弧度 | 原刀滚转方向在当前相机面上的投影 |
| `Radius` | 世界格 | 爆发伤害半径，材质以此归一化 |
| `Extent` | 世界格，vec2 | 承载面半宽、半高，与网格尺寸一致 |

Java 提交的 Position 为相机相对坐标，经 event pose 的世界视图旋转与投影后绘制。核心、交锋与爆发是朝向相机的面片；持续能流以真实玩家/虚影中心到决斗中心的三维端点构造带状面，不把镜像位置压到地面。

发光片元已经预乘，RGB 混合 ONE/ONE，alpha ONE/ONE_MINUS_SRC_ALPHA；JSON 与 RenderType 一致。开启 LEQUAL 深度测试，关闭深度写入和剔除。柔光、扭曲薄壳、湍流与弧刃均在片元中求轮廓，面片边缘渐隐，不能把矩形几何当作可见轮廓。

18 个碎光槽位按角度分区；每像素检查当前槽和两个邻居，槽角支持域限定为 0.25 rad，槽距约 0.349 rad、随机偏移最大 0.18 rad，排除更远候选仍完整覆盖可见碎光。角向抗锯齿根据连续 Cartesian 坐标计算，径向使用连续半径导数；不能对随 floor/hash 切换的候选距离直接 fwidth，否则会扩大线宽并产生虚线尾迹。

## 正式接入与重载

`FDShaderHandler` 显式选择 `DefaultVertexFormat.POSITION_COLOR_TEX`，通过 `FDShaderCompat.registerShader(..., DEFERRED_WORLD, ...)` 注册。提供 `getTwinDuelShader` 和 `isTwinDuelShaderLoaded`。F3+T 时清空旧引用，渲染器逐次取得当前实例；不把 ShaderInstance 或 Uniform 存在会话中。

`TwinBladeDuelVisuals` 每实例赋 uniform 并立即提交完整四顶点批次。未开光影时在 AFTER_ENTITIES 正常绘制；开启光影时兼容层冻结 uniform/几何，在 AFTER_LEVEL 重放。外层 `ShaderRenderScope` 保存恢复状态，矩阵 push/pop 成对，跳过阴影 pass。

最多 16 个镜像、48 个可见事件，其中爆发最多八个；事件缓存 128，渲染距离 192 格。交锋到 8 tick、爆发到 24 tick 时完全归零。全局流动时间回绕不影响事件年龄。着色器加载失败仅跳过能量层，不影响服务器攻击或皮肤虚影。

## 验证与性能记录

2026-10-13，隐藏 MinecraftShaderLab，RTX 3060 Laptop / OpenGL 3.2 / NVIDIA 576.88：

- 正式三件套 GPU 编译/链接通过；蓄能、能流、交锋和爆发阶段实际 PNG 已查看。
- 8/24 tick 结束帧、负年龄与无效果/场景基线逐像素相同。
- 固定时刻重载前后哈希一致；不同 yaw/pitch、两格近距离及地形深度开关均检查。
- 18 槽三邻居与连续导数实现消除了扇区边界的虚线残影；没有新增工具代码。
- Java 17 实际 Forge/SlashBlade 依赖编译、652 项逻辑检查及 81 帧几何输入契约检查通过。

1920×1080，yaw=25°、pitch=15°；0.12/0.3/0.6 秒每点预热四帧、采样八帧：

| 场景 | 距离 | 自定义 draw GPU 样本范围 |
| --- | --- | --- |
| 单爆发 | 22 格 | 0.065–0.077 ms |
| 单爆发，近距离覆盖 | 2 格 | 0.248–0.264 ms |
| 八个同位置爆发面片 | 22 格 | 0.515–0.533 ms |
| 八个同位置爆发面片，近距离覆盖 | 2 格 | 2.235–4.595 ms |

这是独立 GL draw 的原始样本范围；不包含场景绘制、服务端、网络、Java 独立提交、兼容快照或完整游戏帧，不能换算为实际游戏 FPS。近距离重叠仍有明显成本，保留八个大面积爆发上限。

证据位于项目 `build/twin-verify/`：`shader-frames.json`、`shader-details.json`、`shader-pixels.json`、`shader-timing.json` 与 `twin-duel-preview.png`，PNG/深度原件由这些记录指向 `shaderDev/MinecraftShaderLab/build/debug/captures-26184/`。构建产物由 Git 忽略，可通过上述配置和统一隐藏 API 重新生成。

当前材质是有限面片而非体积积分，遮挡依据承载面；球壳前后部与相交实体不能精确表达。真实客户端施放、多人、Fancy/Fabulous、游戏内 F3+T、Oculus、完整帧状态恢复仍待验收；独立 ShaderLab 重载不等同于 Minecraft 资源重载通过。Gradle 本轮仍被 loopback connection 环境错误阻挡，手工 Java 编译不代表 build 或重混淆通过。
