package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.starlessnight;

import mods.flammpfeil.slashblade.SlashBladeConfig;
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
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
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

import java.util.*;

/** 临时星阵只存在于服务端内存，不持久化、不加载远处区块、不创建可被普通武器攻击的生命实体。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class StarlessConstellation {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final ResourceLocation NORMAL_SA = FantasyDesire.prefix("echoing_void");
    private static final ThreadLocal<Boolean> AUTOMATIC_COMBO = ThreadLocal.withInitial(() -> false);

    private StarlessConstellation() { }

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
                && blade.getCapability(ItemSlashBlade.BLADESTATE).map(state ->
                "item.fantasydesire.starless_night".equals(state.getTranslationKey())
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
        int count = config.starCount.get();
        List<StarlessStar> stars = new ArrayList<>(count);
        double rotation = Math.toRadians(owner.getYRot()) + Math.PI / 2;
        List<LivingEntity> nearby = FDTargetSelector.getNearbyLivingEntities(owner, owner.position(), 20, false, null)
                .stream().filter(target -> enemy(owner, target))
                .sorted(Comparator.comparingDouble(target -> target.distanceToSqr(owner))).limit(count).toList();
        for (int i = 0; i < count; i++) {
            Vec3 end = null;
            for (int attempt = 0; attempt < 8; attempt++) {
                double angle = rotation + (i + level.random.nextDouble() * 0.5) * Math.PI * 2 / count;
                double radius = 6 + level.random.nextDouble() * 8;
                if (attempt == 0 && i < nearby.size()) {
                    // 首次候选靠近敌人所在方向，失败后回退分区布局，不跟踪移动目标。
                    Vec3 delta = nearby.get(i).position().subtract(owner.position());
                    angle = Math.atan2(delta.z, delta.x) + (level.random.nextDouble() - 0.5) * 0.25;
                    radius = Math.max(6, Math.min(14, Math.sqrt(delta.x * delta.x + delta.z * delta.z)));
                }
                Vec3 candidate = findLanding(owner, owner.position().add(Math.cos(angle) * radius, 0,
                        Math.sin(angle) * radius));
                if (candidate != null && stars.stream().noneMatch(s -> s.end().distanceToSqr(candidate) < 16)) {
                    end = candidate;
                    break;
                }
            }
            if (end == null)
                continue;
            double startY = Math.min(level.getMaxBuildHeight() - 1, end.y + 24 + level.random.nextDouble() * 8);
            if (startY <= end.y + 1)
                continue;
            long birth = tick + stars.size() * 2L;
            stars.add(new StarlessStar(new Vec3(end.x, startY, end.z), end, birth, birth + 20,
                    birth + 20 + config.starLifetime.get(), level.random.nextInt(10000)));
        }
        if (stars.isEmpty())
            return;
        double base = (owner.getAttributeValue(Attributes.ATTACK_DAMAGE) + AttackHelper.getSweepingBonus(owner)
                + AttackHelper.getRankBonus(owner) + EnchantmentHelper.getDamageBonus(blade, MobType.UNDEFINED))
                * AttackManager.getSlashBladeDamageScale(owner) * SlashBladeConfig.SLASHBLADE_DAMAGE_MULTIPLIER.get();
        if (!Double.isFinite(base) || base < 0)
            base = 0;
        Session session = new Session(owner, blade.getTag().getUUID(StarlessStar.BLADE_ID_TAG), stars,
                (float) Math.min(1.0E6, base * config.supernovaDamageRatio.get()),
                config.supernovaRadius.get().floatValue(), config.starSelectRange.get().floatValue(),
                config.supernovaHitsPerTarget.get());
        SESSIONS.put(owner.getUUID(), session);
        broadcast(session, snapshot(session));
        level.playSound(null, owner.blockPosition(), SoundEvents.TRIDENT_THUNDER, SoundSource.PLAYERS, 0.7F, 1.6F);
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
    public static void onAcceptedCombo(LivingEntity entity, ComboState combo) {
        if (!(entity instanceof ServerPlayer owner))
            return;
        Session session = usable(owner);
        if (session == null)
            return;
        ResourceLocation id = ComboState.getRegistryKey(combo);
        if (NORMAL_SA.equals(id)) {
            detonate(session, session.activeMask);
            return;
        }
        if (id == null || id.equals(FDCombo.STARLESS_CONSTELLATION.getId())
                || id.getPath().startsWith("echoing_void") || id.getPath().equals("none"))
            return;
        boolean deliberateSlash = owner.getCapability(InputStateCapabilityProvider.INPUT_STATE)
                .map(input -> input.getCommands().contains(InputCommand.L_CLICK)
                        || input.getCommands().contains(InputCommand.R_CLICK)).orElse(false);
        long now = owner.serverLevel().getGameTime();
        if (AUTOMATIC_COMBO.get() || !deliberateSlash || now - session.lastSlash < 4)
            return;
        int selected = select(owner, session);
        if (selected >= 0) {
            session.lastSlash = now;
            detonate(session, 1 << selected);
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
        return StarlessStar.select(session.stars, session.activeMask, owner.getEyePosition(), owner.getLookAngle(),
                session.level.getGameTime(), session.selectRange);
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

    private static void detonate(Session session, int requestedMask) {
        ServerPlayer owner = session.level.getServer().getPlayerList().getPlayer(session.owner);
        if (owner == null || usable(owner) != session)
            return;
        long now = session.level.getGameTime();
        List<Vec3> centers = new ArrayList<>();
        List<Integer> seeds = new ArrayList<>();
        int consumed = 0;
        for (int i = 0; i < session.stars.size(); i++) {
            StarlessStar star = session.stars.get(i);
            if ((requestedMask & session.activeMask & (1 << i)) != 0 && now < star.expireTick()) {
                centers.add(star.position(now));
                seeds.add(star.seed());
                consumed |= 1 << i;
            }
        }
        if (consumed == 0)
            return;
        // 必须先消费状态，避免伤害回调重入及单星/全爆同 tick 重复消费。
        session.activeMask &= ~consumed;
        session.revision++;
        broadcast(session, snapshot(session));
        broadcast(session, new StarlessMessages.Burst(session.level.dimension().location(), session.castId,
                now, session.radius, centers, seeds));
        Map<LivingEntity, List<Float>> contributions = new HashMap<>();
        for (Vec3 center : centers) {
            for (LivingEntity target : FDTargetSelector.getNearbyLivingEntities(owner, center, session.radius,
                    false, null)) {
                if (!enemy(owner, target))
                    continue;
                float weight = StarlessStar.damageWeight(target.getBoundingBox().getCenter().distanceTo(center),
                        session.radius);
                if (weight > 0 && session.damage > 0)
                    contributions.computeIfAbsent(target, ignored -> new ArrayList<>()).add(session.damage * weight);
            }
            session.level.playSound(null, center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE,
                    SoundSource.PLAYERS, 0.55F, 0.8F);
        }
        for (var entry : contributions.entrySet()) {
            LivingEntity target = entry.getKey();
            try (var reservation = session.ledger.reserve(target.getUUID(), entry.getValue())) {
                // 保留护甲、抗性与虚空强袭；专用伤害类型不会进入回响记账。
                if (reservation.damage() > 0 && target.hurt(FDDamageSource.source(session.level,
                        FDDamageSource.SUPERNOVA, owner, owner), reservation.damage()))
                    reservation.commit();
            }
        }
        if (session.activeMask == 0)
            SESSIONS.remove(session.owner, session);
    }

    private static boolean enemy(ServerPlayer owner, LivingEntity target) {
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
                    || !session.level.hasChunkAt(session.anchor)) {
                clear(session.owner);
                continue;
            }
            long now = session.level.getGameTime();
            int previous = session.activeMask;
            for (int i = 0; i < session.stars.size(); i++) {
                StarlessStar star = session.stars.get(i);
                if (now >= star.expireTick() || !session.level.hasChunkAt(BlockPos.containing(star.end())))
                    session.activeMask &= ~(1 << i);
            }
            if (previous != session.activeMask) {
                session.revision++;
                broadcast(session, snapshot(session));
            } else if (now % 20 == 0) {
                // 新进入跟踪范围的玩家也能看到当前落星阶段，不重播召星与爆炸。
                broadcast(session, snapshot(session));
            }
            if (session.activeMask == 0)
                SESSIONS.remove(session.owner, session);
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
            if (intersects)
                clear(session.owner);
        }
    }

    private static void clear(UUID owner) {
        Session old = SESSIONS.remove(owner);
        if (old != null) {
            old.activeMask = 0;
            old.revision++;
            broadcast(old, snapshot(old));
        }
    }

    private static StarlessMessages.Snapshot snapshot(Session session) {
        return new StarlessMessages.Snapshot(session.level.dimension().location(), session.owner, session.castId,
                session.bladeId, session.revision, session.activeMask, session.selectRange, session.stars);
    }

    private static void broadcast(Session session, Object message) {
        for (ServerPlayer player : session.level.players()) {
            if (player.getUUID().equals(session.owner) || player.position().distanceToSqr(Vec3.atCenterOf(session.anchor))
                    <= 128 * 128 || session.viewers.contains(player.getUUID())) {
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
        final float damage, radius, selectRange;
        final StarlessDamageLedger ledger;
        final Set<UUID> viewers = new HashSet<>();
        int activeMask, revision;
        long lastSlash = Long.MIN_VALUE / 2, lastRequest = Long.MIN_VALUE / 2;

        Session(ServerPlayer owner, UUID bladeId, List<StarlessStar> stars, float damage, float radius,
                float selectRange, int hitCap) {
            this.level = owner.serverLevel();
            this.owner = owner.getUUID();
            this.anchor = owner.blockPosition();
            this.bladeId = bladeId;
            this.stars = List.copyOf(stars);
            this.activeMask = (1 << stars.size()) - 1;
            this.damage = damage;
            this.radius = radius;
            this.selectRange = selectRange;
            this.ledger = new StarlessDamageLedger(hitCap);
        }
    }
}
