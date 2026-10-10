package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight;

import mods.flammpfeil.slashblade.SlashBladeConfig;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import tennouboshiuzume.mods.FantasyDesire.entity.EntityEnderSlashEffect;
import tennouboshiuzume.mods.FantasyDesire.init.FDEntitys;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessNova;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessSlash;
import tennouboshiuzume.mods.FantasyDesire.slasharts.EchoingVoid;
import mods.flammpfeil.slashblade.capability.inputstate.InputStateCapabilityProvider;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import mods.flammpfeil.slashblade.util.AttackHelper;
import mods.flammpfeil.slashblade.util.AttackManager;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.config.FDConfig;
import tennouboshiuzume.mods.FantasyDesire.damagesource.FDDamageSource;
import tennouboshiuzume.mods.FantasyDesire.init.FDCombo;
import tennouboshiuzume.mods.FantasyDesire.items.fantasyslashblade.ItemFantasySlashBlade;
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.network.StarlessMessages;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessStar;
import tennouboshiuzume.mods.FantasyDesire.slasharts.StarlessDamageLedger;
import tennouboshiuzume.mods.FantasyDesire.utils.FDTargetSelector;
import tennouboshiuzume.mods.FantasyDesire.utils.ParticleUtils;
import tennouboshiuzume.mods.FantasyDesire.particle.AstraStarParticleOptions;

import java.util.*;

//哎哟卧槽怎么写个SA这么麻烦
/** 临时星阵只存在于服务端内存，不持久化、不加载远处区块、不创建可被普通武器攻击的生命实体。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class StarlessConstellation {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final ResourceLocation NORMAL_SA = FantasyDesire.prefix("echoing_void");
    private static final ThreadLocal<Boolean> AUTOMATIC_COMBO = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<SlashCapture> SLASH_CAPTURE = new ThreadLocal<>();

    private StarlessConstellation() {
    }

    /** 捕获动作实际加入世界的刀光，避免依赖尚未建好的实体空间索引或实体 tick 顺序。 */
    public static void withSlashCapture(LivingEntity entity, ComboState combo, boolean click, Runnable action) {
        if (click)
            StarlessModelController.onAcceptedCombo(entity, ComboState.getRegistryKey(combo));
        if (!(entity instanceof ServerPlayer owner) || !SESSIONS.containsKey(owner.getUUID())) {
            action.run();
            return;
        }
        SlashCapture previous = SLASH_CAPTURE.get();
        SlashCapture capture = new SlashCapture(owner, new ArrayList<>(), new ArrayList<>());
        SLASH_CAPTURE.set(capture);
        try {
            if (click)
                onAcceptedCombo(owner, combo, capture.slashes());
            action.run();
            onComboTick(owner, combo, capture.slashes());
        } finally {
            if (previous == null)
                SLASH_CAPTURE.remove();
            else
                SLASH_CAPTURE.set(previous);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSlashSpawn(EntityJoinLevelEvent event) {
        SlashCapture capture = SLASH_CAPTURE.get();
        if (capture != null && !event.getLevel().isClientSide() && event.getEntity() instanceof EntitySlashEffect slash
                && slash.getShooter() == capture.owner()
                && !(slash instanceof EntityEnderSlashEffect ender && ender.isStarlessDirected())) {
            double ratio = slash.getDamage();
            // 回响转换器已经结算近身伤害并清零原斩光；星核仍需记录转换前的攻击系数。
            if (ratio == 0) {
                for (int i = capture.converted().size() - 1; i >= 0; i--) {
                    ConvertedSlash converted = capture.converted().get(i);
                    if (Float.compare(converted.roll(), slash.getRotationRoll()) == 0
                            && converted.critical() == slash.getIsCritical()) {
                        ratio = converted.ratio();
                        capture.converted().remove(i);
                        break;
                    }
                }
            }
            capture.slashes().add(new CapturedSlash(slash, ratio));
        }
    }

    /** 仅供服务端伤害转换器在清零斩光前记录；不修改原斩光，也不接受客户端伤害数值。 */
    public static void captureConvertedSlash(LivingEntity owner, float roll, boolean critical, double ratio) {
        SlashCapture capture = SLASH_CAPTURE.get();
        if (capture != null && capture.owner() == owner && Float.isFinite(roll)
                && Double.isFinite(ratio) && ratio > 0)
            capture.converted().add(new ConvertedSlash(roll, critical, ratio));
    }

    private record CapturedSlash(EntitySlashEffect entity, double ratio) {
    }

    private record ConvertedSlash(float roll, boolean critical, double ratio) {
    }

    private record SlashCapture(ServerPlayer owner, List<CapturedSlash> slashes, List<ConvertedSlash> converted) {
    }

    public static <T> T withAutomaticComboResolution(java.util.function.Supplier<T> operation) {
        boolean previous = AUTOMATIC_COMBO.get();
        AUTOMATIC_COMBO.set(true);
        try {
            return operation.get();
        } finally {
            if (previous)
                AUTOMATIC_COMBO.set(true);
            else
                AUTOMATIC_COMBO.remove();
        }
    }

    public static boolean isBlade(ItemStack blade) {
        return blade.getItem() instanceof ItemFantasySlashBlade
                && blade.getCapability(ItemSlashBlade.BLADESTATE)
                        .map(state -> "item.fantasydesire.starless_night".equals(state.getTranslationKey())
                                && NORMAL_SA.equals(state.getSlashArtsKey()) && !state.isBroken() && !state.isSealed())
                        .orElse(false);
    }

    public static void cast(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer owner) || !owner.isAlive() || !isBlade(owner.getMainHandItem()))
            return;
        clear(owner.getUUID());
        ServerLevel level = owner.serverLevel();
        ItemStack blade = owner.getMainHandItem();
        if (!blade.getOrCreateTag().hasUUID(StarlessStar.BLADE_ID_TAG))
            blade.getTag().putUUID(StarlessStar.BLADE_ID_TAG, UUID.randomUUID());
        long tick = level.getGameTime();
        var config = FDConfig.ECHOING_VOID_SA;
        List<StarlessStar> stars = new ArrayList<>();
        double base = (owner.getAttributeValue(Attributes.ATTACK_DAMAGE) + AttackHelper.getSweepingBonus(owner)
                + AttackHelper.getRankBonus(owner) + EnchantmentHelper.getDamageBonus(blade, MobType.UNDEFINED))
                * AttackManager.getSlashBladeDamageScale(owner) * SlashBladeConfig.SLASHBLADE_DAMAGE_MULTIPLIER.get();
        if (!Double.isFinite(base) || base < 0)
            base = 0;
        Session session = new Session(owner, blade.getTag().getUUID(StarlessStar.BLADE_ID_TAG), stars,
                (float) Math.min(1.0E6, base * config.supernovaDamageRatio.get()),
                config.supernovaRadius.get().floatValue(), config.starSelectRange.get().floatValue(),
                config.supernovaHitsPerTarget.get(),
                config.finalNovaRadius.get().floatValue());
        SESSIONS.put(owner.getUUID(), session);
        beginNova(session, owner, tick);
        for (int i = 0; i < config.starCount.get(); i++)
            spawnStar(session, owner, tick + i * 2L);
        broadcast(session, snapshot(session));
        level.playSound(null, owner.blockPosition(), SoundEvents.TRIDENT_THUNDER, SoundSource.PLAYERS, 0.7F, 1.6F);
    }

    /** 固定槽位复用，避免持续斩星使消息和客户端节点无限增长。每次重新选附近敌人。 */
    private static boolean spawnStar(Session session, ServerPlayer owner, long birth) {
        int slot = -1;
        for (int i = 0; i < session.stars.size(); i++)
            if ((session.activeMask & (1 << i)) == 0
                    && i != (session.pendingSlash == null ? -1 : session.pendingStar)) {
                slot = i;
                break;
            }
        if (slot < 0 && session.stars.size() >= FDConfig.ECHOING_VOID_SA.starCount.get()) {
            long oldest = Long.MAX_VALUE;
            for (int i = 0; i < session.stars.size(); i++) {
                StarlessStar star = session.stars.get(i);
                // 满槽时循环替换已展示至少三秒的待斩节点，持续掉落而非等待十秒寿命结束。
                if (session.activationOrder.contains(i)
                        || session.pendingSlash != null && !session.pendingNovaAttack && session.pendingStar == i
                        || birth - star.birthTick() < 60)
                    continue;
                if (star.birthTick() < oldest) {
                    oldest = star.birthTick();
                    slot = i;
                }
            }
            if (slot < 0)
                return false;
        }
        List<LivingEntity> nearby = FDTargetSelector.getNearbyLivingEntities(owner, owner.position(),
                session.selectRange, false, null).stream().filter(target -> canAttackEnemy(owner, target))
                .sorted(Comparator.comparingDouble(target -> target.distanceToSqr(owner))).toList();
        Vec3 end = null;
        for (int attempt = 0; attempt < 8; attempt++) {
            double angle = session.level.random.nextDouble() * Math.PI * 2;
            Vec3 candidate;
            if (!nearby.isEmpty()) {
                LivingEntity enemy = nearby.get((session.spawnSerial + attempt) % nearby.size());
                double offset = 1.5 + session.level.random.nextDouble() * 2.5;
                candidate = enemy.position().add(Math.cos(angle) * offset, 0, Math.sin(angle) * offset);
            } else {
                // 无敌人也保留附近可斩节点，玩家可继续维持技能。
                double radius = 6 + session.level.random.nextDouble() * 8;
                candidate = owner.position().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
            }
            Vec3 landing = findLanding(owner, candidate);
            if (landing == null
                    || landing.distanceToSqr(owner.getEyePosition()) > session.selectRange * session.selectRange)
                continue;
            boolean overlap = false;
            for (int i = 0; i < session.stars.size(); i++)
                if ((session.activeMask & (1 << i)) != 0 && session.stars.get(i).end().distanceToSqr(landing) < 4)
                    overlap = true;
            if (!overlap) {
                end = landing;
                break;
            }
        }
        if (end == null)
            return false;
        double startY = Math.min(session.level.getMaxBuildHeight() - 1,
                end.y + 24 + session.level.random.nextDouble() * 8);
        if (startY <= end.y + 1)
            return false;
        StarlessStar star = new StarlessStar(new Vec3(end.x, startY, end.z), end, birth, birth + 20,
                birth + 20 + FDConfig.ECHOING_VOID_SA.starLifetime.get(), session.level.random.nextInt(10000));
        if (slot < 0) {
            slot = session.stars.size();
            session.stars.add(star);
        } else
            session.stars.set(slot, star);
        session.activationOrder.remove(Integer.valueOf(slot));
        session.activationTicks[slot] = 0;
        session.activeMask |= 1 << slot;
        session.spawnSerial++;
        return true;
    }

    private static Vec3 findLanding(ServerPlayer owner, Vec3 candidate) {
        ServerLevel level = owner.serverLevel();
        BlockPos block = BlockPos.containing(candidate);
        if (!level.hasChunkAt(block) || !level.getWorldBorder().isWithinBounds(block))
            return null;
        double low = Math.max(level.getMinBuildHeight() + 1, candidate.y - 8);
        double high = Math.min(level.getMaxBuildHeight() - 2, candidate.y + 6);
        var hit = level.clip(new ClipContext(new Vec3(candidate.x, high, candidate.z),
                new Vec3(candidate.x, low, candidate.z), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, owner));
        Vec3 end = hit.getType() == HitResult.Type.BLOCK
                ? hit.getLocation().add(0, 1 + level.random.nextDouble(), 0)
                : new Vec3(candidate.x, Math.max(low, Math.min(high, candidate.y + 1.5)), candidate.z);
        // 洞穴低顶时用施放高度附近的虚空节点，不跟随最高地表。
        if (end.y > candidate.y + 4 || !level.noCollision(new AABB(end, end).inflate(0.35)))
            end = new Vec3(candidate.x, Math.max(low, Math.min(high, candidate.y + 1.5)), candidate.z);
        return StarlessStar.valid(end) ? end : null;
    }

    /** 在成功提交的连段动作之后调用，取消的动作与自动阶段不消费星辰。 */
    private static void onAcceptedCombo(LivingEntity entity, ComboState combo, List<CapturedSlash> slashes) {
        if (!(entity instanceof ServerPlayer owner))
            return;
        Session session = usable(owner);
        if (session == null)
            return;
        ResourceLocation id = ComboState.getRegistryKey(combo);
        if (NORMAL_SA.equals(id) && !AUTOMATIC_COMBO.get()) {
            session.normalSaPending = true;
            session.pendingSlash = null;
            return;
        }
        if (id == null || id.equals(FDCombo.STARLESS_CONSTELLATION.getId())
                || id.getPath().startsWith("echoing_void") || id.getPath().equals("none"))
            return;
        boolean deliberateSlash = owner.getCapability(InputStateCapabilityProvider.INPUT_STATE)
                .map(input -> input.getCommands().contains(InputCommand.L_CLICK)
                        || input.getCommands().contains(InputCommand.R_CLICK))
                .orElse(false);
        long now = owner.serverLevel().getGameTime();
        if (AUTOMATIC_COMBO.get() || !deliberateSlash)
            return;
        if (now - session.lastSlash < 4)
            return;
        session.normalSaPending = false;
        session.pendingSlash = null;
        int selected = select(owner, session);
        if (selected >= 0) {
            session.modelActive = true;
            StarlessModelController.beginConstellation(owner);
            session.lastSlash = now;
            session.pendingSlash = id;
            session.pendingSlashTick = now;
            session.pendingNovaAttack = selected == StarlessNova.TARGET;
            if (selected == StarlessNova.TARGET) {
                if (!session.nova.charging(now))
                    return;
                // 即时动作在此计入，延迟生成斩光的动作由 tickAction 尾部计入真实倍率。
                creditPendingSlash(owner, session, combo, slashes);
            } else {
                session.pendingStar = selected;
                session.pendingCenter = session.stars.get(selected).end();
                // 等真实斩光确认后同时激活、记账和爆发，避免留下只有激活的空节点。
                creditPendingSlash(owner, session, combo, slashes);
            }
        }
    }

    /** 空挥左键没有原版攻击目标，借用真实 progressCombo 提交斩击而非直接请求爆炸。 */
    public static void requestAirSlash(ServerPlayer owner) {
        Session session = usable(owner);
        long now = owner.serverLevel().getGameTime();
        if (session == null || now - session.lastRequest < 4 || owner.isUsingItem() || select(owner, session) < 0)
            return;
        session.lastRequest = now;
        owner.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            if (state.onClick())
                return;
            owner.getCapability(InputStateCapabilityProvider.INPUT_STATE).ifPresent(input -> {
                boolean hadClick = input.getCommands().contains(InputCommand.L_CLICK);
                try {
                    input.getCommands().add(InputCommand.L_CLICK);
                    state.progressCombo(owner);
                } finally {
                    if (!hadClick)
                        input.getCommands().remove(InputCommand.L_CLICK);
                }
            });
        });
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer owner) {
            Session session = usable(owner);
            if (session != null && select(owner, session) >= 0) {
                event.setCanceled(true);
                requestAirSlash(owner);
            }
        }
    }

    private static int select(ServerPlayer owner, Session session) {
        long now = session.level.getGameTime();
        if (session.nova == null || !session.nova.charging(now))
            return -1;
        int star = StarlessStar.select(session.stars, session.activeMask & ~session.activatedMask(),
                owner.getEyePosition(), owner.getLookAngle(), now, session.selectRange);
        return star >= 0 ? star
                : session.nova.selected(owner.getEyePosition(), owner.getLookAngle(), now, session.selectRange)
                        ? StarlessNova.TARGET
                        : -1;
    }

    private static Session usable(ServerPlayer owner) {
        Session session = SESSIONS.get(owner.getUUID());
        ItemStack blade = owner.getMainHandItem();
        if (session == null || !owner.isAlive() || owner.isSpectator() || session.level != owner.serverLevel()
                || !isBlade(blade) || blade.getTag() == null || !blade.getTag().hasUUID(StarlessStar.BLADE_ID_TAG)
                || !session.bladeId.equals(blade.getTag().getUUID(StarlessStar.BLADE_ID_TAG)))
            return null;
        return session;
    }

    /** 模型需求独立于伤害生命周期；换刀后需再次接受选星斩击才变大。 */
    public static boolean needsHugeModel(ServerPlayer owner) {
        Session session = SESSIONS.get(owner.getUUID());
        if (session == null || !session.modelActive)
            return false;
        long now = session.level.getGameTime();
        if (usable(owner) == null || !session.level.hasChunkAt(session.anchor)
                || session.nova == null || !session.nova.charging(now)) {
            session.modelActive = false;
            return false;
        }
        return true;
    }

    public static void releaseModelDemand(ServerPlayer owner) {
        Session session = SESSIONS.get(owner.getUUID());
        if (session != null)
            session.modelActive = false;
    }

    private static void beginNova(Session session, ServerPlayer owner, long now) {
        Vec3 end = owner.position();
        var hit = session.level.clip(new ClipContext(end.add(0, 2, 0), end.add(0, -24, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        if (hit.getType() == HitResult.Type.BLOCK)
            end = hit.getLocation().add(0, 0.2, 0);
        Vec3 start = new Vec3(owner.getX(), Math.min(session.level.getMaxBuildHeight() - 1,
                owner.getBoundingBox().maxY + StarlessNova.HEIGHT_ABOVE_HEAD), owner.getZ());
        session.nova = StarlessNova.create(start, end, now, session.finalRadius);
        session.level.playSound(null, owner.blockPosition(), SoundEvents.BEACON_ACTIVATE,
                SoundSource.PLAYERS, 1.0F, 0.6F);
    }

    /** 坠落开始时按当前视线锁定有效敌人；与落星共用目标筛选和落点校验。 */
    private static Vec3 selectNovaLanding(Session session, ServerPlayer owner) {
        Vec3 eye = owner.getEyePosition(), look = owner.getLookAngle().normalize();
        var targets = FDTargetSelector.getTargetsInSight(owner, session.selectRange, 35, true, null).stream()
                .filter(target -> canAttackEnemy(owner, target))
                .sorted(Comparator.<LivingEntity>comparingDouble(target ->
                        -target.getBoundingBox().getCenter().subtract(eye).normalize().dot(look))
                        .thenComparingDouble(target -> target.distanceToSqr(owner))).toList();
        for (LivingEntity target : targets) {
            Vec3 landing = findLanding(owner, target.position());
            if (landing != null && validNovaLanding(session.level, landing)) return landing;
        }
        Vec3 projected = eye.add(look.scale(20));
        Vec3 block = blockLanding(owner, eye, projected);
        if (block != null) return block;
        // 视线二十格内没有碰撞方块时，在该方向端点下方寻找有效地面。
        Vec3 top = new Vec3(projected.x, Math.min(session.level.getMaxBuildHeight() - 1, projected.y), projected.z);
        Vec3 bottom = new Vec3(top.x, Math.max(session.level.getMinBuildHeight() + 1, top.y - 64), top.z);
        block = blockLanding(owner, top, bottom);
        if (block != null) return block;
        // 虚空或未加载区域不强制加载区块，保留施放时已经校验的落点。
        return session.nova.end();
    }

    private static boolean validNovaLanding(ServerLevel level, Vec3 point) {
        BlockPos pos = BlockPos.containing(point);
        return StarlessStar.valid(point) && point.y >= level.getMinBuildHeight()
                && point.y < level.getMaxBuildHeight() && level.hasChunkAt(pos)
                && level.getWorldBorder().isWithinBounds(pos);
    }

    private static Vec3 blockLanding(ServerPlayer owner, Vec3 start, Vec3 end) {
        ServerLevel level = owner.serverLevel();
        if (!validNovaLanding(level, start) || !validNovaLanding(level, end)) return null;
        // clip 前检查射线经过的区块，避免读取未加载地形。
        int steps = Math.max(1, (int) Math.ceil(start.distanceTo(end) * 2));
        for (int i = 0; i <= steps; i++)
            if (!validNovaLanding(level, start.lerp(end, i / (double) steps))) return null;
        var hit = level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        Vec3 landing = hit.getLocation().add(0, 0.2, 0);
        return validNovaLanding(level, landing) ? landing : null;
    }

    /** 等待真实斩光后生成定向追加刀；普通星辰附带切痕，汇聚星核只生成斩光。 */
    private static float strike(Session session, ServerPlayer owner, Vec3 center, EntitySlashEffect source,
            float damageRatio, boolean spawnScar) {
        float roll = source.getRotationRoll();
        Vec3 position = EchoingVoid.enderSlashPosition(owner, Vec3.ZERO);
        Vec3 direction = center.subtract(position).normalize();
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        float pitch = (float) -Math
                .toDegrees(Math.atan2(direction.y, Math.sqrt(direction.x * direction.x + direction.z * direction.z)));
        EntityEnderSlashEffect slash = new EntityEnderSlashEffect(FDEntitys.EnderSlashEffect.get(), session.level);
        slash.setPos(position);
        slash.setOwner(owner);
        slash.setStarlessDirected(true);
        slash.setStarlessTarget(center);
        slash.setLifetime(12);
        slash.setScale(10);
        slash.setDamage(damageRatio);
        slash.setRank(5);
        slash.setYRot(yaw);
        slash.setXRot(pitch);
        slash.setRotationRoll(roll);
        slash.setRotationOffset(source.getRotationOffset());
        slash.setColor(0xAD79FF);
        slash.setMute(true);
        slash.setNoClip(true);
        slash.setDisableSLevelCritParticles(true);
        boolean spawned = session.level.addFreshEntity(slash);
        if (spawnScar) {
            StarlessSlash cut = StarlessSlash.fromPose(center, yaw, pitch, roll, slash.getRotationOffset(), 5);
            ParticleUtils.spawnCosmicCleaveParticles(session.level, cut.start(), cut.end(),
                    StarlessSlash.LIFETIME_TICKS, slash.getColor());
        }
        // 追加刀在生成时记入一次；不依赖实际命中的敌人数量，后续实体 tick 不再重复蓄力。
        return spawned ? calculatedSlashDamage(owner, slash, slash.getDamage()) : 0;
    }

    /** 与普通 SA 的 fallenStarEffect 同步执行；只有真实接受的普通 SA 能触发一次。 */
    public static void onNormalSaBurst(LivingEntity entity, EntitySlashEffect detonationSlash) {
        if (!(entity instanceof ServerPlayer owner))
            return;
        Session session = usable(owner);
        if (session == null || !session.normalSaPending)
            return;
        session.normalSaPending = false;
        long now = session.level.getGameTime();
        if (session.nova == null || !session.nova.charging(now))
            return;
        float attackDamage = slashDamage(owner, detonationSlash);
        if (attackDamage <= 0)
            return;
        List<Vec3> centers = new ArrayList<>();
        List<Integer> seeds = new ArrayList<>();
        for (int i = 0; i < session.stars.size(); i++) {
            if ((session.activeMask & (1 << i)) == 0 || session.activationOrder.contains(i))
                continue;
            StarlessStar star = session.stars.get(i);
            if (now < star.birthTick() || now >= star.expireTick())
                continue;
            centers.add(star.position(now));
            seeds.add(star.seed());
            session.activationOrder.add(i);
            session.activationTicks[i] = now;
        }
        if (centers.isEmpty())
            return;
        // 接收落星同刻创建的最后一刀，不从附近多段 SA 斩光中猜测，也不重复计入额外定向斩光。
        session.nova = session.nova.addDetonation(attackDamage, centers.size(), now);
        session.revision++;
        broadcast(session, snapshot(session));
        explode(session, centers, seeds, session.radius, session.damage, false);
    }

    private static void onComboTick(LivingEntity entity, ComboState combo, List<CapturedSlash> slashes) {
        if (entity instanceof ServerPlayer owner) {
            Session session = usable(owner);
            if (session != null)
                creditPendingSlash(owner, session, combo, slashes);
        }
    }

    private static void creditPendingSlash(ServerPlayer owner, Session session, ComboState combo,
            List<CapturedSlash> slashes) {
        long now = session.level.getGameTime();
        if (session.pendingSlash == null || !session.pendingSlash.equals(ComboState.getRegistryKey(combo)))
            return;
        if (session.nova != null && !session.nova.charging(now) || now - session.pendingSlashTick > 20) {
            session.pendingSlash = null;
            return;
        }
        CapturedSlash captured = slashes.isEmpty() ? null : slashes.get(0);
        EntitySlashEffect source = captured == null ? null : captured.entity();
        if (source == null || source.getId() == session.lastCreditedSlash)
            return;
        float damage = slashDamage(owner, source, captured.ratio());
        if (damage <= 0)
            return;
        session.lastCreditedSlash = source.getId();
        session.pendingSlash = null;
        if (session.pendingNovaAttack) {
            if (session.nova == null)
                return;
            // 原连段与追加 2× 刀一同存入；定向刀被捕获器排除，只增加一次蓄力层数。
            damage = Math.min(1.0E6F, damage + strike(session, owner, session.nova.start(), source, 2f, false));
            session.nova = session.nova.addAttack(damage);
        } else {
            if ((session.activeMask & (1 << session.pendingStar)) == 0
                    || session.activationOrder.contains(session.pendingStar))
                return;
            session.activationOrder.add(session.pendingStar);
            session.activationTicks[session.pendingStar] = now;
            damage = Math.min(1.0E6F, damage + strike(session, owner, session.pendingCenter, source, 1f, true));
            session.starDamage = Math.min(1.0E6F, session.starDamage + damage);
            if (session.nova != null)
                session.nova = session.nova.addStarAttack(damage, now);
            explode(session, List.of(session.pendingCenter), List.of(session.stars.get(session.pendingStar).seed()),
                    session.radius, session.damage, false);
        }
        session.revision++;
        broadcast(session, snapshot(session));
    }

    private static float slashDamage(ServerPlayer owner, EntitySlashEffect source) {
        return slashDamage(owner, source, source == null ? 0 : source.getDamage());
    }

    private static float slashDamage(ServerPlayer owner, EntitySlashEffect source, double damageRatio) {
        if (source == null || source.getShooter() != owner
                || source instanceof EntityEnderSlashEffect ender && ender.isStarlessDirected())
            return 0;
        return calculatedSlashDamage(owner, source, damageRatio);
    }

    private static float calculatedSlashDamage(ServerPlayer owner, EntitySlashEffect source, double damageRatio) {
        float ratio = (float) damageRatio * (source.getIsCritical() ? 1.1F : 1);
        double damage = AttackHelper.calculateTotalDamage(owner, source, ratio,
                AttackHelper.isCriticalHit(owner, source));
        return Double.isFinite(damage) && damage > 0 ? (float) Math.min(1.0E6, damage) : 0;
    }

    /** 同批多星贡献共享预算；持续落星的下一次爆炸有独立预算，最终核独立结算一次。 */
    private static void explode(Session session, List<Vec3> centers, List<Integer> seeds,
            float radius, float damage, boolean finale) {
        ServerPlayer owner = session.level.getServer().getPlayerList().getPlayer(session.owner);
        if (owner == null || !owner.isAlive() || owner.serverLevel() != session.level)
            return;
        broadcast(session, new StarlessMessages.Burst(session.level.dimension().location(), session.castId,
                session.level.getGameTime(), radius, centers, seeds));
        Map<LivingEntity, List<Float>> contributions = new HashMap<>();
        for (Vec3 center : centers) {
            if (finale) spawnFinaleStars(session.level, center);
            for (LivingEntity target : FDTargetSelector.getNearbyLivingEntities(owner, center, radius, false, null)) {
                if (!canAttackEnemy(owner, target))
                    continue;
                float weight = StarlessStar.damageWeight(target.getBoundingBox().getCenter().distanceTo(center),
                        radius);
                if (weight > 0 && damage > 0)
                    contributions.computeIfAbsent(target, ignored -> new ArrayList<>()).add(damage * weight);
            }
            session.level.playSound(null, center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE,
                    SoundSource.PLAYERS, finale ? 1.5F : 0.55F, finale ? 0.5F : 0.8F);

            session.level.playSound(null, center.x, center.y, center.z, SoundEvents.RESPAWN_ANCHOR_DEPLETE.get(),
                    SoundSource.PLAYERS, finale ? 1.5F : 0.55F, finale ? 0.5F : 0.8F);
        }
        StarlessDamageLedger ledger = new StarlessDamageLedger(session.hitsPerBurst);
        for (var entry : contributions.entrySet()) {
            LivingEntity target = entry.getKey();
            if (finale) {
                // 先叠满虚空强袭，使本次最终爆炸的伤害事件读取到五十层效果及属性。
                StarlessNightEffects.stackVoidStrike(target, 50);
                target.invulnerableTime = 0;
                target.hurt(FDDamageSource.source(session.level, FDDamageSource.SUPERNOVA, owner, owner),
                        entry.getValue().get(0));
            } else
                try (var reservation = ledger.reserve(target.getUUID(), entry.getValue())) {
                    if (reservation.damage() <= 0)
                        continue;
                    // 与追加刀/原连段分别结算，不能被其刚设置的受伤免疫帧吞掉。
                    target.invulnerableTime = 0;
                    if (target.hurt(FDDamageSource.source(session.level,
                            FDDamageSource.SUPERNOVA, owner, owner), reservation.damage()))
                        reservation.commit();
                }
        }
    }

    /** 仅最终落地引爆：黄金角均匀采样整个球面，沿球面法线向外射出六十四颗紫色星芒。 */
    private static void spawnFinaleStars(ServerLevel level, Vec3 center) {
        double rotation = level.random.nextDouble() * Math.PI * 2;
        double goldenAngle = Math.PI * (3 - Math.sqrt(5));
        for (int i = 0; i < 64; i++) {
            double y = 1 - 2 * (i + 0.5) / 64;
            double ring = Math.sqrt(Math.max(0, 1 - y * y));
            double angle = rotation + i * goldenAngle;
            Vec3 direction = new Vec3(Math.cos(angle) * ring, y, Math.sin(angle) * ring);
            float scale = Math.max(level.random.nextFloat(), 0.5F);
            // 与 EchoingVoid.fallenStarEffect 一样传入单位速度方向 + 独立 speed，颜色/拖尾/寿命一致。
            ParticleUtils.spawnAstraStar(level, center.add(direction.scale(1.5)), direction,
                    new AstraStarParticleOptions(0x8000FF, 4 * scale, scale, 0.75F, 8,
                            level.random.nextInt(45), 40), 1 + level.random.nextFloat());
        }
    }

    public static boolean canAttackEnemy(ServerPlayer owner, LivingEntity target) {
        if (!target.isAlive() || !target.isAttackable() || target == owner || target.level() != owner.level()
                || target.isAlliedTo(owner) || owner.isAlliedTo(target))
            return false;
        if (target instanceof ServerPlayer player && (!owner.serverLevel().getServer().isPvpAllowed()
                || !owner.canHarmPlayer(player)))
            return false;
        if (target instanceof TamableAnimal animal && animal.getOwnerUUID() != null
                && (owner.getUUID().equals(animal.getOwnerUUID()) || animal.getOwner() != null
                        && animal.getOwner().isAlliedTo(owner)))
            return false;
        return !(target instanceof AbstractHorse horse) || !owner.getUUID().equals(horse.getOwnerUUID());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END)
            return;
        for (Session session : List.copyOf(SESSIONS.values())) {
            ServerPlayer owner = session.level.getServer().getPlayerList().getPlayer(session.owner);
            if (owner == null || !owner.isAlive() || owner.serverLevel() != session.level
                    || !session.level.hasChunkAt(session.anchor)
                    || session.nova != null && !session.level.hasChunkAt(BlockPos.containing(session.nova.end()))) {
                clear(session.owner);
                continue;
            }
            long now = session.level.getGameTime();
            if (session.nova == null) {
                clear(session.owner);
                continue;
            }
            if (now >= session.nova.impactTick()) {
                StarlessNova nova = session.nova;
                // 先清理会话，再结算，防止伤害事件重入二次终幕。
                clear(session.owner);
                explode(session, List.of(nova.end()), List.of(session.visualSeed), nova.radius(), nova.damage(), true);
                continue;
            }
            boolean changed = false;
            if (!session.nova.charging(now) && !session.novaLandingLocked) {
                session.nova = session.nova.withLanding(selectNovaLanding(session, owner));
                session.novaLandingLocked = true;
                changed = true;
            }
            if (session.pendingSlash != null && now - session.pendingSlashTick > 20)
                session.pendingSlash = null;
            if (session.nova.charging(now)) {
                for (int i = 0; i < session.stars.size(); i++) {
                    if ((session.activeMask & (1 << i)) == 0)
                        continue;
                    StarlessStar star = session.stars.get(i);
                    boolean activated = session.activationOrder.contains(i);
                    if ((!activated && now >= star.expireTick())
                            || (activated && now - session.activationTicks[i] >= 40)
                            || !session.level.hasChunkAt(BlockPos.containing(star.end()))) {
                        session.activeMask &= ~(1 << i);
                        session.activationOrder.remove(Integer.valueOf(i));
                        changed = true;
                    }
                }
                if (now >= session.nextSpawnTick) {
                    changed |= spawnStar(session, owner, now);
                    session.nextSpawnTick = now + FDConfig.ECHOING_VOID_SA.starRainInterval.get();
                }
            } else if (session.activeMask != 0) {
                session.activeMask = 0;
                session.activationOrder.clear();
                session.pendingSlash = null;
                changed = true;
                StarlessModelController.reconcile(owner);
            }
            if (changed || now % 20 == 0 || now == session.nova.chargeEndTick()) {
                session.revision++;
                broadcast(session, snapshot(session));
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner)
            clear(owner.getUUID());
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner)
            clear(owner.getUUID());
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level))
            return;
        var chunk = event.getChunk().getPos();
        for (Session session : List.copyOf(SESSIONS.values())) {
            if (session.level != level)
                continue;
            boolean intersects = (session.anchor.getX() >> 4) == chunk.x && (session.anchor.getZ() >> 4) == chunk.z;
            for (StarlessStar star : session.stars)
                intersects |= (BlockPos.containing(star.end()).getX() >> 4) == chunk.x
                        && (BlockPos.containing(star.end()).getZ() >> 4) == chunk.z;
            if (session.nova != null)
                intersects |= (BlockPos.containing(session.nova.end()).getX() >> 4) == chunk.x
                        && (BlockPos.containing(session.nova.end()).getZ() >> 4) == chunk.z;
            if (intersects)
                clear(session.owner);
        }
    }

    private static void clear(UUID owner) {
        Session old = SESSIONS.remove(owner);
        if (old != null) {
            old.activeMask = 0;
            old.activationOrder.clear();
            old.nova = null;
            old.revision++;
            broadcast(old, snapshot(old));
            ServerPlayer player = old.level.getServer().getPlayerList().getPlayer(owner);
            if (player != null)
                StarlessModelController.reconcile(player);
        }
    }

    private static StarlessMessages.Snapshot snapshot(Session session) {
        return new StarlessMessages.Snapshot(session.level.dimension().location(), session.owner, session.castId,
                session.bladeId, session.revision, session.activeMask, session.selectRange, session.stars,
                session.activationOrder, session.nova);
    }

    private static void broadcast(Session session, Object message) {
        for (ServerPlayer player : session.level.players()) {
            if (player.getUUID().equals(session.owner)
                    || player.position().distanceToSqr(Vec3.atCenterOf(session.anchor)) <= 128 * 128
                    || session.viewers.contains(player.getUUID())) {
                FDNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player), message);
                session.viewers.add(player.getUUID());
            }
        }
    }

    private static final class Session {
        final ServerLevel level;
        final UUID owner, castId = UUID.randomUUID(), bladeId;
        final BlockPos anchor;
        final List<StarlessStar> stars;
        final float damage, radius, selectRange, finalRadius;
        final int visualSeed;
        final long[] activationTicks = new long[StarlessStar.MAX_STARS];
        long nextSpawnTick;
        int spawnSerial;
        float starDamage;
        final List<Integer> activationOrder = new ArrayList<>();
        StarlessNova nova;
        boolean novaLandingLocked;
        boolean normalSaPending;
        boolean modelActive;
        ResourceLocation pendingSlash;
        boolean pendingNovaAttack;
        int pendingStar;
        Vec3 pendingCenter;
        long pendingSlashTick;
        int lastCreditedSlash = -1;

        int activatedMask() {
            int mask = 0;
            for (int index : activationOrder)
                mask |= 1 << index;
            return mask;
        }

        final int hitsPerBurst;
        final Set<UUID> viewers = new HashSet<>();
        int activeMask, revision;
        long lastSlash = Long.MIN_VALUE / 2, lastRequest = Long.MIN_VALUE / 2;

        Session(ServerPlayer owner, UUID bladeId, List<StarlessStar> stars, float damage, float radius,
                float selectRange, int hitCap, float finalRadius) {
            this.level = owner.serverLevel();
            this.owner = owner.getUUID();
            this.anchor = owner.blockPosition();
            this.bladeId = bladeId;
            this.stars = new ArrayList<>(stars);
            this.activeMask = (1 << stars.size()) - 1;
            this.damage = damage;
            this.radius = radius;
            this.selectRange = selectRange;
            this.hitsPerBurst = hitCap;
            this.visualSeed = Math.floorMod(castId.hashCode(), 10000);
            this.nextSpawnTick = level.getGameTime() + FDConfig.ECHOING_VOID_SA.starRainInterval.get();
            this.finalRadius = finalRadius;
        }
    }
}
