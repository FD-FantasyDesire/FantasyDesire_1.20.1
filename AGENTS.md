# 项目开发约定

本项目为 Minecraft Forge 1.20.1 模组 `fantasydesire`，是 SlashBlade Resharped 的附属模组。使用 Forge 47.4.0、Java 17、Mojang 官方映射和 Gradle Wrapper 8.8。注释、设计说明与开发约定使用中文；代码标识符保持原样。

## 按任务读取

从 [项目文档](docs/README.md) 选择当前改动涉及的系统或功能。当前用户需求确定范围；核对当前源码后使用文档。历史方案、审查建议、原型参数与旧验收不是默认待办，不为迎合旧文档回退实现。`docs/archive/` 仅在追溯历史时读取。

约束分三类：正确性契约必须满足；默认做法可按实际需求调整；原理和历史材料供选择。调整默认做法时简述理由，不自动增加审批。单一功能的选敌、数量、范围、视觉风格等规则不推广为全项目要求。

## 构建与数据

- `.\gradlew.bat runClient`：开发客户端，工作目录 `run/`。
- `.\gradlew.bat compileJava` / `build`：编译或构建；`org.gradle.daemon=false`，冷启动较慢，首次 CurseMaven 依赖需要联网。
- `.\gradlew.bat runData`：数据生成到 `src/generated/resources`。修改 DataGen、数据包注册表、配方或伤害类型时再运行；正式生成资源由 Git 跟踪，`.cache/` 按 `.gitignore` 保留本地。
- 无项目自有 GameTest/CI；已有本地专项检查和 ShaderLab 独立回归，按变更范围选实际存在的检查，不从历史报告推断命令可用。
- 特效与着色器按[按改动选择校验](docs/systems/rendering/README.md#6-按改动选择校验)执行最小充分检查，通过即停止；完整验收项目不是每次微调的默认任务。`build` 已含编译，计划构建或运行专项客户端/服务端时不额外先跑一次 `compileJava`。

## 代码正确性

服务端负责资格、战斗、伤害与可信状态；客户端负责表现。校验输入的空值、范围、有限数值和反序列化边界。新增注册沿 `FantasyDesire.java` 与 `init/`，功能通常位于 `specialeffects/effects/<name>/`。SlashBlade 接口行为可查本地 `deplib/SlashBlade_Resharped-master/`。

修改核心 shader 注册或正式渲染路径时读 [渲染契约](docs/systems/rendering/README.md)；修改播放生命周期时读 [运行时视觉](docs/systems/rendering/runtime-vfx.md)。正式 shader 使用 GLSL 150，顶点格式与 JSON 一致，时间/坐标单位明确，重载后不持有失效 GPU 对象，独立 pass 恢复渲染状态。现有渲染诊断沿用 `System.out/err.println`，不为小改动新增日志依赖。

特效制作按 [组件、层和 Sequence 工作流](docs/vfx/README.md) 按需执行；允许纹理、模型、Particle、Entity 与程序化材质组合，不预设单 shader 或单 pass。`shaderDev/` 中的 Minecraft 原型默认用公共 ShaderLab 验证；素材创作可使用合适工具，缺少预览能力时评估最小扩展或直接运行端验证，不自动扩建工具。独立工具不加入模组源码集或发布包。

## 维护与交付

普通文档放 `docs/`，作用域约定保留在对应 `AGENTS.md`，避免多处复制规则。文档按系统职责归类，功能页合并玩法与视觉入口。被替换内容归档，证据注明对应版本、环境和未覆盖边界。

当前 `.gitignore` 忽略 `docs/` 等本地内容；不使用 `git add -f` 恢复追踪。保留与本次任务无关的工作区与暂存修改。按改动检查实际行为；ShaderLab 通过不等于游戏内或任意光影包通过，无需每次微调重复全部测试。
