package tennouboshiuzume.mods.FantasyDesire.network;

import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import tennouboshiuzume.mods.FantasyDesire.client.renderer.GlacierWaveRenderer;

/** 服务端广播超 SA 初始冰环或挥刀冰刺带的视觉数据与有限地形采样。 */
public final class GlacierWaveMessages {
    private GlacierWaveMessages() { }

    public record Wave(ResourceLocation dimension, UUID owner, UUID castId, long startTick, Vec3 center,
            Vec3 direction, int seed, boolean radial, boolean airborne, float[] terrainHeights) {
        public Wave {
            if (dimension == null || owner == null || castId == null || startTick < 0
                    || !valid(center) || !valid(direction) || direction.lengthSqr() > 1.01
                    || (!radial && direction.lengthSqr() < 0.99) || (radial && airborne)
                    || (!airborne && Math.abs(direction.y) > 0.001)
                    || terrainHeights == null || terrainHeights.length != 99)
                throw new IllegalArgumentException("无效的冰浪数据");
            terrainHeights = terrainHeights.clone();
            for (float height : terrainHeights) if (!Float.isFinite(height) || height < -1024 || height > 256)
                throw new IllegalArgumentException("无效的冰浪地形");
        }

        @Override
        public float[] terrainHeights() { return terrainHeights.clone(); }

        public static void encode(Wave message, FriendlyByteBuf buffer) {
            buffer.writeResourceLocation(message.dimension);
            buffer.writeUUID(message.owner);
            buffer.writeUUID(message.castId);
            buffer.writeLong(message.startTick);
            writeVec(buffer, message.center);
            writeVec(buffer, message.direction);
            buffer.writeInt(message.seed);
            buffer.writeBoolean(message.radial);
            buffer.writeBoolean(message.airborne);
            for (float height : message.terrainHeights) buffer.writeFloat(height);
        }

        public static Wave decode(FriendlyByteBuf buffer) {
            return new Wave(buffer.readResourceLocation(), buffer.readUUID(), buffer.readUUID(), buffer.readLong(),
                    readVec(buffer), readVec(buffer), buffer.readInt(), buffer.readBoolean(), buffer.readBoolean(), readTerrain(buffer));
        }

        public static void handle(Wave message, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> GlacierWaveRenderer.accept(message)));
            context.setPacketHandled(true);
        }
    }

    private static float[] readTerrain(FriendlyByteBuf buffer) {
        float[] heights = new float[99];
        for (int i = 0; i < heights.length; i++) heights[i] = buffer.readFloat();
        return heights;
    }

    private static boolean valid(Vec3 point) {
        return point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
                && Math.abs(point.x) <= 30_000_000 && Math.abs(point.z) <= 30_000_000
                && Math.abs(point.y) <= 20_000_000;
    }

    private static void writeVec(FriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x);
        buffer.writeDouble(point.y);
        buffer.writeDouble(point.z);
    }

    private static Vec3 readVec(FriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }
}
