# 着色器开发与验证约定

本目录后续统一使用 [MinecraftShaderLab](../docs/shaderDev/MinecraftShaderLab/README.md)。执行细节见 [README](../docs/shaderDev/README.md)，隐藏调试协议见 [DEBUG_API](../docs/shaderDev/MinecraftShaderLab/DEBUG_API.md)。

- 新效果直接制作桌面 GLSL 150 的 `.vsh` / `.fsh` 和 Minecraft 核心着色器 `.json`，配套一个作品内的 `main.preview.json`。优先使用标准 `assets/<namespace>/shaders/{core,include}` 布局；JSON 默认值和预览实验参数分开。
- 所有效果统一通过 MinecraftShaderLab 启动与验收，不新建或恢复独立 HTML、WebGL、GLSL Canvas、预览服务器或作品级 PowerShell/批处理脚本。公共启动器、调试客户端和回归脚本统一维护在 `MinecraftShaderLab/`。当前工具缺少必需的几何、纹理输入或渲染通道时，扩展公共能力，并记录输入契约和兼容边界。
- 历史 `.frag` 源码仅作参考；缺少核心着色器 JSON 或 `.preview.json` 的作品明确标记为待迁移，不把存档当作可运行入口。修改旧效果时补齐统一工具入口，不批量改写无关效果。
- 从主项目根目录启动：`.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\<作品>\main.preview.json`。实际路径包含空格时用引号。
- 智能体默认运行自己的隐藏 `-DebugServer` 会话，使用 API 调整时间、相机和参数，读取截图、深度及 GPU 错误；不控制用户桌面，不接管用户的图形界面实例。结束时调用 `shutdown`。
- 只改效果时加载其配置并检查实际画面、关键生命周期、视角和遮挡；改公共工具时执行所需的 `-SmokeTest`、`-Verify`、`tests/debug-api.ps1` 回归。不能以仅编译通过代替视觉验收。
- 每个作品 README 放在 `docs/shaderDev/` 中与作品对应的子目录，写明可直接复制的启动命令、资源、时间单位、坐标、纹理绑定、混合与深度状态、已验证场景及游戏内最终接入步骤。公共约定链接集中后的文档，避免复制一套宿主实现。
- 预览工具不由模组加载。正式接入仍需 Java 数据绑定、着色器注册、资源重载与真实 Minecraft 世界验收。
