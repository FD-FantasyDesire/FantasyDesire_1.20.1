# MinecraftShaderLab 开发约定

独立 Java 17 / LWJGL 3.3.1 / OpenGL 3.2 Core 工具，保留在 `shaderDev/MinecraftShaderLab/`，不加入 Forge 源码集。说明与注释使用中文。正式资源使用相对路径，游戏资源只读本机，不随工具分发。

[工具说明](../../docs/tools/MinecraftShaderLab/README.md) · [隐藏 API](../../docs/tools/MinecraftShaderLab/DEBUG_API.md) · [组件编排](../../docs/tools/MinecraftShaderLab/SEQUENCES.md)。设计参考不等于已支持字段；修改格式同步文档与示例。

## 正确性契约

- 不自动改写用户材质；实验参数存 preview。保留 Color/Normal 归一化整数、UV1/UV2 整数属性与矩阵列主序。
- 配置、编译、链接或绑定失败时保留上一版程序与资源；成功后释放旧资源。组合需要整体事务替换，依赖参与重载监听。
- 不在当前写入的帧缓冲附件上采样。说明时间、坐标、alpha、场景来源与状态契约，不将简化场景称作完整 Minecraft 渲染器。
- `.ps1` 保持 UTF-8 BOM；启动器检查经过 `cmd.exe → run.cmd → Windows PowerShell 5.1`。

## 按改动验证

`run.cmd` 为启动入口，`debug-client.ps1` 为 API 客户端，`render-sequence.ps1` 导出联系表。公共工具脚本与回归集中在本目录，不复制到作品。

`-CompileOnly` 编译；渲染能力变化运行 `-Verify` 与适用 API 检查（`tests/debug-api.ps1`）；启动/UI 变化运行 `-SmokeTest`。改变跨模块宿主或启动链路时执行三者。只改文档或示例参数按实际风险检查，不要求无关全套回归。

默认使用自有隐藏调试会话，不接管用户进程或桌面；检查实际 GPU 帧和必要深度，结束时 shutdown。历史报告不能充当本轮验收。
