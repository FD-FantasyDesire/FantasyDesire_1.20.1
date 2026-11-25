# 1.0.6 正式发行版本

## 代码审计、约束整理与旧视觉特效优化

- [x] 全项目跨模型代码、约束文件与开发文档审计（2026-11-22 完成：清理旧约束/失效文档、`DPSCalculator/` 与 `docs/` 内下载器原包；修复 P0 缺陷；完成 `FDTargetSelector` / `EntityFDSlashEffect` / 幻影剑渲染 / 网络层去重）
- [x] 伤害统合系统与伤害类型系统解耦（2026-11-22 完成：`AttackHelperDamageSourceMixin` 低侵入伤害源替换、`FDDamageCalculator` 纳入锋利 + `FDDamageSnapshot`、`damagesource/` 处理器注册表、`Absorb`/`Lust`/`Gluttony` 最大生命限额、`VoidEchoTracker` 穿透药水免疫）
- [x] 评估着色器与常规 GLSL 渲染必要性（已形成 `docs/vfx/non-shader-portability.md`；`CosmicCleave` 已重构为 CPU 几何 + 覆盖图管线）
- [ ] 后续渲染专项审计（原问题 #13 兼容/生命周期项、9 个爆炸 `.fsh` 参数化合并、共享后处理 FBO 池、参数粒子性能优化）
- [ ] 改进旧版超 SA 视觉特效

## 完成奇克芙蕾雅的超 SA 设计与平衡

- [ ] 重做彗星羽翼视觉效果，使其在玩家加载范围外也能看到，强化演出特效，修改撞击判定使其涵盖各种场景
- [ ] 重做幻影长枪的机制（初步设想：默认无视物理碰撞，击中敌人后恢复物理碰撞，穿刺并将敌人钉在地上）
- [ ] 结合已完成的统一伤害倍率体系，定型奇克芙蕾雅全系列技能（`WingToTheFuture`、彗星猛击、灵魂之盾反击）并与无星之夜共同定位为 ENDGAME 武器
- [ ] 永恒庭院逻辑修缮方案

## 超 SA Tooltips 独立显示

- [x] 基础超 SA Tooltip 与 `super_slash_art.*` 语言键已接入（中英文 300 键已对齐）
- [ ] 调整为同时按住 `Ctrl+Shift` 独立展开超 SA，补充更多风味文本，模糊详细数据以便配置同步性能

## 将配置方式完全基于 Cloth Config API 重构

- [x] 整理伤害类型与技能倍率待选配置清单（见 `docs/systems/combat/damage-config-candidates.md`）
- [ ] 接入 Cloth Config 并统一收纳归一化伤害计算倍率、异常状态属性、续航百分比与限额、触发几率、判定阈值与资源消耗

# 1.0.7 增量内容更新

## 更多的通用 SE，专属强化 SE

- [ ] 为设计上较为弱势的武器提供终局补强方式，以及面向高数值整合包的通用补强手段（保留配置选项）

## 可能性之刃

- [ ] 随机数值的拔刀剑，在战利品表中极低权重生成；合成按词条取高合并数值，部分专属 SE 仅能从预生成战利品提取
