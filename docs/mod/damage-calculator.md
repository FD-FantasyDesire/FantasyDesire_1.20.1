# SA / SE 统一伤害换算

`FDDamageCalculator` 负责把统一倍率换算为进入 `hurt` 前的伤害点数，不直接执行攻击。

```text
伤害 =（实体 ATTACK_DAMAGE + 本体横扫加成 + 本体评分加成）
       × ratio × 本体拔刀伤害属性 × 本体全局伤害倍率
```

横扫、评分和拔刀伤害属性分别复用 `AttackHelper.getSweepingBonus`、`AttackHelper.getRankBonus`、`AttackManager.getSlashBladeDamageScale`。评分加成包含本体在高评分时的经验/重铸规则；实体攻击属性已包含实际生效的装备、药水和属性修改，不再额外添加刀栈的基础攻击或重铸奖励。

不纳入 `EnchantmentHelper.getDamageBonus` 的任何加成（包括锋利、亡灵杀手、节肢杀手），不纳入力量附魔、暴击、特殊伤害类型或 SE 的后续增伤。附加乘区由调用方显式提供。

## 统合约定：按伤害用途选择计算入口

统一的是每次倍率、每秒倍率与整轮总倍率的统计口径，不要求所有 SA / SE 都改用同一个计算入口。后续统合遵守以下约定：

- 即时判伤、已经确定目标且无需写入投射物伤害的技能，优先保留本体 `AttackHelper.calculateTotalDamage(attacker, target, ratio, false)`，再使用所需伤害源调用 `hurt`。每次判伤实时读取攻击属性、横扫、评分、拔刀倍率，并保留目标相关攻击附魔计算。此调用不是完整近战攻击，不会自行派发普通近战的攻击或刀命中事件。
- 需要向投射物写入伤害点数的节点，使用 `FDDamageCalculator` 换算；`EntityFDPhantomSword` 推荐搭配 `setCalculatedDamage`，避免取整和重复乘倍率。需要附魔或其他修正时，由调用方明确追加。
- 即时判伤需要明确排除攻击附魔、或需要保存统一基准快照时，也可以使用 `FDDamageCalculator`；入口依据技能需求选择，不因统计统合而强制替换已有本体计算。

两种入口并非数值完全等价：本体 Helper 包含 `EnchantmentHelper.getDamageBonus`，统一工具类不包含；Helper 即使传入 `false` 也仍经过 Forge 暴击事件，通常不暴击，但其他模组可以修改。统计时将攻击附魔、暴击、罪孽类型增伤及其他后续修正另列，基础倍率不能直接视为最终扣血倍率。

以 PureSnow 超 SA 为例：分光和合束共用 `PureSnowPrism.applySlotDamage`，保留本体 Helper。分光及不足七色的合束每通道每节拍为 `0.2×`，完整虹彩公共段为 `0.25×`；当前每10 tick一节拍，七通道分别合计 `2.8×/秒`、`3.5×/秒`。七罪机制由后续伤害事件处理。完整30秒共59次节拍，基础总倍率分别为 `82.6×`、`103.25×`；分光统计是七通道对所有目标的合计，虹彩沿途群伤须按受击目标另计。详见 [PureSnow 超 SA 方案](../plans/pure-snow-super-sa.md)。

## 调用

```java
import tennouboshiuzume.mods.FantasyDesire.utils.FDDamageCalculator;

// 单次两倍伤害：用于直接接收伤害点数的 hurt 节点。
float damage = FDDamageCalculator.calculate(player, 2.0);
target.hurt(source, damage);

// 现有 EntityFDPhantomSword 普通直接命中会自行乘拔刀倍率，使用此入口。
sword.setDamage(FDDamageCalculator.calculateBeforeBladeScaling(player, 2.0));

// 迁移弹体时推荐：完整计算并显式启用浮点伤害模式，直击不取整、不重复乘倍率。
sword.setCalculatedDamage(FDDamageCalculator.calculate(player, 2.0));

// 外部附加乘区也可以合并进倍率。
float boosted = FDDamageCalculator.calculate(player, 2.0 * extraMultiplier);

// 一轮技能总预算 6 倍，均分到 12 次有效命中。
float perHit = FDDamageCalculator.calculate(player, 6.0 / 12.0);

// 施放时保存一倍基准，避免后续换刀、评分变化影响本轮预算。
float castBase = FDDamageCalculator.baseDamage(player);
// 在会话或实体中保存 castBase，后续每段使用 castBase * segmentRatio。
```

每秒 4 倍、每 5 tick 命中一次时（20 TPS），单次倍率为 `4.0 * 5.0 / 20.0 = 1.0`。一轮技能的理论倍率是各次有效命中倍率之和；穿透不同目标、爆炸、连锁与重复命中需要分别计数。

## 使用边界

- 正式伤害在服务端计算。每次调用实时读取实体与当前主手；如需整轮快照，施放时保存计算结果。
- 不提供仅 `ItemStack` 的完整公式重载：物品栈没有实体攻击属性、评分、经验和拔刀伤害属性。输入实体必须代表实际施放者及其当前装备，不能把另一把刀的数值重复加到实体攻击上。
- 返回值不是实际扣血量。伤害源、护甲、吸收、无敌帧、伤害事件等会继续影响结果。
- `EntityFDPhantomSword` 的普通直接命中执行 `ceil(getDamage()) × 拔刀伤害属性 × 全局倍率`（暴击标志还会追加随机值）。应使用 `calculateBeforeBladeScaling` 避免重复乘这两项倍率；这两项仍在命中时读取，不能视作完整施放快照。即使传入相同伤害预算，多段整数化也可能改变实际总量。基础类的爆炸使用原版 `level.explode`，不是简单重复其直击伤害；子类爆炸和连锁须分别检查。
- 不要把返回值填入普通刀光的 Ratio 参数，否则命中时可能再次乘攻击属性。直接 `hurt(source, amount)` 或将 `getDamage()` 作为伤害点数使用的节点才是接入位置。
- 不通过 `DoSlashEvent` 做计算：该事件本身只是携带参数，监听器还可能执行范围攻击、生成实体或消耗资源，不是纯数值计算接口。
- 零倍率返回零；空实体、缺失攻击属性、负倍率、非有限输入及超出 `float` 范围的结果安全返回零。工具不替调用方限制多段数量、额外乘区或技能总预算。

SmartPistol 普通 SE、普通 Dump，以及普通/宙霆 EnergyBullet 和 BFG 已接入完整计算与 `setCalculatedDamage`；详见 [倍率统计](smart-pistol-damage.md)。此模式以 `FDCalculatedDamage` 随 NBT 保存；旧存档缺少该字段时继续使用旧模式。爆裂导弹同样从完整基准计算，但直击仍由子类固定为 1 点，范围伤害按其 `getDamage()` 与半径计算。爆炸、连锁仍按具体实体实现结算。
