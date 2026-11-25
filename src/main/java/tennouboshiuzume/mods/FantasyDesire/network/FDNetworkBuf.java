package tennouboshiuzume.mods.FantasyDesire.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 轻量网络缓冲与坐标校验工具，不触发 {@link FDNetwork#CHANNEL} 静态初始化，便于独立协议检查。 */
final class FDNetworkBuf {
    static final double WORLD_HORIZONTAL_LIMIT = 30_000_000.0D;
    static final double WORLD_VERTICAL_LIMIT = 20_000_000.0D;

    private FDNetworkBuf() {
    }

    static void writeVec(FriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x);
        buffer.writeDouble(point.y);
        buffer.writeDouble(point.z);
    }

    static Vec3 readVec(FriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }

    static boolean isValidCoord(Vec3 point, double horizontalLimit, double verticalLimit) {
        return point != null
                && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
                && Math.abs(point.x) <= horizontalLimit
                && Math.abs(point.z) <= horizontalLimit
                && Math.abs(point.y) <= verticalLimit;
    }

    static void enqueueClient(Supplier<NetworkEvent.Context> contextSupplier, Supplier<Runnable> action) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, action));
        context.setPacketHandled(true);
    }
}
