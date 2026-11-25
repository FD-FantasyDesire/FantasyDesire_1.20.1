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
 * SmartPistol 超 SA「终焉裁决协议」纯表现 S2C 视觉事件同步协议。
 * 服务端拥有全部战斗与伤害权威，客户端仅消费瞬时脉冲以驱动外骨骼展翼、后坐力、制退焰、
 * 哨兵准直锁敌激光、SA 极性换形与协议解除收束尾声。
 */
public final class SmartPistolMessages {
    private SmartPistolMessages() {
    }

    public static void sendToTrackingAndSelf(ServerPlayer player, VisualEvent event) {
        FDNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), event);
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
