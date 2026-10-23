import io.netty.buffer.Unpooled;
import com.electronwill.nightconfig.core.CommentedConfig;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import tennouboshiuzume.mods.FantasyDesire.network.StarlessMessages;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessDamageLedger;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessStar;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessNova;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessSlash;
import tennouboshiuzume.mods.FantasyDesire.particle.CosmicCleaveParticleOptions;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;

import java.util.List;
import java.util.UUID;

/** 独立逻辑回归，不启动 Minecraft，不加入模组源码集。 */
public class StarlessLogicCheck {
    private static int checks;

    public static void main(String[] args) {
        CommentedConfig oldConfig = CommentedConfig.inMemory();
        String starDamageKey = "slash_art.fantasydesire.echoing_void.supernova_damage_ratio";
        String baseMultiplierKey = "slash_art.fantasydesire.echoing_void.final_nova_base_multiplier";
        oldConfig.set(starDamageKey,2.0);
        oldConfig.set(baseMultiplierKey,2.0);
        FDConfig.SPEC.correct(oldConfig);
        check(oldConfig.<Double>get(starDamageKey) == 1, "旧配置的两倍星辰爆炸自动校正为一倍");
        check(oldConfig.<Double>get(baseMultiplierKey) == 1, "旧配置的两倍终爆基础倍率自动校正为一倍");

        StarlessStar star = new StarlessStar(new Vec3(0, 30, 10), new Vec3(0, 0, 10), 100, 120, 320, 7);
        check(star.position(90).equals(star.start()), "出生前坐标");
        check(star.position(110).equals(new Vec3(0, 22.5, 10)), "下降轨迹");
        check(star.position(400).equals(star.end()), "落定坐标");
        check(!star.armed(119) && star.armed(120) && !star.armed(320), "生命周期边界");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, new Vec3(0, 0, 1), 119, 24) == -1, "坠落中不能单斩");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, new Vec3(0, 0, 1), 120, 24) == 0, "正向选星");
        double outer = StarlessStar.SELECT_RADIUS;
        double insideX = (outer - 0.01) / 10, outsideX = (outer + 0.01) / 10;
        Vec3 justInside = new Vec3(insideX, 0, Math.sqrt(1 - insideX * insideX));
        Vec3 justOutside = new Vec3(outsideX, 0, Math.sqrt(1 - outsideX * outsideX));
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, justInside, 120, 24) == 0, "可见外圈内可斩星");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, justOutside, 120, 24) == -1, "外圈外拒绝斩星");
        // 绕任意中心方向构造切线附近的视线，覆盖近距离与离轴投影。
        for (Vec3 center : List.of(new Vec3(0, 0, 2.5), new Vec3(2, 1, 6), new Vec3(-7, 3, 20))) {
            StarlessStar projected = new StarlessStar(center.add(0, 30, 0), center, 100, 120, 320, 9);
            Vec3 forward = center.normalize();
            Vec3 side = forward.cross(new Vec3(0, 1, 0)).normalize();
            for (double margin : new double[] {-0.01, 0.01}) {
                double sine = (outer + margin) / center.length();
                Vec3 tangent = forward.scale(Math.sqrt(1 - sine * sine)).add(side.scale(sine));
                check((StarlessStar.select(List.of(projected), 1, Vec3.ZERO, tangent, 120, 24) == 0)
                                == (margin < 0),
                        "近距与离轴球形外圈边界 " + center + "/" + margin);
            }
        }
        check(StarlessStar.select(List.of(star), 1, new Vec3(0.9, 0, 0), new Vec3(0, 0, 1), 120, 24) == 0, "未激活小外圈内可斩星");
        check(StarlessStar.select(List.of(star), 0, Vec3.ZERO, new Vec3(0, 0, 1), 120, 24) == -1, "已消费不能再选");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, new Vec3(0, 0, -1), 120, 24) == -1, "身后不能选");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, Vec3.ZERO, 120, 24) == -1, "退化朝向");
        check(StarlessStar.select(List.of(star), 1, Vec3.ZERO, new Vec3(0, 0, 1), 120, 9.9) == -1, "距离边界");
        StarlessStar offset = new StarlessStar(new Vec3(1, 30, 8), new Vec3(1, 0, 8), 100, 120, 320, 8);
        check(StarlessStar.select(List.of(offset, star), 3, Vec3.ZERO, new Vec3(0, 0, 1), 120, 24) == 1, "准星角度优先");
        check(StarlessStar.select(List.of(star, star), 3, Vec3.ZERO, new Vec3(0, 0, 1), 120, 24) == 0, "重叠节点稳定选择");
        check(StarlessStar.damageWeight(0, 6) == 1 && close(StarlessStar.damageWeight(6, 6), 0.35F)
                && StarlessStar.damageWeight(6.01, 6) == 0, "中心、边缘与范围外伤害");
        expectFailure(() -> new StarlessStar(new Vec3(Double.NaN, 0, 0), Vec3.ZERO, 1, 2, 3, 0), "非法坐标");
        expectFailure(() -> new StarlessStar(Vec3.ZERO, Vec3.ZERO, -10, Long.MAX_VALUE - 1, Long.MAX_VALUE, 0), "时间差溢出");

        UUID target = UUID.randomUUID();
        StarlessDamageLedger ledger = new StarlessDamageLedger(3);
        try (var first = ledger.reserve(target, List.of(1F, 10F, 3F, 7F))) {
            check(first.damage() == 20 && first.count() == 3, "全爆仅计入最高三份伤害与叠层贡献");
            first.commit();
        }
        try (var next = ledger.reserve(target, List.of(100F))) {
            check(next.damage() == 0 && next.count() == 0, "已达上限不会继续伤害或叠层");
        }
        UUID reentrant = UUID.randomUUID();
        try (var failed = ledger.reserve(reentrant, List.of(2F))) {
            try (var nested = ledger.reserve(reentrant, List.of(3F, 4F, 5F))) {
                check(nested.damage() == 9, "重入共享预留上限");
                nested.commit();
            }
        }
        try (var retry = ledger.reserve(reentrant, List.of(8F, 9F))) {
            check(retry.damage() == 9, "失败回滚保留重入已提交命中");
            retry.commit();
        }
        UUID immune = UUID.randomUUID();
        try (var failed = ledger.reserve(immune, List.of(5F, Float.NaN, -1F))) {
            check(failed.damage() == 5 && failed.count() == 1, "伤害与叠层贡献均过滤非法值");
        }
        try (var retry = ledger.reserve(immune, List.of(1F, 2F, 3F))) {
            check(retry.damage() == 6, "取消伤害释放预留");
        }

        ResourceLocation dimension = new ResourceLocation("minecraft", "overworld");
        StarlessMessages.Snapshot snapshot = new StarlessMessages.Snapshot(dimension, UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), 3, 1, 24, List.of(star), List.of(), null);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StarlessMessages.Snapshot.encode(snapshot, buffer);
            check(snapshot.equals(StarlessMessages.Snapshot.decode(buffer)), "星阵协议往返");
            check(buffer.readableBytes() == 0, "协议完整消费");
        } finally { buffer.release(); }
        StarlessMessages.Burst burst = new StarlessMessages.Burst(dimension, snapshot.castId(), 122, 6,
                List.of(star.end(), offset.end()), List.of(7, 8));
        buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StarlessMessages.Burst.encode(burst, buffer);
            check(burst.equals(StarlessMessages.Burst.decode(buffer)), "全爆协议往返");
        } finally { buffer.release(); }
        expectFailure(() -> new StarlessMessages.Snapshot(dimension, snapshot.owner(), snapshot.castId(),
                snapshot.bladeId(), 0, 4, 24, List.of(star), List.of(), null), "状态掩码越界");
        expectFailure(() -> new StarlessMessages.Burst(dimension, snapshot.castId(), 120, Float.NaN,
                List.of(star.end()), List.of(7)), "消息半径非法");
        StarlessNova nova = new StarlessNova(new Vec3(0, 12, 10), new Vec3(0, 0, 10), 200, 300, 7, 250, 80, 32);
        check(!nova.charging(199) && nova.charging(200) && nova.charging(299.99) && !nova.charging(300), "五秒蓄力边界");
        check(nova.position(250).equals(nova.start()) && nova.position(300).equals(nova.start()), "蓄力时悬停");
        check(nova.position(310).equals(new Vec3(0, 9, 10)) && nova.position(320).equals(nova.end()), "一秒加速坠落");
        check(nova.impactTick() == 320, "最终结算时刻");
        check(close(nova.damageMultiplier(), 1.7F) && close(nova.damage(), 561), "固定一倍基础与累计倍率作用于全部伤害");
        check(nova.powerLevels() == 3 && nova.radius() == 32, "伤害每百点提升亮度但不增加半径");
        StarlessNova uncharged = StarlessNova.create(nova.start(), nova.end(), 200, 32);
        check(uncharged.baseMultiplier() == 1 && uncharged.damageMultiplier() == 1 && uncharged.damage() == 0,
                "初始一倍倍率且未斩星时终爆无伤害");
        check(uncharged.addAttack(99).powerLevels() == 0 && uncharged.addAttack(100).powerLevels() == 1, "百点阈值不提前进阶");
        check(uncharged.addAttack(100).brightness() > uncharged.brightness(), "百点增加闪耀程度");
        StarlessNova stacked = uncharged.addAttack(99).addAttack(151);
        check(stacked.storedDamage() == 250 && stacked.hits() == 2 && close(stacked.damage(), 300), "直接斩核累计实际伤害和0.1倍率");
        check(stacked.chargeEndTick() == 300, "直接斩核不延长时间");
        check(stacked.addAttack(100000).radius() == 32, "直接斩核高伤害不增加爆炸半径");
        StarlessNova wideNova = StarlessNova.create(nova.start(), nova.end(), 200, 32);
        check(wideNova.radius() == 32, "基础爆炸半径三十二格");
        check(wideNova.addStarAttack(2399,200).radius() == 33 && wideNova.addStarAttack(0,200).radius() == 33,
                "普通斩星每颗只增加一格且与伤害无关");
        check(wideNova.addDetonation(0,3,200).radius() == 35, "普通SA三颗增加三格");
        StarlessNova radiusCap = wideNova;
        for (int i = 0; i < 100; i++) radiusCap = radiusCap.addStarAttack(0,200);
        check(radiusCap.radius() == 64 && radiusCap.addDetonation(20,12,200).radius() == 64,
                "混合斩星半径至多六十四格");
        check(radiusCap.withLanding(new Vec3(2,0,3)).radius() == 64, "锁定落点保留累计半径");
        expectFailure(() -> StarlessNova.create(Vec3.ZERO,Vec3.ZERO,200,31), "拒绝低于三十二格半径");
        StarlessNova completed = uncharged.addStarAttack(20,200).addStarAttack(30,200).addStarAttack(40,200);
        check(completed.baseDamage() == 90 && close(completed.damage(), 117) && close(completed.damageMultiplier(),1.3F), "每颗斩星累计传入的存储伤害并增加0.1倍率");
        check(completed.chargeEndTick() == 360 && completed.impactTick() == 380, "三颗斩星延长三秒并移动坠落时刻");
        check(completed.charging(359.99) && !completed.charging(360) && completed.position(370).equals(new Vec3(0,9,10)), "延长后使用新截止时间与坠落轨迹");
        check(completed.durationSeconds()==8 && completed.remainingSeconds(250)==5.5F, "环总时长和剩余秒数来自服务器截止时间");
        StarlessNova detonated = completed.addDetonation(90,3,200);
        check(detonated.baseMultiplier()==1 && detonated.baseDamage()==360 && close(detonated.damageMultiplier(),1.6F), "普通SA三颗各存入90伤害和0.1倍率，基础始终1倍");
        check(detonated.chargeEndTick()==390 && detonated.impactTick()==410, "普通SA三颗累计延长1.5秒");
        check(detonated.addDetonation(90,0,200).equals(detonated), "普通SA零颗不增加伤害时间或倍率");
        check(detonated.addDetonation(90,1,200).baseMultiplier()==1, "重复普通SA不切换基础倍率");
        check(close(detonated.addAttack(20).damageMultiplier(),1.7F) && close(detonated.addAttack(20).damage(),646), "直接斩核保留普通SA奖励再增加0.1倍率与伤害");
        StarlessNova sevenStars = uncharged;
        for (int i = 0; i < 7; i++) sevenStars = sevenStars.addStarAttack(100 * StarlessStar.STORED_DAMAGE_RATIO,200);
        check(sevenStars.baseDamage() == 350 && close(sevenStars.damageMultiplier(),1.7F)
                && close(sevenStars.damage(),595), "单倍刀伤100时斩七颗存入350，终爆原始伤害595");
        int sevenStarLayers = Math.min(50, 7 * StarlessStar.VOID_STRIKE_STACKS + StarlessNova.VOID_STRIKE_STACKS);
        check(sevenStarLayers == 50 && close(sevenStars.damage() * (1 + sevenStarLayers * 0.1F),3570),
                "七次星辰爆炸叠层保留时，终爆仍以五十层封顶并造成3570伤害");
        check(StarlessNova.VOID_STRIKE_STACKS == 50
                        && close(sevenStars.damage() * (1 + StarlessNova.VOID_STRIKE_STACKS * 0.1F),3570),
                "目标此前没有叠层时，终爆直接叠满五十层并造成3570伤害");
        check(uncharged.addStarAttack(100,200).brightness() > uncharged.brightness(), "普通星辰伤害也使超新星闪耀");
        StarlessNova limited = new StarlessNova(Vec3.ZERO,Vec3.ZERO,200,200+StarlessNova.MAX_REMAINING_TICKS,StarlessNova.MAX_HITS,1.0E6F,1.0E6F,64);
        check(limited.addStarAttack(1,200).chargeEndTick()==limited.chargeEndTick() && limited.addDetonation(1,12,200).hits()==90,
                "同一时刻封顶星核不再增加剩余等待或倍率");
        check(limited.damageMultiplier()==10 && limited.durationSeconds()==10 && limited.impactTick()==420,
                "最终倍率十倍与剩余等待十秒上限");
        StarlessNova repeated = uncharged;
        for (int i=0;i<100;i++) repeated=repeated.addStarAttack(1,200).addDetonation(2,2,200).addAttack(3);
        check(repeated.hits()==90 && repeated.damageMultiplier()==10 && repeated.chargeEndTick()==400,
                "同刻混合多次攻击不会突破倍率和剩余等待上限");
        check(repeated.baseDamage()==500 && repeated.storedDamage()==300 && repeated.damage()==8000,
                "倍率封顶后仍完整存入每刀伤害");
        check(repeated.charging(399.99) && !repeated.charging(400) && repeated.position(420).equals(repeated.end()),
                "停止斩星之后十秒开始坠落并到达落点");
        StarlessNova crossing = new StarlessNova(Vec3.ZERO,Vec3.ZERO,200,390,89,2,3,40).addDetonation(4,12,200);
        check(crossing.hits()==90 && crossing.chargeEndTick()==400 && crossing.baseDamage()==51,
                "普通SA整批跨越上限只截断奖励不丢伤害");
        StarlessNova sustained = uncharged;
        long attackTick = 200;
        boolean waitBounded = true;
        for (int i=0;i<1000;i++,attackTick+=10) {
            sustained = sustained.addStarAttack(1,attackTick).addDetonation(2,2,attackTick);
            waitBounded &= sustained.chargeEndTick()-attackTick<=200;
        }
        check(waitBounded,"千次持续续时剩余等待始终不超过十秒");
        long lastAttack = attackTick-10;
        check(sustained.durationSeconds()>500 && sustained.damageMultiplier()==10 && sustained.baseDamage()==5000,
                "持续斩星可以超过总时长十秒且封顶倍率仍存伤害");
        check(sustained.chargeEndTick()==lastAttack+200 && !sustained.charging(lastAttack+200),
                "长时间连斩后停止只需等待十秒");
        expectFailure(() -> uncharged.addStarAttack(1,300),"停止汇聚后不能重新续时");
        expectFailure(() -> uncharged.addDetonation(1,1,199),"不能使用施放前时间续时");
        expectFailure(() -> completed.addStarAttack(Float.NaN,200), "禁止非有限普通星辰伤害");
        expectFailure(() -> completed.addDetonation(-1,1,200), "禁止负引爆伤害");
        expectFailure(() -> completed.addDetonation(1,13,200), "普通SA颗数越界");
        expectFailure(() -> stacked.addAttack(Float.NaN), "禁止非有限攻击伤害");
        expectFailure(() -> stacked.addAttack(-1), "禁止负攻击伤害");
        expectFailure(() -> new StarlessNova(Vec3.ZERO, Vec3.ZERO, Long.MAX_VALUE, Long.MAX_VALUE, 0, 0, 80, 32), "超新星时间溢出");
        expectFailure(() -> new StarlessNova(Vec3.ZERO, Vec3.ZERO, 200, 299, 0, 0, 80, 32), "无效截止时间");
        check(nova.selected(Vec3.ZERO, new Vec3(0, 12, 10), 250, 24), "指向汇聚核可以叠层");
        check(!nova.selected(Vec3.ZERO, new Vec3(0, 12, 10), 300, 24), "坠落期停止叠层");
        check(completed.selected(Vec3.ZERO,new Vec3(0,12,10),350,24), "延长后仍可直接斩核");
        check(!nova.selected(Vec3.ZERO, new Vec3(0, 0, -1), 250, 24)
                && !nova.selected(Vec3.ZERO, Vec3.ZERO, 250, 24), "蓄力核背向与退化视线");
        check(nova.selected(Vec3.ZERO, new Vec3(0, 12, 10), 250, 8), "蓄力核至少六十四格避免升高后无法斩击");
        StarlessStar forgivingStar = new StarlessStar(new Vec3(0.9,30,10), new Vec3(0.9,0,10),100,120,320,9);
        check(StarlessStar.select(List.of(forgivingStar),1,Vec3.ZERO,new Vec3(0,0,1),120,24)==0,
                "基础星辰小外圈内仍可选择");
        check(StarlessStar.select(List.of(star),1,new Vec3(StarlessStar.SELECT_RADIUS+0.1,0,0),new Vec3(0,0,1),120,24)==-1,
                "未激活小外圈外不使用激活后大范围");
        StarlessStar outsideStar = new StarlessStar(new Vec3(4,30,10),new Vec3(4,0,10),100,120,320,10);
        check(StarlessStar.select(List.of(outsideStar),1,Vec3.ZERO,new Vec3(0,0,1),120,24)==-1,
                "基础星辰过大偏差不能误选");
        StarlessNova elevated = new StarlessNova(new Vec3(0,36.8,0), Vec3.ZERO,200,300,0,0,100,40);
        check(elevated.selected(new Vec3(0,1.62,0), new Vec3(0,1,0),250,24), "三十五格高星核可用默认范围斩击");
        check(elevated.selected(new Vec3(0,1.62,0), new Vec3(0.15,1,0),250,24), "高处星核放宽角度容差");
        check(!elevated.selected(new Vec3(0,1.62,0), new Vec3(0.5,1,0),250,24), "星核偏角过大不能选中");
        check(!elevated.selected(new Vec3(0,1.62,0), new Vec3(0,-1,0),250,24), "高处星核背向不能选中");
        check(!elevated.selected(new Vec3(0,-40,0), new Vec3(0,1,0),250,24), "星核六十四格外限制仍生效");
        check(StarlessNova.VISUAL_RADIUS==64 && elevated.radius()==40, "视觉尺寸和攻击伤害不改变累计半径");
        StarlessMessages.Snapshot charged = new StarlessMessages.Snapshot(dimension, snapshot.owner(),
                snapshot.castId(), snapshot.bladeId(), 4, 3, 24, List.of(star, offset), List.of(1, 0), nova);
        check(charged.activatedMask() == 3 && charged.activationOrder().equals(List.of(1, 0)), "顺序和激活掩码");
        buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StarlessMessages.Snapshot.encode(charged, buffer);
            check(charged.equals(StarlessMessages.Snapshot.decode(buffer)), "蓄力状态协议往返");
            check(buffer.readableBytes() == 0, "蓄力包完整消费");
        } finally { buffer.release(); }
        StarlessMessages.Snapshot capped = new StarlessMessages.Snapshot(dimension, snapshot.owner(),
                snapshot.castId(), snapshot.bladeId(), 5, 0, 24, List.of(), List.of(), limited);
        buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StarlessMessages.Snapshot.encode(capped,buffer);
            check(capped.equals(StarlessMessages.Snapshot.decode(buffer)), "九十单位十倍封顶状态协议往返");
        } finally { buffer.release(); }
        Vec3 cutCenter = new Vec3(10, 4, -3);
        StarlessSlash flatCut = StarlessSlash.fromPose(cutCenter, 0, 0, 0, 0, 5);
        check(flatCut.start().add(flatCut.end()).scale(0.5).distanceToSqr(cutCenter) < 1.0E-10,
                "切痕两端以被斩星辰为中心");
        check(close((float) flatCut.start().distanceTo(flatCut.end()), 10), "切痕长度十格");
        check(flatCut.start().y == cutCenter.y && flatCut.end().y == cutCenter.y, "水平斩切痕保持水平");
        check(Math.abs(flatCut.end().z - cutCenter.z) < 1.0E-5, "水平切痕不歪入瞄准深度轴");
        StarlessSlash pitchedCut = StarlessSlash.fromPose(cutCenter, 0, 45, 90, 0, 5);
        StarlessSlash reversePitch = StarlessSlash.fromPose(cutCenter, 0, -45, 90, 0, 5);
        check(close((float) (pitchedCut.end().y - cutCenter.y), (float) (reversePitch.end().y - cutCenter.y)),
                "正负俯仰保持竖斩的高度方向");
        check(Math.abs(pitchedCut.end().y - cutCenter.y) > 3,
                "竖斩俯仰验证具有真实高度差");
        check(close((float) (pitchedCut.end().z - cutCenter.z), (float) (cutCenter.z - reversePitch.end().z)),
                "正负俯仰使竖斩深度方向镜像");
        StarlessSlash rolledCut = StarlessSlash.fromPose(cutCenter, 0, 0, 90, 0, 5);
        check(Math.abs(rolledCut.end().y - cutCenter.y) > 1, "竖斩生成具有高度差的切痕");
        check(Math.abs(rolledCut.end().x - cutCenter.x) < 1.0E-5
                && Math.abs(rolledCut.end().z - cutCenter.z) < 1.0E-5, "竖斩切痕与世界竖轴一致");
        StarlessSlash oppositeYaw = StarlessSlash.fromPose(cutCenter, 180, 0, 0, 0, 5);
        check(oppositeYaw.end().distanceTo(flatCut.start()) < 1.0E-5, "相反水平朝向反转扫过方向");
        StarlessSlash shiftedSweep = StarlessSlash.fromPose(cutCenter, 0, 0, 0, 90, 5);
        check(shiftedSweep.end().distanceTo(flatCut.end()) > 1, "扫过起始角影响切痕两端");
        StarlessSlash wrappedSweep = StarlessSlash.fromPose(cutCenter, 0, 0, 0, 360, 5);
        check(wrappedSweep.equals(flatCut), "完整一周偏移保持同一切痕");
        expectFailure(() -> StarlessSlash.fromPose(cutCenter, 0, Float.NaN, 0, 0, 5), "禁止非法俯仰");
        expectFailure(() -> StarlessSlash.fromPose(cutCenter, 0, 0, 0, 0, 0), "禁止重合切痕端点");
        CosmicCleaveParticleOptions cutOptions = new CosmicCleaveParticleOptions(flatCut.start(), flatCut.end(),
                StarlessSlash.LIFETIME_TICKS, 0xAD79FF, 9);
        check(cutOptions.lifetime == 120, "cosmic_cleave 存在六秒");
        buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            cutOptions.writeToNetwork(buffer);
            CosmicCleaveParticleOptions decoded = CosmicCleaveParticleOptions.DESERIALIZER.fromNetwork(null, buffer);
            check(decoded.start.equals(cutOptions.start) && decoded.end.equals(cutOptions.end)
                    && decoded.lifetime == 120 && decoded.edgeColor == 0xAD79FF && decoded.seed == 9,
                    "复用粒子协议保留扫过两端和六秒寿命");
            check(buffer.readableBytes() == 0, "切痕粒子协议完整消费");
        } finally { buffer.release(); }
        expectFailure(() -> new StarlessMessages.Snapshot(dimension, snapshot.owner(), snapshot.castId(),
                snapshot.bladeId(), 0, 1, 24, List.of(star), List.of(0,0), null), "禁止重复激活编号");
        StarlessMessages.Snapshot immediate = new StarlessMessages.Snapshot(dimension, snapshot.owner(), snapshot.castId(),
                snapshot.bladeId(), 0, 0, 24, List.of(), List.of(), nova);
        buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StarlessMessages.Snapshot.encode(immediate, buffer);
            check(immediate.equals(StarlessMessages.Snapshot.decode(buffer)), "无节点的即时超新星完整协议往返");
        } finally { buffer.release(); }
        expectFailure(() -> new StarlessNova(Vec3.ZERO, Vec3.ZERO, 1, 101, 91, 1, 80, 32), "协议拒绝超过十倍倍率");
        expectFailure(() -> new StarlessMessages.Burst(dimension, snapshot.castId(), 120, 6,
                List.of(star.end()), List.of(-1)), "非法效果种子");
        System.out.println("StarlessLogicCheck: " + checks + " checks passed");
    }

    private static boolean close(float a, float b) { return Math.abs(a - b) <= Math.max(0.0001F, Math.abs(b) * 0.000001F); }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
    private static void expectFailure(Runnable action, String message) {
        try { action.run(); } catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError(message);
    }
}
