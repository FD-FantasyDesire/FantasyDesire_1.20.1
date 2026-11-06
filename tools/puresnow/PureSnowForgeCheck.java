package tennouboshiuzume.mods.FantasyDesire.diagnostics;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import io.netty.buffer.Unpooled;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;
import mods.flammpfeil.slashblade.ability.SuperSlashArts;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.AttackHelper;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.PureSnowPrismRenderer;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.data.FantasySlashBladeDefinition;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityFDRainbowPhantomSword;
import tennouboshiuzume.mods.FantasyDesire.init.FDPotionEffects;
import tennouboshiuzume.mods.FantasyDesire.network.PureSnowPrismMessage;
import tennouboshiuzume.mods.FantasyDesire.slasharts.RainbowStar;
import tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.*;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;
import static tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.puresnow.PureSnowPrismLogic.*;

/** 临时 init.gradle 接入的隐藏真实世界验收，不进入发行包。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class PureSnowForgeCheck {
    private static final long START = System.currentTimeMillis();
    private static int ticks, checks, manualHits, protectedHits;
    private static boolean loaded, finished, passed = true, manual;
    private static volatile String capture;
    private static volatile boolean reloaded;
    private static ItemStack blade;
    private static Zombie first, second, ally, outside, blocked;
    private static final List<Zombie> extra = new ArrayList<>();
    private static final Set<String> types = new HashSet<>();
    private static final Set<UUID> manualTargets = new HashSet<>();
    private static final List<Float> amounts = new ArrayList<>();
    private static final Map<Long, Integer> pulses = new TreeMap<>();
    private static final Set<UUID> coverage = new HashSet<>();
    private static List<EntityFDRainbowPhantomSword> lastBatch = List.of();
    private static Set<UUID> lastCandidates = Set.of();
    private static long naturalStart = -1;
    private static Object originalSession;

    private static boolean enabled() { return Boolean.getBoolean("puresnow.hiddenHost"); }
    private static Object get(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(object);
    }
    private static Object call(String name, Object... args) throws Exception {
        for (Method method : PureSnowPrism.class.getDeclaredMethods()) if (method.getName().equals(name)) {
            method.setAccessible(true); return method.invoke(null, args);
        }
        throw new NoSuchMethodException(name);
    }
    private static Object session(ServerPlayer owner) throws Exception {
        Field field = PureSnowPrism.class.getDeclaredField("SESSIONS"); field.setAccessible(true);
        return ((Map<?, ?>) field.get(null)).get(owner.getUUID());
    }
    private static UUID[] targets(Object session) throws Exception { return (UUID[]) get(session, "targets"); }
    private static void check(boolean ok, String label) {
        checks++; passed &= ok; System.out.println("[PrismCheck] " + (ok ? "PASS " : "FAIL ") + label);
    }
    private static void prismGeometryChecks(ServerPlayer owner) throws Exception {
        Vec3 center = orbitCenter(owner.getBoundingBox());
        UUID cast = UUID.fromString("13f027a1-f55b-48fa-9ec1-fb77d8203d61");
        double age = 2.75;
        Vec3[] positions = new Vec3[PRISM_COUNT];
        for (int slot = 0; slot < PRISM_COUNT; slot++)
            positions[slot] = source(center, cast, slot, age);
        check(Arrays.stream(positions).allMatch(point -> Math.abs(point.distanceTo(center) - PRISM_ORBIT_RADIUS) < 1E-9),
                "七棱镜均在头顶上方5格球心的半径3格球面");
        check(Math.abs(center.y - owner.getBoundingBox().maxY - 5) < 1E-9 && PRISM_SCALE > 1,
                "轨道中心取碰撞箱头顶加5格，晶体统一放大");
        check(Arrays.stream(positions).map(point -> point.y).distinct().count() == PRISM_COUNT, "七棱镜独立分布在不同球面高度");
        boolean radius = true, continuous = true, changesHeight = true, repeats = true, translated = true;
        boolean constantSpeed = true, circular = true;
        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            double low = 2, high = -2;
            Vec3 a = source(center, cast, slot, 0), b = source(center, cast, slot, 2), c = source(center, cast, slot, 4);
            Vec3 planeNormal = b.subtract(a).cross(c.subtract(a)).normalize();
            double planeDistance = planeNormal.dot(a.subtract(center));
            double circleRadius = Math.sqrt(PRISM_ORBIT_RADIUS * PRISM_ORBIT_RADIUS - planeDistance * planeDistance);
            Vec3 circleCenter = center.add(planeNormal.scale(planeDistance));
            Vec3 previous = null;
            for (int frame = 0; frame <= DURATION * 6; frame++) {
                double seconds = frame / 120.0;
                Vec3 point = source(center, cast, slot, seconds), offset = point.subtract(center);
                radius &= Math.abs(offset.length() - PRISM_ORBIT_RADIUS) < 1E-9;
                if (previous != null) {
                    double step = point.distanceTo(previous);
                    continuous &= step < .04;
                    constantSpeed &= Math.abs(step * 120 - PRISM_ORBIT_SPEED) < .00001;
                }
                circular &= Math.abs(planeNormal.dot(offset) - planeDistance) < 1E-9
                        && Math.abs(point.distanceTo(circleCenter) - circleRadius) < 1E-9;
                low = Math.min(low, offset.y); high = Math.max(high, offset.y); previous = point;
                repeats &= point.equals(source(center, cast, slot, seconds));
                Vec3 shift = new Vec3(3, -.45, -2);
                translated &= source(center.add(shift), cast, slot, seconds).subtract(point).distanceTo(shift) < 1E-10;
            }
            changesHeight &= high - low > .1;
        }
        check(radius && continuous, "120FPS按共享DURATION全生命周期球面半径固定且逐帧运动连续");
        check(changesHeight, "七条固定倾斜圆轨道均有高度变化");
        check(constantSpeed, "七枚棱镜全生命周期线速度恒定为每秒0.9格");
        check(circular, "七条轨迹始终位于各自固定平面和固定半径圆上");
        check(repeats && translated, "相同施放时间跨端确定且球心移动不改变相对轨迹");
        check(source(center, cast, 0, age).distanceTo(source(center, new UUID(4, 5), 0, age)) > .01,
                "不同施放随机取向与偏移不同但不在飞行中漂移");
        float originalYaw = owner.getYRot(); owner.setYRot(originalYaw + 130);
        check(source(orbitCenter(owner.getBoundingBox()), cast, 0, age).equals(positions[0]), "转头不带动球面棱镜瞬移");
        owner.setYRot(originalYaw);
        var frames = new ArrayList<Map<String, Object>>();
        for (int frame = 0; frame <= 120; frame++) {
            double seconds = frame / 12.0; var uniforms = new LinkedHashMap<String, Object>();
            for (int slot = 0; slot < PRISM_COUNT; slot++) {
                Vec3 point = source(new Vec3(0, 6.8, 0), cast, slot, seconds);
                Vec3 normal = orbitNormal(cast, slot, seconds);
                uniforms.put("Source" + slot, new double[]{point.x, point.y, point.z});
                uniforms.put("Normal" + slot, new double[]{normal.x, normal.y, normal.z});
            }
            frames.add(Map.of("time", seconds, "uniforms", uniforms));
        }
        Files.writeString(Path.of("../prism-circle-motion.json"), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(frames));
        Vec3 destination = center.add(0, 0, 8), meeting = convergence(center, destination);
        check(meeting != null && Math.abs(meeting.distanceTo(center) - CONVERGENCE_DISTANCE) < 1E-9
                && meeting.subtract(center).normalize().dot(destination.subtract(center).normalize()) > .999999,
                "远距离聚焦统一汇聚在距头顶球心5格的目标方向");
        check(convergence(center, center.add(0, 0, 5)) == null
                && convergence(center, center.add(0, 0, 4)) == null,
                "五格以内的近距目标不建立公共合束段");
        Vec3 nearbyMerge = convergence(center, center.add(0, 0, 5.01));
        check(nearbyMerge != null && Math.abs(nearbyMerge.distanceTo(center) - 5) < 1E-9,
                "五格外目标的合束交点不会进入五格半径");
    }
    private static Zombie spawn(ServerPlayer owner, double x, double y, double z) {
        Zombie entity = EntityType.ZOMBIE.create(owner.serverLevel());
        entity.setPos(x, y, z); entity.setNoAi(true); entity.setNoGravity(true);
        entity.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100000);
        entity.getAttribute(Attributes.ARMOR).setBaseValue(0); entity.setHealth(entity.getMaxHealth());
        entity.setPersistenceRequired(); owner.serverLevel().addFreshEntity(entity); return entity;
    }
    private static void aim(ServerPlayer owner, LivingEntity target) {
        CapabilityUtils.getBladeState(blade).setTargetEntityId(target);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void hurt(LivingHurtEvent event) {
        if (!enabled() || !(event.getSource().getEntity() instanceof ServerPlayer)) return;
        String type = event.getSource().typeHolder().unwrapKey().map(key -> key.location().getPath()).orElse("");
        if (!Set.of("wrath", "lust", "sloth", "gluttony", "gloom", "pride", "envy").contains(type)) return;
        if (event.getEntity() == ally || event.getEntity() == outside || event.getEntity() == blocked) protectedHits++;
        if (manual) { manualHits++; amounts.add(event.getAmount()); types.add(type); manualTargets.add(event.getEntity().getUUID()); }
        else if (naturalStart >= 0) pulses.merge(event.getEntity().level().getGameTime() - naturalStart, 1, Integer::sum);
    }
    @SubscribeEvent public static void client(TickEvent.ClientTickEvent event) {
        if (!enabled() || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (!loaded && mc.getOverlay() == null && mc.screen != null) {
            loaded = true; mc.options.pauseOnLostFocus = false; mc.options.renderDistance().set(5);
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK); mc.options.graphicsMode().set(GraphicsStatus.FANCY);
            mc.options.framerateLimit().set(60); mc.getSoundManager().stop();
            mc.setScreen(new TitleScreen()); mc.createWorldOpenFlows().loadLevel(mc.screen, "New World");
        }
        if (!finished && System.currentTimeMillis() - START > 240000) {
            finished = true; System.out.println("[PrismCheck] RESULT FAIL timeout"); mc.stop();
        }
    }
    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent event) {
        if (!enabled() || event.phase != TickEvent.Phase.END || capture == null) return;
        String name = capture; capture = null;
        try (var picture = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            Path directory = Path.of("../prism-evidence"); Files.createDirectories(directory);
            picture.writeToFile(directory.resolve(name + ".png"));
            if (name.startsWith("focus-")) {
                Field field = PureSnowPrismRenderer.class.getDeclaredField("rainbowGeometry"); field.setAccessible(true);
                var geometry = (com.mojang.blaze3d.pipeline.RenderTarget) field.get(null);
                var main = Minecraft.getInstance().getMainRenderTarget();
                check(geometry != null && geometry.width == main.width / 2 && geometry.height == main.height / 2,
                        "真实虹彩气旋生成独立半分辨率几何附件");
                if (geometry != null) {
                    int oldTexture = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
                    com.mojang.blaze3d.systems.RenderSystem.bindTexture(geometry.getColorTextureId());
                    int format = org.lwjgl.opengl.GL11.glGetTexLevelParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0,
                            org.lwjgl.opengl.GL11.GL_TEXTURE_INTERNAL_FORMAT);
                    com.mojang.blaze3d.systems.RenderSystem.bindTexture(oldTexture);
                    check(format == org.lwjgl.opengl.GL30.GL_RGBA16F, "真实气旋附件为RGBA16F，亮度不在累加时截断");
                }
                Field sceneField = PureSnowPrismRenderer.class.getDeclaredField("sceneCopy"); sceneField.setAccessible(true);
                var scene = (com.mojang.blaze3d.pipeline.RenderTarget) sceneField.get(null);
                Field depthField = PureSnowPrismRenderer.class.getDeclaredField("depthCopy"); depthField.setAccessible(true);
                var depth = (com.mojang.blaze3d.pipeline.RenderTarget) depthField.get(null);
                check(scene != null && scene.width == main.width && scene.height == main.height,
                        "世界版虹彩照明使用当前窗口尺寸的场景颜色快照");
                check(scene != null && depth != null && scene.frameBufferId != main.frameBufferId
                        && scene.getColorTextureId() != main.getColorTextureId()
                        && scene.getColorTextureId() != depth.getColorTextureId(),
                        "场景采样附件独立于正在写入的主颜色与深度快照");
                var shader = tennouboshiuzume.mods.FantasyDesire.client.FDShaderHandler.getPureSnowPrismShader();
                check(shader.getUniform("Intensity").getFloatBuffer().get(0) == 1F
                        && shader.getUniform("EffectScale").getFloatBuffer().get(0) == 1F
                        && shader.getUniform("RaySteps").getIntBuffer().get(0) == 80
                        && Math.abs(shader.getUniform("AnimationTime").getFloatBuffer().get(0)
                        - shader.getUniform("SkillAge").getFloatBuffer().get(0) - 1.48F) < 1E-4,
                        "完整虹彩使用原型亮度、尺寸、步数与命中动画相位");
            }
        } catch (Exception error) { error.printStackTrace(); }
    }
    private static List<EntityFDRainbowPhantomSword> star(ServerPlayer owner, boolean sneaking) {
        Set<UUID> old = new HashSet<>();
        for (var sword : owner.serverLevel().getEntitiesOfClass(EntityFDRainbowPhantomSword.class,
                owner.getBoundingBox().inflate(90))) old.add(sword.getUUID());
        owner.setShiftKeyDown(sneaking); RainbowStar.RainbowStar(owner, blade); owner.setShiftKeyDown(false);
        return owner.serverLevel().getEntitiesOfClass(EntityFDRainbowPhantomSword.class,
                owner.getBoundingBox().inflate(90), sword -> !old.contains(sword.getUUID()));
    }
    private static void discard(List<EntityFDRainbowPhantomSword> batch) { batch.forEach(Entity::discard); }
    private static void batchChecks(ServerPlayer owner, Object session) throws Exception {
        var snapshot = PureSnowPrism.snapshotForStar(owner);
        var batch = star(owner, false);
        check(batch.size() == 21 && batch.stream().allMatch(EntityFDRainbowPhantomSword::isPrismTracking), "分光生成整批21把追踪剑");
        Map<UUID, Integer> counts = new HashMap<>();
        for (var sword : batch) counts.merge(sword.getTargetEntity().getUUID(), 1, Integer::sum);
        for (UUID candidate : snapshot.candidates()) {
            long slots = snapshot.slots().stream().filter(candidate::equals).count();
            check(counts.getOrDefault(candidate, 0) == slots * 3, "每槽精确三把剑 " + candidate);
        }
        double damage = FDConfig.RAINBOW_STAR.swordDamageBase()
                + CapabilityUtils.getBladeState(blade).getBaseAttackModifier() * FDConfig.RAINBOW_STAR.swordDamageAttackRatio();
        check(batch.stream().allMatch(sword -> Math.abs(sword.getDamage() - damage) < 1E-6), "每剑原伤害公式保持");
        check(batch.stream().map(EntityFDRainbowPhantomSword::getDelayTicks).distinct().count() == 21
                && batch.stream().mapToInt(EntityFDRainbowPhantomSword::getDelayTicks).min().orElse(0) == 5
                && batch.stream().mapToInt(EntityFDRainbowPhantomSword::getDelayTicks).max().orElse(0) == 25, "错峰发射仍为5至25刻");
        check(owner.hasEffect(FDPotionEffects.RAINBOW_SEVEN_EDGE.get()), "虹羽七刃剑照常授予");
        var sword = batch.get(0); UUID assigned = sword.getTargetEntity().getUUID();
        LivingEntity target = sword.getTargetEntity(); Vec3 original = target.position();
        sword.tick();
        Vec3 standbyGoal = target.getBoundingBox().getCenter().subtract(sword.position()).normalize();
        Vec3 standbyDirection = Vec3.directionFromRotation(-sword.getXRot(), -sword.getYRot()).normalize();
        check(standbyDirection.dot(standbyGoal) > .995, "联动幻影剑首个待命 tick 朝向其锁定目标");
        target.setPos(40, 184, 0); sword.getFlightBehavior().steer(sword);
        check(sword.getTargetEntity() != null && !sword.getTargetEntity().getUUID().equals(assigned)
                && snapshot.candidates().contains(sword.getTargetEntity().getUUID()), "待发射目标越界只改派本批候选");
        target.setPos(original); sword.setDeltaMovement(1, 0, 0);
        Vec3 before = sword.getDeltaMovement(), goal = sword.getTargetEntity().getBoundingBox().getCenter().subtract(sword.position()).normalize();
        Vec3 after = sword.getFlightBehavior().steer(sword);
        check(after != null && before.normalize().dot(after.normalize()) >= Math.cos(Math.toRadians(36)) - 1E-6
                && after.normalize().dot(goal) > before.normalize().dot(goal), "飞行有限转向并朝移动实体修正");
        CompoundTag saved = new CompoundTag(); sword.addAdditionalSaveData(saved);
        var restored = new EntityFDRainbowPhantomSword(
                tennouboshiuzume.mods.FantasyDesire.init.FDEntitys.FDRainbowPhantomSword.get(), owner.level());
        restored.readAdditionalSaveData(saved);
        check(restored.isPrismTracking() && restored.getFlightBehavior().save().hasUUID("Batch")
                && restored.getFlightBehavior().save().hasUUID("Cast"), "追踪批次与会话标识可存档恢复");
        first.setPos(40, 184, 0); second.setPos(42, 184, 0);
        Vec3 velocity = sword.getDeltaMovement(); Vec3 result = sword.getFlightBehavior().steer(sword);
        check(result == null && sword.getTargetEntity() == null && sword.getDeltaMovement().equals(velocity), "本批全失效保持最后方向");
        first.setPos(0, 184, 8); second.setPos(10, 184, 6);
        check(sword.getFlightBehavior().steer(sword) == null, "全失效后不因目标重新入场复活制导");
        discard(batch);
        aim(owner, first); call("updateTargets", session, owner, true);
        var focused = star(owner, true);
        check(focused.size() == 21 && focused.stream().allMatch(s -> s.isPrismTracking() && s.getTargetEntity() == first), "潜行聚焦仍整批21剑追同一主目标");
        aim(owner, second); PureSnowPrism.begin(owner);
        check(focused.stream().allMatch(s -> s.getFlightBehavior().steer(s) != null && s.getTargetEntity() == first), "转火及重施放不改变已接受批次");
        call("cancel", owner.getUUID());
        check(focused.stream().allMatch(s -> s.getFlightBehavior().steer(s) != null && s.getTargetEntity() == first), "超SA取消不清除既有追踪批次");
        discard(focused);
        var scatter = star(owner, false); var crouched = star(owner, true);
        check(scatter.size() == 21 && crouched.size() == 21
                && scatter.stream().noneMatch(EntityFDRainbowPhantomSword::isPrismTracking)
                && crouched.stream().noneMatch(EntityFDRainbowPhantomSword::isPrismTracking), "超SA未激活时保留非潜行和潜行散射");
        check(crouched.stream().allMatch(s -> s.getStandbyYawPitch()[1] > 75), "潜行散射保留垂直落雨");
        aim(owner, null); PureSnowPrism.begin(owner);
        check(scatter.stream().noneMatch(EntityFDRainbowPhantomSword::isPrismTracking), "先前散射不会因后开超SA追溯转换");
        discard(scatter); discard(crouched);
    }
    /** 找到仅挡住某条入射段、不挡玩家观察两个目标的空气格；返回时保留石块供调用者检查。 */
    private static BlockPos placePrismOnlyBlock(ServerPlayer owner, Object session) throws Exception {
        Vec3 target = first.getBoundingBox().getCenter();
        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            List<?> path = (List<?>) call("rays", session, owner, slot, target);
            Vec3 start = (Vec3) get(path.get(0), "start"), end = (Vec3) get(path.get(0), "end");
            for (int step = 0; step < 8; step++) {
                BlockPos point = BlockPos.containing(start.lerp(end, step * .1));
                if (!owner.level().getBlockState(point).isAir()) continue;
                owner.level().setBlock(point, Blocks.STONE.defaultBlockState(), 2);
                List<?> blockedPath = (List<?>) call("rays", session, owner, slot, target);
                boolean onlyPrism = owner.hasLineOfSight(first) && owner.hasLineOfSight(second)
                        && ((Vec3) get(blockedPath.get(0), "end")).distanceToSqr(end) > 1E-6;
                if (onlyPrism) return point;
                owner.level().setBlock(point, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        throw new IllegalStateException("未找到仅遮挡棱镜的测试位置");
    }

    private static void lockReferenceChecks(ServerPlayer owner, Object session) throws Exception {
        UUID[] original = targets(session).clone();
        BlockPos prismBlock = placePrismOnlyBlock(owner, session);
        call("updateTargets", session, owner, true);
        check(Arrays.equals(original, targets(session)), "棱镜局部遮挡不改变玩家可见敌人的七槽分配");
        var batch = PureSnowPrism.snapshotForStar(owner);
        check(batch != null && batch.candidates().containsAll(Set.of(first.getUUID(), second.getUUID())),
                "普通SA继承玩家锁定，不因某枚棱镜光路受阻丢失目标");
        owner.level().setBlock(prismBlock, Blocks.AIR.defaultBlockState(), 2);
        call("updateTargets", session, owner, true);
        boolean inverse = false;
        for (int z = 1; z <= 4 && !inverse; z++) {
            BlockPos eyeBlock = BlockPos.containing(owner.getEyePosition().add(0, 0, z));
            if (!owner.level().getBlockState(eyeBlock).isAir()) continue;
            owner.level().setBlock(eyeBlock, Blocks.STONE.defaultBlockState(), 2);
            boolean prismCanSee = false;
            for (int slot = 0; slot < PRISM_COUNT; slot++) {
                List<?> path = (List<?>) call("rays", session, owner, slot, first.getBoundingBox().getCenter());
                Vec3 end = (Vec3) get(path.get(path.size() - 1), "end");
                prismCanSee |= first.getBoundingBox().inflate(.05).contains(end);
            }
            if (!owner.hasLineOfSight(first) && prismCanSee) {
                call("updateTargets", session, owner, true);
                inverse = Arrays.stream(targets(session)).noneMatch(first.getUUID()::equals);
            }
            owner.level().setBlock(eyeBlock, Blocks.AIR.defaultBlockState(), 2);
        }
        check(inverse, "玩家被挡但棱镜可见时仍不锁定敌人");
        first.setPos(31.8, 184, 0); call("updateTargets", session, owner, true);
        check(Arrays.stream(targets(session)).anyMatch(first.getUUID()::equals), "目标距玩家31.8格时可进入七槽");
        first.setPos(32.1, 184, 0); call("updateTargets", session, owner, true);
        check(Arrays.stream(targets(session)).noneMatch(first.getUUID()::equals), "目标距玩家32.1格时不因棱镜更近而获得锁定");
        first.setPos(0, 184, 8); call("updateTargets", session, owner, true);
    }

    private static void smartCombineChecks(ServerPlayer owner, Object session) throws Exception {
        second.setPos(42, 184, 0); aim(owner, null);
        for (int enemies = 1; enemies <= 7; enemies++) {
            List<Zombie> others = new ArrayList<>();
            for (int i = 1; i < enemies; i++) others.add(spawn(owner, -12 + i * 3, 184, -9));
            call("updateTargets", session, owner, true); call("publish", session, owner);
            var message = (PureSnowPrismMessage) get(session, "latest");
            check(message.focusTarget() == null, "自动合束不伪造手动锁定 enemies=" + enemies);
            for (var prism : message.prisms()) {
                long count = message.prisms().stream().filter(p -> p.target().equals(prism.target())).count();
                check((count > 1) == (prism.convergence() != null), "自动共目标才生成公共段 enemies=" + enemies + " slot=" + prism.slot());
            }
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                PureSnowPrismMessage.encode(message, buffer);
                check(message.equals(PureSnowPrismMessage.decode(buffer)), "自动多组汇聚点编解码一致 enemies=" + enemies);
            } finally { buffer.release(); }
            int slot = 0;
            LivingEntity assigned = (LivingEntity) owner.serverLevel().getEntity(targets(session)[slot]);
            List<?> path = (List<?>) call("rays", session, owner, slot, assigned.getBoundingBox().getCenter());
            Object last = path.get(path.size() - 1);
            Vec3 point = ((Vec3) get(last, "start")).lerp((Vec3) get(last, "end"), .55);
            Zombie bystander = spawn(owner, point.x, point.y - .9, point.z);
            manual = true; manualHits = 0; manualTargets.clear(); amounts.clear();
            call("impact", session, owner, slot);
            check(manualTargets.contains(bystander.getUUID()) == (enemies == 1),
                    "只有七色虹彩公共段才横扫未锁定敌人 enemies=" + enemies);
            float ratio = enemies == 1 ? RAINBOW_DAMAGE_RATIO : DAMAGE_RATIO;
            float expected = (float) AttackHelper.calculateTotalDamage(owner, assigned, ratio, false);
            check(!amounts.isEmpty() && amounts.stream().allMatch(value -> Math.abs(value - expected) < .0001),
                    "单色混色0.66倍与七色1倍按实际公共段区分 enemies=" + enemies);
            bystander.discard();
            if (enemies == 1) {
                Object entry = path.get(0);
                Vec3 entryPoint = ((Vec3) get(entry, "start")).lerp((Vec3) get(entry, "end"), .35);
                Zombie entryBystander = spawn(owner, entryPoint.x, entryPoint.y - .9, entryPoint.z);
                manualTargets.clear(); call("impact", session, owner, slot);
                check(!manualTargets.contains(entryBystander.getUUID()), "虹彩合束前的单色入射段不横扫沿途敌人");
                entryBystander.discard();
            }
            manual = false; others.forEach(Entity::discard);
        }
        second.setPos(10, 184, 6); call("updateTargets", session, owner, true);
    }

    private static void directChecks(ServerPlayer owner) throws Exception {
        prismGeometryChecks(owner);
        Object session = session(owner);
        check(get(session, "focus") == null, "只有视线敌人不触发手动聚焦");
        Map<UUID, Integer> counts = new HashMap<>();
        for (UUID target : targets(session)) if (target != null) counts.merge(target, 1, Integer::sum);
        check(counts.size() == 2 && new HashSet<>(counts.values()).equals(Set.of(3, 4)), "两个敌人均衡分配四槽与三槽");
        check(!counts.containsKey(ally.getUUID()) && !counts.containsKey(outside.getUUID()) && !counts.containsKey(blocked.getUUID()), "自动选敌排除同盟范围外与方块阻挡");
        smartCombineChecks(owner, session);
        lockReferenceChecks(owner, session);
        aim(owner, first); call("updateTargets", session, owner, true);
        check(Arrays.stream(targets(session)).allMatch(first.getUUID()::equals), "明确拔刀锁定使七槽共同聚焦");
        Vec3 playerCenter = orbitCenter(owner.getBoundingBox()), targetCenter = first.getBoundingBox().getCenter();
        Vec3 expectedMeeting = convergence(playerCenter, targetCenter);
        boolean sharedPath = true;
        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            List<?> path = (List<?>) call("rays", session, owner, slot, targetCenter);
            if (path.size() != 2 || !get(path.get(0), "end").equals(expectedMeeting)
                    || !get(path.get(1), "start").equals(expectedMeeting)) sharedPath = false;
        }
        check(sharedPath, "聚焦七路彩光汇于共同位置后接出共用虹彩路径");
        call("publish", session, owner);
        var focusedMessage = (PureSnowPrismMessage) get(session, "latest");
        check(focusedMessage.convergence().equals(expectedMeeting)
                && focusedMessage.prisms().stream().allMatch(p -> p.entryEnd().equals(expectedMeeting)),
                "聚焦快照显式同步汇聚点和七条入射段");
        networkChecks(focusedMessage);
        nearConvergenceChecks(owner, session);
        BlockPos partialWall = placePrismOnlyBlock(owner, session);
        call("updateTargets", session, owner, true); call("publish", session, owner);
        var partialMessage = (PureSnowPrismMessage) get(session, "latest");
        long joined = partialMessage.prisms().stream().filter(p -> p.entryEnd().distanceToSqr(partialMessage.convergence()) < 1E-6).count();
        check(joined > 0 && joined < 7, "部分棱镜被挡只截断对应入射段其余仍汇流");
        manual = true; amounts.clear(); manualTargets.clear(); manualHits = 0;
        for (int slot = 0; slot < 7; slot++) call("impact", session, owner, slot);
        float partialExpected = (float) AttackHelper.calculateTotalDamage(owner, first, DAMAGE_RATIO, false);
        check(amounts.size() == joined && amounts.stream().allMatch(value -> Math.abs(value - partialExpected) < .0001),
                "缺失通道时剩余合束退回每种0.66倍而非虹彩增幅");
        manual = false;
        owner.level().setBlock(partialWall, Blocks.AIR.defaultBlockState(), 2); call("updateTargets", session, owner, true);
        var savedBlocks = new LinkedHashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        double sphereAge = (owner.level().getGameTime() - (long) get(session, "start")) / 20.0;
        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            BlockPos point = BlockPos.containing(source(orbitCenter(owner.getBoundingBox()), (UUID) get(session, "castId"), slot, sphereAge));
            savedBlocks.putIfAbsent(point, owner.level().getBlockState(point));
            owner.level().setBlock(point, Blocks.STONE.defaultBlockState(), 2);
        }
        call("updateTargets", session, owner, true); call("publish", session, owner);
        boolean buriedStopped = true;
        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            List<?> path = (List<?>) call("rays", session, owner, slot, targetCenter);
            buriedStopped &= ((Vec3) get(path.get(0), "end")).distanceToSqr(targetCenter) > 1E-6
                    && path.size() == 1;
        }
        check(buriedStopped,
                "球面发射端埋入实体方块时光路受阻不穿出地形");
        savedBlocks.forEach((point, state) -> owner.level().setBlock(point, state, 2));
        call("updateTargets", session, owner, true);
        manual = true; manualHits = 0; amounts.clear(); types.clear(); manualTargets.clear(); first.invulnerableTime = 20;
        first.setDeltaMovement(.1, .2, .3); Vec3 velocity = first.getDeltaMovement();
        float expected = (float) AttackHelper.calculateTotalDamage(owner, first, RAINBOW_DAMAGE_RATIO, false);
        for (int slot = 0; slot < 7; slot++) call("impact", session, owner, slot);
        check(manualHits == 7 && types.size() == 7, "聚焦每节拍恰好七次且七罪各一次");
        check(amounts.stream().allMatch(value -> Math.abs(value - expected) < .0001), "完整虹彩公共段七种伤害各按1倍输入结算");
        check(first.getDeltaMovement().equals(velocity), "伤害保留原目标速度");
        owner.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 100, 0));
        amounts.clear(); call("impact", session, owner, 0);
        check(amounts.size() == 1 && amounts.get(0) > expected, "力量药水实时增幅当前攻击属性伤害"); owner.removeEffect(MobEffects.DAMAGE_BOOST);
        first.setPos(-12, 184, -8); aim(owner, blocked); call("updateTargets", session, owner, true);
        UUID[] occludedTargets = targets(session);
        for (int slot = 0; slot < 7; slot++) call("impact", session, owner, slot);
        check(blocked.getHealth() == blocked.getMaxHealth() && get(session, "focus") == null
                && Arrays.stream(occludedTargets).noneMatch(blocked.getUUID()::equals),
                "手动锁定同样以玩家视线为准，墙后目标不进入七槽或聚焦");
        aim(owner, ally); call("updateTargets", session, owner, true);
        check(get(session, "focus") == null, "同盟手动锁定不能绕过资格过滤");
        first.setPos(0, 184, 8); manualHits = 0; manualTargets.clear();
        List<Zombie> pathTargets = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            // 木桩沿实际白色公共段排列，避免用旧版从天空斜射的坐标验证新光路。
            Vec3 joint = convergence(orbitCenter(owner.getBoundingBox()), first.getBoundingBox().getCenter());
            Vec3 point = joint.lerp(first.getBoundingBox().getCenter(), .15 + i * .035);
            pathTargets.add(spawn(owner, point.x, point.y - first.getBbHeight() * .5, point.z));
        }
        aim(owner, first); call("updateTargets", session, owner, true); call("impact", session, owner, 0);
        check(manualHits == MAX_HITS_PER_PRISM && manualTargets.size() == MAX_HITS_PER_PRISM,
                "实际有限光路重复命中并遵守每束16个敌人的节拍上限 hits=" + manualHits);
        pathTargets.forEach(Entity::discard);
        manual = false; aim(owner, null); call("updateTargets", session, owner, true);
        batchChecks(owner, session);
        first.setPos(40, 184, 0); second.setPos(42, 184, 0);
        PureSnowPrism.begin(owner); Object empty = session(owner);
        check(Arrays.stream(targets(empty)).allMatch(Objects::isNull) && PureSnowPrism.snapshotForStar(owner) == null, "空场保持七棱镜但不提供追踪快照");
        var emptyBatch = star(owner, true);
        check(emptyBatch.size() == 21 && emptyBatch.stream().noneMatch(EntityFDRainbowPhantomSword::isPrismTracking), "超SA空场普通SA沿用潜行散射"); discard(emptyBatch);
        first.setPos(0, 184, 8); second.setPos(10, 184, 6);
        call("updateTargets", empty, owner, true);
        check(session(owner) == empty && PureSnowPrism.snapshotForStar(owner) != null, "空场重新入敌不重启会话");
        networkChecks((PureSnowPrismMessage) get(empty, "latest"));
    }
    private static void nearConvergenceChecks(ServerPlayer owner, Object session) throws Exception {
        Vec3 oldPosition = first.position(), center = orbitCenter(owner.getBoundingBox());
        first.setPos(center.x, center.y - first.getBbHeight() * .5, center.z + 4);
        aim(owner, first); call("updateTargets", session, owner, true); call("publish", session, owner);
        var message = (PureSnowPrismMessage) get(session, "latest");
        check(first.getBoundingBox().getCenter().distanceTo(center) < CONVERGENCE_DISTANCE
                && message.focusTarget().equals(first.getUUID()) && message.convergence() == null
                && message.prisms().stream().allMatch(prism -> prism.convergence() == null),
                "球心五格内仍允许锁定，但不生成近距离公共交点");
        boolean directPaths = true;
        for (int slot = 0; slot < PRISM_COUNT; slot++) {
            List<?> path = (List<?>) call("rays", session, owner, slot, first.getBoundingBox().getCenter());
            directPaths &= path.size() == 1
                    && ((Vec3) get(path.get(0), "end")).distanceToSqr(first.getBoundingBox().getCenter()) < 1E-6;
        }
        check(directPaths, "近距七色各自直射目标而不反向折返");
        networkChecks(message);
        List<?> ray = (List<?>) call("rays", session, owner, 0, first.getBoundingBox().getCenter());
        Object segment = ray.get(0);
        Vec3 bystanderPoint = ((Vec3) get(segment, "start")).lerp((Vec3) get(segment, "end"), .5);
        Zombie bystander = spawn(owner, bystanderPoint.x, bystanderPoint.y - .9, bystanderPoint.z);
        manual = true; amounts.clear(); manualTargets.clear(); manualHits = 0;
        for (int slot = 0; slot < PRISM_COUNT; slot++) call("impact", session, owner, slot);
        float expected = (float) AttackHelper.calculateTotalDamage(owner, first, DAMAGE_RATIO, false);
        check(amounts.size() == PRISM_COUNT && amounts.stream().allMatch(value -> Math.abs(value - expected) < .0001)
                && !manualTargets.contains(bystander.getUUID()),
                "近距未合束时各通道保持0.66倍且不会沿途横扫");
        manual = false; bystander.discard();
        first.setPos(oldPosition.x, oldPosition.y, oldPosition.z);
        aim(owner, first); call("updateTargets", session, owner, true);
    }
    private static void networkChecks(PureSnowPrismMessage message) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try { PureSnowPrismMessage.encode(message, buffer);
            check(message.equals(PureSnowPrismMessage.decode(buffer)), "七槽网络快照编解码一致");
        } finally { buffer.release(); }
        try {
            new PureSnowPrismMessage(message.dimension(), message.owner(), message.castId(), message.generation(),
                    message.start(), message.tick(), 1, false, message.ownerPosition(), 0, null, null, List.of());
            check(false, "拒绝缺失槽位");
        } catch (IllegalArgumentException expected) { check(true, "拒绝缺失槽位"); }
        Minecraft.getInstance().execute(() -> {
            try {
                PureSnowPrismRenderer.accept(message);
                Field field = PureSnowPrismRenderer.class.getDeclaredField("LATEST"); field.setAccessible(true);
                @SuppressWarnings("unchecked") Map<UUID, Object> map = (Map<UUID, Object>) field.get(null);
                var tombstone = new PureSnowPrismMessage(message.dimension(), message.owner(), message.castId(),
                        message.generation(), message.start(), message.tick(), message.revision() + 10, true,
                        message.ownerPosition(), message.ownerYaw(), null, null, List.of());
                PureSnowPrismRenderer.accept(tombstone); PureSnowPrismRenderer.accept(message);
                check(((PureSnowPrismMessage) get(map.get(message.owner()), "message")).cancelled(), "取消墓碑拒绝旧活动包复活");
                map.remove(message.owner()); PureSnowPrismRenderer.accept(message);
                PureSnowPrismRenderer.accept(message);
                check(((PureSnowPrismMessage) get(map.get(message.owner()), "message")).revision() == message.revision(), "重复快照不会回退播放状态");
            } catch (Exception error) { check(false, "客户端协议检查 " + error); }
        });
    }
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void server(TickEvent.ServerTickEvent event) {
        if (!enabled() || finished || event.phase != TickEvent.Phase.END) return;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getPlayerList().getPlayers().isEmpty()) return;
        ServerPlayer owner = server.getPlayerList().getPlayers().get(0); ticks++;
        try {
            if (ticks == 1) {
                var level = owner.serverLevel(); level.setDayTime(18000); level.setWeatherParameters(6000, 0, false, false);
                for (LivingEntity old : level.getEntitiesOfClass(LivingEntity.class, owner.getBoundingBox().inflate(128))) if (old != owner) old.discard();
                for (int x = -40; x <= 40; x++) for (int z = -40; z <= 40; z++) {
                    level.setBlock(new BlockPos(x, 180, z), Blocks.STONE.defaultBlockState(), 2);
                    for (int y = 181; y <= 215; y++) level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
                owner.connection.teleport(0, 184, 0, 0, 0); owner.setNoGravity(true); owner.setOnGround(true);
                server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
                blade = level.registryAccess().registryOrThrow(FantasySlashBladeDefinition.REGISTRY_KEY)
                        .get(FantasyDesire.prefix("pure_snow")).getBlade(); owner.setItemSlot(EquipmentSlot.MAINHAND, blade);
                var state = CapabilityUtils.getBladeState(blade); state.setKillCount(1000); state.setDamage(0);
                state.setComboSeq(ComboStateRegistry.NONE.getId()); state.setTargetEntityId(-1);
                first = spawn(owner, 0, 184, 8); second = spawn(owner, 10, 184, 6);
                ally = spawn(owner, -8, 184, 4); outside = spawn(owner, 36, 184, 0); blocked = spawn(owner, 0, 184, 18);
                var team = server.getScoreboard().getPlayerTeam("prism_check");
                if (team == null) team = server.getScoreboard().addPlayerTeam("prism_check");
                server.getScoreboard().addPlayerToTeam(owner.getScoreboardName(), team);
                server.getScoreboard().addPlayerToTeam(ally.getScoreboardName(), team);
                for (int x = -3; x <= 3; x++) for (int y = 181; y <= 187; y++) level.setBlock(new BlockPos(x, y, 14), Blocks.STONE.defaultBlockState(), 2);
            }
            for (Zombie target : List.of(first, second, ally, outside, blocked)) if (target.isAlive()) {
                target.setHealth(target.getMaxHealth()); target.setDeltaMovement(Vec3.ZERO); target.setSecondsOnFire(0);
            }
            for (Zombie target : extra) if (target.isAlive()) target.setHealth(target.getMaxHealth());
            if (ticks == 10) { owner.setGameMode(GameType.SURVIVAL); owner.setNoGravity(true); owner.setOnGround(true); SuperSlashArts.releaseSSA(owner); }
            if (ticks == 16) {
                check(session(owner) != null, "真实超SA输入入口建立七曜会话");
                check(CapabilityUtils.getBladeState(blade).getDamage() > 0, "沿用半耐久消耗");
                owner.setGameMode(GameType.CREATIVE); directChecks(owner);
            }
            if (ticks == 24) {
                aim(owner, null); PureSnowPrism.begin(owner); originalSession = session(owner);
                naturalStart = (long) get(originalSession, "start"); pulses.clear();
                for (int i = 0; i < 8; i++) extra.add(spawn(owner, -14 + i * 4, 184, -12));
            }
            if (naturalStart < 0) return;
            long age = owner.serverLevel().getGameTime() - naturalStart; Object current = session(owner);
            if (current != null && age < DURATION) {
                check(targets(current).length == 7, "会话始终固定七槽 age=" + age);
                for (UUID id : targets(current)) if (id != null) coverage.add(id);
            }
            if (age == 18) capture = "split-third-person";
            if (age == 20) {
                int before = pulses.values().stream().mapToInt(Integer::intValue).sum();
                aim(owner, first); call("updateTargets", current, owner, true);
                check(current == originalSession && (long) get(current, "start") == naturalStart
                        && pulses.values().stream().mapToInt(Integer::intValue).sum() == before, "切换聚焦不重置时间或补打伤害");
            }
            if (age == 28) capture = "focus-third-person";
            if (age == 35) {
                first.setPos(4, 184, 8); call("updateTargets", current, owner, false);
                check(Arrays.stream((Vec3[]) get(current, "endpoints")).allMatch(p -> p.distanceToSqr(first.getBoundingBox().getCenter()) < .001), "七路实时跟随主目标移动");
            }
            if (age == 45) { aim(owner, null); call("updateTargets", current, owner, true); }
            if (age == 60) {
                check(Arrays.stream(targets(current)).filter(Objects::nonNull).distinct().count() == 7, "多于七敌时优先七个不同目标");
                Minecraft.getInstance().execute(() -> Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON));
            }
            if (age == 65) capture = "split-first-person";
            if (age == 85) Minecraft.getInstance().execute(() -> {
                Minecraft mc = Minecraft.getInstance(); mc.options.graphicsMode().set(GraphicsStatus.FABULOUS);
                mc.levelRenderer.allChanged(); mc.reloadResourcePacks().thenRun(() -> reloaded = true);
            });
            if (age == 120) capture = "fabulous-reloaded";
            if (age == 125) { aim(owner, first); call("updateTargets", current, owner, true); }
            if (age == 133) capture = "focus-fabulous-reloaded";
            if (age == 140) { aim(owner, null); call("updateTargets", current, owner, true); }
            if (age == 150) {
                check(FDShaderHandler.isPureSnowPrismShaderLoaded(), "真实Forge七曜棱镜材质加载完成");
                check(FDShaderHandler.isRainbowFilamentsShaderLoaded(), "真实Forge原虹彩气旋材质在资源重载后正常加载");
            }
            if (age == DURATION - DAMAGE_INTERVAL) {
                var snapshot = PureSnowPrism.snapshotForStar(owner); lastCandidates = new HashSet<>(snapshot.candidates());
                lastBatch = star(owner, false);
            }
            if (age == DURATION + 1) {
                check(current == null, "按共享DURATION到期清理且无终幕会话");
                Set<Long> expected = new TreeSet<>(); for (long tick = 10; tick < DURATION; tick += DAMAGE_INTERVAL) expected.add(tick);
                check(pulses.keySet().equals(expected), "所有真实伤害节拍严格处于开始与共享DURATION之间");
                check(pulses.values().stream().allMatch(value -> value >= 7 && value <= 7 * MAX_HITS_PER_PRISM),
                        "分光聚焦每槽只结算自身罪孽并受单束穿透上限保护");
                Set<UUID> expectedCandidates = new HashSet<>(Set.of(first.getUUID(), second.getUUID()));
                extra.forEach(entity -> expectedCandidates.add(entity.getUUID()));
                check(coverage.containsAll(expectedCandidates), "定期轮换覆盖全部十个预设有效候选");
                check(protectedHits == 0, "全程同盟范围外和墙后目标零伤害");
                check(lastBatch.stream().anyMatch(s -> !s.isRemoved() && !s.getFired()), "到期后既有批次仍有正常待发射剑");
                check(lastBatch.stream().filter(s -> !s.isRemoved()).allMatch(s -> s.isPrismTracking()
                        && (s.getTargetEntity() == null || lastCandidates.contains(s.getTargetEntity().getUUID()))), "到期后批次保持原快照目标");
                discard(lastBatch);
                PureSnowPrism.begin(owner); Object previous = session(owner); PureSnowPrism.begin(owner);
                check(previous != session(owner), "重施放替换旧会话"); owner.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
            if (age == DURATION + 3) {
                check(session(owner) == null, "换刀取消会话"); owner.setItemSlot(EquipmentSlot.MAINHAND, blade);
                PureSnowPrism.begin(owner); CapabilityUtils.getBladeState(blade).setBroken(true);
            }
            if (age == DURATION + 5) {
                check(session(owner) == null, "刀折断取消会话"); CapabilityUtils.getBladeState(blade).setBroken(false);
                PureSnowPrism.begin(owner); owner.setGameMode(GameType.SPECTATOR);
            }
            if (age == DURATION + 7) {
                check(session(owner) == null, "旁观模式取消会话"); owner.setGameMode(GameType.CREATIVE); capture = "expired";
            }
            if (age == DURATION + 15) {
                check(reloaded, "真实资源重载完成"); finished = true;
        System.out.println("[PrismCheck] RESULT " + (passed ? "PASS" : "FAIL") + " checks=" + checks + " pulses=" + pulses + " coverage=" + coverage.size());
                Minecraft.getInstance().execute(() -> Minecraft.getInstance().stop());
            }
        } catch (Throwable error) {
            finished = true; error.printStackTrace(); System.out.println("[PrismCheck] RESULT FAIL exception");
            Minecraft.getInstance().execute(() -> Minecraft.getInstance().stop());
        }
    }
}
