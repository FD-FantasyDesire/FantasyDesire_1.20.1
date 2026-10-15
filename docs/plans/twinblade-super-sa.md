# 双子核心超 SA：调和程式 REFRACTIVE

2026-10-13 当前实现。MOOD 和 DOOM 共用 `mirror_twin_slash`，沿用 SlashBlade 超 SA 的输入、资格和消耗，要求双持不同形态的双子核心。本方案面向“玩家与镜像连续交锋、蓄能后周期释放范围爆发”的战斗体验。

相关资料：[超 SA 开发流程](super-sa-development.md)、[无星之夜方案](starless-night-super-sa.md)、[双子决斗着色器与预览](../shaderDev/TwinBladeDuel/README.md)、[着色器兼容规格](SHADER_COMPATIBILITY.md)。

## 设计边界

- 虚影只有客户端模型，没有实体、碰撞、AI、装备库存或独立攻击者。
- 复制刀光与范围爆发均由服务端确认，以真实玩家身份结算。
- 镜像中心随当前目标变化；空场也显现虚影并允许交锋蓄能。
- 玩家中心与虚影中心关于敌人包围盒中心做完整三维点反射；不钳制高度，不改成固定距离。
- 刀光保持本体滚转和扫掠姿态，只反转指向。
- 采用持续会话、状态快照与瞬时视觉事件。客户端不上传伤害、目标或虚影位置。

## 战斗阶段与配置

施放进入持续会话，默认 500 tick（25 秒）。每三 tick 最多记录一次真实斩击交锋；四次蓄满且距施放或上次爆发至少 20 tick 时，释放一次范围爆发并清空本轮能量。满蓄能等待冷却期间继续挥刀仍有交锋视觉，不再增加本轮伤害。技能不修改玩家视角或 SlashBlade 的锁定转向；动态索敌只决定镜像位置与复制攻击的目标。

自然到期时释放一次剩余能量，半径乘 1.25，伤害系数乘 1.5。死亡、离线、换维度、旁观、双持资格丢失或重新施放只取消旧会话，不引爆。服务端停止清空会话。

配置位于 `slash_art.fantasydesire.twin_system_super`：

| 参数 | 默认值 | 范围 | 含义 |
| --- | --- | --- | --- |
| `duration` | 500 tick（25 秒） | 20–1200 | 持续时间 |
| `damage_ratio` | 1.5 | 0–4 | 镜像斩击相对本体斩击的伤害倍率 |
| `clashes_per_burst` | 4 | 1–12 | 每轮所需交锋次数 |
| `burst_interval` | 20 tick | 6–100 | 爆发最短间隔，首轮也等待 |
| `burst_radius` | 8 格 | 2–24 | 常规爆发伤害半径 |
| `burst_damage_ratio` | 2.0 | 0–4 | 本轮储量转为爆发连招系数时的倍率 |

Forge 保留既有存档配置中的显式值，更新默认值不会覆盖旧 `duration = 200`、`damage_ratio = 1.0` 或 `burst_damage_ratio = 1.0`。要在旧世界启用新时长与倍率，将 `serverconfig/fantasydesire-server.toml` 本节对应值改为 500、1.5、2.0；开发存档 `run/saves/New World/` 已同步。服务器配置中的自定义数值仍按原样生效。

一次交锋最多贡献 8 倍玩家攻击系数，一轮最多存储 32 倍。这里的“攻击系数”是斩击事件的连招伤害系数，不是已经结算后的生命值伤害。只有尚未满蓄能的有效交锋会入账：每 3 tick 最多记一次，储存 `min(本次斩击连招系数, 8)`，累计上限 32；默认 4 次交锋蓄满后，等待 20 tick 才释放。满蓄能等待期间的新斩击仍有镜像与交锋反馈，但不再增加伤害储量。

普通爆发传入的连招系数为 `储存系数 × burst_damage_ratio`；自然终幕释放剩余储量，再乘 1.5。对半径内每个目标再乘距离权重 `1 - 0.65 × distance / radius`，中心为 1.0，边缘为 0.35。普通半径默认 8 格；自然终幕半径 10 格。之后仍走玩家的标准近战公式：

`(攻击力面板 + 横扫加成 + 评分加成 + 杀手附魔加成) × 连招系数 × 拔刀伤害属性 × SlashBlade 全局倍率 × 暴击倍率`

默认情况下，四次系数各为 1 的交锋会储存 4；镜像斩击各以本体的 1.5 倍伤害复制。普通爆发再以 `4 × 2 = 8` 的连招系数结算：中心目标约为玩家一击基础公式的 8 倍，8 格边缘约为 2.8 倍。四刀周期合计包含本体 4 倍、镜像 6 倍与爆发中心 8 倍，共 18 倍基础系数（未计暴击、属性与伤害事件）；强度集中在蓄满后的范围爆发。自然结束时若剩两次系数各为 2 的交锋，会储存 4，再以终幕系数 `4 × 2 × 1.5 = 12` 结算，10 格边缘约为 4.2 倍。这里的倍数还要乘玩家攻击属性和拔刀剑伤害缩放，所以不是固定的生命值伤害。`damage_ratio` 只影响镜像复制刀光，不进入爆发储量；`burst_damage_ratio` 专门线性缩放爆发。调低后者可压低爆发而保留复制刀光伤害；调高交锋次数会延后普通爆发并改变单轮储量，调低它则会更频繁释放。

实际爆发使用玩家当前攻击力、横扫加成、评分加成、杀手附魔加成、拔刀伤害缩放和 SlashBlade 全局倍率；伤害函数也会查询当前状态并调用 Forge 暴击钩子，因此爆发可能暴击，具体倍数由钩子结果决定。伤害源使用主手刀当前的特殊伤害类型；该类型若触发 `Resolution` 等模组伤害事件，事件还会进一步修改或追加伤害。随后走原版受伤流程与护甲结算。范围攻击先清除目标无敌帧，但不绕过护甲；它使用玩家当前刀的伤害类型并向外击退，不破坏方块、不点火、不强制加载区块。

## 动态选敌与镜像坐标

`TwinBladeSuper.findCurrentTarget` 每服务端 tick、每次真实刀光生成时重选。所有候选（包括主手锁定）先通过 16 格球形范围限制：

| 优先级 | 候选与排序 | 回退条件 |
| --- | --- | --- |
| 1 | 16 格内主手 `ISlashBladeState.getTargetEntity` 的有效锁定 | 没有锁定、锁定越界或锁定无效 |
| 2 | 4 格内最近的有效敌人；不要求位于视线锥 | 没有近身候选 |
| 3 | 16 格、35° 视线半角内可见敌人；准星夹角优先，距离打破平局 | 视线内没有有效候选 |
| 4 | 玩家中心 16 格球形范围内的有效敌人；三维距离最近优先 | 附近也没有候选 |
| 空场 | 玩家水平朝向前方两格、与玩家中心同高的决斗中心 | 下次重选重新尝试上述四级 |

四层均校验死亡、敌对/友军、PvP、主人及同盟宠物、世界与区块、有限坐标。视线层额外检测遮挡。最近层不要求敌人位于视线锥内，可选择侧面或背后目标；不额外要求视线可见。4 格是近身优先层，16 格是技能所有自动选敌与锁定的硬上限。范围使用球形距离过滤，不能把搜索盒角落的敌人纳入。

主手能力读取先 `resolve()`，再用 Java `Optional.map` 读取允许为 null 的锁定目标。Forge `LazyOptional.map` 不接受 null，直接映射 `getTargetEntity` 会在空锁定时崩溃。

设玩家包围盒中心为 P、敌人包围盒中心为 C，虚影中心 Q = 2C − P。以玩家当前姿态的中心偏移还原虚影脚部原点，因此上下、左右、前后及距离都保持对称。空场时 C 位于玩家前方两格，虚影出现在前方四格，与玩家对峙。空场只取水平朝向，避免仰视/俯视把虚影投向地下。

客户端每帧用玩家和目标的插值位置重新计算 C、Q；目标实体 ID 与 UUID 必须同时匹配。客户端尚未加载目标时使用快照中心，不自行改选目标。服务器更换目标时立即发新快照。等距反射可能把有目标时的虚影放到地下，模型遵守深度遮挡，不能为了可见性改变几何规则。

## 方法与通信链路

```mermaid
flowchart TD
    A[超 SA 首帧 TwinBladeSuper.begin] --> B[创建 Session / 动态选敌]
    B --> C[Snapshot 状态同步]
    C --> D[客户端缓存 / 每帧插值镜像]
    E[玩家真实刀光 EntityJoinLevelEvent] --> F[更新目标 / 读取原伤害系数]
    F --> G[反射位置 / 生成玩家所有的复制刀光]
    G --> H[TwinBladeDuel.clash 去重并蓄能]
    H --> I[Pulse CLASH / Snapshot]
    H --> J[达到次数与间隔]
    J --> K[drain / 玩家范围伤害]
    K --> L[Pulse BURST / Snapshot]
    M[自然到期] --> N[剩余能量 FINALE / 停止快照]
    O[取消或重施放] --> P[停止快照 / 不引爆]
```

`Session` 由服务端保存 owner、castId、revision、startTick、expireTick、当前目标 ID/UUID、中心、虚影位置、观察者、配置快照与能量状态。`TwinBladeDuel` 单独处理交锋去重、冷却、储量和释放，不依赖渲染器。

`EntityJoinLevelEvent` 捕获真实玩家刀光，覆盖普通连段、副手共击及未发出 `DoSlashEvent` 的附加刀光。双刃决断在全局转换器中提前结算并清零原刀光；`captureConvertedSlash` 在清零前记录同 tick、同 roll、同暴击状态的系数，原刀光生成时消费一次。缓存最多 64 条且不跨 tick 保留。

`spawnMirroredSlash` 先求镜像玩家脚部，再按 `复制刀光位置 = 镜像脚部 + (本体刀光位置 − 玩家脚部)` 叠加原有起点偏移。拔刀剑通常从玩家脚部上方生成斩击；若直接反射刀光实体点，这段正高度偏移也会关于敌人中心翻转，导致平地上的复制刀光低于虚影本身。owner/shooter 始终为真实玩家。复制保持本体 roll、rotationOffset、pitch 和扫掠姿态，只将 yaw 指向反转 180°。`FDTwinMirroredSlash` 阻止再次复制。复制刀光从自身位置筛选敌人，再通过 `FDAttackManager.doMeleeAttackWithSource` 结算；不能复用以玩家位置过滤距离的通用范围攻击。保留特殊伤害、暴击、击退与一次命中记录。

`discharge` 在当前决斗中心释放能量；`session.detonating` 屏蔽爆发伤害派生的附加斩光，避免它们递归触发本轮蓄能。服务器 tick 还会触发已蓄满但等待间隔到期的爆发。

## 协议、乱序与观察范围

`FDNetwork` 协议版本 12；消息 ID 4/5 均为 `PLAY_TO_CLIENT`。本次选敌与材质更新不修改包字段。

| 消息 | 字段组 | 用途 |
| --- | --- | --- |
| `Snapshot` | dimension、owner、castId、revision；start/expire tick；active；target ID/UUID；center；charge | 恢复会话、目标、剩余时间与蓄能 |
| `Pulse` | dimension、owner、castId、revision、tick；mode；center、origin；roll、strength、radius | 播放 CLASH / BURST / FINALE |

结构构造时检查有限坐标、时间、期限上限、目标 ID/UUID 对应关系、强度与半径。处理器通过 `enqueueWork` 更新客户端缓存。绝对时间统一为游戏 tick，客户端用 `level.getGameTime() + partialTick` 求年龄，迟到事件从当前年龄继续播放，过期事件跳过。

目标及能量改变立即同步；每 20 tick 心跳补全；`StartTracking` 补发当前快照。广播覆盖施放者、其 128 格内玩家、虚影 128 格内玩家以及本轮既有观察者，确保远端虚影结束也能通知。

同 castId 的快照按 revision 接受；重施放按 startTick 判断。停止快照保留至原到期后 24 tick，防止旧活动快照复活虚影，同时保留终结爆发。Pulse 按 castId/revision 去重，检查维度、施放顺序、未来时间、年龄；缓存最多 128。换世界和退出清空缓存。

## 视觉与着色器管线

`TwinBladeMirrorRenderer` 在 `AFTER_ENTITIES` 渲染纯视觉玩家模型，保留玩家皮肤、拔刀动作与副手佩刀。普通/slim 模型由 `ClientHandler.AddLayers` 提供，资源重载后重建。虚影使用半透明全亮照明，交锋时短暂提高不透明度；不复制姓名、普通装备或其他领域层。

`TwinBladeDuelVisuals` 使用专用 `fd_twin_duel` 三件套取代原版 `POSITION_COLOR` 条纹与多边形圆环：

| Mode | 表现 | 几何与时间 |
| --- | --- | --- |
| 0 | 青紫反向弯曲能丝、流动云光、随蓄能增强的亮核 | 中心朝向相机面片；持续游戏秒 |
| 1 | 玩家与虚影各自流向中心的柔光双股能流 | 三维端点间的朝向相机带状面；持续游戏秒 |
| 2 | 沿原刀滚转投影的弧形双刃交锋、瞬时亮芯与余辉 | 中心面片；8 tick 生命周期 |
| 3 | 扭曲扩散薄壳、湍流电浆、径向裂光、18 个解析碎光 | 半宽 radius × 1.12 的中心面片；24 tick 生命周期 |
| 4 | 随真实交锋从两端驶向中心的脉冲 | 与 Mode 1 相同的三维端点；8 tick 生命周期 |

`DefaultVertexFormat.POSITION_COLOR_TEX` 匹配 Position/Color/UV0，UV 为 [-1,1]。`Extent`、`Radius` 单位为格；`TimeSeconds` 是 24000 tick 周期内的游戏秒，`AgeTicks` 是独立事件年龄，`RollRadians` 是屏幕投影弧度。生命周期不依赖全局时间回绕。

`FDShaderHandler` 用 `DEFERRED_WORLD` 注册；每次绘制获取当前实例并检查加载保护，每个实例设置 uniform 后立即 `endBatch`，光影兼容层冻结本实例并在 `AFTER_LEVEL` 重放，避免多个生命周期串值。未加载着色器时跳过能量绘制，玩家所有的攻击与皮肤虚影仍可工作。

Java 与 JSON 均采用已预乘发光颜色的 RGB ONE/ONE、alpha ONE/ONE_MINUS_SRC_ALPHA，关闭剔除和深度写入，启用 LEQUAL 深度检测。渲染整体置于 `ShaderRenderScope`，矩阵 push/pop 成对，跳过光影阴影 pass；使用独立 BufferSource，避免刷新其他效果未提交的实体批次。

单帧最多 16 个镜像、48 个最新可见 Pulse，其中大面积爆发最多八个；观察距离上限 192 格。全为交锋时最多 192 个独立能量批次，含八个爆发与四十个交锋时为 176 个；不新增持久 VBO、纹理或离屏目标。碎光有 18 个稳定槽位，每像素只检查当前扇区与两个邻居；抗锯齿导数从连续空间坐标取得，避免槽位切换引起虚线残影。中心角度及除数有保护，面片边缘渐隐。

当前能量层是平面程序化材质，并非真实体积积分；遵守承载面深度，但不能精确表达球壳前后部与相交实体的遮挡。光影下不承诺参与光影包的 bloom 或透明物体折射。需真实游戏验收第一人称近距离与大范围覆盖，而非仅看独立预览。

## 源码入口

| 职责 | 文件 |
| --- | --- |
| 超 SA 与连段注册 | `init/FDSlashArtRegistry.java`、`init/FDCombo.java` |
| 服务端会话、目标、复制与范围伤害 | `specialeffects/effects/twinblade/TwinBladeSuper.java` |
| 点反射、空场中心 | `specialeffects/effects/twinblade/TwinBladeMirror.java` |
| 四级候选排序、4/16 格边界 | `specialeffects/effects/twinblade/TwinBladeTargeting.java` |
| 交锋去重、蓄能、冷却与释放 | `specialeffects/effects/twinblade/TwinBladeDuel.java` |
| 通信 | `network/TwinBladeMessages.java`、`network/FDNetwork.java` |
| 皮肤虚影与播放缓存 | `client/renderer/TwinBladeMirrorRenderer.java` |
| 材质输入与独立提交 | `client/renderer/TwinBladeDuelVisuals.java` |
| 注册、重载与兼容 | `client/FDShaderHandler.java`、`client/compat/` |
| 正式资源 | `assets/fantasydesire/shaders/core/fd_twin_duel.{json,vsh,fsh}` |
| ShaderLab 预览 | `shaderDev/TwinBladeDuel/*.preview.json` |

Java 路径均相对于 `src/main/java/tennouboshiuzume/mods/FantasyDesire/`，资源相对于 `src/main/resources/`。

## 验证状态

上一轮曾用 Java 17、Forge 47.4.0 与 SlashBlade 7363505 开发依赖验证实现：`TwinBladeLogicCheck` 覆盖反射、协议、蓄能与释放，`TwinBladeTargetingCheck` 覆盖选敌优先级和 4/16 格边界，`TwinBladeVisualCheck` 覆盖渲染几何。当前版本已移除锁定转向 Mixin 与对应检查；本次未重新运行验证。Gradle 先前受当前环境 `java.io.IOException: Unable to establish loopback connection` 阻挡；完整打包、重混淆及真实客户端场景仍需复测。

隐藏 MinecraftShaderLab 直接加载正式三件套，已检查蓄能/流动/交锋/爆发的阶段、到期归零、负年龄、重载与视角。固定时间重载前后图像哈希一致，24 tick 到期和负年龄与无效果基线相同；地形深度开关的像素对照确认遮挡有效。GPU 计时、预览输入及证据路径见着色器文档。

Gradle 受当前环境 `java.io.IOException: Unable to establish loopback connection` 阻挡；手工编译不等于完整打包或重混淆。真实客户端施放、敌人切换、多人追踪、F3+T、Fancy/Fabulous、Oculus、完整帧状态恢复与最大并发帧时间均待实测。
