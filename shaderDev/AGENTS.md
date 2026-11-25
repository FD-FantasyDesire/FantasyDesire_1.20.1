# 特效原型开发约定

制作方法见 [特效工作流](../docs/vfx/README.md)，代码烘焙与旧特效重制 SOP 见 [代码烘焙规范](../docs/vfx/code-baked-vfx-workflow.md)，组件规范见 [COMPONENTS](../docs/vfx/COMPONENTS.md)，工具入口见 [ShaderLab](../docs/tools/MinecraftShaderLab/README.md)。只读取与当前任务相关的功能说明；历史材料不作为当前实施清单。

- Minecraft 材质以 GLSL 150 `.vsh/.fsh` 与 core JSON 为运行契约，提供组件独立 `.preview.json`；需要组合时添加实际 sequence。允许纹理、flipbook、网格和程序化计算混用，按用途决定载体。
- 默认复用 MinecraftShaderLab，公共启动/API/取样脚本集中在 `MinecraftShaderLab/`。素材可使用外部创作工具；不为每个作品复制预览服务。能力不足时先判断公共扩展、简化预览或游戏内验证的成本，并说明覆盖边界。
- 原型只维护效果资源、预览/编排配置与必要参考；说明放 `docs/features/` 或 `docs/vfx/prototypes/`。旧 `.frag` 的历史状态明确标记，不批量迁移无关作品。
- 智能体默认用自己的隐藏 `-DebugServer` 和 API 验证，不接管用户 GUI，不控制用户桌面，结束时 `shutdown`。跨时刻与机位可用 `render-sequence.ps1`；连续帧 GIF 导出可用 `MinecraftShaderLab/export-gif.py`；实际编排在 `.preview.json` 的 sequence 中。
- 按[改动范围选择校验](../docs/systems/rendering/README.md#6-按改动选择校验)；组件微调默认热重载并看代表帧，修改公共工具才运行其适用回归。新渲染能力需实际 GPU 验证，编译不能替代画面检查；通过即停止，GIF、游戏启动与全量构建按需执行。
- 正式迁移核对时间、坐标、顶点格式、blend/alpha、深度及资源生命周期。原型通过不代表 Forge/Oculus 通过，工具代码和依赖不进入模组构建。

主项目根目录启动示例：`.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\MinecraftShaderLab\examples\layered-impact\main.preview.json`。工具作用域见 [AGENTS](MinecraftShaderLab/AGENTS.md)。
