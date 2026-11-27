package tennouboshiuzume.mods.FantasyDesire.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.BfgAndMissileVfxRenderer;

import java.util.function.Supplier;

/**
 * BFG-9000（核爆与触须命中过载电弧）及 RefinedMissile（科幻战术聚能微导弹爆炸）的纯表现 S2C 瞬时事件协议。
 * 服务端保留全部伤害与范围判定权威，客户端仅消费事件播放同源 GPU 特效。
 */
public final class OrdnanceVfxMessages {
    public static final int KIND_BFG_DETONATION = 0;
    public static final int KIND_BFG_TENDRIL_HIT = 1;
    public static final int KIND_MISSILE_BLAST = 2;

    private OrdnanceVfxMessages() {
    }

    public static void broadcast(ServerLevel level, int kind, Vec3 center, float radius, int colorRgb, long seed) {
        if (level == null || !FDNetworkBuf.isValidCoord(center,
                FDNetworkBuf.WORLD_HORIZONTAL_LIMIT, FDNetworkBuf.WORLD_VERTICAL_LIMIT)) {
            return;
        }
        float clampedRadius = Math.max(0.25F, Math.min(64.0F, Float.isFinite(radius) ? radius : 1.0F));
        double syncRange = Math.max(72.0D, clampedRadius * 6.0D + 48.0D);
        Spawn msg = new Spawn(
                level.dimension().location(),
                kind,
                center,
                clampedRadius,
                colorRgb & 0xFFFFFF,
                seed,
                level.getGameTime());
        FDNetwork.CHANNEL.send(
                PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                        center.x, center.y, center.z, syncRange, level.dimension())),
                msg);
    }

    public record Spawn(
            ResourceLocation dimension,
            int kind,
            Vec3 center,
            float radius,
            int colorRgb,
            long seed,
            long serverTick) {

        public Spawn {
            if (dimension == null
                    || kind < KIND_BFG_DETONATION || kind > KIND_MISSILE_BLAST
                    || !FDNetworkBuf.isValidCoord(center,
                            FDNetworkBuf.WORLD_HORIZONTAL_LIMIT, FDNetworkBuf.WORLD_VERTICAL_LIMIT)
                    || !Float.isFinite(radius) || radius <= 0.0F || radius > 64.0F
                    || serverTick < 0L) {
                throw new IllegalArgumentException("无效的军工弹药爆炸视觉事件");
            }
            colorRgb = colorRgb & 0xFFFFFF;
        }

        public static void encode(Spawn msg, FriendlyByteBuf buf) {
            buf.writeResourceLocation(msg.dimension);
            buf.writeByte(msg.kind);
            FDNetworkBuf.writeVec(buf, msg.center);
            buf.writeFloat(msg.radius);
            buf.writeInt(msg.colorRgb);
            buf.writeLong(msg.seed);
            buf.writeLong(msg.serverTick);
        }

        public static Spawn decode(FriendlyByteBuf buf) {
            return new Spawn(
                    buf.readResourceLocation(),
                    buf.readUnsignedByte(),
                    FDNetworkBuf.readVec(buf),
                    buf.readFloat(),
                    buf.readInt(),
                    buf.readLong(),
                    buf.readLong());
        }

        public static void handle(Spawn msg, Supplier<NetworkEvent.Context> supplier) {
            FDNetworkBuf.enqueueClient(supplier, () -> () -> BfgAndMissileVfxRenderer.accept(msg));
        }
    }
}
