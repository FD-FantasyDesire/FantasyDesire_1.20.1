# 项目文档

普通 Markdown 文档统一放在本目录，按原所属模块分类。`AGENTS.md` 与 `.opencode/skills/` 中的技能文档保留在约定位置，供工具自动发现。

文档路径与源码路径分开：执行命令时仍使用文档标明的项目根目录、工具目录或作品目录。

## 模组

- [幻影剑](mod/phantom-sword.md)
- [SA / SE 统一伤害换算](mod/damage-calculator.md)
- [SmartPistol 普通 SE / SA 倍率统计](mod/smart-pistol-damage.md)
- [寒霜风暴倍率与强度成长](mod/frost-storm-damage.md)
- [CometBlade 剑阵与模组图标](shaderDev/CometBlade/README.md)
- [Shin 预览配置](../shaderDev/MinecraftShaderLab/examples/fantasy-shin.preview.json)

## Shader 开发

- [程序化着色器特效播放规范](shaderDev/PROCEDURAL_EFFECT_SPEC.md)
- [大型技能特效原理与模块组合](shaderDev/EFFECT_PRINCIPLES/README.md)：世界光束、地表响应、多尺度太空、程序化结构、屏幕反馈与星阵连锁；仅保留原理和处理顺序。
- [开发与验证规范](shaderDev/README.md)
- [MinecraftShaderLab 使用说明](shaderDev/MinecraftShaderLab/README.md)
- [隐藏调试 API](shaderDev/MinecraftShaderLab/DEBUG_API.md)
- [虹极·天坠轰击：彩虹激光轰击原型](shaderDev/Shaders/RainbowBombardment/README.md)
- [PureSnow 光通量过载：七曜棱镜材质](shaderDev/PureSnowPrism/README.md)
- [ArcLance](shaderDev/ArcLance/README.md)
- [EmberSigil](shaderDev/EmberSigil/README.md) 与 [参考资料](shaderDev/EmberSigil/REFERENCES.md)
- [EventHorizon](shaderDev/EventHorizon/README.md)
- [AstraLightning](shaderDev/Shaders/AstraLightning/README.md)
- [BladeRift](shaderDev/Shaders/BladeRift/README.md)
- [EchoTimer](shaderDev/Shaders/EchoTimer/README.md)
- [StarSea](shaderDev/Shaders/StarSea/README.md)
- [Starfield](shaderDev/Shaders/Starfield/README.md)
- [SuperNova3D](shaderDev/Shaders/SuperNova3D/README.md)
- [无星之夜坠星与超新星](shaderDev/StarlessConstellation/README.md)
- [双子决斗专用着色器](shaderDev/TwinBladeDuel/README.md)
- [永恒庭院：吞噬生长网络、牵引与终幕](shaderDev/CrimsonGarden/README.md)
- [SuperNovaConvergence](shaderDev/Shaders/SuperNovaConvergence/README.md) 与 [性能报告](shaderDev/Shaders/SuperNovaConvergence/PERFORMANCE.md)
- [VoidFlame](shaderDev/Shaders/VoidFlame/README.md)

## 本地资料

根目录 `/plans/` 保存未整理的本地设计草稿，`particles/` 保存本地粒子说明，这些目录继续由 Git 忽略。正式设计文档和审查记录放在已纳入 Git 的 `docs/plans/`；shader 兼容规格位于 `docs/plans/SHADER_COMPATIBILITY.md`。

- [无星之夜超 SA：坠星与超新星](plans/starless-night-super-sa.md)
- [双子核心超 SA：镜像决斗与蓄能爆发](plans/twinblade-super-sa.md)
- [CrimsonScythe 超 SA：永恒庭院](plans/crimson-scythe-super-sa.md)
- [PureSnow 超 SA：光通量过载](plans/pure-snow-super-sa.md)（七曜棱镜与普通 SA 追踪联动）
- [SmartPistol 超 SA：终焉裁决协议](plans/smart-pistol-super-sa.md)（两形态共享的天降虹彩主束，设计草案）
- [超 SA 开发流程：会话、攻击与程序化视觉](plans/super-sa-development.md)

运行日志、临时文件由根目录 `.gitignore` 统一排除；已有性能采样 JSON 和历史效果参考图属于文档依据，继续保留。
