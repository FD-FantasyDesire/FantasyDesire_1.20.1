package tennouboshiuzume.mods.FantasyDesire.diagnostics;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import io.netty.buffer.Unpooled;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;
import mods.flammpfeil.slashblade.ability.SuperSlashArts;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.AttackHelper;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.RainbowBombardmentRenderer;
import tennouboshiuzume.mods.FantasyDesire.data.FantasySlashBladeDefinition;
import tennouboshiuzume.mods.FantasyDesire.network.RainbowBombardmentMessage;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.*;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import static tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.RainbowBombardmentTiming.*;

/** 仅由临时 init.gradle 加入的隐藏 Forge 验收，不进入普通源码集或发布包。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class PureSnowForgeCheck {
    private static final long START = System.currentTimeMillis();
    private static int ticks, checks, protectedHits, manualHits;
    private static volatile String capture;
    private static volatile boolean reloaded;
    private static boolean loaded, finished, passed = true, manual;
    private static ItemStack blade;
    private static Zombie aimed, other, ally, outside, roof, pathEnemy;
    private static Object first, free;
    private static Vec3 sweepFrom, sweepTo, overshoot;
    private static long castStart = -1;
    private static final Set<Integer> ids = new TreeSet<>();
    private static final Set<Long> firstPulses = new TreeSet<>();
    private static final Map<UUID, List<Float>> amounts = new HashMap<>();
    private static final Set<String> types = new HashSet<>();
    private static final Set<Long> receivedTicks = new TreeSet<>();
    private static Object get(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(o);
    }
    private static void set(Object o, String name, Object value) throws Exception {
        Field f = o.getClass().getDeclaredField(name); f.setAccessible(true); f.set(o, value);
    }
    private static Object call(String name, Object... args) throws Exception {
        for (Method m : RainbowBombardment.class.getDeclaredMethods()) if (m.getName().equals(name)) {
            m.setAccessible(true); return m.invoke(null, args);
        }
        throw new NoSuchMethodException(name);
    }
    private static Object session(ServerPlayer p) throws Exception {
        Field f = RainbowBombardment.class.getDeclaredField("SESSIONS"); f.setAccessible(true);
        return ((Map<?, ?>) f.get(null)).get(p.getUUID());
    }
    @SuppressWarnings("unchecked") private static List<Object> beams(Object s) throws Exception { return (List<Object>) get(s, "beams"); }
    private static boolean enabled() { return Boolean.getBoolean("puresnow.hiddenHost"); }
    private static void check(boolean ok, String label) {
        checks++; passed &= ok; System.out.println("[PureSnowCheck] " + (ok ? "PASS " : "FAIL ") + label);
    }
    private static Zombie spawn(ServerPlayer p, double x, double y, double z) {
        Zombie e = EntityType.ZOMBIE.create(p.serverLevel()); e.setPos(x, y, z); e.setNoAi(true); e.setNoGravity(true);
        e.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100000); e.getAttribute(Attributes.ARMOR).setBaseValue(0);
        e.setHealth(100000); e.setPersistenceRequired(); p.serverLevel().addFreshEntity(e); return e;
    }
    private static Object beam(Object s, ServerPlayer p, Vec3 source, Vec3 aim) throws Exception {
        Class<?> type = Class.forName(RainbowBombardment.class.getName() + "$Beam");
        Constructor<?> c = type.getDeclaredConstructors()[0]; c.setAccessible(true);
        long now = p.serverLevel().getGameTime();
        Object b = c.newInstance(0, now, now + BEAM_LIFE, source, aim, null, 17);
        call("update", s, p, b, now); return b;
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void hurt(LivingHurtEvent e) {
        if (!enabled() || !(e.getSource().getEntity() instanceof ServerPlayer)) return;
        String type = e.getSource().typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("");
        if (!Set.of("fantasydesire:wrath", "fantasydesire:lust", "fantasydesire:sloth", "fantasydesire:gluttony",
                "fantasydesire:gloom", "fantasydesire:pride", "fantasydesire:envy").contains(type)) return;
        if (e.getEntity() == ally || e.getEntity() == outside || e.getEntity() == roof) protectedHits++;
        if (manual) {
            manualHits++; types.add(type); amounts.computeIfAbsent(e.getEntity().getUUID(), k -> new ArrayList<>()).add(e.getAmount());
        } else if (e.getEntity() == aimed) receivedTicks.add(e.getEntity().level().getGameTime());
    }
    @SubscribeEvent public static void client(TickEvent.ClientTickEvent e) {
        if (!enabled() || e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (!loaded && mc.getOverlay() == null && mc.screen != null) {
            loaded = true; mc.options.pauseOnLostFocus = false; mc.options.renderDistance().set(5);
            mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.graphicsMode().set(GraphicsStatus.FANCY);
            mc.options.framerateLimit().set(60); mc.getSoundManager().stop();
            mc.setScreen(new TitleScreen()); mc.createWorldOpenFlows().loadLevel(mc.screen, "New World");
        }
        if (System.currentTimeMillis() - START > 240000 && !finished) {
            finished = true; System.out.println("[PureSnowCheck] TIMEOUT"); mc.stop();
        }
    }
    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent e) {
        if (!enabled() || e.phase != TickEvent.Phase.END || capture == null) return;
        String name = capture; capture = null;
        try (var image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            Path dir = Path.of("../puresnow-evidence"); Files.createDirectories(dir); image.writeToFile(dir.resolve(name + ".png"));
        } catch (Exception error) { error.printStackTrace(); }
    }
    private static void collisionChecks(Object s, ServerPlayer p) throws Exception {
        manual = true; amounts.clear(); types.clear(); manualHits = 0;
        // 目标在光束中段，远离落点；抬高的垂直束同时覆盖地面与空中敌人。
        aimed.setPos(0, 181, 8); pathEnemy.setPos(0, 207, 8);
        Object b = beam(s, p, new Vec3(0, 246, 8), aimed.getBoundingBox().getCenter());
        aimed.invulnerableTime = 20; pathEnemy.invulnerableTime = 20;
        float expected = (float) AttackHelper.calculateTotalDamage(p, aimed, DAMAGE_RATIO, false);
        call("impact", s, p, b); call("impact", s, p, b);
        check(amounts.getOrDefault(aimed.getUUID(), List.of()).size() == 14, "同束允许重复七罪，绕过既有免疫帧");
        check(amounts.getOrDefault(pathEnemy.getUUID(), List.of()).size() == 14, "光路中段空中敌人重复命中");
        check(types.size() == 7, "七罪属性完整");
        check(amounts.getOrDefault(aimed.getUUID(), List.of()).stream().allMatch(v -> Math.abs(v - expected) < .0001),
                "每种罪孽使用0.33倍刀伤害输入");
        p.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 0));
        double strengthDamage = AttackHelper.calculateTotalDamage(p, aimed, DAMAGE_RATIO, false);
        p.removeEffect(MobEffects.DAMAGE_BOOST);
        check(strengthDamage > expected, "力量药水提高攻击伤害属性并增幅七罪激光伤害");
        call("impact", s, p, beam(s, p, new Vec3(0, 246, 8), aimed.getBoundingBox().getCenter()));
        check(amounts.getOrDefault(aimed.getUUID(), List.of()).size() == 21, "不同光束可叠加命中同一敌人");
        for (Zombie protectedTarget : List.of(ally, outside, roof))
            call("impact", s, p, beam(s, p, protectedTarget.position().add(0, 64, 0), protectedTarget.getBoundingBox().getCenter()));
        check(protectedHits == 0, "同盟、范围外与屋顶下敌人不受伤");
        check(get(free, "sweepTo") == null, "激光伤害不会触发主动扫射");
        manual = false; pathEnemy.setPos(38, 207, 8);
    }
    private static void networkChecks(RainbowBombardmentMessage m) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            RainbowBombardmentMessage.encode(m, buf);
            check(m.equals(RainbowBombardmentMessage.decode(buf)), "持久光束快照编解码一致");
        } finally { buf.release(); }
        Minecraft.getInstance().execute(() -> {
            try {
                RainbowBombardmentRenderer.accept(m);
                var latestField = RainbowBombardmentRenderer.class.getDeclaredField("LATEST"); latestField.setAccessible(true);
                @SuppressWarnings("unchecked") Map<UUID, RainbowBombardmentMessage> map = (Map<UUID, RainbowBombardmentMessage>) latestField.get(null);
                RainbowBombardmentMessage tomb = new RainbowBombardmentMessage(m.dimension(), m.owner(), m.castId(),
                        m.generation() + 100, m.start(), m.tick(), 100, true, List.of());
                RainbowBombardmentRenderer.accept(tomb);
                RainbowBombardmentRenderer.accept(new RainbowBombardmentMessage(m.dimension(), m.owner(), m.castId(),
                        m.generation() + 100, m.start(), m.tick(), 101, false, m.strikes()));
                check(map.get(m.owner()).cancelled(), "取消墓碑拒绝后到的活动快照");
                map.remove(m.owner());
                RainbowBombardmentRenderer.accept(m);
                var older = new RainbowBombardmentMessage(m.dimension(), m.owner(), m.castId(), m.generation(),
                        m.start(), m.tick(), Math.max(1, m.revision() - 1), false, m.strikes());
                RainbowBombardmentRenderer.accept(older);
                check(map.get(m.owner()).revision() >= m.revision(), "乱序快照不会回退端点");
            } catch (Exception ex) { check(false, "客户端快照检查 " + ex); }
        });
    }
    private static void motionChecks() {
        var fine = new RainbowBeamMotion.Follower(Vec3.ZERO, 0);
        var coarse = new RainbowBeamMotion.Follower(Vec3.ZERO, 0);
        Vec3 goal = new Vec3(24, 0, 0);
        fine.retarget(goal, 0); coarse.retarget(goal, 0);
        for (int i = 1; i <= 24; i++) fine.sample(i / 8D);
        check(fine.sample(3).distanceToSqr(coarse.sample(3)) < 1E-20, "解析扫射平滑与采样帧率无关");
        Vec3 before = fine.sample(3);
        fine.retarget(new Vec3(0, 0, 24), 3);
        check(fine.sample(3).equals(before), "客户端换向位置连续");
        Vec3 a = coarse.sample(3.25), b = coarse.sample(3.5), c = coarse.sample(3.75);
        check(a.distanceToSqr(b) > 1E-6 && b.distanceToSqr(c) > 1E-6, "等待下一快照期间每帧持续移动");
        Vec3 start = Vec3.ZERO, end = new Vec3(20, 0, 8), axis = new Vec3(1, 0, 0);
        Vec3 at = RainbowBeamMotion.sweep(start, end, axis, Vec3.ZERO, 5);
        Vec3 velocity = RainbowBeamMotion.sweepVelocity(start, end, axis, Vec3.ZERO, 5);
        Vec3 redirected = new Vec3(-20, 0, 8);
        check(RainbowBeamMotion.sweep(at, redirected, axis, velocity, 0).distanceToSqr(at) < 1E-20
                && RainbowBeamMotion.sweepVelocity(at, redirected, axis, velocity, 0).distanceToSqr(velocity) < 1E-20,
                "服务端再次扫射保留当前位置和速度");
        check(RainbowBeamMotion.sweep(at, redirected, axis, velocity, SWEEP_TIME * .5).distanceToSqr(redirected) < 1E-20
                && RainbowBeamMotion.sweep(at, redirected, axis, velocity, SWEEP_TIME * 1.5).distanceToSqr(redirected) < 1E-20,
                "接入轨迹后每半圈精确扫过目标中心");
        Vec3 left = RainbowBeamMotion.sweep(at, redirected, axis, velocity, SWEEP_TIME).subtract(redirected);
        Vec3 right = RainbowBeamMotion.sweep(at, redirected, axis, velocity, SWEEP_TIME * 2).subtract(redirected);
        check(Math.abs(left.length() - SWEEP_REACH) < 1E-9 && left.dot(right) < -63.99,
                "往返交替超出目标八格");
        check(Math.abs(RainbowBeamMotion.crossVelocity(axis, 6).normalize()
                .dot(RainbowBeamMotion.crossVelocity(axis, 18).normalize())) < 1E-9,
                "两趟穿心方向形成正交交叉");
        check(Math.abs((animationSeconds(100) - animationSeconds(80)) - (animationSeconds(40) - animationSeconds(20))) < 1E-6,
                "寿命后半段与三秒版保持相同动画速度");
        check(shaderSeconds(60, BEAM_LIFE) < 3.8 && animationSeconds(60) > 3.8
                && shaderSeconds(BEAM_LIFE, BEAM_LIFE) == 6.4F,
                "五秒束的运动时钟与存续包络解耦");
    }
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void server(TickEvent.ServerTickEvent e) {
        if (!enabled() || finished || e.phase != TickEvent.Phase.END) return;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getPlayerList().getPlayers().isEmpty()) return;
        ServerPlayer p = server.getPlayerList().getPlayers().get(0); ticks++;
        try {
            if (ticks == 1) {
                var level = p.serverLevel(); level.setDayTime(18000); level.setWeatherParameters(6000, 0, false, false);
                for (LivingEntity old : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(128))) if (old != p) old.discard();
                for (int x = -40; x <= 40; x++) for (int z = -40; z <= 40; z++) {
                    level.setBlock(new BlockPos(x, 180, z), Blocks.STONE.defaultBlockState(), 2);
                    for (int y = 181; y <= 250; y++) level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
                p.connection.teleport(0, 181, 0, 0, 0); p.setOnGround(true);
                blade = level.registryAccess().registryOrThrow(FantasySlashBladeDefinition.REGISTRY_KEY)
                        .get(FantasyDesire.prefix("pure_snow")).getBlade();
                p.setItemSlot(EquipmentSlot.MAINHAND, blade);
                var state = CapabilityUtils.getBladeState(blade); state.setKillCount(1000); state.setDamage(0);
                state.setComboSeq(ComboStateRegistry.NONE.getId());
                aimed = spawn(p, 0, 181, 8); other = spawn(p, 14, 181, 4); ally = spawn(p, -12, 181, 4);
                outside = spawn(p, 36, 181, 0); roof = spawn(p, -8, 181, 14); pathEnemy = spawn(p, 38, 207, 8);
                var team = server.getScoreboard().getPlayerTeam("puresnow_check");
                if (team == null) team = server.getScoreboard().addPlayerTeam("puresnow_check");
                server.getScoreboard().addPlayerToTeam(p.getScoreboardName(), team);
                server.getScoreboard().addPlayerToTeam(ally.getScoreboardName(), team);
                for (int x = -11; x <= -5; x++) for (int z = 11; z <= 17; z++)
                    level.setBlock(new BlockPos(x, 185, z), Blocks.STONE.defaultBlockState(), 2);
            }
            for (Zombie target : List.of(aimed, other, ally, outside, roof, pathEnemy)) {
                if (target.isAlive()) { target.setHealth(100000); target.setDeltaMovement(Vec3.ZERO); }
            }
            if (ticks == 10) { p.setGameMode(GameType.SURVIVAL); p.setOnGround(true); SuperSlashArts.releaseSSA(p); }
            Object s = session(p);
            if (ticks == 16) {
                check(s != null, "真实超SA入口建立会话"); check(CapabilityUtils.getBladeState(blade).getDamage() > 0, "沿用半耐久消耗");
                if (s == null) throw new IllegalStateException("未进入超 SA");
                castStart = (long) get(s, "start"); p.setGameMode(GameType.CREATIVE);
                first = beams(s).get(0);
                check(aimed.getUUID().equals(get(first, "locked")), "第一束优先玩家视线敌人");
                check((long) get(first, "end") - (long) get(first, "born") == BEAM_LIFE, "单束持续五秒");
                check(((Vec3) get(first, "source")).y - ((Vec3) get(first, "aim")).y == 64, "发射端抬高到64格");
                Vec3 source = (Vec3) get(first, "source"), aim = (Vec3) get(first, "aim");
                check(Math.abs(source.x - aim.x) <= SOURCE_HORIZONTAL_OFFSET
                        && Math.abs(source.z - aim.z) <= SOURCE_HORIZONTAL_OFFSET, "发射端水平偏移扩大到各12格以内");
                motionChecks();
            }
            if (s != null && castStart >= 0 && (long) get(s, "start") == castStart) {
                long now = p.serverLevel().getGameTime(), age = now - castStart;
                check(beams(s).size() <= MAX_BEAMS, "并发光束上限 age=" + age);
                for (Object b : beams(s)) {
                    int id = (int) get(b, "id");
                    if (ids.add(id)) check((long) get(b, "born") - castStart == id * SPAWN_INTERVAL, "独立错峰出生 id=" + id);
                }
                if (first != null && (long) get(first, "lastDamage") >= 0) firstPulses.add((long) get(first, "lastDamage") - castStart);
                if (age == 20) {
                    free = beams(s).stream().filter(b -> { try { return get(b, "locked") == null; } catch (Exception ex) { return false; } }).findFirst().orElseThrow();
                    collisionChecks(s, p);
                    aimed.setPos(4, 181, 8); call("update", s, p, first, now);
                    check(((Vec3) get(first, "aim")).distanceToSqr(aimed.getBoundingBox().getCenter()) < .001, "锁定光束持续跟随移动实体");
                    p.serverLevel().setBlock(new BlockPos(2, 182, 4), Blocks.STONE.defaultBlockState(), 2);
                    call("update", s, p, first, now);
                    check(aimed.getUUID().equals(get(first, "locked")), "离开玩家视线不会解除锁定");
                    sweepFrom = (Vec3) get(free, "aim"); sweepTo = other.getBoundingBox().getCenter();
                    MinecraftForge.EVENT_BUS.post(new AttackEntityEvent(p, other));
                    check(sweepTo.equals(get(free, "sweepTo")), "主动左键实体驱动无目标光束");
                    check(aimed.getUUID().equals(get(first, "locked")), "主动攻击不抢占已有锁定");
                    check(((Vec3) get(free, "aim")).equals(sweepFrom), "扫射开始时端点不会瞬移");
                    MinecraftForge.EVENT_BUS.post(new SlashBladeEvent.HitEvent(blade, CapabilityUtils.getBladeState(blade), aimed, p));
                    check(sweepTo.equals(get(free, "sweepTo")), "同刻范围命中不会覆盖明确点击方向");
                    p.serverLevel().setBlock(new BlockPos(2, 182, 4), Blocks.AIR.defaultBlockState(), 2);
                    networkChecks((RainbowBombardmentMessage) get(s, "latest"));
                }
                if (age == 26) {
                    Vec3 aim = (Vec3) get(free, "aim");
                    check(aim.distanceToSqr(sweepTo) < .001, "第一趟中段精确扫过目标中心");
                    long started = (long) get(free, "sweepStart");
                    MinecraftForge.EVENT_BUS.post(new AttackEntityEvent(p, other));
                    check((long) get(free, "sweepStart") == started, "连续攻击同一位置不会重启扫射缓动");
                }
                if (age == 32) {
                    overshoot = ((Vec3) get(free, "aim")).subtract(sweepTo);
                    check(Math.abs(overshoot.length() - SWEEP_REACH) < .001, "第一趟扫过目标后继续超出八格");
                    capture = "first-person";
                }
                if (age == 38) check(((Vec3) get(free, "aim")).distanceToSqr(sweepTo) < .001,
                        "无需再次攻击自动扫回目标中心");
                if (age == 40) {
                    aimed.setPos(36, 181, 8); call("update", s, p, first, now);
                    check(get(first, "locked") == null, "目标离开玩家32格解除锁定");
                    aimed.setPos(4, 181, 8); call("update", s, p, first, now);
                    check(get(first, "locked") == null, "失效后不会自动重新锁定");
                    set(first, "locked", other.getUUID()); other.discard(); call("update", s, p, first, now);
                    check(get(first, "locked") == null, "目标死亡或移除后解除锁定");
                    other = spawn(p, 14, 181, 4);
                }
                if (age == 65) {
                    Minecraft.getInstance().execute(() -> {
                        Minecraft mc = Minecraft.getInstance(); mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                        mc.options.graphicsMode().set(GraphicsStatus.FABULOUS);
                        mc.levelRenderer.allChanged();
                        mc.reloadResourcePacks().thenRun(() -> reloaded = true);
                    });
                }
                if (age == 44) {
                    Vec3 back = ((Vec3) get(free, "aim")).subtract(sweepTo);
                    check(Math.abs(back.length() - SWEEP_REACH) < .001 && back.dot(overshoot) < -63.99,
                            "回程再次超出目标八格并到达相反侧");
                    MinecraftForge.EVENT_BUS.post(new SlashBladeEvent.HitEvent(blade, CapabilityUtils.getBladeState(blade), aimed, p));
                    check(aimed.getBoundingBox().getCenter().equals(get(free, "sweepTo")), "刀命中可平滑更换交叉扫射中心");
                }
                if (age == 115) capture = "fabulous-reloaded";
                if (age == 95) {
                    Set<Long> expected = new TreeSet<>(); for (long pulse = HIT_DELAY; pulse <= BEAM_LIFE - FADE - 1; pulse += DAMAGE_INTERVAL) expected.add(pulse);
                    check(firstPulses.equals(expected) && expected.size() == 9, "五秒同束九次真实伤害严格十刻间隔");
                }
                if (age == 100) {
                    check(beams(s).size() == MAX_BEAMS && MAX_BEAMS == 10, "五秒寿命覆盖十束并发");
                }
                if (age == 150) check(FDShaderHandler.isRainbowBombardmentShaderLoaded(), "真实Forge三个正式shader已加载");
            }
            if (castStart >= 0 && p.serverLevel().getGameTime() == castStart + 201) {
                check(session(p) == null, "十秒到期清理全部光束");
                check(ids.size() == 19 && ids.contains(18), "十秒内共19束错峰激光");
                check(receivedTicks.size() > 5, "存续期间真实重复受伤");
                check(protectedHits == 0, "全程同盟、范围和屋顶保护");
                check(reloaded, "真实资源重载完成");
                RainbowBombardment.begin(p); Object previous = session(p); RainbowBombardment.begin(p);
                check(previous != session(p), "重复施放替换旧会话"); p.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
            if (castStart >= 0 && p.serverLevel().getGameTime() == castStart + 203) {
                check(session(p) == null, "换刀取消会话"); capture = "expired";
            }
            if (castStart >= 0 && p.serverLevel().getGameTime() == castStart + 210) {
                finished = true;
                System.out.println("[PureSnowCheck] RESULT " + (passed ? "PASS" : "FAIL") + " checks=" + checks
                        + " beams=" + ids.size() + " firstPulses=" + firstPulses + " hitTicks=" + receivedTicks.size());
                Minecraft.getInstance().execute(() -> Minecraft.getInstance().stop());
            }
        } catch (Throwable error) {
            finished = true; error.printStackTrace(); System.out.println("[PureSnowCheck] RESULT FAIL exception");
            Minecraft.getInstance().execute(() -> Minecraft.getInstance().stop());
        }
    }
}
