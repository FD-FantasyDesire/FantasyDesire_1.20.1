package tennouboshiuzume.mods.FantasyDesire.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.SealedFateRenderer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 奇克芙蕾雅超 SA「尘封天命 · 保存神域」同步协议（仅 S2C）。
 * 时间为服务器游戏 tick，坐标为世界格坐标。
 */
public final class SealedFateMessages {
    public static final int MAX_SYNC_TARGETS = 24;

    private SealedFateMessages() {
    }

    public static boolean validCoord(Vec3 point) {
        return FDNetworkBuf.isValidCoord(point, FDNetworkBuf.WORLD_HORIZONTAL_LIMIT, FDNetworkBuf.WORLD_VERTICAL_LIMIT);
    }

    public record TargetEntry(int entityId, UUID uuid, Vec3 position, int nails, boolean below90) {
        public TargetEntry {
            if (entityId < -1 || uuid == null || !validCoord(position) || nails < 0 || nails > 9) {
                throw new IllegalArgumentException("无效的天命受钉目标条目");
            }
        }
    }

    public record Snapshot(
            ResourceLocation dimension,
            UUID owner,
            UUID castId,
            long generation,
            int revision,
            int phase,
            long startTick,
            long endTick,
            long hardEndTick,
            long stopTick,
            Vec3 center,
            float radius,
            int seed,
            float preservationMult,
            List<TargetEntry> targets) {

        public static final int ACTIVE = 0;
        public static final int FINALE = 1;
        public static final int CANCELLED = 2;

        public Snapshot {
            if (dimension == null || owner == null || castId == null
                    || generation < 0 || revision < 0
                    || phase < ACTIVE || phase > CANCELLED
                    || startTick < 0 || startTick > Long.MAX_VALUE - 6000
                    || endTick <= startTick || hardEndTick < endTick || hardEndTick - startTick > 4000
                    || stopTick < 0
                    || (phase == ACTIVE && stopTick != 0)
                    || (phase != ACTIVE && (stopTick < startTick || stopTick > hardEndTick + 80))
                    || !validCoord(center)
                    || !Float.isFinite(radius) || radius < 4.0F || radius > 96.0F
                    || !Float.isFinite(preservationMult) || preservationMult < 0.5F || preservationMult > 100.0F
                    || targets == null || targets.size() > MAX_SYNC_TARGETS) {
                throw new IllegalArgumentException("无效的尘封天命神域快照");
            }
            targets = List.copyOf(targets);
            Set<UUID> seen = new HashSet<>();
            for (TargetEntry entry : targets) {
                if (!seen.add(entry.uuid()) || entry.position().distanceToSqr(center) > 160.0D * 160.0D) {
                    throw new IllegalArgumentException("重复或越界的天命受钉目标");
                }
            }
        }

        public boolean newerThan(Snapshot previous) {
            return owner.equals(previous.owner)
                    && dimension.equals(previous.dimension)
                    && (generation > previous.generation
                            || (generation == previous.generation
                                    && castId.equals(previous.castId)
                                    && revision > previous.revision));
        }

        public static void encode(Snapshot msg, FriendlyByteBuf buf) {
            buf.writeResourceLocation(msg.dimension);
            buf.writeUUID(msg.owner);
            buf.writeUUID(msg.castId);
            buf.writeLong(msg.generation);
            buf.writeVarInt(msg.revision);
            buf.writeByte(msg.phase);
            buf.writeLong(msg.startTick);
            buf.writeLong(msg.endTick);
            buf.writeLong(msg.hardEndTick);
            buf.writeLong(msg.stopTick);
            FDNetworkBuf.writeVec(buf, msg.center);
            buf.writeFloat(msg.radius);
            buf.writeInt(msg.seed);
            buf.writeFloat(msg.preservationMult);
            buf.writeVarInt(msg.targets.size());
            for (TargetEntry t : msg.targets) {
                buf.writeVarInt(t.entityId());
                buf.writeUUID(t.uuid());
                FDNetworkBuf.writeVec(buf, t.position());
                buf.writeByte(t.nails());
                buf.writeBoolean(t.below90());
            }
        }

        public static Snapshot decode(FriendlyByteBuf buf) {
            ResourceLocation dim = buf.readResourceLocation();
            UUID owner = buf.readUUID();
            UUID castId = buf.readUUID();
            long generation = buf.readLong();
            int revision = buf.readVarInt();
            int phase = buf.readUnsignedByte();
            long startTick = buf.readLong();
            long endTick = buf.readLong();
            long hardEndTick = buf.readLong();
            long stopTick = buf.readLong();
            Vec3 center = FDNetworkBuf.readVec(buf);
            float radius = buf.readFloat();
            int seed = buf.readInt();
            float preservationMult = buf.readFloat();
            int count = buf.readVarInt();
            if (count < 0 || count > MAX_SYNC_TARGETS) {
                throw new IllegalArgumentException("目标列表长度越界: " + count);
            }
            List<TargetEntry> targets = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int entityId = buf.readVarInt();
                UUID uuid = buf.readUUID();
                Vec3 pos = FDNetworkBuf.readVec(buf);
                int nails = buf.readUnsignedByte();
                boolean below90 = buf.readBoolean();
                targets.add(new TargetEntry(entityId, uuid, pos, nails, below90));
            }
            return new Snapshot(dim, owner, castId, generation, revision, phase,
                    startTick, endTick, hardEndTick, stopTick, center, radius, seed, preservationMult, targets);
        }

        public static void handle(Snapshot msg, Supplier<NetworkEvent.Context> contextSupplier) {
            FDNetworkBuf.enqueueClient(contextSupplier, () -> () -> SealedFateRenderer.accept(msg));
        }
    }
}
