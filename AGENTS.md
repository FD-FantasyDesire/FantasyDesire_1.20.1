# 项目开发约定

本项目是 Minecraft Forge 1.20.1 模组（`fantasydesire`），作为 **SlashBlade Resharped** 的附属模组。使用 Forge 47.4.0、Java 17 和 Mojang 官方映射。仓库中的注释、设计文档与开发约定统一使用中文；类名、接口名、命令和资源标识符保持原样。

## 构建与运行

Gradle Wrapper 版本为 8.8。`gradle.properties` 设置了 `org.gradle.daemon=false`，每次调用都会冷启动 JVM，构建较慢。首次解析 CurseMaven 开发依赖（JEI、SlashBlade 等）时需要联网。

- `.\gradlew.bat runClient`：在开发环境运行模组，工作目录为 `run/`。
- `.\gradlew.bat runData`：执行数据生成，输出到 `src/generated/resources`。
- `.\gradlew.bat build` / `compileJava`：构建或编译。
- 存在 `gameTestServer` 运行配置，但**没有测试、游戏测试或持续集成配置**，无需查找。

## 数据生成产物

`src/generated/resources`（包括 `.cache/`）由 Git 跟踪。修改 `data/DataGen.java`、`data/builtin/FantasySlashBladeBuiltInRegistry.java`、配方或伤害类型后，重新运行 `gradlew runData`，并提交重新生成的产物。`FantasySlashBladeDefinition` 是通过数据生成填充的**数据包注册表**。

## 自定义核心着色器

着色器位于 `src/main/resources/assets/fantasydesire/shaders/core/fd_*.{json,vsh,fsh}`，由 `client/FDShaderHandler.onRegisterShaders` 通过 `RegisterShadersEvent` 注册。每个着色器必须显式指定 `DefaultVertexFormat` 来创建 `ShaderInstance`，顶点格式须匹配 JSON 的 `attributes`；同时提供静态获取方法和 `isXxxShaderLoaded()` 加载保护。每帧通过获取方法取得最新实例，因为 `F3+T` 资源重载会创建新的 `ShaderInstance`。

- 正式 `.fsh` 使用 `#version 150` 与 `in`/`out`，不使用 `gl_FragColor`。时间单位以实际上传端和着色器换算为准：原版内建 `GameTime` 是按 24000 游戏刻周期归一化的值，乘以 24000 后才得到周期内游戏刻（如 `fd_cross_flash.fsh`），再除以 20 得到游戏秒；自定义时间统一变量可以直接使用游戏刻、秒或生命周期进度，必须注明单位。
- `.json` 声明混合模式、采样器和统一变量的默认值；`matrix4x4` 统一变量默认使用单位矩阵。
- 新增或修改正式特效着色器时遵守 [`SHADER_COMPATIBILITY.md`](docs/plans/SHADER_COMPATIBILITY.md)。通过 `FDShaderCompat.registerShader` 显式选择 `DEFERRED_WORLD` 或 `POST_WORLD`，并按规格验证光影开启/关闭、资源重载和渲染状态恢复。

## 着色器原型开发

`shaderDev/` 是独立的效果原型目录。后续开发统一使用 [`shaderDev/MinecraftShaderLab`](docs/shaderDev/MinecraftShaderLab/README.md) 验证，调用与作品规范见 [`docs/shaderDev/README.md`](docs/shaderDev/README.md)，作用域约定见 [`shaderDev/AGENTS.md`](shaderDev/AGENTS.md)。

- 直接维护 Minecraft 核心着色器 `.fsh`、`.vsh`、`.json` 三件套（桌面 GLSL 150），在作品目录提供 `.preview.json` 描述场景、纹理、统一变量、时间单位与渲染状态。主项目根目录启动：`.\shaderDev\MinecraftShaderLab\run.cmd -Shader .\shaderDev\<作品>\main.preview.json`。
- 所有效果统一使用 MinecraftShaderLab，不新建或恢复独立 HTML/WebGL 预览、浏览器服务和作品级验证脚本。启动、调试客户端和公共回归脚本仅放在 `shaderDev/MinecraftShaderLab/`；作品目录只维护效果资源、预览配置和必要参考数据。旧 `.frag` 源码保留作历史参考，继续开发时补齐核心着色器三件套与 `.preview.json`，再由统一工具验收。
- 智能体验收默认使用隐藏调试接口，按 [`DEBUG_API.md`](docs/shaderDev/MinecraftShaderLab/DEBUG_API.md) 加载、定时绘制、导出画面和深度数据，不控制用户桌面。工具缺少所需网格、输入或渲染通道时扩展公共工具，再验证效果。
- 工具回归命令：`.\shaderDev\MinecraftShaderLab\run.cmd -SmokeTest`、`-Verify`；API 回归：`powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\shaderDev\MinecraftShaderLab\tests\debug-api.ps1`。这些是独立工具检查，不需要 Forge/Gradle 构建。
- 循环应有可控上限、数组访问应合法；几何边界和生命周期按效果语义定义。避免除零、意外路径、可见网格截断与阶段残留，性能根据覆盖面积、并发数量和实际测量评估，不以“无纹理”或“单通道渲染”代替判断。

本目录不由 Minecraft 自动加载，也不自动接入 `src/main/resources`。MinecraftShaderLab 的 Java 代码、依赖与构建产物不加入模组的 Gradle 源码集或发布包。正式迁移时对齐坐标、时间单位、采样资源、着色器 JSON、顶点格式、混合与深度状态，并遵守上方的注册和资源重载约定。

## 参考资料

普通 Markdown 文档统一放在 `docs/`，总索引见 [项目文档](docs/README.md)。仓库中现有的 `AGENTS.md` 与 `.opencode/skills/` 技能文档保留原位，供工具自动发现；新增约束应同步更新对应文件。

- `deplib/SlashBlade_Resharped-master/`：已由 Git 忽略的必要依赖源码（`mods.flammpfeil.slashblade`）。查阅此目录以确认 SlashBlade 接口行为；`mods.toml` 仅声明 `forge`、`minecraft`、`slashblade` 为必需依赖。
- `docs/plans/`：设计文档与审查记录，例如 `SHADER_COMPATIBILITY.md`、`CODE_REVIEW.md`。实现相关功能前先阅读对应方案；新增设计文档应纳入 Git。

## 架构说明

- 入口 `FantasyDesire.java` 接入 `init/` 下的所有 `DeferredRegister`，包括实体、粒子、连段状态、拔刀技、特殊效果、药水、创造模式物品栏、配方和物品，并通过 `DistExecutor` 在客户端注册着色器。
- 客户端初始化、实体渲染器、粒子提供器和玩家渲染层位于 `client/ClientHandler`；着色器管理位于 `client/FDShaderHandler`。
- 刀的特殊效果按名称分目录，位于 `specialeffects/effects/<name>/`。
- 新增实体及附加数据使用自定义 NBT 字段。现有多处代码缺少空值或范围保护，详见 `docs/plans/CODE_REVIEW.md` 的高/中风险问题；新增逻辑必须校验输入。
- 渲染与着色器代码的日志统一使用 `System.out/err.println`，不使用 SLF4J。
