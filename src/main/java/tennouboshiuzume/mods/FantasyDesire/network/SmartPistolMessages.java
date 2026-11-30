package tennouboshiuzume.mods.FantasyDesire.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.SmartPistolExoRenderer;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * SmartPistol 超 SA「终焉裁决协议」无实体会话快照 + 瞬时视觉事件 S2C 同步协议。
 * 服务端拥有全部战斗、弹药、选敌与伤害权威；客户端消费轻量 {@link Snapshot} 渲染四枪外骨骼，
 * 并通过 {@link VisualEvent} 驱动瞬时展翼、后坐力、星瓣枪口焰、极性换形与拆解退场脉冲。
 */
public final class SmartPistolMessages {
    private static final int MAX_SYNC_AMMO = 100_000;

    private SmartPistolMessages() {
    }

    public static void sendToTrackingAndSelf(ServerPlayer player, VisualEvent event) {
        FDNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), event);
    }

    public static void sendToTrackingAndSelf(ServerPlayer player, Snapshot snapshot) {
        FDNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), snapshot);
    }

    public static void sendToPlayer(ServerPlayer receiver, Snapshot snapshot) {
        FDNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> receiver), snapshot);
    }

    public record Snapshot(
            ResourceLocation dimension,
            UUID owner,
            UUID castId,
            long revision,
            boolean active,
            long spawnTick,
            long overclockUntil,
            boolean modeB0,
            boolean modeB1,
            int[] ammo,
            int[] capacity,
            long[] reloadUntil,
            int sentryTarget2,
            int sentryTarget3) {

        public Snapshot {
            if (dimension == null || owner == null || castId == null
                    || revision < 0L || spawnTick < 0L || overclockUntil < 0L
                    || ammo == null || ammo.length != 4
                    || capacity == null || capacity.length != 4
                    || reloadUntil == null || reloadUntil.length != 2
                    || sentryTarget2 < -1 || sentryTarget3 < -1) {
                throw new IllegalArgumentException("无效的 SmartPistol 外骨骼会话快照");
            }
            ammo = ammo.clone();
            capacity = capacity.clone();
            reloadUntil = reloadUntil.clone();
            for (int i = 0; i < 4; i++) {
                if (ammo[i] < 0 || ammo[i] > MAX_SYNC_AMMO
                        || capacity[i] < 1 || capacity[i] > MAX_SYNC_AMMO) {
                    throw new IllegalArgumentException("SmartPistol 槽位弹药或容量越界");
                }
            }
            for (int i = 0; i < 2; i++) {
                if (reloadUntil[i] < 0L) {
                    throw new IllegalArgumentException("SmartPistol 装填截止时刻非法");
                }
            }
        }

        public boolean modeB(int slot) {
            return slot == 0 ? modeB0 : (slot == 1 && modeB1);
        }

        public int ammoAt(int slot) {
            return (slot >= 0 && slot < 4) ? ammo[slot] : 0;
        }

        public int capacityAt(int slot) {
            return (slot >= 0 && slot < 4) ? capacity[slot] : 1;
        }

        public long reloadUntilAt(int slot) {
            return (slot == 0 || slot == 1) ? reloadUntil[slot] : 0L;
        }

        public int sentryTargetAt(int slot) {
            return slot == 2 ? sentryTarget2 : (slot == 3 ? sentryTarget3 : -1);
        }

        public boolean newerThan(Snapshot previous) {
            if (previous == null) return true;
            if (!owner.equals(previous.owner) || !dimension.equals(previous.dimension)) return false;
            return castId.equals(previous.castId) ? revision > previous.revision : spawnTick >= previous.spawnTick;
        }

        public static void encode(Snapshot msg, FriendlyByteBuf buf) {
            buf.writeResourceLocation(msg.dimension);
            buf.writeUUID(msg.owner);
            buf.writeUUID(msg.castId);
            buf.writeVarLong(msg.revision);
            buf.writeBoolean(msg.active);
            buf.writeVarLong(msg.spawnTick);
            buf.writeVarLong(msg.overclockUntil);
            int modeBits = (msg.modeB0 ? 1 : 0) | (msg.modeB1 ? 2 : 0);
            buf.writeByte(modeBits);
            for (int i = 0; i < 4; i++) {
                buf.writeVarInt(msg.ammo[i]);
                buf.writeVarInt(msg.capacity[i]);
            }
            for (int i = 0; i < 2; i++) {
                buf.writeVarLong(msg.reloadUntil[i]);
            }
            buf.writeVarInt(msg.sentryTarget2);
            buf.writeVarInt(msg.sentryTarget3);
        }

        public static Snapshot decode(FriendlyByteBuf buf) {
            ResourceLocation dim = buf.readResourceLocation();
            UUID owner = buf.readUUID();
            UUID castId = buf.readUUID();
            long revision = buf.readVarLong();
            boolean active = buf.readBoolean();
            long spawnTick = buf.readVarLong();
            long overclockUntil = buf.readVarLong();
            int modeBits = buf.readUnsignedByte();
            int[] ammo = new int[4];
            int[] capacity = new int[4];
            for (int i = 0; i < 4; i++) {
                ammo[i] = buf.readVarInt();
                capacity[i] = buf.readVarInt();
            }
            long[] reloadUntil = new long[2];
            for (int i = 0; i < 2; i++) {
                reloadUntil[i] = buf.readVarLong();
            }
            int sentry2 = buf.readVarInt();
            int sentry3 = buf.readVarInt();
            return new Snapshot(
                    dim, owner, castId, revision, active, spawnTick, overclockUntil,
                    (modeBits & 1) != 0, (modeBits & 2) != 0,
                    ammo, capacity, reloadUntil, sentry2, sentry3);
        }

        public static void handle(Snapshot msg, Supplier<NetworkEvent.Context> supplier) {
            FDNetworkBuf.enqueueClient(supplier, () -> () -> SmartPistolExoRenderer.acceptSnapshot(msg));
        }
    }

    public record VisualEvent(
            ResourceLocation dimension,
            UUID owner,
            int type,
            int slot,
            long serverTick,
            Vec3 targetPos,
            boolean isSaShot) {

        public static final int DEPLOY = 0;
        public static final int FIRE = 1;
        public static final int MORPH = 2;
        public static final int OVERCLOCK = 3;
        public static final int DISENGAGE = 4;

        public VisualEvent {
            if (dimension == null || owner == null
                    || type < DEPLOY || type > DISENGAGE
                    || slot < -1 || slot > 3
                    || (type == FIRE && slot < 0)
                    || serverTick < 0L
                    || !FDNetworkBuf.isValidCoord(targetPos,
                            FDNetworkBuf.WORLD_HORIZONTAL_LIMIT,
                            FDNetworkBuf.WORLD_VERTICAL_LIMIT)) {
                throw new IllegalArgumentException("无效的 SmartPistol 外骨骼视觉事件");
            }
        }

        public static void encode(VisualEvent msg, FriendlyByteBuf buf) {
            buf.writeResourceLocation(msg.dimension);
            buf.writeUUID(msg.owner);
            buf.writeByte(msg.type);
            buf.writeByte(msg.slot);
            buf.writeLong(msg.serverTick);
            FDNetworkBuf.writeVec(buf, msg.targetPos);
            buf.writeBoolean(msg.isSaShot);
        }

        public static VisualEvent decode(FriendlyByteBuf buf) {
            return new VisualEvent(
                    buf.readResourceLocation(),
                    buf.readUUID(),
                    buf.readUnsignedByte(),
                    buf.readByte(),
                    buf.readLong(),
                    FDNetworkBuf.readVec(buf),
                    buf.readBoolean());
        }

        public static void handle(VisualEvent msg, Supplier<NetworkEvent.Context> supplier) {
            FDNetworkBuf.enqueueClient(supplier, () -> () -> SmartPistolExoRenderer.acceptEvent(msg));
        }
    }
}
