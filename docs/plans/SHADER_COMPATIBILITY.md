# 自定义特效着色器兼容规格

适用范围：Minecraft 1.20.1、Forge 47.4.0、Java 17。当前实现为第一轮兼容方案，游戏内光影验收尚待完成；不能将编译通过等同于任意光影包下的视觉兼容。

## 1. 渲染约定

开启 Iris/Oculus 光影包时，世界渲染期间普通自定义 `ShaderInstance` 可能被关闭颜色和深度写入。本项目采用光影最终合成后叠加特效的方案，保留已有 core shader 三件套。

Forge 1.20.1 在 `LevelRenderer.renderLevel()` 返回后派发 `AFTER_LEVEL`；所查 Oculus 1.20.1 分支在该方法返回前完成 `finalizeLevelRendering()`。此时仍在第一人称手部绘制和其深度清空之前。升级 Minecraft、Forge 或光影加载器时必须重新核对顺序。

统一入口位于 `client/compat/`：

| 组件 | 职责 |
| --- | --- |
| `ShaderPackCompat` | 反射调用公开 Iris API，检测实际启用的光影包及阴影 pass；不增加强制依赖 |
| `FDShaderCompat` | 登记 shader 的 pass、冻结世界批次、在 `AFTER_LEVEL` 重放、回收 GPU 缓冲 |
| `ShaderUniformState` | 复制每批次的 uniform 数值及 sampler 映射 |
| `ShaderRenderState` | 保存并重放矩阵、雾、纹理槽、颜色、深度、混合、剔除等状态 |
| `ShaderRenderScope` | 在独立 pass 结束或抛错时恢复 framebuffer、viewport、清屏颜色/深度、GL program、VAO、纹理、渲染状态及 `BlendMode.lastApplied` 缓存 |

兼容层只处理通过 `FDShaderCompat.registerShader` 登记的 shader。未开启光影包时，普通世界批次保持原来的提交路径。探测失败时打印一次诊断并使用原版路径，不假定未知光影加载器可兼容。

## 2. 新 shader 必须选择一种 pass

### `DEFERRED_WORLD`：普通世界特效

适合十字光、光带、程序化粒子等独立几何效果。通过 `MultiBufferSource`、`Tesselator.end()` 或 `BufferUploader.drawWithShader()` 提交完整顶点缓冲。

```java
ShaderInstance shader = new ShaderInstance(event.getResourceProvider(),
        new ResourceLocation(FantasyDesire.MODID, "fd_example"),
        DefaultVertexFormat.POSITION_COLOR_TEX);
FDShaderCompat.registerShader(event, shader, FDShaderCompat.Pass.DEFERRED_WORLD, loaded -> {
    exampleShader = loaded;
    exampleShaderLoaded = true;
});
```

调用方继续在原本的世界渲染或粒子阶段提交。开启光影时，`BufferUploaderMixin` 在渲染线程的 `_drawWithShader` 入口冻结批次，并立即上传独立 GPU 缓冲；不能将 `RenderedBuffer` 的底层 CPU 数据留到稍后使用。

约束：

- 每个需要独立 uniform 的实例在赋值后提交独立批次。使用 `BufferSource.endBatch(renderType)`；不能先对多个实例连续修改 uniform，再统一提交同一个批次。
- 优先通过顶点传颜色、透明度和生命周期，以减少独立 draw 数量。
- 使用完整顶点数据，不使用 `indexOnly` 缓冲；索引排序可以保留在完整批次中。
- 默认关闭深度写入；该方案适合发光和透明覆盖层，不承诺为实体提供后续的基础遮挡深度。
- 不依赖 stencil、实例化、SSBO、transform feedback、特殊 depth range 或每批次不同的 viewport。这些状态不属于当前通用快照契约。
- sampler 对象在本帧内必须保持有效，不能在重放前销毁或更换所引用的纹理。
- 纹理状态契约覆盖 0~11 槽的二维纹理；其他纹理目标或更高槽位需要扩展 scope 后再接入。
- 不通过 `VertexBuffer.drawWithShader()` 或 `BufferUploader.draw()` 绕过捕获入口。需要直接 VBO 绘制时，改用下面的 `POST_WORLD` 路径。

### `POST_WORLD`：深度采样、多 pass、直接 VBO

适合体积气场、全屏领域、实体表面覆盖、离屏与降采样效果。这个枚举只登记渲染契约，**不会自动安排调用时机**。

- 开启光影时由渲染器自己在 `AFTER_LEVEL` 执行。原版可以保留自己的阶段安排。
- 每帧通过 `FDShaderHandler` getter 获取新实例，并检查加载 guard。
- 独立绘制放在 `try (ShaderRenderScope ignored = new ShaderRenderScope()) { ... }` 内。
- 矩阵栈由调用者成对 `pushPose/popPose`，scope 只恢复当前栈顶数据，不修复栈层数。
- 明确绑定输出目标；使用主窗口分辨率和离屏分辨率各自对应的 viewport/uniform。
- 复制深度后恢复 read/draw framebuffer；不能把颜色附件与深度附件混为同一种资源。
- 不能采样当前正在写入的颜色附件。深度需要独立快照，避免附件反馈。
- 不假定 `AFTER_LEVEL` 的 pose 就是世界视图矩阵；原版投影、模型视图矩阵和逆视图旋转必须与 shader 坐标约定一致。
- 场景深度的来源、采集时机及是否包含透明物体必须写入效果说明。光影可能共享原版主深度；需要按目标版本验证，不能直接假定深度无效。
- 原版 Fabulous 若在透明合成中清空深度，须保留提前采样分支；开启光影可在 `AFTER_LEVEL` 读取经验证的主深度。
- 收集实体和绘制时跳过 `ShaderPackCompat.isRenderingShadowPass()`，避免污染主视角数据。

## 3. 当前接入表

| shader | pass | 光影路径 |
| --- | --- | --- |
| `fd_cross_flash` | `DEFERRED_WORLD` | 冻结世界批次，延后重放 |
| `fd_bfg_corona`、`fd_bfg_bridge` | `DEFERRED_WORLD` | 冻结独立实例的 uniform 和批次 |
| `fd_blade_rift` | `DEFERRED_WORLD` | 每个粒子独立批次延后重放 |
| `fd_crimson_garden` | `DEFERRED_WORLD` | 每庭按中心、空间弧形根须、链接/终幕与分支独立提交；预乘 Alpha 暗部覆盖加红色发光，深度测试与剔除、关闭深度写入；无光影 Forge/Fabulous/资源重载通过，光影路径待实测 |
| `fd_crimson_ground` | `POST_WORLD` | 独立块/场景深度重建表面，按各花三维球距连续包覆台阶和墙面，伤害至捕获外缘渐变；近黑底层与向花心缩小汇聚的深红辉光胶滴；原版 AFTER_ENTITIES 于花体前绘制，光影 AFTER_LEVEL 于批次重放前绘制；预乘混合、实体深度保护和 scope 恢复；光影路径待实测 |
| `fd_crimson_finale` | `POST_WORLD` | AFTER_LEVEL 复制场景颜色到独立附件；汇聚染红，爆发参照无星之夜做黑红正负片短闪；ONE / ZERO 合成，scope 恢复状态，多庭取最强一次；光影路径待实测 |
| `fd_astra_lightning`、`fd_astra_star` | `DEFERRED_WORLD` | 粒子批次延后重放 |
| `fd_void_flame` | `POST_WORLD` | 捕获实体当前姿态，延后到 `AFTER_LEVEL` 直接 VBO 绘制 |
| `fd_shin` | `POST_WORLD` | `AFTER_LEVEL` 收集实体并复制深度，保留原版提前快照路径 |
| `fd_cosmic_cleave`、`fd_cosmic_cleave_fast`、`fd_cosmic_cleave_data` | `POST_WORLD` | 世界阶段保存视图，`AFTER_LEVEL` 一次合成全部裂口；实际游戏秒与寿命独立上传，99 列数据纹理预计算持续星屑和公共景观 |
| `fd_frost_field`、`fd_frost_crystal` | `POST_WORLD` | 沿用既有 `AFTER_LEVEL` 绘制路径，作为视觉对照 |

## 4. 状态、生命周期与性能

- 所有 GL 操作在渲染线程执行。回调只存本帧数据，不把实体、关闭的 shader 或旧视图留到下一帧。
- 重放按原始批次提交顺序进行；没有新增跨渲染器的透明排序。普通 alpha 效果仍需自行排序，相交体积仍有近似限制。
- `RegisterShadersEvent` 开始时清空队列和 shader 登记，避免 `F3+T` 后使用关闭的实例。每次成功加载都重新登记。
- 每帧开始清理异常遗留批次；世界绘制结束丢弃未消费批次；退出世界释放排队和缓存 VBO。
- 单帧最多排队 512 批次、32 MiB 顶点/索引数据负载。超过上限跳过新增批次，并打印一次诊断。
- GPU 缓冲池最多保留 64 个缓冲，并按记录的数据负载限制为 32 MiB。该数字不包括驱动开销、共享索引及 uniform 快照，不是总显存测量值。
- 快照有 GL 查询和 uniform 复制成本，不能把“单 pass”当作性能保证。必须测试实际覆盖面积、同时存在数量和帧时间。
- 时间 uniform 注明 tick、秒或归一化进度。原版 `GameTime * 24000` 才是周期内 tick。兼容队列仅允许同帧重放，不改变时间语义。
- `.json` 的 blend 与 Java 渲染状态应一致；shader 应用时会执行 JSON blend，不能依赖未声明的残留状态。
- 独立 pass 必须同时恢复 GL 混合状态与 `BlendMode.lastApplied`，通过客户端 `BlendModeAccessor` 保存、恢复缓存。不能以重新调用 `BlendMode.apply()` 代替快照恢复：调用方可能已按 RenderType 单独设置实际混合函数。缓存残留会让后续 shader 改写暗角或模型的混合函数，即使世界 pass 正常，也可能在完整帧中持续黑屏。

## 5. 兼容边界

本方案在光影最终合成后绘制，通常不参与光影包自身的 bloom、景深、运动模糊、阴影或材质 G-buffer。效果自己的泛光仍可以在独立目标中计算，但颜色空间、HDR 强度和最终亮度须实测。

不提供任意光影包的水面折射、透明遮挡或延迟材质语义。需要这些能力时单独设计管线适配或动态纹理材质，禁止为了显示效果而全局解除 Oculus 的颜色/深度屏蔽。

Forge 项目主要验收 Oculus；对 Iris 的 API 探测不代表本 mod 能直接运行在 Fabric。当前兼容层也不覆盖 OptiFine。

## 6. 新效果验收清单

1. `compileJava` 和 `build` 通过；检查生成 refmap 包含兼容 Mixin 的目标映射，包括 `BlendModeAccessor.lastApplied`。
2. 无光影加载器：效果正常；不会尝试链接 Iris 类。
3. 安装 Oculus、关闭光影包：原版路径正常。
4. 开启实际光影包：出现兼容启用日志；每个效果可见，不影响基础实体、地形和 GUI。
5. 对照同机无光影画面，检查墙后遮挡、贴近实体表面、镜头进入体积、第一/第三人称和透明物体前后。
6. 多实例使用不同颜色、尺寸和生命周期，确认 uniform 不串值；确认不是只在单实例下正确。
7. 来回开关光影、切换光影包、`F3+T`、调整窗口大小、切换维度和退出再进入世界，不残留旧批次或关闭的资源。
8. 无光影下验证 Fancy/Fabulous；领域与气场不因晚期深度清空消失。
9. 同时开启粒子和多个深度/离屏效果，检查 viewport、混合、颜色写入和后续手部渲染不受影响。截取包含手部、暗角和物品栏的完整帧，并复验效果结束后的帧；仅 `AFTER_LEVEL` 阶段截图不能验证此项。
10. 记录 Minecraft、Forge、Oculus、Embeddium、光影包、显卡与驱动版本，以及最大并发数量和帧时间。

验证状态分别记录“编译通过”“客户端启动通过”“光影视觉通过”。ShaderLab 只能验证 GLSL 和原型场景，不能代替上述 Minecraft/Oculus 管线验收。

### 独立隐藏 GL 回归

```powershell
.\gradlew.bat build
.\tools\shader-compat\smoke-test.ps1
```

脚本使用 `JAVA_HOME` 和 `build/classpath/runClient_minecraftClasspath.txt`。尚未生成该文件时先执行 `gradlew prepareRunClient`。检查程序不加入 mod 源码集或发布包，也不启动游戏窗口。

它在隐藏 GLFW 上下文中验证 viewport、framebuffer、深度、混合、投影等状态恢复；调用实际兼容队列捕获同一 CPU builder 连续提交的两个批次，验证 GPU 数据独立，并使用正式 BFG shader 检查非空且不同的像素输出。另检查气场 shader 的整数与矩阵 uniform 快照。

独立进程用测试对象提供 accessor 接口，且直接调用捕获入口；它不验证 Forge 中的实际 Mixin 运行，也不加载 Oculus。真实启动与光影包验收仍需按上面的清单完成。

2026-10-02 本轮状态：`build`（含重混淆）、三个兼容 Mixin 的 refmap 检查、隐藏 GL 回归通过；游戏内 Oculus/光影包视觉验收待完成。

## 7. 参考实现与调用顺序

- [Lodestone OculusCompat](https://github.com/LodestarMC/Lodestone/blob/1.20/src/main/java/team/lodestar/lodestone/compability/OculusCompat.java)：开启光影时在 `AFTER_LEVEL` 提交缓冲特效。
- [Photon ShaderInstanceMaterial](https://github.com/Low-Drag-MC/Photon/blob/1.20.1/common/src/main/java/com/lowdragmc/photon/client/gameobject/emitter/data/material/ShaderInstanceMaterial.java)：程序化材质生成临时纹理。
- [Forge 1.20.1 GameRenderer 补丁](https://github.com/MinecraftForge/MinecraftForge/blob/1.20.1/patches/minecraft/net/minecraft/client/renderer/GameRenderer.java.patch)：`AFTER_LEVEL` 派发位置。
- [Oculus MixinLevelRenderer](https://github.com/Asek3/Oculus/blob/1.20.1-new/src/main/java/net/irisshaders/iris/mixin/MixinLevelRenderer.java)：世界最终合成位置。
- [Oculus MixinShaderInstance](https://github.com/Asek3/Oculus/blob/1.20.1-new/src/main/java/net/irisshaders/iris/mixin/MixinShaderInstance.java)：普通自定义 shader 的颜色/深度写入屏蔽。

上述链接是开发分支源码依据，不是已经覆盖的发行版测试清单。
