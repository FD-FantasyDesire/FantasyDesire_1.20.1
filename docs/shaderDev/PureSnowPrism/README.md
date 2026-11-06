# 七曜棱镜：分光、混色合束与完整虹彩轰击

技能与普通 SA 联动见[设计与实现](../../plans/pure-snow-super-sa.md)，检查结果见[验收记录](validation.md)。2026-11-04 版本以本页为准；较早记录中的 1.2 格半径、白光主束与 0.20 倍率已替换。

## 启动预览

从仓库根目录启动，分别为七路分光、三组混色、完整虹彩与晶体待机：

```powershell
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\PureSnowPrism\main.preview.json
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\PureSnowPrism\mixed.preview.json
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\PureSnowPrism\focus.preview.json
.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\PureSnowPrism\crystal.preview.json
```

预览直接引用正式核心 shader，不复制资源或新建预览器。配置中的七个位置为 Java 固定施放种子在第 3 秒的真实圆轨道采样；仅播放时间会改变材质和气旋，不会自行计算棱镜轨道。隐藏 Forge 导出的 `MinecraftShaderLab/build/debug/prism-circle-motion.json` 包含 121 帧实际位置，动画通过通用 Debug API 逐帧传入。场景中央实体仅作玩家位置与尺寸参考。

## 运动与锁定

- 球心取玩家真实碰撞箱顶部的水平中心，再向上 5 格；球面半径 3 格。每次施放由 UUID 与槽位固定圆轨道倾角、偏移、相位和方向，线速度保持每游戏秒 0.9 格，随玩家平移，不随转头旋转。平面偏移最多 0.84 格，圆半径为 `sqrt(3²-offset²)`。
- 晶体保持原来的 14 平面三棱切面造型，线性尺寸统一放大到 1.75 倍。第一/第三人称与服务端使用同一位置，不作镜头偏移或缩放。
- 自动候选、手动锁定、32 格距离与视线均以玩家为准，棱镜位置只决定光路遮挡。墙体截断对应通道，不为绕开地形而推移棱镜。

## 合束与伤害

指向同一目标的两个及以上槽位会在轨道球心朝目标方向 5 格处汇流，再射出公共段；这是汇流点距球心的固定距离，不是沿目标方向最多推进 5 格。目标在球心 5 格以内时不生成公共段，所有颜色仍各自直射目标。自动分配与手动聚焦使用同样的光路；手动聚焦仍将七槽统一指向玩家明确锁定目标。近距规则避免光束在玩家头顶附近过早合束，并防止没有实际公共段时错误触发虹彩增伤。

| 实际可达通道 | 视觉 | 判伤 |
| --- | --- | --- |
| 单色直束 | 带横向 RGB 色差的本色体积光束 | 仅锁定目标，每通道 0.66 倍 |
| 2～6 色公共束 | 实际可达颜色平均后归一化混色，宽度随通道数平方根变化 | 仅锁定目标，各通道 0.66 倍，合计 `0.66×N` |
| 七色全部抵达同一交点 | 原虹彩谱、白热束芯、六股螺旋、源端光环、移动束箍、落点等离子、碎光与循环冲击环 | 虹彩公共段可横扫其他合格敌人，七种各 1 倍，合计 7 倍 |
| 完整七色中任意入射段被挡 | 余下通道退化为实际混色，立即停止虹彩气旋与轰击 | 回到各 0.66 倍，取消沿途横扫 |

七色合束前的单色入射段不横扫其他敌人。冲击环、碎光和等离子均为视觉，不另加范围爆炸或伤害节拍。伤害节拍按共享 `DURATION` 每 10 刻一次，当前工作区 600 刻配置为第 10～590 刻共 59 次；有限光段判伤半径仍为 0.25 格，每通道每节拍最多 16 个敌人。普通 SA 的 21 剑数量、原伤害与既有批次追踪规则保持不变。

## 共用正式虹彩材质

- `fd_rainbow_beam.glsl`：从原 `fd_rainbow_bombardment` 提取的有限圆柱体积束芯、压缩流节、光谱与柔光外套。单色/混色使用输入色和横向色差，完整七色恢复原虹彩光谱。
- `fd_rainbow_impact.glsl`：原轰击的等离子体、扩张冲击壳、接收面光环与热裂纹；原轰击入口和棱镜主 shader 共同引用。
- `fd_rainbow_filaments`：直接重新注册并绘制现有 2048 条真实三角形线带，包含螺旋气旋、源端环、四组冲击环、碎光与花瓣电弧；并非在束芯上增加颜色冒充气旋。螺旋线带以 20 格为固定母形，沿 `Source → Target` 只做方向剪切，超出实际束段的部分裁掉，因此目标距离不会改变纵向旋涡间距；源端环和落点特效仍固定在各自局部坐标。
- `fd_rainbow_common.glsl` 新增 `ContinuousBeam`，默认 0 保留原一次性轰击；棱镜设为 1，持续照射并循环释放冲击环与碎光。公共段转火或通道不足时重置完整合束时钟；超过原 6.4 秒后仍正常循环。

完整七色按世界版原型恢复 `Intensity=1`、`EffectScale=1` 和 `RaySteps=80`，不再套用细束的 0.20 发光系数。束芯、气旋与轰击保持同一比例，补回落点周围的场景彩光；不启用环境压暗、星空、曝光或暗角。蓄力环、源端三环和移动束箍统一在光束横截面内生成，环面法线随 `Source → Target` 更新；落点冲击环仍在水平地面展开。原型同步修正这一朝向规则。

## 材质输入与状态

主程序与气旋程序均为 `POSITION_TEX`、`FDShaderCompat.Pass.POST_WORLD`。原版在 `AFTER_PARTICLES` 获取视图和独立场景深度，在 `AFTER_LEVEL` 绘制；光影路径在 `AFTER_LEVEL` 复制主深度。阴影 pass 跳过。

| 输入 | 契约 |
| --- | --- |
| `Source0..6`、`Normal0..6` | 实际棱镜位置与球面径向；游戏先用 double 减去有效相机原点，再转 float |
| `Entry0..6`、`Target0..6` | 每槽入射段与末段真实遮挡端点；Target.w 为是否有目标 |
| `Meeting0..6` | xyz 为本组交点，w 是实际可达槽位的七位掩码；0 为未进入公共段，127 为完整虹彩 |
| `Age`、`Time`、`Duration` | 会话秒、材质动画秒与共享持续秒数；前 0.25 秒渐显，结束前 0.35 秒消散。当前 600 刻即 30 秒，GPU 不再硬编码 10 秒 |
| `Source`、`Target` | 本施放者唯一完整虹彩公共段的交点与真实截断端点 |
| `SkillAge`、`AnimationTime` | 前者为本次完整合束出生后的游戏秒，后者为该值加原型命中相位 1.48 秒；转火或失去七色时重置，独立于会话剩余时间。冲击环、碎光和冲击壳按 2.52 秒周期循环 |
| `RainbowActive`、`GeometryEnabled` | 完整七色与气旋附件是否有效；混色不启用轰击 |
| `ContinuousBeam`、`Intensity`、`EffectScale`、`RaySteps` | 持续轰击模式 1、世界版原型强度 1、尺寸 1、体积步数 80；单色/混色仍使用较细的通道参数 |
| `DepthSampler` | 独立深度快照；ShaderLab 为 `@scene_depth`，同时约束晶体、束体与气旋几何 |
| `SceneSampler` | 存在完整虹彩时，于 `AFTER_LEVEL` 合成前复制一次主颜色至独立同分辨率附件；ShaderLab 为 `@scene_color`，用于落点附近的彩光照明 |
| `GeometrySampler` | 独立 RGBA16F 气旋附件；游戏半分辨率，工具 `@geometry_color` 为预览原生尺寸 |
| `InverseViewProjection`、`CameraPosition`、`ScreenSize` | 同一坐标系的反投影、相机与当前 pass 实际像素尺寸 |

每组公共段只画一次。气旋先以 RGB ONE/ONE 累加到独立 HDR 附件，主程序读取该附件并复用原虹彩双尺度光晕；映射后的总发光以 RGB ONE/ONE_MINUS_SRC_COLOR、Alpha ZERO/ONE 合成主画面。深度写入/测试与剔除关闭，遮挡通过深度快照判断；不采样当前输出附件。每帧按距离最多显示八名施放者，服务端判伤不受显示预算影响。

所有 shader 每帧通过 getter 获取，支持资源重载；重载释放深度、场景颜色、气旋附件和两个 VBO，保留纯播放状态。附件随窗口尺寸变化重建，颜色复制恢复 read/draw framebuffer，整个 pass 由 `ShaderRenderScope` 恢复 viewport、混合、纹理与其他状态。游戏刻解析阻尼跟随端点，每目标只维护一个交点，转火时清除旧端点过渡。网络协议 29 校验同目标的逐槽交点一致，并支持近距离锁定没有汇聚点，防止旧版快照混用。

实际 Oculus 光影包、第二真实联机客户端和八名施放者满负载尚待独立验证，ShaderLab 不替代真实光影管线验收。
