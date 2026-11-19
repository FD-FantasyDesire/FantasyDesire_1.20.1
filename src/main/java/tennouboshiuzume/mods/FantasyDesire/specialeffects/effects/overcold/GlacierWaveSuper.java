package tennouboshiuzume.mods.FantasyDesire.specialeffects.effects.overcold;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.HashMap;
import mods.flammpfeil.slashblade.util.TargetSelector;
import net.minecraft.world.phys.AABB;
import tennouboshiuzume.mods.FantasyDesire.utils.FDDamageCalculator;
import java.util.Map;
import java.util.UUID;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import tennouboshiuzume.mods.FantasyDesire.FantasyDesire;
import tennouboshiuzume.mods.FantasyDesire.init.FDSlashArtRegistry;
import tennouboshiuzume.mods.FantasyDesire.init.FDSpecialEffectsRegistry;
import tennouboshiuzume.mods.FantasyDesire.network.FDNetwork;
import tennouboshiuzume.mods.FantasyDesire.network.GlacierWaveMessages;
import tennouboshiuzume.mods.FantasyDesire.utils.CapabilityUtils;

/** 永冻纪元超 SA 会话、初始冰环和挥刀冰刺带触发、晶体覆盖伤害与普通 SA 追击。 */
@Mod.EventBusSubscriber(modid = FantasyDesire.MODID)
public final class GlacierWaveSuper {
    private static final long ACTIVE_TICKS = 30L * 20L;
    private static final long WAVE_COOLDOWN_TICKS = 10L;
    private static final List<ActiveWave> WAVES = new ArrayList<>();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private GlacierWaveSuper() { }

    public static void begin(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer owner) || !owner.isAlive() || owner.isSpectator()
                || !matchesBlade(owner.getMainHandItem(), owner)) return;
        long now = owner.serverLevel().getGameTime();
        Session previous = SESSIONS.get(owner.getUUID());
        long nextWave = previous != null && previous.level == owner.serverLevel() ? Math.max(now, previous.nextWaveAt) : now;
        Session session = new Session(owner.serverLevel(), UUID.randomUUID(), now + ACTIVE_TICKS, nextWave);
        SESSIONS.put(owner.getUUID(), session);
        sendWave(owner, session, Vec3.ZERO, true);
    }

    @SubscribeEvent
    public static void onSlash(SlashBladeEvent.DoSlashEvent event) {
        if (!(event.getUser() instanceof ServerPlayer owner) || owner.level().isClientSide()) return;
        Session session = SESSIONS.get(owner.getUUID());
        if (session == null) return;
        long now = owner.serverLevel().getGameTime();
        if (session.level != owner.serverLevel() || now >= session.expiresAt
                || !owner.isAlive() || owner.isSpectator() || !matchesBlade(event.getBlade(), owner)) {
            SESSIONS.remove(owner.getUUID());
            return;
        }
        if (now < session.nextWaveAt) return;

        Vec3 look = owner.getLookAngle();
        Vec3 direction = new Vec3(look.x, 0.0, look.z);
        if (direction.lengthSqr() < 1.0E-6) {
            float yaw = (float) Math.toRadians(owner.getYRot());
            direction = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
        } else {
            direction = direction.normalize();
        }
        sendWave(owner, session, owner.onGround() ? direction : look.normalize(), false);
        session.nextWaveAt = now + WAVE_COOLDOWN_TICKS;
    }

    private static void sendWave(ServerPlayer owner, Session session, Vec3 direction, boolean radial) {
        boolean air = !radial && !owner.onGround();
        Vec3 center = owner.position().add(0, air ? owner.getBbHeight() * 0.5 : 0.04, 0);
        int seed = owner.getRandom().nextInt(1 << 24);
        float[] terrain = radial || air ? new float[GlacierWaveShape.TERRAIN_SAMPLES]
                : GlacierWaveShape.sampleTerrain(session.level, owner, center, direction);
        var message = new GlacierWaveMessages.Wave(session.level.dimension().location(), owner.getUUID(), session.castId,
                session.level.getGameTime(), center, direction, seed, radial, air, terrain);
        if (!radial) WAVES.add(new ActiveWave(session.level, message, FDDamageCalculator.calculate(owner, 1.0D)));
        FDNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> owner), message);
    }

    /** 普通 SA 追击受冰刺几何覆盖限制，不受风暴半径限制。 */
    public static List<LivingEntity> getCoveredTargets(LivingEntity owner) {
        return owner instanceof ServerPlayer player ? covered(player, false) : List.of();
    }

    private static List<LivingEntity> covered(ServerPlayer owner, boolean damage) {
        Set<LivingEntity> targets = new HashSet<>();
        Map<LivingEntity, List<ActiveWave>> candidates = new HashMap<>();
        for (ActiveWave wave : WAVES) {
            if (wave.level != owner.serverLevel() || !wave.message.owner().equals(owner.getUUID())) continue;
            double age = (wave.level.getGameTime() - wave.message.startTick()) / 20.0;
            if (age < 0 || age >= 5 || wave.bounds == null) continue;
            for (LivingEntity target : wave.level.getEntitiesOfClass(LivingEntity.class, wave.bounds,
                    e -> e != owner && e.isAttackable() && e.isAlive() && !e.isSpectator() && !owner.isAlliedTo(e))) {
                if (wave.message.airborne()
                        ? GlacierWaveShape.coneCovers(wave.message.center(), wave.message.direction(), target.getBoundingBox(), age)
                        : wave.crystals.stream().anyMatch(c -> c.covers(target.getBoundingBox(), age)))
                    candidates.computeIfAbsent(target, e -> new ArrayList<>()).add(wave);
            }
        }
        var attackable = new TargetSelector.AttackablePredicate();
        for (var entry : candidates.entrySet()) {
            LivingEntity target = entry.getKey();
            long tick = owner.serverLevel().getGameTime();
            Boolean allowed = null;
            for (ActiveWave wave : entry.getValue()) {
                if (wave.targetTick != tick) { wave.targetTick = tick; wave.targetCache.clear(); }
                if (wave.targetCache.containsKey(target.getUUID())) allowed = wave.targetCache.get(target.getUUID());
            }
            if (allowed == null) allowed = attackable.test(target);
            for (ActiveWave wave : entry.getValue()) wave.targetCache.put(target.getUUID(), allowed);
            if (!allowed) continue;
            targets.add(target);
            if (damage) for (ActiveWave wave : entry.getValue()) {
                if (!wave.hit.contains(target.getUUID()) && wave.damage > 0
                        && target.hurt(owner.damageSources().playerAttack(owner), wave.damage))
                    wave.hit.add(target.getUUID());
            }
        }
        return new ArrayList<>(targets);
    }

    private static final class ActiveWave {
        final net.minecraft.server.level.ServerLevel level;
        final GlacierWaveMessages.Wave message;
        final float damage;
        final List<GlacierWaveShape.Crystal> crystals;
        final Set<UUID> hit = new HashSet<>();
        final Map<UUID, Boolean> targetCache = new HashMap<>();
        long targetTick = -1;
        final AABB bounds;
        ActiveWave(net.minecraft.server.level.ServerLevel level, GlacierWaveMessages.Wave message, float damage) {
            this.level = level; this.message = message; this.damage = damage;
            crystals = GlacierWaveShape.crystals(message.center(), message.direction(), message.seed(),
                    message.airborne(), message.terrainHeights());
            AABB box = null;
            for (var crystal : crystals) box = box == null ? crystal.bounds() : box.minmax(crystal.bounds());
            bounds = message.airborne() ? GlacierWaveShape.coneBounds(message.center(), message.direction()) : box;
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        WAVES.removeIf(w -> w.level.getGameTime() - w.message.startTick() >= GlacierWaveShape.LIFE_TICKS
                || event.getServer().getPlayerList().getPlayer(w.message.owner()) == null
                || !event.getServer().getPlayerList().getPlayer(w.message.owner()).isAlive()
                || event.getServer().getPlayerList().getPlayer(w.message.owner()).serverLevel() != w.level);
        Set<UUID> owners = new HashSet<>();
        for (ActiveWave wave : WAVES) owners.add(wave.message.owner());
        for (UUID id : owners) {
            ServerPlayer owner = event.getServer().getPlayerList().getPlayer(id);
            if (owner != null && owner.isAlive() && !owner.isSpectator()) covered(owner, true);
        }
        SESSIONS.entrySet().removeIf(entry -> {
            ServerPlayer owner = event.getServer().getPlayerList().getPlayer(entry.getKey());
            Session session = entry.getValue();
            return owner == null || !owner.isAlive() || owner.isSpectator() || owner.serverLevel() != session.level
                    || session.level.getGameTime() >= session.expiresAt
                    || !matchesBlade(owner.getMainHandItem(), owner);
        });
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SESSIONS.remove(event.getEntity().getUUID());
        WAVES.removeIf(w -> w.message.owner().equals(event.getEntity().getUUID()));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
        WAVES.clear();
    }

    private static boolean matchesBlade(ItemStack blade, LivingEntity owner) {
        return CapabilityUtils.SEConditionMatcher.of(blade, owner)
                .requireTranslation("item.fantasydesire.over_cold")
                .requireSE(FDSpecialEffectsRegistry.EvolutionIce)
                .requireSA(FDSlashArtRegistry.FREEZE_ZERO.get())
                .match() != null;
    }

    private static final class Session {
        private final net.minecraft.server.level.ServerLevel level;
        private final UUID castId;
        private final long expiresAt;
        private long nextWaveAt;

        private Session(net.minecraft.server.level.ServerLevel level, UUID castId, long expiresAt, long nextWaveAt) {
            this.level = level;
            this.castId = castId;
            this.expiresAt = expiresAt;
            this.nextWaveAt = nextWaveAt;
        }
    }
}
